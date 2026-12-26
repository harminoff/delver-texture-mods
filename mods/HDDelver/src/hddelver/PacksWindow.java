package hddelver;

import harminoff.modtools.FilePicker;
import harminoff.modtools.Job;
import harminoff.modtools.ToolWindow;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

/**
 * Minecraft texture packs: converts one into a Look for Delver (PackWork, as a Job), offers it as the Look at once,
 * and lists the ones made, to use or delete. A Mod Tools window (tools\modtools.json).
 */
public final class PacksWindow extends ToolWindow {
    private static final String JOB = "Convert a texture pack";
    private static final String[] SIZES = {"As the pack is", "32", "64", "128"};

    // What is asked for stays while Delver runs, as a player may close the window to look something up.
    private static File pack, second;
    private static String name = "";
    private static int size;

    private Job job = Job.find(JOB);
    /** The pack whose own page shows, or null for the list. */
    private String shown;

    public PacksWindow() {
        super("Minecraft texture packs");
        if (job != null && job.state() == Job.State.DONE) job = null;   // said when it was done
    }

    @Override
    protected void build() {
        LookChoice.Pack one = shown == null ? null : named(shown);
        if (one != null) packPage(one);
        else listPage();
    }

    private void listPage() {
        shown = null;
        title("Minecraft texture packs");
        about("A Minecraft Java Edition resource pack becomes a Look for Delver: its walls, floors, ceilings, plants and items.");
        boolean running = job != null && job.isRunning();
        heading("Convert a pack");
        text(pack == null ? "Choose a Minecraft Java Edition resource pack: a zip file or a folder." : "Pack: " + pack.getName());
        button(pack == null ? "Choose the pack" : "Choose another pack", this::pickPack).enabled(!running)
                .hint("A .zip file, a folder, or Minecraft's own .jar. It is only read.");
        if (second != null) text("Gaps filled from: " + second.getName());
        if (second == null) {
            button("Fill gaps from a second pack", this::pickSecond).enabled(!running)
                    .hint("If you like. What the first pack has no picture of is taken from this one, such as Minecraft's default pack. Without it, Delver's own stays.");
        } else {
            buttons().add("Choose another", this::pickSecond).add("No second pack", () -> {
                second = null;
                rebuild();
            }).even().enabled(!running).hint("What the first pack has no picture of is taken from the second one.");
        }
        field("Name", name, typed -> name = typed).most(50).example(pack == null ? "The pack's own" : "MC-" + stem(pack))
                .hint("What it is called in Delver. Left empty, the pack's own name. The name of one you have made replaces that one.");
        choice("Pixels to a tile", SIZES, size, chosen -> size = chosen)
                .hint("Delver's own tiles are 32 pixels wide. As the pack is goes up to 128. Fewer pixels suit a slow graphics card.");
        button("Convert", this::convert).enabled(pack != null && !running)
                .hint(running ? "One is being converted." : pack == null ? "Choose a pack first." : "Takes from a few seconds to a minute or two. You can close this window meanwhile.");
        if (job != null) job(job);

        List<LookChoice.Pack> packs = LookChoice.packs();
        LookChoice.Pack look = LookChoice.current(packs);
        heading("Your packs");
        if (packs.isEmpty()) {
            text("None yet.").dim();
            return;
        }
        for (LookChoice.Pack each : packs) {
            boolean old = old(each);
            button(each.name + (each == look ? " (in use)" : ""), () -> {
                shown = each.key;
                rebuildFromTop();
            }).hint("Converted " + day(each) + "." + (old ? " By an older converter: convert it again for better pictures." : "") + " Press to use or delete it.");
        }
    }

    private void packPage(LookChoice.Pack one) {
        LookChoice.Pack look = LookChoice.current(LookChoice.packs());
        boolean inUse = look != null && look.key.equals(one.key);
        title(one.name);
        about("A converted texture pack.");
        text(inUse ? "This is the Look now." : "Not in use.");
        text("Converted " + day(one) + (madeFrom(one).isEmpty() ? "." : " from " + madeFrom(one) + ".")).dim();
        String tied = LookChoice.tiedSetup(one);
        if (tied != null) text("Its preset is " + tied + ".").dim();
        if (old(one)) {
            text("An older converter made it, which left some plants and items too big or with the wrong picture. "
                    + "Convert the pack again, with the same name, to put that right.").bad();
        }
        gap();
        if (inUse) {
            button("Go back to Delver's own textures", () -> use(null)).hint("The pack stays in your list.");
        } else {
            button("Use it as the Look", () -> use(one)).hint("The game shows it in a moment, in every level.");
        }
        button("Delete", () -> ask("Delete " + one.name + "? The pack it was made from is not touched.", "Delete", () -> delete(one, inUse)))
                .enabled(one.key.startsWith("mods/"))
                .hint(one.key.startsWith("mods/") ? "Deletes its folder, mods/" + one.folder.getName() + ". The Minecraft pack it was made from is not touched."
                        : "It comes from the Workshop: unsubscribe from it there.");
        gap();
        button("Back to the list", this::toList);
    }

    private void toList() {
        shown = null;
        rebuildFromTop();
    }

    @Override
    protected boolean onBack() {
        if (shown == null) return false;
        toList();
        return true;
    }

    // ---- What the buttons do ---------------------------------------------------------------------------------

    private static FilePicker picker(String title) {
        String appData = System.getenv("APPDATA");
        return FilePicker.fileOrFolder(title, "zip", "jar").remember("hddelver.packs")
                .place("Minecraft's resource packs", new File(appData == null ? System.getProperty("user.home") : appData, ".minecraft/resourcepacks"));
    }

    private void pickPack() {
        picker("Choose the Minecraft pack").then(chosen -> {
            pack = chosen;
            rebuild();
        }).open();
    }

    private void pickSecond() {
        picker("Choose the pack that fills gaps").then(chosen -> {
            second = chosen;
            rebuild();
        }).open();
    }

    private void convert() {
        LookChoice.Pack look = LookChoice.current(LookChoice.packs());
        final String lookBefore = look == null ? null : look.key;
        final long started = System.currentTimeMillis() - 2000;
        java.util.ArrayList<String> args = new java.util.ArrayList<String>();
        args.add(pack.getAbsolutePath());
        if (second != null) args.add(second.getAbsolutePath());
        if (!name.trim().isEmpty()) java.util.Collections.addAll(args, "--name", name.trim());
        if (size > 0) java.util.Collections.addAll(args, "--size", SIZES[size]);
        job = new Job(JOB, PackWork.class).args(args.toArray(new String[0])).memory(1024).then(ended -> converted(ended, lookBefore, started)).start();
        rebuild();
    }

    /** The job has ended. A new pack is off until the player takes it, since the game counts a mod it has no line for as on. */
    private void converted(Job ended, String lookBefore, long started) {
        if (ended.state() != Job.State.DONE) return;
        LookChoice.Pack made = null;
        for (LookChoice.Pack each : LookChoice.packs()) {
            if (each.converted() >= started && (made == null || each.converted() > made.converted())) made = each;
        }
        if (made == null) return;
        final LookChoice.Pack done = made;
        if (done.key.equals(lookBefore)) {
            Main.running.liveLook.again(done.name);
            if (isOpen()) say(done.name + " is the Look already, and shows as it is now.");
            return;
        }
        try {
            LookChoice.set(done.key, false);
        } catch (Exception problem) {
            System.out.println("[Delver HD] " + done.name + " could not be left off: " + problem);
        }
        if (!isOpen()) return;
        shown = done.key;
        rebuildFromTop();
        say(done.name + " is converted. Use it as the Look now?");
    }

    private void use(LookChoice.Pack one) {
        say(Main.running.settingsMenu.takeLook(one));
        rebuild();
    }

    private void delete(LookChoice.Pack one, boolean inUse) {
        if (inUse) Main.running.settingsMenu.takeLook(null);
        try {
            LookChoice.set(one.key, false);
            PackWork.delete(one.folder);
            if (job != null && !job.isRunning()) job = null;
            say(one.name + " is deleted." + (inUse ? " Delver's own textures are the Look." : ""));
        } catch (Exception problem) {
            say(one.name + " could not all be deleted. Try again after starting Delver again.");
            System.out.println("[Delver HD] " + one.folder + " could not be deleted: " + problem);
        }
        toList();
    }

    // ---- What a pack is ----------------------------------------------------------------------------------------

    private static LookChoice.Pack named(String key) {
        for (LookChoice.Pack each : LookChoice.packs()) if (each.key.equals(key)) return each;
        return null;
    }

    private static String stem(File file) {
        return file.getName().replaceFirst("(?i)\\.(zip|jar)$", "");
    }

    private static String day(LookChoice.Pack one) {
        return new SimpleDateFormat("d MMMM yyyy", java.util.Locale.ENGLISH).format(new Date(one.converted()));
    }

    private static boolean old(LookChoice.Pack one) {
        return mcpack2delver.Main.versionOf(one.folder) < mcpack2delver.Main.VERSION;
    }

    /** The names of the packs it was made from: the first line of the converter's report. */
    private static String madeFrom(LookChoice.Pack one) {
        try (BufferedReader report = new BufferedReader(new InputStreamReader(new FileInputStream(new File(one.folder, LookChoice.REPORT)), "UTF-8"))) {
            String line = report.readLine();
            int at = line == null ? -1 : line.indexOf("from: ");
            return at < 0 ? "" : line.substring(at + 6).trim();
        } catch (Exception unreadable) {
            return "";
        }
    }
}
