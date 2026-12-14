package hddelver;

import com.badlogic.gdx.files.FileHandle;
import com.interrupt.dungeoneer.game.Game;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the settings window shows and changes, kept the way the DelverHD app keeps it, so the two stay in step:
 * each number is written into every shader file of the mod that has "const float c_name = ...;", and the game's
 * save\hd-settings.txt keeps a "c_name = value" line for each setting that differs from what the mod comes with
 * (the app's Settings.apply does just this). The mod's watcher (Main.reloadChangedShaders) then rebuilds the
 * shaders, as it does for a change made in the app.
 *
 * The values shown are the ones in the shader texts the mod is using (Main.heldStrength), whatever F8 shows,
 * and a value just written stands in for its file's until the watcher has taken the file up.
 */
final class SettingsStore {
    /** The game's own record of the settings chosen, which the app writes too. */
    static final File KEPT = new File("save", "hd-settings.txt");
    /** Where the app keeps the setups saved in it, and what they end in. */
    static final String PRESETS = "DelverHD presets", EXTENSION = ".hdpreset";

    private final Main main;
    final SettingsTable table;
    /** The mod's own folder: the shader files are its "shaders/..." */
    private final File modFolder;

    /** A value written, and the text of its file the mod was using then: it stands until that text is replaced. */
    private static final class Written {
        final double value;
        final String textThen;

        Written(double value, String textThen) {
            this.value = value;
            this.textThen = textThen;
        }
    }

    private final Map<String, Written> written = new HashMap<String, Written>();

    SettingsStore(Main main, SettingsTable table, File modFolder) {
        this.main = main;
        this.table = table;
        this.modFolder = modFolder;
    }

    /** The setting's value now: just written, or as the shader in use has it, or as the mod comes. */
    double value(SettingsTable.Setting setting) {
        String file = setting.readFrom();
        Written mine = written.get(setting.name);
        if (mine != null) {
            if (main.heldShaderText(file) == mine.textThen) return mine.value;
            written.remove(setting.name);
        }
        Float held = main.heldStrength(file, setting.name);
        return held != null ? held : setting.shipped;
    }

    /** Every setting's value now, by name. */
    Map<String, Double> values() {
        Map<String, Double> all = new LinkedHashMap<String, Double>();
        for (SettingsTable.Setting setting : table.byName.values()) all.put(setting.name, value(setting));
        return all;
    }

    /** Whether a setting can do nothing as the others stand: why (as the app says it), or null if it can. */
    String idle(SettingsTable.Setting setting, boolean maps, boolean pack) {
        // The loader is there: this is running.
        if (setting.needs == null || setting.needs.isEmpty()) return null;
        for (String need : setting.needs.split(" ")) {
            if (need.isEmpty()) continue;
            if (need.equals("maps")) {
                if (!maps) return "it needs texture maps, made on the DelverHD app's Texture packs page.";
                continue;
            }
            if (need.equals("pack")) {
                if (!pack) return "it needs a converted texture pack.";
                continue;
            }
            boolean met = false;
            String wants = "";
            for (String one : need.split("\\|")) {
                boolean off = one.startsWith("!"), part = one.endsWith("<1");
                SettingsTable.Setting other = table.named(one.replace("!", "").replace("<1", ""));
                if (other == null) {
                    met = true;   // a setting this table doesn't know can't be asked for
                    continue;
                }
                double value = value(other);
                boolean on = value > (other.toggle ? (other.low + other.high) * 0.5 : 0);
                met |= off ? !on : part ? on && value < 1 : on;
                wants += (wants.isEmpty() ? "" : " or ") + other.label + (other.tab.equals(setting.tab) ? "" : " (in " + other.tab + ")")
                        + (off ? " off" : part ? " between 0 and 1" : other.toggle ? " on" : " above 0");
            }
            if (!met) return "it needs " + wants + ".";
        }
        return null;
    }

    private static Pattern line(String name) {
        return Pattern.compile("(const\\s+float\\s+" + Pattern.quote(name) + "\\s*=\\s*)([0-9.]+)(\\s*;)");
    }

    /**
     * Writes these values (clamped to each setting's range; names the table doesn't know are left out) into the
     * mod's shader files, each file once, and records them in save\hd-settings.txt. Says what went wrong, or null.
     */
    String apply(Map<String, Double> wanted) {
        Map<String, Double> values = new LinkedHashMap<String, Double>();
        for (Map.Entry<String, Double> each : wanted.entrySet()) {
            SettingsTable.Setting setting = table.named(each.getKey());
            if (setting != null && each.getValue() != null && !each.getValue().isNaN()) values.put(setting.name, setting.clamp(each.getValue()));
        }
        if (values.isEmpty()) return null;
        String problem = null;
        Map<String, String> texts = new LinkedHashMap<String, String>(), before = new HashMap<String, String>();
        List<String> missing = new ArrayList<String>();
        try {
            for (Map.Entry<String, Double> each : values.entrySet()) {
                SettingsTable.Setting setting = table.named(each.getKey());
                for (String path : setting.files) {
                    String text = texts.get(path);
                    if (text == null) {
                        File file = new File(modFolder, path);
                        if (!file.isFile()) {
                            if (path.equals(setting.files[0]) && !missing.contains(path)) missing.add(path);
                            continue;
                        }
                        text = new String(Files.readAllBytes(file.toPath()), "UTF-8");
                        before.put(path, text);
                    }
                    Matcher found = line(setting.name).matcher(text);
                    if (!found.find()) {
                        // Missing from the file it is read from: an older copy of the mod. From another it shares: that one doesn't use it.
                        if (path.equals(setting.files[0]) && problem == null) problem = "this copy of Delver HD has no " + setting.label + " setting";
                        texts.put(path, text);
                        continue;
                    }
                    texts.put(path, text.substring(0, found.start(2)) + SettingsTable.number(each.getValue()) + text.substring(found.end(2)));
                }
            }
            int files = 0;
            for (Map.Entry<String, String> each : texts.entrySet()) {
                if (each.getValue().equals(before.get(each.getKey()))) continue;
                Files.write(new File(modFolder, each.getKey()).toPath(), each.getValue().getBytes("UTF-8"));
                files++;
            }
            // Until the watcher takes a file up, what was written there is what is shown.
            for (Map.Entry<String, Double> each : values.entrySet()) {
                SettingsTable.Setting setting = table.named(each.getKey());
                String path = setting.files[0], text = texts.get(path);
                if (text != null && !text.equals(before.get(path))) written.put(setting.name, new Written(each.getValue(), main.heldShaderText(setting.readFrom())));
            }
            record(values);
            if (!missing.isEmpty() && problem == null) problem = missing.get(0) + " is missing from Delver HD's folder";
            System.out.println("[Delver HD] settings window: " + describe(values) + " (" + files + " shader file(s) written)"
                    + (problem != null ? "; " + problem : ""));
        } catch (Throwable failed) {
            problem = "not written: " + failed.getMessage();
            System.out.println("[Delver HD] settings window: " + describe(values) + " could not be written: " + failed);
        }
        return problem;
    }

    private static String describe(Map<String, Double> values) {
        if (values.size() > 3) return values.size() + " settings set";
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Double> each : values.entrySet()) {
            if (text.length() > 0) text.append(", ");
            text.append(each.getKey()).append(" set to ").append(SettingsTable.number(each.getValue()));
        }
        return text.toString();
    }

    /** What save\hd-settings.txt holds: every line "name = number", in its order. */
    static Map<String, Double> kept() {
        Map<String, Double> chosen = new LinkedHashMap<String, Double>();
        try {
            if (!KEPT.isFile()) return chosen;
            for (String line : new String(Files.readAllBytes(KEPT.toPath()), "UTF-8").split("\\r?\\n")) {
                int equals = line.indexOf('=');
                if (line.trim().startsWith("#") || equals < 0) continue;
                try {
                    chosen.put(line.substring(0, equals).trim(), Double.valueOf(line.substring(equals + 1).trim()));
                } catch (NumberFormatException skipped) {
                    // A line edited by hand into something else is left out, as the app leaves it out.
                }
            }
        } catch (Throwable unreadable) {
            System.out.println("[Delver HD] settings window: could not read " + KEPT + ": " + unreadable);
        }
        return chosen;
    }

    /** The app's rule: a line for each setting chosen now or before that differs from what the mod comes with. */
    private void record(Map<String, Double> values) throws Exception {
        Map<String, Double> chosen = kept();
        chosen.putAll(values);
        StringBuilder text = new StringBuilder("# Chosen in the DelverHD app or the game's own Delver HD window; kept when the mod is installed again.\n");
        for (Map.Entry<String, Double> each : chosen.entrySet()) {
            SettingsTable.Setting setting = table.named(each.getKey());
            if (setting == null || Math.abs(setting.shipped - each.getValue()) < 1e-6) continue;
            text.append(each.getKey()).append(" = ").append(SettingsTable.number(each.getValue())).append('\n');
        }
        File folder = KEPT.getAbsoluteFile().getParentFile();
        if (folder != null) folder.mkdirs();
        Files.write(KEPT.toPath(), text.toString().getBytes("UTF-8"));
    }

    // ---- Setups ----------------------------------------------------------------------------------------

    static File presetFolder() {
        return new File(System.getProperty("user.home"), PRESETS);
    }

    /** The setups saved from the app, by name, in name order. */
    static List<String> savedNames() {
        List<String> names = new ArrayList<String>();
        File[] files = presetFolder().listFiles();
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                if (file.isFile() && name.endsWith(EXTENSION)) names.add(name.substring(0, name.length() - EXTENSION.length()));
            }
        }
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /** Whether a name is one of the app's own setups: one saved in the app under that name takes its place, as in the app. */
    boolean builtIn(String name) {
        return table.setup(name) != null && !new File(presetFolder(), name + EXTENSION).isFile();
    }

    /** Every setup there is to choose: the app's own, then those saved from it. */
    List<String> setupNames() {
        List<String> names = new ArrayList<String>();
        for (SettingsTable.Setup setup : table.setups) if (builtIn(setup.name)) names.add(setup.name);
        names.addAll(savedNames());
        return names;
    }

    /** What a setup says of itself. */
    String says(String name) {
        if (builtIn(name)) return table.setup(name).says;
        return "A preset of yours, saved here or in the DelverHD app.";
    }

    /** Every setting's value under a setup: what the mod comes with, with the setup's own laid over. Null if there is no such setup. */
    Map<String, Double> setup(String name) {
        Map<String, Double> values = new LinkedHashMap<String, Double>();
        for (SettingsTable.Setting setting : table.byName.values()) values.put(setting.name, setting.shipped);
        File file = new File(presetFolder(), name + EXTENSION);
        if (builtIn(name)) {
            values.putAll(table.setup(name).changes);
        } else if (!file.isFile()) {
            if (!name.equalsIgnoreCase(ASCOMES)) return null;
        } else {
            try {
                String text = new String(Files.readAllBytes(file.toPath()), "UTF-8").replaceAll("(?m)^#.*$", "").trim();
                if (text.startsWith("DelverHD:")) text = text.substring("DelverHD:".length());
                Map<String, Double> own = SettingsTable.numbers(text);
                own.keySet().retainAll(values.keySet());
                if (own.isEmpty()) return null;
                values.putAll(own);
            } catch (Throwable unreadable) {
                System.out.println("[Delver HD] settings window: could not read " + file + ": " + unreadable);
                return null;
            }
        }
        for (Map.Entry<String, Double> each : values.entrySet()) each.setValue(table.named(each.getKey()).clamp(each.getValue()));
        return values;
    }

    /** Delver HD as it comes, when the table has no "Full" setup to say so. */
    static final String ASCOMES = "Full";

    // ---- Setups to keep and to share, in the app's own form (its Settings.toText, fromText, save) ----------

    /**
     * A set of values as the app writes it: a file's "name=value" a line under its heading, or the one line
     * "DelverHD:name=value;..." for pasting to someone. In the window's order of the settings (the app's tabs).
     */
    String toText(Map<String, Double> values, boolean oneLine) {
        StringBuilder text = new StringBuilder(oneLine ? "DelverHD:" : "# A DelverHD preset. Open it from the app's HD settings page.\n");
        for (SettingsTable.Setting setting : table.byName.values()) {
            Double value = values.get(setting.name);
            if (value == null) continue;
            text.append(setting.name).append('=').append(SettingsTable.number(value)).append(oneLine ? ";" : "\n");
        }
        return text.toString();
    }

    /** Reads what toText wrote, in either form, as the app reads it: names it doesn't know and values it can't read are left out; the rest clamped. */
    Map<String, Double> fromText(String text) {
        Map<String, Double> values = new LinkedHashMap<String, Double>();
        if (text == null) return values;
        text = text.trim();
        if (text.startsWith("DelverHD:")) text = text.substring("DelverHD:".length());
        for (String part : text.split("[;\\s]+")) {
            int equals = part.indexOf('=');
            if (equals <= 0 || part.startsWith("#")) continue;
            SettingsTable.Setting setting = table.named(part.substring(0, equals));
            if (setting == null) continue;
            try {
                values.put(setting.name, Math.max(setting.low, Math.min(setting.high, Double.parseDouble(part.substring(equals + 1)))));
            } catch (NumberFormatException skipped) {
                // Not a number; left out.
            }
        }
        return values;
    }

    /** The name a setup is saved under, as the app makes it safe for a file; empty if nothing usable is left. */
    static String safeName(String name) {
        return name == null ? "" : name.replaceAll("[^A-Za-z0-9 ._-]", "").trim();
    }

    static File savedFile(String name) {
        return new File(presetFolder(), safeName(name) + EXTENSION);
    }

    /** Whether the player has a setup of their own saved under this name. */
    static boolean saved(String name) {
        return !safeName(name).isEmpty() && savedFile(name).isFile();
    }

    /** Saves the values under the name, as the app's Save as does. The name it was saved under. */
    String save(String name, Map<String, Double> values) throws Exception {
        String safe = safeName(name);
        if (safe.isEmpty()) throw new Exception("the name has no usable letters or numbers");
        File folder = presetFolder();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new Exception("could not make " + folder);
        File file = new File(folder, safe + EXTENSION);
        Files.write(file.toPath(), toText(values, false).getBytes("UTF-8"));
        System.out.println("[Delver HD] settings window: saved the preset " + safe + " as " + file);
        return safe;
    }

    /** Deletes one of the player's own setups (never one the app comes with). Says what went wrong, or null. */
    String delete(String name) {
        if (!saved(name)) return "there is no preset of yours called " + name;
        File file = savedFile(name);
        if (!file.delete()) return "could not delete " + file;
        System.out.println("[Delver HD] settings window: deleted the preset " + name + " (" + file + ")");
        return null;
    }

    /** A name not used yet, so a preset can be saved without typing: "My preset", then "My preset 2", and so on. */
    String freeName() {
        for (int n = 1; n < 1000; n++) {
            String name = n == 1 ? "My preset" : "My preset " + n;
            if (!saved(name) && table.setup(name) == null) return name;
        }
        return "My preset " + System.currentTimeMillis();
    }

    // ---- What else the settings depend on ----------------------------------------------------------------

    /**
     * Whether the game has texture maps (a converted pack, or the maps the app makes for the game's own textures)
     * and a converted pack, among the mods switched on, as the app decides it: {maps, pack}.
     */
    static boolean[] looks() {
        boolean maps = false, pack = false;
        try {
            if (Game.modManager != null) {
                for (String path : Game.modManager.modsFound) {
                    if (path == null || path.equals(".")) continue;
                    FileHandle folder = Game.getInternal(path);
                    boolean converted = folder.child("mcpack2delver-report.txt").exists();
                    pack |= converted;
                    maps |= converted || folder.name().equals("HD-Maps");
                }
            }
        } catch (Throwable unknown) {
            maps = true;   // not known: nothing is dimmed for it
            pack = true;
        }
        return new boolean[] {maps, pack};
    }

    // ---- What the window remembers ---------------------------------------------------------------------

    /** The window's own choices (Simple or Expert, the setup last chosen), kept beside the settings: "key=value" lines. */
    static final File REMEMBERED = new File("save", "hd-settings-window.txt");

    static String remembered(String key, String otherwise) {
        try {
            if (REMEMBERED.isFile()) {
                for (String line : new String(Files.readAllBytes(REMEMBERED.toPath()), "UTF-8").split("\\r?\\n")) {
                    int equals = line.indexOf('=');
                    if (equals > 0 && line.substring(0, equals).trim().equals(key)) return line.substring(equals + 1).trim();
                }
            }
        } catch (Throwable unreadable) {
            // As if nothing were remembered.
        }
        return otherwise;
    }

    static void remember(String key, String value) {
        try {
            Map<String, String> all = new LinkedHashMap<String, String>();
            if (REMEMBERED.isFile()) {
                for (String line : new String(Files.readAllBytes(REMEMBERED.toPath()), "UTF-8").split("\\r?\\n")) {
                    int equals = line.indexOf('=');
                    if (equals > 0 && !line.startsWith("#")) all.put(line.substring(0, equals).trim(), line.substring(equals + 1).trim());
                }
            }
            all.put(key, value.replaceAll("[\\r\\n]", " "));
            StringBuilder text = new StringBuilder("# What the game's Delver HD window last showed: Simple or Expert, and the preset last chosen.\n");
            for (Map.Entry<String, String> each : all.entrySet()) text.append(each.getKey()).append('=').append(each.getValue()).append('\n');
            Files.write(REMEMBERED.toPath(), text.toString().getBytes("UTF-8"));
        } catch (Throwable unwritable) {
            System.out.println("[Delver HD] settings window: could not keep " + key + " in " + REMEMBERED + ": " + unwritable);
        }
    }

    /** Whether the DelverHD app was last left on Expert: where the window starts until it is switched itself. Only read. */
    static boolean appExpert() {
        try {
            java.util.prefs.Preferences root = java.util.prefs.Preferences.userRoot();
            return root.nodeExists("delverhd") && root.node("delverhd").getBoolean("settings.expert", false);
        } catch (Throwable none) {
            return false;
        }
    }
}
