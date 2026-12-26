package hddelver;

import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.ModManager;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The mods the game can see besides Delver HD and its looks: which are on, and how each gets along with Delver HD
 * and with the others. The game takes mods in as it starts, so a switch made here counts from the next start; until
 * then the running game keeps what it started with (asStarted).
 */
final class OtherMods {
    static final String HD = "mods/HDDelver";

    static final class Mod {
        /** As the game's list names it: "mods/Name" for its own folder, the full path for a Workshop one. */
        final String key, name;
        final File folder;
        final boolean workshop, code;
        /** A converted pack, or Delver HD's maps: chosen as the Look. */
        final boolean look;
        boolean on;
        /** How it gets along, once judge has said; and whether that is a clash. */
        String along;
        boolean clash;

        Mod(String key, boolean on) {
            this.key = key;
            this.on = on;
            folder = new File(key);
            name = LookChoice.nameOf(folder);
            workshop = !key.startsWith("mods/");
            code = new File(folder, "java").isDirectory();
            look = key.equals(LookChoice.MAPS) || new File(folder, LookChoice.REPORT).isFile();
        }
    }

    /** A mod's switch as the game started, for each that has been changed since. */
    private static final Map<String, Boolean> STARTED = new LinkedHashMap<String, Boolean>();

    private OtherMods() {
    }

    /** A folder is Delver HD if it holds its code. */
    static boolean isHd(File mod) {
        return new File(mod, "java/hddelver/Main.class").isFile();
    }

    /** Harminoff's Mod Loader: with it off there is no window to switch it on again in. */
    private static boolean isLoader(File mod) {
        return new File(mod, "java/harminoff/modtools/ModTools.class").isFile();
    }

    /** Every mod in the order the game loads them, but for Delver HD and the loader's own item. */
    static List<Mod> all() {
        Map<String, Boolean> switches = LookChoice.switches();
        List<Mod> found = new ArrayList<Mod>();
        for (String key : LookChoice.mods()) {
            File folder = new File(key);
            if (!folder.isDirectory() || isHd(folder) || isLoader(folder)) continue;
            found.add(new Mod(key, !Boolean.FALSE.equals(switches.get(key))));   // one with no line is on, as in the game
        }
        return found;
    }

    /** Switches a mod on or off, from the next start on. */
    static void set(String key, boolean on) throws Exception {
        if (Game.modManager != null && !STARTED.containsKey(key)) STARTED.put(key, Game.modManager.checkIfModIsEnabled(key));
        LookChoice.set(key, on);
        if (Boolean.valueOf(on).equals(STARTED.get(key))) STARTED.remove(key);
    }

    /** Whether a mod is switched otherwise than the game started with it. */
    static boolean changed() {
        return !STARTED.isEmpty();
    }

    static boolean changed(String key) {
        return STARTED.containsKey(key);
    }

    /** Puts the switches in the game's memory back as it started (true) for the while it goes through its mods, and then as chosen. */
    static void asStarted(ModManager mods, boolean started) {
        for (Map.Entry<String, Boolean> each : STARTED.entrySet()) mods.setEnabled(each.getKey(), started == each.getValue());
    }

    // ---- How they get along ----------------------------------------------------------------------------------

    /** The pictures in each mod's folder, kept while the folder is unchanged: looking through them takes a while. */
    private static final Map<String, Object[]> PICTURES = new HashMap<String, Object[]>();

    /**
     * Says of each mod how it gets along with Delver HD and with the mods that are on. Where two change the same
     * picture, the one the game loads later shows. A mod that is off is judged as if it were switched on. It reads
     * folders, so not on the game's thread.
     */
    static synchronized void judge(List<Mod> mods) {
        Mod shown = null;
        for (Mod mod : mods) {
            if (mod.look && mod.on && !mod.key.equals(LookChoice.MAPS) && (shown == null || converted(mod) > converted(shown))) shown = mod;
        }
        List<Mod> active = new ArrayList<Mod>();
        for (Mod mod : mods) if (mod.on && (!mod.look || mod == shown || mod.key.equals(LookChoice.MAPS) && shown == null)) active.add(mod);
        Set<String> ours = hdShaders();
        for (int i = 0; i < mods.size(); i++) {
            Mod mod = mods.get(i);
            if (mod.look) continue;
            Set<String> shaders = shaders(mod.folder);
            shaders.retainAll(ours);
            Set<String> mine = pictures(mod.folder);
            List<String> beats = new ArrayList<String>(), beatenBy = new ArrayList<String>();
            for (Mod other : active) {
                if (other == mod) continue;
                Set<String> both = new TreeSet<String>(mine);
                both.retainAll(pictures(other.folder));
                if (!both.isEmpty()) (mods.indexOf(other) < i ? beats : beatenBy).add(other.name);
            }
            String code = mod.code ? " It runs its own code, with the same access to your PC as the game." : "";
            mod.clash = !shaders.isEmpty() || !beatenBy.isEmpty();
            if (!shaders.isEmpty()) {
                mod.along = "Clashes with Delver HD: both change how the game draws (" + join(new ArrayList<String>(shaders)) + "), and only one of them can." + code;
            } else if (!beatenBy.isEmpty()) {
                mod.along = (mod.on ? "Partly hidden by " : "Would be partly hidden by ") + join(beatenBy) + ", which changes the same pictures." + code;
            } else if (!beats.isEmpty()) {
                mod.along = "Works with Delver HD. It " + (mod.on ? "shows" : "would show") + " over " + join(beats) + " where both change the same pictures." + code;
            } else {
                mod.along = "Works with Delver HD" + (active.isEmpty() || active.size() == 1 && active.get(0) == mod ? "." : " and the others.") + code;
            }
        }
    }

    private static long converted(Mod mod) {
        return new File(mod.folder, LookChoice.REPORT).lastModified();
    }

    /** The shader files of this copy of Delver HD. */
    private static Set<String> hdShaders() {
        File own = Startup.ownFolder();
        return own == null ? new TreeSet<String>() : shaders(own);
    }

    private static Set<String> shaders(File mod) {
        Set<String> found = new TreeSet<String>();
        String[] names = new File(mod, "shaders").list();
        if (names != null) for (String name : names) if (name.endsWith(".vert") || name.endsWith(".frag")) found.add(name.toLowerCase(Locale.ROOT));
        return found;
    }

    /** The pictures a mod holds, by their path in it, but for its own preview and icon. */
    @SuppressWarnings("unchecked")
    private static Set<String> pictures(File mod) {
        long changed = mod.lastModified();
        Object[] kept = PICTURES.get(mod.getPath());
        if (kept != null && (Long) kept[0] == changed) return (Set<String>) kept[1];
        Set<String> found = new TreeSet<String>();
        gather(mod, "", found, 0);
        PICTURES.put(mod.getPath(), new Object[] {changed, found});
        return found;
    }

    private static final Set<String> NOT_GAME_ART = new TreeSet<String>(Arrays.asList("modpreview.png", "modinfo.png", "icon.png"));

    private static void gather(File folder, String path, Set<String> found, int depth) {
        File[] inside = folder.listFiles();
        if (inside == null || depth > 4 || found.size() > 5000) return;
        for (File each : inside) {
            String name = each.getName().toLowerCase(Locale.ROOT);
            if (each.isDirectory()) {
                // Kept by mods for their own tools, not read by the game.
                if (name.equals("importer") || name.equals("credits") || name.equals("java") || name.equals("tools") || name.startsWith(".")) continue;
                gather(each, path + name + "/", found, depth + 1);
            } else if (name.endsWith(".png") && !(path.isEmpty() && NOT_GAME_ART.contains(name))) {
                found.add(path + name);
            }
        }
    }

    private static String join(List<String> words) {
        if (words.size() > 3) return words.get(0) + ", " + words.get(1) + " and " + (words.size() - 2) + " more";
        if (words.size() <= 1) return words.isEmpty() ? "" : words.get(0);
        return String.join(", ", words.subList(0, words.size() - 1)) + " and " + words.get(words.size() - 1);
    }
}
