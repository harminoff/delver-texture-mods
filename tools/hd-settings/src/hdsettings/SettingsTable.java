package hdsettings;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Writes the settings table into the mod, as hd-settings-table.txt, for the settings window the mod shows in the
 * game. Everything in it comes from Settings, which stays the one place a setting is described; the build
 * (tools\build-hd.ps1) runs this every time, so the two never drift apart.
 *
 * One record a line, fields split by a tab, the first field saying what the record is:
 *   tab      name
 *   part     name                                  (the parts of the tab above, in the order shown)
 *   setting  name low high shipped simple toggle loader effect label hint needs files
 *   setup    name says changes                     (the presets Delver HD comes with, in order)
 * Lines starting with # are comments.
 *
 *   java -cp <classes> hdsettings.SettingsTable mods\HDDelver
 */
final class SettingsTable {
    static final String FILE = "hd-settings-table.txt";

    private SettingsTable() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.err.println("usage: SettingsTable <the mod's folder, mods\\HDDelver>");
            System.exit(2);
        }
        File mod = new File(args[0]);
        try {
            File out = new File(mod, FILE);
            Files.write(out.toPath(), table(mod).getBytes("UTF-8"));
            System.out.println("Wrote " + out + " (" + Settings.ALL.size() + " settings)");
        } catch (IOException failed) {
            System.err.println("The settings table was not written: " + failed.getMessage());
            System.exit(1);
        }
    }

    /** The whole file, read against the shaders in the mod's folder. */
    static String table(File mod) throws IOException {
        StringBuilder text = new StringBuilder("# Delver HD's settings, made from tools\\hd-settings (Settings.java) by the build. Don't edit.\n");
        Set<String> written = new HashSet<String>();
        for (String tab : Settings.TABS) {
            record(text, "tab", tab);
            String part = null;
            for (Settings.Setting setting : Settings.inTab(tab)) {
                if (!setting.part.equals(part)) {
                    part = setting.part;
                    record(text, "part", part);
                }
                if (!written.add(setting.name)) throw new IOException(setting.name + " is in the table twice");
                record(text, "setting", setting.name, Settings.number(setting.low), Settings.number(setting.high),
                        Settings.number(shipped(mod, setting)), flag(setting.simple), flag(setting.toggle), flag(setting.needsLoader),
                        Integer.toString(setting.effect), setting.label, setting.hint, Settings.needs(setting), String.join(",", setting.files));
            }
            if (part == null) throw new IOException("the tab " + tab + " has nothing in it");
        }
        for (Settings.Setting setting : Settings.ALL) {
            if (!written.contains(setting.name)) throw new IOException(setting.name + " is in no tab");
        }
        for (String[] setup : Settings.presets()) record(text, "setup", setup[0], setup[1], setup[2]);
        return text.toString();
    }

    /** The value a setting has in the mod's own shader, the first of its files. */
    private static double shipped(File mod, Settings.Setting setting) throws IOException {
        File shader = new File(mod, setting.files[0]);
        if (!shader.isFile()) throw new IOException(setting.name + ": " + shader + " is missing");
        Double value = Settings.in(new String(Files.readAllBytes(shader.toPath()), "UTF-8"), setting.name);
        if (value == null) throw new IOException(setting.name + " is not in " + shader);
        return value;
    }

    private static String flag(boolean on) {
        return on ? "1" : "0";
    }

    private static void record(StringBuilder text, String kind, String... fields) throws IOException {
        List<String> all = new ArrayList<String>();
        all.add(kind);
        for (String field : fields) {
            if (field.indexOf('\t') >= 0 || field.indexOf('\n') >= 0 || field.indexOf('\r') >= 0) {
                throw new IOException("a tab or a line break in the " + kind + " record \"" + fields[0] + "\": " + field);
            }
            all.add(field);
        }
        text.append(String.join("\t", all)).append('\n');
    }
}
