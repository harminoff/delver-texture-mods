package delverhd;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The mods the game can see, what each one is, what is wrong with the set switched on, and what a
 * running game hasn't picked up yet. Nothing here shows a window.
 */
final class Mods {
    static final String MAPS = "mods/" + MapMaker.MOD;

    static final class Mod {
        /** As the game's list names it: "mods/Name" for its own folder, the full path for a Workshop one. */
        final String key, name;
        final File folder;
        final boolean workshop, pack, code;
        /**
         * A pack made by an older converter than this app's: it has things the converter has since put right
         * (plants as big as Minecraft draws them, most of all; a ladder drawn from the layout sheet of a
         * pack's 3D model), until it is converted again.
         */
        final boolean old;
        boolean on;

        Mod(String key, String name, File folder, boolean workshop, boolean on) {
            this.key = key;
            this.name = name;
            this.folder = folder;
            this.workshop = workshop;
            this.on = on;
            // The converter leaves a report in each mod it writes.
            this.pack = new File(folder, "mcpack2delver-report.txt").isFile();
            this.old = pack && mcpack2delver.Main.versionOf(folder) < mcpack2delver.Main.VERSION;
            this.code = new File(folder, "java").isDirectory();
        }

        boolean missing() {
            return !folder.isDirectory();
        }

        boolean isHd() {
            return key.equals(Game.HD_MOD) || Game.isHdFolder(folder);
        }

        boolean isMaps() {
            return key.equals(MAPS);
        }

        /** Something that makes the game draw differently: a converted pack, or Delver HD's maps. */
        boolean isLook() {
            return pack || isMaps();
        }
    }

    /**
     * Every mod in the game's mods folder and in its Steam Workshop folder, plus any the game's list
     * has switched on whose folder is gone. A mod the list has no line for counts as on, as in the game.
     * Changes waiting to be written (while the game runs) are shown as made.
     */
    static List<Mod> all(Game game, Map<String, Boolean> waiting) {
        Map<String, Boolean> switches = new LinkedHashMap<String, Boolean>(game.modSwitches());
        switches.putAll(waiting);
        List<Mod> found = new ArrayList<Mod>();
        Set<String> seen = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        File[] local = new File(game.folder, "mods").listFiles();
        if (local != null) {
            Arrays.sort(local);
            for (File folder : local) {
                if (!folder.isDirectory()) continue;
                String key = "mods/" + folder.getName();
                seen.add(key);
                found.add(new Mod(key, nameOf(folder), folder, false, !Boolean.FALSE.equals(switches.get(key))));
            }
        }
        File workshop = game.workshopFolder();
        File[] shared = workshop == null ? null : workshop.listFiles();
        if (shared != null) {
            Arrays.sort(shared);
            for (File folder : shared) {
                if (!folder.isDirectory()) continue;
                String key = folder.getPath();
                seen.add(key);
                found.add(new Mod(key, nameOf(folder), folder, true, !Boolean.FALSE.equals(switches.get(key))));
            }
        }
        for (Map.Entry<String, Boolean> entry : switches.entrySet()) {
            String key = entry.getKey();
            if (!entry.getValue() || seen.contains(key)) continue;
            File folder = key.startsWith("mods/") ? new File(game.folder, key) : new File(key);
            found.add(new Mod(key, folder.getName(), folder, !key.startsWith("mods/"), true));
        }
        return found;
    }

    /** The title in a mod's modInfo.json, or its folder's name. */
    private static String nameOf(File folder) {
        File info = new File(folder, "modInfo.json");
        if (info.isFile()) {
            try {
                Matcher title = Pattern.compile("title\\s*:\\s*(?:\"([^\"]*)\"|([^,}\\r\\n]*))").matcher(Game.read(info));
                if (title.find()) {
                    String name = (title.group(1) != null ? title.group(1) : title.group(2)).trim();
                    if (!name.isEmpty()) return name;
                }
            } catch (IOException unreadable) {
                // Its folder's name will do.
            }
        }
        return folder.getName();
    }

    /** The texture pack in use: of the converted packs switched on, the one converted last; null for Delver's own textures. */
    static Mod look(List<Mod> mods) {
        Mod newest = null;
        for (Mod mod : mods) {
            if (!mod.pack || !mod.on || mod.missing()) continue;
            if (newest == null || converted(mod) > converted(newest)) newest = mod;
        }
        return newest;
    }

    private static long converted(Mod mod) {
        return new File(mod.folder, "mcpack2delver-report.txt").lastModified();
    }

    /**
     * What a look comes to in the game's list: that pack on and the other packs off, and Delver HD's
     * maps of Delver's own textures on only when no pack is (they are made for Delver's own sheets).
     */
    static Map<String, Boolean> switchesFor(List<Mod> mods, Mod pack) {
        Map<String, Boolean> switches = new LinkedHashMap<String, Boolean>();
        for (Mod mod : mods) {
            if (mod.missing()) continue;
            if (mod.pack) switches.put(mod.key, mod == pack);
            else if (mod.isMaps()) switches.put(mod.key, pack == null);
        }
        return switches;
    }

    // ---- Checks ------------------------------------------------------------------------------------

    enum Kind {
        /** Something Play puts right by itself. */
        FIX,
        /** Something only you can decide. */
        PROBLEM,
        /** Worth knowing. */
        NOTE
    }

    static final class Note {
        final Kind kind;
        final String text;

        Note(Kind kind, String text) {
            this.kind = kind;
            this.text = text;
        }
    }

    /** What is wrong, or worth knowing, with the mods as they would be switched on. */
    static List<Note> check(Game game, List<Mod> mods) {
        List<Note> notes = new ArrayList<Note>();
        Mod hd = find(mods, game.hdKey());
        boolean hdOn = hd == null || hd.on;   // not installed yet: Play installs it
        if (game.hdFromWorkshop()) {
            Mod local = find(mods, Game.HD_MOD);
            if (local != null && local.on && !local.missing()) {
                notes.add(new Note(Kind.FIX, "Delver HD is in the mods folder as well as from the Workshop; both would run. Play switches the mods folder's off."));
            }
        }
        if (hdOn) {
            String version = game.hdVersion();
            if (version == null) notes.add(new Note(Kind.FIX, "Delver HD isn't installed yet. Play installs it."));
            else if (!game.hdFromWorkshop() && !version.equals(Game.payloadVersion())) {
                notes.add(new Note(Kind.FIX, "The Delver HD in the game is an older build than this app's. Play updates it, keeping your settings."));
            }
            if (!game.loaderInstalled()) {
                notes.add(new Note(Kind.FIX, "The code mod loader isn't in the game, so most HD effects can't run. Play installs it."));
            } else if (!game.loaderCurrent()) {
                notes.add(new Note(Kind.FIX, "The code mod loader in the game is older than this app's. Play updates it."));
            }
            if (!game.filterChosen()) notes.add(new Note(Kind.FIX, "The game isn't set to use the HD filter. Play sets it."));
        }

        List<String> packsOn = new ArrayList<String>();
        for (Mod mod : mods) if (mod.pack && mod.on && !mod.missing()) packsOn.add(mod.name);
        Mod look = look(mods);
        if (packsOn.size() > 1) {
            notes.add(new Note(Kind.FIX, join(packsOn) + " are all switched on, but only one texture pack can show. Play keeps "
                    + look.name + ", the one converted last; pick another under Look."));
        }
        if (look != null && look.old) {
            notes.add(new Note(Kind.NOTE, look.name + " was converted by an older DelverHD, which left some plants and items "
                    + "bigger than Delver's own or with the wrong picture. Convert the pack again under Texture packs, with the same name, to put that right."));
        }
        Mod maps = find(mods, MAPS);
        if (maps != null && maps.on && look != null) {
            notes.add(new Note(Kind.FIX, "HD-Maps is on, but its maps are for Delver's own textures, so with " + look.name
                    + " it does nothing. Play switches it off."));
        } else if (maps != null && !maps.on && look == null) {
            notes.add(new Note(Kind.FIX, "HD-Maps is off, so Delver's own textures get no relief or shine. Play switches it on."));
        }
        for (Mod mod : mods) {
            if (mod.on && mod.missing()) {
                notes.add(new Note(Kind.FIX, "\"" + mod.name + "\" is switched on in the game's list, but its folder is gone. Play switches it off."));
            }
        }

        // Two mods that replace the same picture: only one of them can show.
        List<Mod> on = new ArrayList<Mod>();
        Map<Mod, Set<String>> pictures = new LinkedHashMap<Mod, Set<String>>();
        for (Mod mod : mods) {
            if (!mod.on || mod.missing() || mod.isHd()) continue;
            if (mod.pack && mod != look) continue;           // switched off by Play
            if (mod.isMaps() && look != null) continue;      // switched off by Play
            on.add(mod);
            pictures.put(mod, pictures(mod.folder));
        }
        for (int i = 0; i < on.size(); i++) {
            for (int j = i + 1; j < on.size(); j++) {
                Set<String> both = new TreeSet<String>(pictures.get(on.get(i)));
                both.retainAll(pictures.get(on.get(j)));
                if (both.isEmpty()) continue;
                List<String> some = new ArrayList<String>(both);
                String named = join(some.subList(0, Math.min(3, some.size()))) + (some.size() > 3 ? " and " + (some.size() - 3) + " more" : "");
                notes.add(new Note(Kind.PROBLEM, on.get(i).name + " and " + on.get(j).name + " both replace " + named
                        + ". Only one of them can show; switch one off under Other mods."));
            }
        }

        for (Mod mod : mods) {
            if (!mod.on || mod.missing() || !mod.code || mod.isHd()) continue;
            notes.add(new Note(Kind.NOTE, mod.name + " runs its own code" + (game.loaderInstalled() ? "" : " once the loader is in")
                    + ", with the same access to your PC as the game. Keep it on only if you trust it."));
        }
        return notes;
    }

    /**
     * Why the running game, started at that time, isn't showing what is chosen here: each a reason in a
     * few words. Shaders and HD settings aren't among them; the game picks those up as it runs.
     */
    static List<String> restartReasons(Game game, List<Mod> mods, long started, boolean waiting) {
        List<String> reasons = new ArrayList<String>();
        if (waiting) reasons.add("your mod choices are waiting for it");
        Mod hd = find(mods, game.hdKey());
        boolean hdOn = hd == null || hd.on;
        if (hdOn && (game.hdVersion() == null || (!game.hdFromWorkshop() && !game.hdVersion().equals(Game.payloadVersion())))) reasons.add("Delver HD needs updating");
        else if (hdOn && newest(new File(game.hdFolder(), "java")) > started) reasons.add("Delver HD's code was updated");
        if (hdOn && !game.loaderCurrent()) reasons.add("the code mod loader needs installing");
        else if (game.jar().lastModified() > started) reasons.add("the code mod loader changed");
        if (hdOn && !game.filterChosen()) reasons.add("the HD filter needs choosing");
        int packs = 0;
        for (Mod mod : mods) if (mod.pack && mod.on && !mod.missing()) packs++;
        if (packs > 1) reasons.add("more than one texture pack is on");
        for (Mod mod : mods) {
            if (!mod.on || mod.missing() || mod.isHd()) continue;
            if (newest(mod.folder) > started) reasons.add(mod.name + " changed");
        }
        return reasons;
    }

    /** How one mod gets along with the others: in a few words, and whether that is good, worth knowing, or a clash. */
    static final class GetsAlong {
        enum Kind { GOOD, NOTE, CLASH }

        final Kind kind;
        final String text;

        GetsAlong(Kind kind, String text) {
            this.kind = kind;
            this.text = text;
        }
    }

    /** The pictures in each mod's folder, kept while the folder is unchanged: looking through them takes a while. */
    private static final Map<String, Object[]> PICTURES = new java.util.concurrent.ConcurrentHashMap<String, Object[]>();

    @SuppressWarnings("unchecked")
    private static Set<String> picturesKept(Mod mod) {
        long changed = mod.folder.lastModified();
        Object[] kept = PICTURES.get(mod.folder.getPath());
        if (kept != null && (Long) kept[0] == changed) return (Set<String>) kept[1];
        Set<String> found = pictures(mod.folder);
        PICTURES.put(mod.folder.getPath(), new Object[] {changed, found});
        return found;
    }

    /**
     * For each mod (by key) other than Delver HD and the look: how it gets along with the mods that are on,
     * as the game loads them (in the order of the list, a later one showing where two change the same
     * picture). A mod that is off is judged as it would be if it were switched on.
     */
    static Map<String, GetsAlong> getsAlong(List<Mod> mods) {
        Map<String, GetsAlong> along = new LinkedHashMap<String, GetsAlong>();
        Mod look = look(mods);
        List<Mod> active = new ArrayList<Mod>();
        for (Mod mod : mods) {
            if (!mod.on || mod.missing() || mod.isHd()) continue;
            if (mod.pack && mod != look) continue;        // switched off by Play
            if (mod.isMaps() && look != null) continue;   // switched off by Play
            active.add(mod);
        }
        for (int i = 0; i < mods.size(); i++) {
            Mod mod = mods.get(i);
            if (mod.isLook() || mod.isHd()) continue;
            if (mod.missing()) {
                along.put(mod.key, new GetsAlong(GetsAlong.Kind.CLASH, "its folder is gone"));
                continue;
            }
            Set<String> mine = picturesKept(mod);
            List<String> beats = new ArrayList<String>(), beatenBy = new ArrayList<String>();
            for (Mod other : active) {
                if (other == mod) continue;
                Set<String> both = new TreeSet<String>(mine);
                both.retainAll(picturesKept(other));
                if (both.isEmpty()) continue;
                if (mods.indexOf(other) < i) beats.add(other.name);
                else beatenBy.add(other.name);
            }
            String code = mod.code ? "; runs its own code" : "";
            if (!beatenBy.isEmpty()) {
                along.put(mod.key, new GetsAlong(GetsAlong.Kind.CLASH, (mod.on ? "partly hidden by " : "would be partly hidden by ")
                        + join(beatenBy) + ", which changes the same pictures" + code));
            } else if (!beats.isEmpty()) {
                along.put(mod.key, new GetsAlong(GetsAlong.Kind.NOTE, (mod.on ? "shows over " : "would show over ") + join(beats)
                        + " where both change the same pictures" + code));
            } else {
                along.put(mod.key, new GetsAlong(mod.code ? GetsAlong.Kind.NOTE : GetsAlong.Kind.GOOD,
                        (mod.on ? "works with the others" : "would work with the others") + code));
            }
        }
        return along;
    }

    static Mod find(List<Mod> mods, String key) {
        for (Mod mod : mods) if (mod.key.equalsIgnoreCase(key)) return mod;
        return null;
    }

    /** The pictures a mod holds, by their path in it; not its own preview and icon. */
    static Set<String> pictures(File folder) {
        Set<String> found = new TreeSet<String>();
        gather(folder, "", found, 0);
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
                if (name.equals("importer") || name.equals("credits") || name.equals("java") || name.startsWith(".")) continue;
                gather(each, path + name + "/", found, depth + 1);
            } else if (name.endsWith(".png") && !(path.isEmpty() && NOT_GAME_ART.contains(name))) {
                found.add(path + name);
            }
        }
    }

    /** When anything in a folder last changed. */
    static long newest(File file) {
        long newest = file.lastModified();
        File[] inside = file.listFiles();
        if (inside != null) for (File each : inside) newest = Math.max(newest, newest(each));
        return newest;
    }

    private static String join(List<String> words) {
        if (words.size() <= 1) return words.isEmpty() ? "" : words.get(0);
        return String.join(", ", words.subList(0, words.size() - 1)) + " and " + words.get(words.size() - 1);
    }

    static List<Mod> sorted(List<Mod> mods) {
        List<Mod> copy = new ArrayList<Mod>(mods);
        Collections.sort(copy, (a, b) -> a.name.compareToIgnoreCase(b.name));
        return copy;
    }
}
