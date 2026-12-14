package hddelver;

import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Options;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Look, as the DelverHD app's Play page calls it: Delver's own textures, or one of the converted texture
 * packs the game can see. It is chosen as the app chooses it (its Mods.switchesFor and Game.setModEnabled): in
 * the game's list of mods (save\modslist.dat) the pack chosen is switched on, every other converted pack off,
 * and the maps the app makes for the game's own textures (mods\HD-Maps) on only with no pack. Nothing else in
 * the list is touched. LiveLook, which watches that list, then shows the new look in the running game, as it
 * does when the app changes it; and the app reads the same list, so it shows the same look as chosen.
 */
final class LookChoice {
    /** The folder of maps the app makes for the game's own textures, as the game's list names it. */
    static final String MAPS = "mods/HD-Maps";
    /** What the converter leaves in every pack it makes. */
    static final String REPORT = "mcpack2delver-report.txt";
    /** How the app names the game's own textures where it remembers the setup that comes with a look. */
    private static final String OWN = "own";

    static final class Pack {
        /** As the game's list names it: "mods/Name", or the full path of a Workshop item. */
        final String key, name;
        final File folder;

        Pack(String key, String name, File folder) {
            this.key = key;
            this.name = name;
            this.folder = folder;
        }

        long converted() {
            return new File(folder, REPORT).lastModified();
        }
    }

    private LookChoice() {
    }

    /** The game's list of mods. */
    static File list() {
        return Game.getFile(Options.getOptionsDir() + "modslist.dat").file();
    }

    /** Every mod the game found, in its own mods folder (sorted, as the app sorts them) and then the Workshop's. */
    static List<String> mods() {
        List<String> local = new ArrayList<String>(), shared = new ArrayList<String>();
        Array<String> all = Game.modManager == null ? null : Game.modManager.getAllMods();
        if (all != null) {
            for (String key : all) {
                if (key == null || key.equals(".")) continue;
                (key.startsWith("mods/") ? local : shared).add(key);
            }
        }
        Collections.sort(local, String.CASE_INSENSITIVE_ORDER);
        Collections.sort(shared, String.CASE_INSENSITIVE_ORDER);
        local.addAll(shared);
        return local;
    }

    /** The converted packs there are, in the order the app lists mods. */
    static List<Pack> packs() {
        List<Pack> packs = new ArrayList<Pack>();
        for (String key : mods()) {
            File folder = new File(key);
            if (folder.isDirectory() && new File(folder, REPORT).isFile()) packs.add(new Pack(key, nameOf(folder), folder));
        }
        return packs;
    }

    /** Whether the maps the app makes for the game's own textures are there. */
    static boolean mapsThere() {
        return new File(MAPS).isDirectory();
    }

    /** Every line of the game's list: the mod as the list names it, and whether it is on (the app's reading). */
    static Map<String, Boolean> switches() {
        Map<String, Boolean> switches = new LinkedHashMap<String, Boolean>();
        try {
            File list = list();
            if (!list.isFile()) return switches;
            Matcher line = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*(true|false)").matcher(read(list));
            while (line.find()) switches.put(line.group(1).replace("\\\\", "\\"), line.group(2).equals("true"));
        } catch (Throwable unreadable) {
            // As if there were no list: everything on, as the game takes it.
        }
        return switches;
    }

    /** The look in use, as the app decides it: of the packs switched on, the one converted last; null for the game's own. */
    static Pack current(List<Pack> packs) {
        Map<String, Boolean> switches = switches();
        Pack newest = null;
        for (Pack pack : packs) {
            if (Boolean.FALSE.equals(switches.get(pack.key))) continue;   // a mod with no line counts as on, as in the game
            if (newest == null || pack.converted() > newest.converted()) newest = pack;
        }
        return newest;
    }

    /**
     * Makes this pack the look, or the game's own textures for null, in the game's list. Says what went wrong,
     * or null. The list is read and written once, with the lines changed as the app changes them one by one.
     */
    static String choose(Pack chosen) {
        try {
            Map<String, Boolean> wanted = new LinkedHashMap<String, Boolean>();
            for (String key : mods()) {
                File folder = new File(key);
                if (!folder.isDirectory()) continue;
                if (new File(folder, REPORT).isFile()) wanted.put(key, chosen != null && chosen.key.equals(key));
                else if (key.equals(MAPS)) wanted.put(key, chosen == null);
            }
            File list = list();
            String text = list.isFile() ? read(list) : null, before = text;
            for (Map.Entry<String, Boolean> each : wanted.entrySet()) {
                String quoted = "\"" + each.getKey().replace("\\", "\\\\") + "\"";
                if (text == null) {
                    // The game has no list yet: it takes a missing line as on, so only an "off" needs one.
                    if (each.getValue()) continue;
                    text = "{\n\"modsEnabled\": {\n    " + quoted + ": false\n}\n}";
                    continue;
                }
                text = withValue(text, "\"modsEnabled\"\\s*:\\s*\\{", quoted, String.valueOf(each.getValue()), "    ");
            }
            if (text != null && !text.equals(before)) {
                File folder = list.getAbsoluteFile().getParentFile();
                if (folder != null) folder.mkdirs();
                Files.write(list.toPath(), text.getBytes("UTF-8"));
            }
            System.out.println("[Delver HD] settings window: the look chosen is " + (chosen == null ? "Delver's own textures" : chosen.name));
            return null;
        } catch (Throwable failed) {
            System.out.println("[Delver HD] settings window: the look could not be chosen: " + failed);
            return failed.getMessage() == null ? String.valueOf(failed) : failed.getMessage();
        }
    }

    /**
     * The setup the app brings along with a look, if one is tied to it on the app's HD settings page; null if
     * none. Only read: the app keeps these among its own remembered choices.
     */
    static String tiedSetup(Pack pack) {
        try {
            java.util.prefs.Preferences root = java.util.prefs.Preferences.userRoot();
            if (!root.nodeExists("delverhd")) return null;
            String key = "look." + (pack == null ? OWN : pack.key).replaceAll("[^A-Za-z0-9._-]", "_");
            if (key.length() > 70) key = key.substring(0, 70);
            return root.node("delverhd").get(key, null);
        } catch (Throwable none) {
            return null;
        }
    }

    /** The title in a mod's modInfo.json, or its folder's name, as the app names it. */
    private static String nameOf(File folder) {
        File info = new File(folder, "modInfo.json");
        if (info.isFile()) {
            try {
                Matcher title = Pattern.compile("title\\s*:\\s*(?:\"([^\"]*)\"|([^,}\\r\\n]*))").matcher(read(info));
                if (title.find()) {
                    String name = (title.group(1) != null ? title.group(1) : title.group(2)).trim();
                    if (!name.isEmpty()) return name;
                }
            } catch (Throwable unreadable) {
                // Its folder's name will do.
            }
        }
        return folder.getName();
    }

    /**
     * Sets "key": value in the game's own loose JSON, as the app does: replaces the value where the key is, and
     * otherwise adds a line just inside the brace the opening pattern ends with.
     */
    private static String withValue(String text, String opening, String key, String value, String indent) throws Exception {
        Matcher present = Pattern.compile("(" + Pattern.quote(key) + "\\s*:\\s*)(\"[^\"]*\"|[^,\\s}]+)").matcher(text);
        if (present.find()) return text.substring(0, present.start(2)) + value + text.substring(present.end(2));
        Matcher brace = Pattern.compile(opening).matcher(text);
        if (!brace.find()) throw new Exception("the game's list of mods is not laid out as expected; nothing was changed");
        int at = brace.end();
        boolean empty = text.substring(at).trim().startsWith("}");
        return text.substring(0, at) + "\n" + indent + key + ": " + value + (empty ? "" : ",") + text.substring(at);
    }

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), "UTF-8");
    }
}
