package delverhd;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import javax.swing.JOptionPane;
import javax.swing.UIManager;

/**
 * DelverHD.jar, which Steam runs in place of Delver for everyone who set Delver HD up before Harminoff's Mod Loader:
 *
 *   "<library>\steamapps\common\Delver\jre-x64-windows\bin\javaw.exe" -jar "<this jar>" launch %command%
 *
 * That line is in players' launch options, so this jar stays at its place in the Workshop item for good and goes on
 * answering it: without it their Delver does not start. It was a settings app once. All of that is in the game now
 * (mods\HDDelver); what is left here makes sure a code mod loader is in and starts the game, with no window. Opened
 * by hand it says where things are.
 *
 * It runs on the Java that comes with Delver.
 */
public final class App {
    private App() {
    }

    public static void main(String[] args) {
        List<String> words = new ArrayList<String>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--game") && words.isEmpty()) i++;   // as the old Start menu entry has it
            else words.add(args[i]);
        }
        if (words.size() > 1 && words.get(0).equals("launch")) System.exit(launch(words.subList(1, words.size())));
        if (words.isEmpty()) tell();
        else System.err.println("DelverHD.jar starts Delver from Steam's launch options: ... launch %command%. Everything else is in the game now.");
        System.exit(words.isEmpty() ? 0 : 2);
    }

    /**
     * Starts the game as Steam asked, with a loader in, and waits for it, so that Steam knows it is running. Nothing
     * here may keep the game from starting: what goes wrong is written to save\hd-launch.txt and the game starts anyway.
     */
    private static int launch(List<String> steamCommand) {
        // The game is the one Steam is starting: the folder of the program it names, else the folder Steam starts it in.
        File folder = new File("").getAbsoluteFile();
        try {
            File named = new File(steamCommand.get(0)).getAbsoluteFile().toPath().normalize().toFile().getParentFile();
            if (named != null && new File(named, "delver.jar").isFile()) folder = named;
        } catch (RuntimeException notPath) {
            // The folder it was started in, then.
        }
        StringBuilder log = new StringBuilder(new Date() + "\n");
        try {
            log.append(new Game(folder).ensureLoader()).append('\n');
        } catch (Throwable problem) {
            log.append("No code mod loader could be put in: ").append(problem.getMessage() == null ? problem : problem.getMessage()).append('\n');
        }
        Process game;
        try {
            game = new ProcessBuilder(steamCommand).directory(folder).inheritIO().start();
        } catch (Throwable problem) {
            log.append("Delver could not be started: ").append(problem).append('\n');
            write(folder, log);
            System.err.println("Could not start " + steamCommand + ": " + problem);
            return 1;
        }
        // While the game starts, so as not to keep it waiting.
        String shortcuts = removeShortcuts();
        if (shortcuts != null) log.append(shortcuts).append('\n');
        write(folder, log);
        while (true) {
            try {
                return game.waitFor();
            } catch (InterruptedException again) {
                // Steam takes the game to be running for as long as this does.
            }
        }
    }

    private static void write(File folder, StringBuilder log) {
        try {
            File save = new File(folder, "save");
            if (new File(folder, "delver.jar").isFile() && (save.isDirectory() || save.mkdirs())) {
                Files.write(new File(save, "hd-launch.txt").toPath(), log.toString().getBytes("UTF-8"));
            }
        } catch (IOException unwritable) {
            // The game has started all the same.
        }
    }

    /**
     * The app put "Delver HD" into the Start menu (and "HD Delver" before it was called that). It would open nothing
     * but a message now, so it goes, if it is ours: a shortcut keeps what it starts in plain letters, and ours names
     * this very jar. Says what was removed, or null.
     */
    static String removeShortcuts() {
        try {
            String appData = System.getenv("APPDATA");
            if (appData == null) return null;
            String jar = new File(App.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getAbsolutePath().toLowerCase(Locale.ROOT);
            File menu = new File(appData, "Microsoft\\Windows\\Start Menu\\Programs");
            StringBuilder removed = new StringBuilder();
            for (String name : new String[] {"Delver HD.lnk", "HD Delver.lnk"}) {
                File link = new File(menu, name);
                if (!link.isFile() || link.length() > 100000) continue;
                byte[] bytes = Files.readAllBytes(link.toPath());
                if (!holds(bytes, jar) || !link.delete()) continue;
                removed.append(removed.length() == 0 ? "Removed from the Start menu: " : ", ").append(name);
            }
            return removed.length() == 0 ? null : removed.toString();
        } catch (Throwable leftThere) {
            return "The Start menu could not be looked at: " + leftThere;
        }
    }

    /** Whether the file has these (small) letters in it, two bytes to a letter, starting at an even or an odd byte. */
    private static boolean holds(byte[] file, String letters) {
        Charset wide = Charset.forName("UTF-16LE");
        for (int from = 0; from < 2 && from < file.length; from++) {
            if (new String(file, from, file.length - from, wide).toLowerCase(Locale.ROOT).contains(letters)) return true;
        }
        return false;
    }

    /** Opened by hand. */
    private static void tell() {
        String text = "Delver HD is all in the game now.\n\n"
                + "Settings, presets and the Look: the Delver HD button on Delver's main menu and pause menu.\n"
                + "Texture packs, maps and your other mods: under Tools there, or the Mod Tools button.\n"
                + "These need Harminoff's Mod Loader, from Delver's Steam Workshop.\n\n"
                + "Leave this file where it is: Delver's launch options in Steam may start the game with it.\n"
                + "Before you unsubscribe from Delver HD, take that line out of the launch options.";
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception plain) {
            // The plain look will do.
        }
        try {
            JOptionPane.showMessageDialog(null, text, "Delver HD", JOptionPane.INFORMATION_MESSAGE);
        } catch (Throwable noScreen) {
            System.out.println(text);
        }
    }
}
