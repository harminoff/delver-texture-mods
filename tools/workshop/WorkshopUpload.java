import com.codedisaster.steamworks.SteamAPI;
import com.codedisaster.steamworks.SteamAPICall;
import com.codedisaster.steamworks.SteamAuth;
import com.codedisaster.steamworks.SteamID;
import com.codedisaster.steamworks.SteamPublishedFileID;
import com.codedisaster.steamworks.SteamRemoteStorage;
import com.codedisaster.steamworks.SteamResult;
import com.codedisaster.steamworks.SteamUGC;
import com.codedisaster.steamworks.SteamUGCCallback;
import com.codedisaster.steamworks.SteamUGCDetails;
import com.codedisaster.steamworks.SteamUGCQuery;
import com.codedisaster.steamworks.SteamUGCUpdateHandle;
import com.codedisaster.steamworks.SteamUser;
import com.codedisaster.steamworks.SteamUserCallback;

import java.io.File;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts a mod folder on the Steam Workshop, as Delver's editor does from Mods > Upload Mod to Workshop, and the
 * change notes and the description with it, which the editor leaves to be pasted in by hand.
 *
 * It uses the Steam library that comes in the editor's own jar (steamworks4j), so it runs with DelvEdit.jar on
 * the class path, from a folder that holds the game's steam_appid.txt, with Steam running and signed in. It asks
 * for no name or password: Steam itself is who uploads. tools/upload-workshop.ps1 starts it.
 *
 * That library is from 2016 and has no call for an item's screenshots, though the Steam library under it has: for
 * those two calls it is reached directly (java.lang.foreign), which is why this needs Java 22 or newer.
 *
 *   --folder DIR         the upload folder (it holds modInfo.json once the item exists, and modPreview.png)
 *   --title TEXT         the item's title
 *   --notes FILE         the change notes for this upload
 *   --description FILE   the item's description (left as it is if not given)
 *   --visibility WHO     public, friends or private (left as it is if not given; private for a new item)
 *   --screenshots DIR    replace the item's screenshots with the .png and .jpg files in DIR, in the order of
 *                        their names (those that start with "alt-" are left out); without it they are left alone.
 *                        Steam takes no picture of a megabyte or more: a bigger one goes up as a JPEG made from it
 *   --video ID           add a YouTube video to the item, by the id in its address (once: not if it is there)
 *   --page-only          leave the mod's files and its change notes as they are, and only do what is asked of the
 *                        page with --visibility, --video and --screenshots
 *   --loader-id ID       the Workshop id of Harminoff's Mod Loader, for {LOADER_ID} in the texts
 *   --create             make a new item when the folder has no modInfo.json; without it that is an error
 *   --check              upload nothing: say what would be sent, and what Steam has for the item now
 *
 * In the description and the change notes, lines that start with ";;" are notes for whoever edits the file and are
 * not sent. Nothing goes up that still has {LOADER_ID} in it, README.txt in the folder included (package-workshop.ps1
 * fills that one in).
 */
public final class WorkshopUpload implements SteamUGCCallback, SteamUserCallback {
    private static final int DELVER = 249630;
    /** Steam takes no more than this in a description or in change notes. */
    private static final int LONGEST = 8000;
    /** Steam takes no screenshot as big as a megabyte ("LimitExceeded"); kept a little under. */
    private static final int BIGGEST = 1000000;
    private static final String LOADER = "{LOADER_ID}";

    private SteamUGC ugc;
    private boolean answered;
    private SteamResult result;
    private boolean agreement;
    private long made;
    private SteamUGCDetails found;
    private int pictures;
    private final List<String> videos = new ArrayList<String>();

    public static void main(String[] args) {
        int code;
        try {
            code = new WorkshopUpload().run(args);
        } catch (Throwable problem) {
            System.out.println("FAILED: " + problem);
            code = 1;
        }
        try {
            SteamAPI.shutdown();
        } catch (Throwable ignored) {
        }
        System.exit(code);
    }

    private int run(String[] args) throws Throwable {
        String folderName = null, title = null, notesFile = null, descriptionFile = null, visibilityName = null, shotsFolder = null, video = null, loaderId = null;
        boolean create = false, check = false, onlyShots = false;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.equals("--create")) create = true;
            else if (arg.equals("--check")) check = true;
            else if (arg.equals("--page-only") || arg.equals("--only-screenshots")) onlyShots = true;
            else if (i + 1 >= args.length) throw new IllegalArgumentException(arg + " needs a value");
            else if (arg.equals("--folder")) folderName = args[++i];
            else if (arg.equals("--title")) title = args[++i];
            else if (arg.equals("--notes")) notesFile = args[++i];
            else if (arg.equals("--description")) descriptionFile = args[++i];
            else if (arg.equals("--visibility")) visibilityName = args[++i];
            else if (arg.equals("--screenshots")) shotsFolder = args[++i];
            else if (arg.equals("--video")) video = args[++i];
            else if (arg.equals("--loader-id")) loaderId = args[++i];
            else throw new IllegalArgumentException("unknown: " + arg);
        }
        if (folderName == null) throw new IllegalArgumentException("--folder is needed");
        File folder = new File(folderName).getCanonicalFile();
        if (!folder.isDirectory()) throw new IllegalArgumentException("no such folder: " + folder);
        File preview = new File(folder, "modPreview.png");
        if (!preview.isFile()) throw new IllegalArgumentException("no modPreview.png in " + folder);
        String notes = notesFile == null ? "" : text(notesFile, "change notes");
        String description = descriptionFile == null ? null : text(descriptionFile, "description");
        if (loaderId != null) {
            notes = notes.replace(LOADER, loaderId);
            if (description != null) description = description.replace(LOADER, loaderId);
        }
        File players = new File(folder, "README.txt");
        if (notes.contains(LOADER) || (description != null && description.contains(LOADER)) || (players.isFile() && read(players).contains(LOADER))) {
            String why = LOADER + " is still in the texts: the Workshop id of Harminoff's Mod Loader goes in workshop\\loader-id.txt, then make the folder again";
            if (!check) throw new IllegalArgumentException(why);
            System.out.println("NOT READY TO UPLOAD: " + why);
        }
        SteamRemoteStorage.PublishedFileVisibility visibility = visibility(visibilityName);
        List<File> shots = new ArrayList<File>();
        if (shotsFolder != null) {
            File[] all = new File(shotsFolder).getCanonicalFile().listFiles();
            if (all == null) throw new IllegalArgumentException("no such folder of screenshots: " + shotsFolder);
            Arrays.sort(all);
            for (File each : all) {
                String name = each.getName().toLowerCase();
                if (each.isFile() && !name.startsWith("alt-") && (name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg"))) shots.add(each);
            }
            if (shots.isEmpty()) throw new IllegalArgumentException("no .png or .jpg files in " + shotsFolder);
        }
        if (video != null && !video.matches("[A-Za-z0-9_-]{6,20}")) throw new IllegalArgumentException("--video takes the id in a YouTube address (as dQw4w9WgXcQ), not " + video);
        if (onlyShots && shots.isEmpty() && video == null && visibility == null) throw new IllegalArgumentException("--page-only needs --visibility, --video or --screenshots");

        File info = new File(folder, "modInfo.json");
        long id = 0;
        if (info.isFile()) {
            // The editor writes it without quotes: {workshopId:123,title:A Mod,image:modPreview.png}
            Matcher at = Pattern.compile("\"?workshopId\"?\\s*:\\s*\"?(\\d+)").matcher(read(info));
            if (!at.find()) throw new IllegalArgumentException("no workshopId in " + info);
            id = Long.parseLong(at.group(1));
        }
        if (id == 0 && onlyShots) throw new IllegalArgumentException("no modInfo.json in " + folder + ": there is no item yet whose page could be changed");
        if (id == 0 && !create && !check) {
            throw new IllegalArgumentException("no modInfo.json in " + folder + ": this would be a new Workshop item; pass --create (-Create) if that is meant");
        }
        if (title == null && id == 0) throw new IllegalArgumentException("--title is needed for a new item");

        long[] size = size(folder);
        System.out.println("Folder: " + folder + " (" + size[1] + " files, " + size[0] / 1024 + " KB)");
        System.out.println("Item: " + (id == 0 ? "a new one" : String.valueOf(id)));
        if (title != null) System.out.println("Title: " + title);
        System.out.println("Change notes: " + (notes.isEmpty() ? "none" : notes.length() + " characters, starting \"" + start(notes) + "\""));
        System.out.println("Description: " + (description == null ? "left as it is" : description.length() + " characters"));
        System.out.println("Visibility: " + (visibility != null ? visibility.toString() : id == 0 ? "Private (a new item)" : "left as it is"));
        if (video != null) System.out.println("Video: https://www.youtube.com/watch?v=" + video);
        if (shots.isEmpty()) {
            System.out.println("Screenshots: left as they are");
        } else {
            StringBuilder names = new StringBuilder();
            for (File each : shots) names.append(names.length() == 0 ? "" : ", ").append(each.getName());
            System.out.println("Screenshots: " + shots.size() + " to replace the item's (" + names + ")");
        }

        if (!SteamAPI.init()) {
            throw new IllegalStateException("Steam did not answer: is Steam running and signed in, and is this started from a folder with steam_appid.txt?");
        }
        ugc = new SteamUGC(this);
        SteamID me = new SteamUser(this).getSteamID();

        if (id != 0) {
            // What Steam has now, and whose it is: an update to somebody else's item would only fail at the end.
            SteamUGCQuery query = ugc.createQueryUGCDetailsRequest(new SteamPublishedFileID(id));
            ugc.setReturnLongDescription(query, true);
            ugc.setReturnAdditionalPreviews(query, true);
            answered = false;
            ugc.sendQueryUGCRequest(query);
            await(30, "asking Steam about the item");
            if (found == null || result != SteamResult.OK) throw new IllegalStateException("Steam has no item " + id + " to show (" + result + ")");
            boolean mine = found.getOwnerID().equals(me);
            System.out.println("On Steam now: \"" + found.getTitle() + "\", last updated "
                    + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new java.util.Date(found.getTimeUpdated() * 1000L))
                    + ", " + (mine ? "yours" : "NOT this Steam account's"));
            if (!mine) throw new IllegalStateException("item " + id + " belongs to another Steam account than the one signed in");
            if (description != null) {
                String there = found.getDescription() == null ? "" : found.getDescription().replace("\r\n", "\n").trim();
                System.out.println("Description on Steam now: " + (there.equals(description) ? "the same as the file"
                        : "not the same as the file (" + there.length() + " characters there): the file's replaces it"));
            }
            System.out.println("Screenshots and videos on Steam now: " + pictures + (videos.isEmpty() ? "" : ", of them videos: " + videos));
        }
        if (check) {
            System.out.println("Checked: Steam answers" + (id == 0 ? "" : " and the item is yours") + ". Nothing was uploaded.");
            return 0;
        }

        if (onlyShots) System.out.println("The mod's files and change notes are left as they are.");
        if (id == 0) {
            answered = false;
            ugc.createItem(DELVER, SteamRemoteStorage.WorkshopFileType.Community);
            await(60, "making the new item");
            if (result != SteamResult.OK || made == 0) throw new IllegalStateException("Steam made no new item: " + result);
            id = made;
            // As the editor writes it, so that it and this both update the same item from now on.
            Files.write(info.toPath(), ("{workshopId:" + id + ",title:" + title + ",image:modPreview.png}").getBytes(StandardCharsets.UTF_8));
            System.out.println("New item: " + id + " (written to " + info + ")");
            if (visibility == null) visibility = SteamRemoteStorage.PublishedFileVisibility.Private;
        }

        if (!onlyShots) {
        SteamUGCUpdateHandle update = ugc.startItemUpdate(DELVER, new SteamPublishedFileID(id));
        if (title != null && !ugc.setItemTitle(update, title)) throw new IllegalStateException("Steam did not take the title");
        if (description != null && !ugc.setItemDescription(update, description)) throw new IllegalStateException("Steam did not take the description");
        if (visibility != null && !ugc.setItemVisibility(update, visibility)) throw new IllegalStateException("Steam did not take the visibility");
        if (!ugc.setItemPreview(update, preview.getPath())) throw new IllegalStateException("Steam did not take the preview image");
        if (!ugc.setItemContent(update, folder.getPath())) throw new IllegalStateException("Steam did not take the folder");
        submit(update, notes);
        if (result != SteamResult.OK) throw new IllegalStateException("the upload failed: " + result);
        System.out.println("Uploaded: https://steamcommunity.com/sharedfiles/filedetails/?id=" + id);
        }

        // The page's pictures go up on their own, after the mod itself is safely there: a picture Steam will not
        // take then leaves the mod uploaded, and says so.
        boolean newVideo = video != null && !videos.contains(video);
        if (video != null && !newVideo) System.out.println("Video: already on the item");
        boolean show = onlyShots && visibility != null;
        if (!shots.isEmpty() || newVideo || show) {
            long steam = pointer();
            SteamUGCUpdateHandle shown = ugc.startItemUpdate(DELVER, new SteamPublishedFileID(id));
            if (show && !ugc.setItemVisibility(shown, visibility)) throw new IllegalStateException("Steam did not take the visibility");
            if (!shots.isEmpty()) {
                // All that is there goes, and the videos that were there come back, before the pictures.
                for (int i = pictures - 1; i >= 0; i--) {
                    if (!preview(steam, shown.getNativeHandle(), null, null, i)) throw new IllegalStateException("Steam did not take out preview " + i);
                }
                for (String each : videos) {
                    if (!preview(steam, shown.getNativeHandle(), null, each, 0)) throw new IllegalStateException("Steam did not take the video " + each);
                }
            }
            if (newVideo && !preview(steam, shown.getNativeHandle(), null, video, 0)) throw new IllegalStateException("Steam did not take the video " + video);
            for (File each : shots) {
                each = small(each);
                if (!preview(steam, shown.getNativeHandle(), each.getPath(), null, 0)) throw new IllegalStateException("Steam did not take " + each.getName());
            }
            submit(shown, "");
            if (result != SteamResult.OK) throw new IllegalStateException((onlyShots ? "" : "the mod is uploaded, but ") + "the page was not changed: " + result);
            if (!shots.isEmpty()) System.out.println("Screenshots: " + shots.size() + " uploaded" + (pictures > 0 ? ", in place of the " + pictures + " previews there were" : ""));
            if (newVideo) System.out.println("Video: added");
            if (show) System.out.println("Visibility: " + visibility);
            System.out.println("Page: https://steamcommunity.com/sharedfiles/filedetails/?id=" + id);
        }
        if (agreement) {
            System.out.println("NOTE: Steam says the Workshop agreement is still to be accepted, and the item stays hidden until it is:"
                    + " https://steamcommunity.com/sharedfiles/workshoplegalagreement");
        }
        return 0;
    }

    /** Sends an update off and waits for Steam to say how it went (in result), saying each stage as it comes. */
    private void submit(SteamUGCUpdateHandle update, String notes) throws InterruptedException {
        answered = false;
        SteamAPICall sent = ugc.submitItemUpdate(update, notes);
        if (sent == null || !sent.isValid()) throw new IllegalStateException("Steam did not start the upload");
        SteamUGC.ItemUpdateInfo progress = new SteamUGC.ItemUpdateInfo();
        String last = "";
        long until = System.currentTimeMillis() + 20 * 60 * 1000L;
        while (!answered) {
            if (System.currentTimeMillis() > until) throw new IllegalStateException("no answer from Steam after twenty minutes");
            SteamAPI.runCallbacks();
            SteamUGC.ItemUpdateStatus status = ugc.getItemUpdateProgress(update, progress);
            String now = String.valueOf(status);
            if (status != SteamUGC.ItemUpdateStatus.Invalid && !now.equals(last)) {
                System.out.println("  " + now + (progress.getBytesTotal() > 0 ? " (" + progress.getBytesTotal() / 1024 + " KB)" : ""));
                last = now;
            }
            Thread.sleep(100);
        }
    }

    /**
     * A picture as Steam will take it: itself if it is under a megabyte, and otherwise a JPEG made from it in the
     * temporary folder, as good as fits.
     */
    private static File small(File picture) throws Exception {
        if (picture.length() < BIGGEST) return picture;
        java.awt.image.BufferedImage read = javax.imageio.ImageIO.read(picture);
        if (read == null) throw new IllegalStateException("not a picture that can be read: " + picture);
        // Without alpha: a JPEG has none.
        java.awt.image.BufferedImage plain = new java.awt.image.BufferedImage(read.getWidth(), read.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D pen = plain.createGraphics();
        pen.drawImage(read, 0, 0, java.awt.Color.BLACK, null);
        pen.dispose();
        File folder = new File(System.getProperty("java.io.tmpdir"), "screenshots");
        folder.mkdirs();
        String name = picture.getName();
        File made = new File(folder, name.substring(0, name.lastIndexOf('.')) + ".jpg");
        for (float quality = 0.95f; quality > 0.3f; quality -= 0.03f) {
            javax.imageio.ImageWriter writer = javax.imageio.ImageIO.getImageWritersByFormatName("jpg").next();
            javax.imageio.ImageWriteParam how = writer.getDefaultWriteParam();
            how.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
            how.setCompressionQuality(quality);
            made.delete();
            try (javax.imageio.stream.ImageOutputStream out = javax.imageio.ImageIO.createImageOutputStream(made)) {
                writer.setOutput(out);
                writer.write(null, new javax.imageio.IIOImage(plain, null, null), how);
            } finally {
                writer.dispose();
            }
            if (made.length() < BIGGEST) {
                System.out.println("  " + name + " is " + picture.length() / 1024 + " KB: sent as a JPEG of " + made.length() / 1024 + " KB");
                return made;
            }
        }
        throw new IllegalStateException("could not make " + name + " small enough for Steam");
    }

    /** Where Steam's own Workshop interface is: the library here knows, and keeps it to itself. */
    private static long pointer() throws Exception {
        java.lang.reflect.Method asked = SteamAPI.class.getDeclaredMethod("getSteamUGCPointer");
        asked.setAccessible(true);
        long at = (Long) asked.invoke(null);
        if (at == 0) throw new IllegalStateException("Steam's Workshop interface is not there");
        return at;
    }

    /**
     * Adds a screenshot (a file) or a YouTube video (its id) to an update that has been started, or with neither
     * takes out the preview at an index. Steam's library (steam_api64.dll, already loaded by the library here) has
     * these calls; the library here has none of them.
     */
    private static boolean preview(long steam, long update, String file, String video, int index) throws Throwable {
        Arena arena = Arena.global();
        SymbolLookup library;
        try {
            // By its name alone Windows gives the copy that is already loaded.
            library = SymbolLookup.libraryLookup("steam_api64", arena);
        } catch (IllegalArgumentException notFound) {
            throw new IllegalStateException("Steam's library is not loaded as steam_api64: the page's pictures need Windows, 64 bits");
        }
        Linker linker = Linker.nativeLinker();
        if (file == null && video == null) {
            MethodHandle remove = linker.downcallHandle(library.find("SteamAPI_ISteamUGC_RemoveItemPreview").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_BYTE, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT));
            return (byte) remove.invokeExact(steam, update, index) != 0;
        }
        if (video != null) {
            MethodHandle add = linker.downcallHandle(library.find("SteamAPI_ISteamUGC_AddItemPreviewVideo").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_BYTE, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS));
            return (byte) add.invokeExact(steam, update, arena.allocateFrom(video)) != 0;
        }
        MethodHandle add = linker.downcallHandle(library.find("SteamAPI_ISteamUGC_AddItemPreviewFile").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.JAVA_BYTE, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        // The last is the kind of preview: 0 is a picture.
        return (byte) add.invokeExact(steam, update, arena.allocateFrom(file), 0) != 0;
    }

    /** Waits for Steam's answer to what was just asked. */
    private void await(int seconds, String what) throws InterruptedException {
        long until = System.currentTimeMillis() + seconds * 1000L;
        while (!answered) {
            if (System.currentTimeMillis() > until) throw new IllegalStateException("no answer from Steam, " + what);
            SteamAPI.runCallbacks();
            Thread.sleep(50);
        }
    }

    private static SteamRemoteStorage.PublishedFileVisibility visibility(String name) {
        if (name == null || name.isEmpty()) return null;
        String wanted = name.toLowerCase();
        if (wanted.equals("public")) return SteamRemoteStorage.PublishedFileVisibility.Public;
        if (wanted.equals("friends")) return SteamRemoteStorage.PublishedFileVisibility.FriendsOnly;
        if (wanted.equals("private") || wanted.equals("hidden")) return SteamRemoteStorage.PublishedFileVisibility.Private;
        throw new IllegalArgumentException("visibility is public, friends or private, not " + name);
    }

    private static String read(File file) throws Exception {
        String all = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        // Without the mark some editors put before the first letter.
        return !all.isEmpty() && all.charAt(0) == 0xFEFF ? all.substring(1) : all;
    }

    private static String text(String name, String what) throws Exception {
        File file = new File(name);
        if (!file.isFile()) throw new IllegalArgumentException("no such file for the " + what + ": " + file);
        String all = read(file).replace("\r\n", "\n").replaceAll("(?m)^\\s*;;.*\n?", "").trim();
        if (all.getBytes(StandardCharsets.UTF_8).length >= LONGEST) {
            throw new IllegalArgumentException("the " + what + " is too long for Steam (" + all.getBytes(StandardCharsets.UTF_8).length + " bytes; under " + LONGEST + " fit): " + file);
        }
        return all;
    }

    private static String start(String text) {
        String line = text.split("\n")[0];
        return line.length() > 60 ? line.substring(0, 60) + "..." : line;
    }

    /** How many bytes and how many files a folder holds. */
    private static long[] size(File folder) {
        long[] sum = new long[2];
        File[] all = folder.listFiles();
        for (int i = 0; all != null && i < all.length; i++) {
            if (all[i].isDirectory()) {
                long[] inner = size(all[i]);
                sum[0] += inner[0];
                sum[1] += inner[1];
            } else {
                sum[0] += all[i].length();
                sum[1]++;
            }
        }
        return sum;
    }

    @Override
    public void onUGCQueryCompleted(SteamUGCQuery query, int returned, int matching, boolean cached, SteamResult result) {
        this.result = result;
        found = null;
        pictures = 0;
        videos.clear();
        if (result == SteamResult.OK && returned > 0) {
            SteamUGCDetails details = new SteamUGCDetails();
            if (ugc.getQueryUGCResult(query, 0, details) && details.getResult() == SteamResult.OK) {
                found = details;
                pictures = ugc.getQueryUGCNumAdditionalPreviews(query, 0);
                for (int i = 0; i < pictures; i++) {
                    SteamUGC.ItemAdditionalPreview each = new SteamUGC.ItemAdditionalPreview();
                    if (ugc.getQueryUGCAdditionalPreview(query, 0, i, each) && each.getPreviewType() == SteamUGC.ItemPreviewType.YouTubeVideo) videos.add(each.getUrlOrVideoID());
                }
            }
        }
        ugc.releaseQueryUserUGCRequest(query);
        answered = true;
    }

    @Override
    public void onCreateItem(SteamPublishedFileID id, boolean needsToAcceptWLA, SteamResult result) {
        this.result = result;
        made = id == null ? 0 : id.getNativeHandle();
        agreement |= needsToAcceptWLA;
        answered = true;
    }

    @Override
    public void onSubmitItemUpdate(boolean needsToAcceptWLA, SteamResult result) {
        this.result = result;
        agreement |= needsToAcceptWLA;
        answered = true;
    }

    @Override
    public void onSubscribeItem(SteamPublishedFileID id, SteamResult result) {
    }

    @Override
    public void onUnsubscribeItem(SteamPublishedFileID id, SteamResult result) {
    }

    @Override
    public void onRequestUGCDetails(SteamUGCDetails details, SteamResult result) {
    }

    @Override
    public void onDownloadItemResult(int app, SteamPublishedFileID id, SteamResult result) {
    }

    @Override
    public void onUserFavoriteItemsListChanged(SteamPublishedFileID id, boolean added, SteamResult result) {
    }

    @Override
    public void onSetUserItemVote(SteamPublishedFileID id, boolean up, SteamResult result) {
    }

    @Override
    public void onGetUserItemVote(SteamPublishedFileID id, boolean up, boolean down, boolean skipped, SteamResult result) {
    }

    @Override
    public void onStartPlaytimeTracking(SteamResult result) {
    }

    @Override
    public void onStopPlaytimeTracking(SteamResult result) {
    }

    @Override
    public void onStopPlaytimeTrackingForAllItems(SteamResult result) {
    }

    @Override
    public void onValidateAuthTicket(SteamID id, SteamAuth.AuthSessionResponse response, SteamID owner) {
    }

    @Override
    public void onMicroTxnAuthorization(int app, long order, boolean authorized) {
    }
}
