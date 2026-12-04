package delverhd;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Everything the app does to a Delver folder. Nothing here shows a window. */
final class Game {
    static final String DEFAULT_FOLDER = "C:\\Program Files (x86)\\Steam\\steamapps\\common\\Delver";
    static final String LOADER_MAIN = "delvermods.loader.Boot";
    static final String HD_MOD = "mods/HDDelver";
    static final String HD_FILTER = "post_filter_HD";

    final File folder;

    Game(File folder) {
        this.folder = folder;
    }

    boolean found() {
        return new File(folder, "delver.jar").isFile();
    }

    File jar() {
        return new File(folder, "delver.jar");
    }

    File backup() {
        return new File(folder, "delver.jar.original");
    }

    /**
     * The Delver HD the game uses: a copy subscribed to on the Steam Workshop if there is one (Steam keeps it,
     * and the game loads it after its own mods folder), otherwise the one in the mods folder.
     */
    File hdFolder() {
        File shared = workshopHd();
        return shared != null ? shared : localHd();
    }

    /** The copy in the game's own mods folder, whether or not there is a Workshop one. */
    File localHd() {
        return new File(folder, "mods/HDDelver");
    }

    /** How the game's list of mods names the Delver HD in use: "mods/HDDelver", or a Workshop copy's folder. */
    String hdKey() {
        File shared = workshopHd();
        return shared != null ? shared.getPath() : HD_MOD;
    }

    /**
     * Whether the Delver HD that is switched on changes the look of a running game: it does from the
     * version that watches the game's list of mods for another texture pack.
     */
    boolean changesLookLive(List<Mods.Mod> mods) {
        for (Mods.Mod mod : mods) {
            if (mod.on && !mod.missing() && mod.isHd() && new File(mod.folder, "java/hddelver/LiveLook.class").isFile()) return true;
        }
        return false;
    }

    boolean hdFromWorkshop() {
        return workshopHd() != null;
    }

    /** A folder is Delver HD if it holds its code. */
    static boolean isHdFolder(File mod) {
        return new File(mod, "java/hddelver/Main.class").isFile();
    }

    private File workshopSeen;
    private long workshopAt;

    /** The Workshop copy of Delver HD, or null; looked for again every few seconds. */
    synchronized File workshopHd() {
        if (System.currentTimeMillis() - workshopAt < 3000) return workshopSeen;
        workshopAt = System.currentTimeMillis();
        workshopSeen = null;
        File shared = workshopFolder();
        File[] items = shared == null ? null : shared.listFiles();
        if (items != null) {
            Arrays.sort(items);
            for (File item : items) {
                if (item.isDirectory() && isHdFolder(item)) {
                    workshopSeen = item;
                    break;
                }
            }
        }
        return workshopSeen;
    }

    /**
     * Where the strengths chosen in the app are kept: the game's save folder, which neither reinstalling the
     * mod nor a Workshop update touches. The mod reads it too, as the game starts.
     */
    File settingsFile() {
        return new File(folder, "save" + File.separator + "hd-settings.txt");
    }

    // ---- The game as it runs -------------------------------------------------------------------------

    /** Delver running from this folder: its processes, and when the first of them started. */
    static final class Running {
        final List<Long> processes;
        final long started;

        Running(List<Long> processes, long started) {
            this.processes = processes;
            this.started = started;
        }
    }

    private Running seen;
    private long seenAt;

    /**
     * Delver running from this folder, or null. The game runs as Java ("javaw -jar delver.jar"), started
     * by delver.exe or Steam, so it is found by its command line. Windows is asked again after a few
     * seconds, or at once after lookAgain(); elsewhere the game is never found.
     */
    synchronized Running running() {
        if (System.currentTimeMillis() - seenAt < 4500) return seen;
        seen = findRunning();
        seenAt = System.currentTimeMillis();
        return seen;
    }

    /** Ask Windows again next time, rather than going by what was seen a moment ago. */
    synchronized void lookAgain() {
        seenAt = 0;
    }

    private Running findRunning() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) return null;
        try {
            String script = "Get-CimInstance Win32_Process -Filter \"Name='javaw.exe' OR Name='java.exe' OR Name='delver.exe'\" | "
                    + "ForEach-Object { '' + $_.ProcessId + '|' + ([DateTimeOffset]$_.CreationDate).ToUnixTimeMilliseconds() + '|' "
                    + "+ $_.ExecutablePath + '|' + $_.CommandLine }";
            String encoded = java.util.Base64.getEncoder().encodeToString(script.getBytes("UTF-16LE"));
            Process list = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded)
                    .redirectErrorStream(true).start();
            list.getOutputStream().close();
            BufferedReader reader = new BufferedReader(new InputStreamReader(list.getInputStream(), "UTF-8"));
            String here = plain(folder.getAbsolutePath());
            Pattern game = Pattern.compile("-jar\\s+\"?" + Pattern.quote(here + "/delver.jar") + "\"?(\\s.*)?$");
            List<Long> processes = new ArrayList<Long>();
            long started = Long.MAX_VALUE;
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                String[] parts = line.split("\\|", 4);
                if (parts.length < 4) continue;
                String exe = plain(parts[2]), command = plain(parts[3]);
                if (!exe.equals(here + "/delver.exe") && !game.matcher(command).find()) continue;
                try {
                    processes.add(Long.valueOf(parts[0].trim()));
                    started = Math.min(started, Long.parseLong(parts[1].trim()));
                } catch (NumberFormatException odd) {
                    // Not a line about a process.
                }
            }
            list.waitFor();
            return processes.isEmpty() ? null : new Running(processes, started);
        } catch (Exception unknown) {
            return null;
        }
    }

    private static String plain(String path) {
        return path == null ? "" : path.replace('\\', '/').toLowerCase(Locale.ROOT).trim();
    }

    /** Asks the game to close, as its window's close button does; forced, it is ended at once. */
    void stop(Running game, boolean forced) throws IOException {
        for (Long process : game.processes) {
            List<String> command = new ArrayList<String>(Arrays.asList("taskkill", "/T", "/PID", String.valueOf(process)));
            if (forced) command.add(1, "/F");
            try {
                new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.to(new File("NUL"))).start().waitFor();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        }
        lookAgain();
    }

    /** How the game is started: through Steam when it came from Steam, so the Workshop and overlay work. */
    String launchedBy() {
        return steamId() != null ? "Steam" : new File(folder, "delver.exe").isFile() ? "delver.exe" : "Java";
    }

    void launch() throws IOException {
        String id = steamId();
        ProcessBuilder start;
        if (id != null) start = new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", "steam://rungameid/" + id);
        else if (new File(folder, "delver.exe").isFile()) start = new ProcessBuilder(new File(folder, "delver.exe").getPath());
        else {
            File java = new File(folder, "jre-x64-windows/bin/javaw.exe");
            start = new ProcessBuilder(java.isFile() ? java.getPath() : "javaw", "-jar", "delver.jar");
        }
        start.directory(folder).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.to(new File("NUL"))).start();
        lookAgain();
    }

    /** The game's Steam number, when this copy is Steam's. */
    private String steamId() {
        File id = new File(folder, "steam_appid.txt");
        if (!id.isFile() || !plain(folder.getAbsolutePath()).contains("/steamapps/")) return null;
        try {
            String number = read(id).trim();
            return number.matches("\\d+") ? number : null;
        } catch (IOException unreadable) {
            return null;
        }
    }

    /** Where Steam keeps the Workshop mods for this copy, or null. */
    File workshopFolder() {
        String id = steamId();
        File common = folder.getAbsoluteFile().toPath().normalize().toFile().getParentFile();
        if (id == null || common == null || common.getParentFile() == null) return null;
        File shared = new File(common.getParentFile(), "workshop" + File.separator + "content" + File.separator + id);
        return shared.isDirectory() ? shared : null;
    }

    // ---- The code mod loader ----------------------------------------------------------------------

    private static String mainClassOf(File jar) throws IOException {
        JarFile opened = new JarFile(jar);
        try {
            Manifest manifest = opened.getManifest();
            return manifest == null ? null : manifest.getMainAttributes().getValue(Attributes.Name.MAIN_CLASS);
        } finally {
            opened.close();
        }
    }

    boolean loaderInstalled() {
        try {
            return LOADER_MAIN.equals(mainClassOf(jar()));
        } catch (IOException unreadable) {
            return false;
        }
    }

    /** Whether the loader in the game's jar is, byte for byte, the one this app carries. */
    boolean loaderCurrent() {
        if (!loaderInstalled() || !backup().isFile()) return false;
        try {
            JarFile opened = new JarFile(jar());
            try {
                for (String path : Payload.under("loader/")) {
                    ZipEntry entry = opened.getEntry(path.substring("loader/".length()));
                    if (entry == null) return false;
                    java.io.ByteArrayOutputStream there = new java.io.ByteArrayOutputStream();
                    InputStream in = opened.getInputStream(entry);
                    try {
                        Payload.copy(in, there);
                    } finally {
                        in.close();
                    }
                    if (!java.util.Arrays.equals(there.toByteArray(), Payload.bytes(path))) return false;
                }
                return true;
            } finally {
                opened.close();
            }
        } catch (IOException unreadable) {
            return false;
        }
    }

    /**
     * Adds the loader's classes to delver.jar and makes one of them the game's starting point. The
     * untouched jar is kept beside it. No class of the game is changed or copied anywhere else.
     */
    void installLoader() throws IOException {
        File jar = jar(), backup = backup();
        if (loaderCurrent()) return;   // already in, and the same as this app's
        // An unpatched jar is the game's own, perhaps newer than an old backup after an update.
        if (!loaderInstalled()) Files.copy(jar.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (!backup.isFile()) throw new IOException("the loader is installed but its backup, " + backup.getName() + ", is gone");
        String gameMain = mainClassOf(backup);
        if (gameMain == null || LOADER_MAIN.equals(gameMain)) {
            throw new IOException(backup.getName() + " is not the game's own jar; use Steam's 'verify integrity of game files' and try again");
        }

        File work = new File(folder, "delver.jar.new");
        ZipInputStream in = new ZipInputStream(new FileInputStream(backup));
        ZipOutputStream out = new ZipOutputStream(new FileOutputStream(work));
        try {
            Manifest manifest = null;
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                String name = entry.getName();
                if (name.equalsIgnoreCase("META-INF/MANIFEST.MF")) {
                    manifest = new Manifest(in);
                    continue;
                }
                if (name.startsWith("delvermods/loader/")) continue;
                out.putNextEntry(new ZipEntry(name));
                Payload.copy(in, out);
                out.closeEntry();
            }
            if (manifest == null) manifest = new Manifest();
            manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
            manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, LOADER_MAIN);
            out.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            manifest.write(out);
            out.closeEntry();
            for (String path : Payload.under("loader/")) {
                out.putNextEntry(new ZipEntry(path.substring("loader/".length())));
                out.write(Payload.bytes(path));
                out.closeEntry();
            }
        } finally {
            in.close();
            out.close();
        }
        replace(work, jar);
    }

    void removeLoader() throws IOException {
        if (!loaderInstalled()) return;
        if (!backup().isFile()) throw new IOException("no backup to put back; use Steam's 'verify integrity of game files'");
        File work = new File(folder, "delver.jar.new");
        Files.copy(backup().toPath(), work.toPath(), StandardCopyOption.REPLACE_EXISTING);
        replace(work, jar());
        Files.delete(backup().toPath());
    }

    private static void replace(File work, File jar) throws IOException {
        try {
            Files.move(work.toPath(), jar.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException held) {
            Files.deleteIfExists(work.toPath());
            throw new IOException("could not replace " + jar.getName() + " because another program has it open. Close Delver, and any tool "
                    + "that works on the game such as a mod importer, then try again.");
        }
    }

    // ---- The Delver HD mod ------------------------------------------------------------------------

    /** null when not installed, otherwise its version line (the build's date and time). */
    String hdVersion() {
        File version = new File(hdFolder(), "version.txt");
        if (!version.isFile()) return hdFolder().isDirectory() ? "an older copy" : null;
        try {
            return read(version).trim();
        } catch (IOException unreadable) {
            return "an unreadable copy";
        }
    }

    static String payloadVersion() {
        try {
            return Payload.text("HDDelver/version.txt").trim();
        } catch (IOException missing) {
            return "unknown";
        }
    }

    /**
     * Puts the app's copy of the mod in place, keeping the settings chosen in this app. With a Workshop copy
     * subscribed, that is the one used: nothing is put in the mods folder, a copy already there is switched
     * off (two copies would both run), and the settings are written into the Workshop copy.
     */
    void installHd() throws IOException {
        Settings.keepOldSettings(this);
        if (hdFromWorkshop()) {
            if (localHd().isDirectory()) setModEnabled(HD_MOD, false);
        } else {
            File mod = localHd();
            delete(mod);
            Payload.extract("HDDelver/", mod);
        }
        Settings.applySaved(this);
    }

    /** Removes the copy in the mods folder (a Workshop copy is removed by unsubscribing from it). */
    void removeHd() throws IOException {
        delete(localHd());
    }

    private static void delete(File file) throws IOException {
        if (!file.exists()) return;
        File[] inside = file.listFiles();
        if (inside != null) for (File each : inside) delete(each);
        Files.delete(file.toPath());
    }

    // ---- The game's list of mods and its options ----------------------------------------------------

    private File modList() {
        return new File(folder, "save/modslist.dat");
    }

    private File options() {
        return new File(folder, "save/options.txt");
    }

    /** The game treats a mod it has no line for as switched on. */
    boolean modEnabled(String mod) {
        Boolean on = modSwitches().get(mod);
        return on == null || on;
    }

    /** Every line of the game's list of mods: the mod as the list names it, and whether it is on. */
    Map<String, Boolean> modSwitches() {
        Map<String, Boolean> switches = new LinkedHashMap<String, Boolean>();
        try {
            if (!modList().isFile()) return switches;
            Matcher line = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*(true|false)").matcher(read(modList()));
            while (line.find()) switches.put(line.group(1).replace("\\\\", "\\"), line.group(2).equals("true"));
        } catch (IOException unreadable) {
            // As if there were no list: everything on.
        }
        return switches;
    }

    void setModEnabled(String mod, boolean enabled) throws IOException {
        File list = modList();
        String quoted = "\"" + mod.replace("\\", "\\\\") + "\"";
        if (!list.isFile()) {
            if (enabled) return;
            list.getParentFile().mkdirs();
            write(list, "{\n\"modsEnabled\": {\n    " + quoted + ": false\n}\n}");
            return;
        }
        String before = read(list);
        String after = withValue(before, "\"modsEnabled\"\\s*:\\s*\\{", quoted, String.valueOf(enabled), "    ");
        if (!after.equals(before)) write(list, after);
    }

    /** Whether post processing is on with the HD filter chosen, which the filter's effects need. */
    boolean filterChosen() {
        try {
            if (!options().isFile()) return false;
            String text = read(options());
            return text.matches("(?s).*\"enablePostProcessing\"\\s*:\\s*true.*")
                    && text.matches("(?s).*\"postProcessFilter\"\\s*:\\s*\"?" + HD_FILTER + "\"?.*");
        } catch (IOException unreadable) {
            return false;
        }
    }

    void chooseFilter() throws IOException {
        File options = options();
        String text = options.isFile() ? read(options) : "{\n}";
        text = withValue(text, "^\\s*\\{", "\"enablePostProcessing\"", "true", "");
        text = withValue(text, "^\\s*\\{", "\"postProcessFilter\"", "\"" + HD_FILTER + "\"", "");
        options.getParentFile().mkdirs();
        write(options, text);
    }

    /**
     * Sets "key": value in the game's own loose JSON: replaces the value where the key is, and otherwise
     * adds a line just inside the brace that the opening pattern ends with.
     */
    private static String withValue(String text, String opening, String key, String value, String indent) throws IOException {
        Matcher present = Pattern.compile("(" + Pattern.quote(key) + "\\s*:\\s*)(\"[^\"]*\"|[^,\\s}]+)").matcher(text);
        if (present.find()) return text.substring(0, present.start(2)) + value + text.substring(present.end(2));
        Matcher brace = Pattern.compile(opening).matcher(text);
        if (!brace.find()) throw new IOException("the game's file is not laid out as expected; nothing was changed");
        int at = brace.end();
        boolean empty = text.substring(at).trim().startsWith("}");
        return text.substring(0, at) + "\n" + indent + key + ": " + value + (empty ? "" : ",") + text.substring(at);
    }

    // ---- Files --------------------------------------------------------------------------------------

    static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), "UTF-8");
    }

    static void write(File file, String text) throws IOException {
        InputStream in = new ByteArrayInputStream(text.getBytes("UTF-8"));
        Files.copy(in, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
