package hddelver;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Every setting the settings window can show, read from hd-settings-table.txt in the mod's own folder. The
 * build writes that file from the DelverHD app's own list (Settings.java there), so the window and the app
 * show the same settings, under the same tabs and headings, with the same words.
 *
 * One record a line, its fields split by a tab, the first field saying what it is; lines starting with #
 * are notes. "tab" starts a tab, "part" a heading in it, "setting" one setting under that heading, and
 * "setup" one of the app's own setups. A line of another kind, or one that can't be read, is left out.
 */
final class SettingsTable {
    static final String FILE = "hd-settings-table.txt";

    static final class Setting {
        String name, label, hint, needs, tab, part;
        double low, high, shipped;
        /** Shown in Simple as well as Expert; only on or off; needs the loader; how much it changes the picture (0 to 3). */
        boolean simple, toggle, loader;
        int effect;
        /** The shader files the number is in, as "shaders/post_filter_hd.frag"; the first is the one it is read from. */
        String[] files;

        /** The first file's own name ("post_filter_hd.frag"), as the mod keeps the texts it is using. */
        String readFrom() {
            String first = files[0];
            return first.substring(first.lastIndexOf('/') + 1);
        }

        double clamp(double value) {
            return Math.max(low, Math.min(high, value));
        }
    }

    static final class Part {
        final String name;
        final List<Setting> settings = new ArrayList<Setting>();

        Part(String name) {
            this.name = name;
        }
    }

    static final class Tab {
        final String name;
        final List<Part> parts = new ArrayList<Part>();

        Tab(String name) {
            this.name = name;
        }
    }

    static final class Setup {
        String name, says;
        /** What it changes from the values the mod comes with. */
        final Map<String, Double> changes = new LinkedHashMap<String, Double>();
    }

    final List<Tab> tabs = new ArrayList<Tab>();
    final List<Setup> setups = new ArrayList<Setup>();
    final Map<String, Setting> byName = new LinkedHashMap<String, Setting>();

    private SettingsTable() {
    }

    /** The table in this file, or null (with one line in the log) if it is missing, unreadable or empty. */
    static SettingsTable read(File file) {
        try {
            if (file == null || !file.isFile()) {
                System.out.println("[Delver HD] no settings window: " + (file == null ? FILE : file.getPath()) + " is missing");
                return null;
            }
            SettingsTable table = new SettingsTable();
            Tab tab = null;
            Part part = null;
            int skipped = 0;
            for (String line : new String(Files.readAllBytes(file.toPath()), "UTF-8").split("\r?\n")) {
                if (line.startsWith("﻿")) line = line.substring(1);
                if (line.trim().isEmpty() || line.startsWith("#")) continue;
                String[] f = line.split("\t", -1);
                try {
                    if (f[0].equals("tab") && f.length >= 2) {
                        tab = new Tab(f[1].trim());
                        table.tabs.add(tab);
                        part = null;
                    } else if (f[0].equals("part") && f.length >= 2 && tab != null) {
                        part = new Part(f[1].trim());
                        tab.parts.add(part);
                    } else if (f[0].equals("setting") && f.length >= 13 && part != null) {
                        Setting s = new Setting();
                        s.name = f[1].trim();
                        s.low = Double.parseDouble(f[2].trim());
                        s.high = Double.parseDouble(f[3].trim());
                        s.shipped = Double.parseDouble(f[4].trim());
                        s.simple = f[5].trim().equals("1");
                        s.toggle = f[6].trim().equals("1");
                        s.loader = f[7].trim().equals("1");
                        s.effect = Integer.parseInt(f[8].trim());
                        s.label = f[9].trim();
                        s.hint = f[10].trim();
                        s.needs = f[11].trim();
                        s.files = f[12].trim().split(",");
                        if (!s.name.matches("c_\\w+") || !(s.high > s.low) || s.files.length == 0 || s.files[0].trim().isEmpty()) throw new IllegalArgumentException(s.name);
                        for (int i = 0; i < s.files.length; i++) s.files[i] = s.files[i].trim();
                        s.tab = tab.name;
                        s.part = part.name;
                        part.settings.add(s);
                        table.byName.put(s.name, s);
                    } else if (f[0].equals("setup") && f.length >= 3) {
                        Setup setup = new Setup();
                        setup.name = f[1].trim();
                        setup.says = f[2].trim();
                        setup.changes.putAll(numbers(f.length > 3 ? f[3] : ""));
                        table.setups.add(setup);
                    } else {
                        skipped++;
                    }
                } catch (RuntimeException unreadable) {
                    skipped++;
                }
            }
            // Headings and tabs left with nothing under them are dropped.
            for (Tab each : table.tabs) {
                for (int i = each.parts.size() - 1; i >= 0; i--) if (each.parts.get(i).settings.isEmpty()) each.parts.remove(i);
            }
            for (int i = table.tabs.size() - 1; i >= 0; i--) if (table.tabs.get(i).parts.isEmpty()) table.tabs.remove(i);
            if (table.byName.isEmpty()) {
                System.out.println("[Delver HD] no settings window: " + file.getName() + " has no settings in it");
                return null;
            }
            System.out.println("[Delver HD] settings window: " + table.byName.size() + " settings in " + table.tabs.size() + " tabs, "
                    + table.setups.size() + " setups" + (skipped > 0 ? " (" + skipped + " line(s) left out)" : ""));
            return table;
        } catch (Throwable problem) {
            System.out.println("[Delver HD] no settings window: " + FILE + " could not be read: " + problem);
            return null;
        }
    }

    /** "name=value" pairs, split by spaces or semicolons, as the setups and the app's saved setups have them. Unreadable ones are left out. */
    static Map<String, Double> numbers(String text) {
        Map<String, Double> values = new LinkedHashMap<String, Double>();
        for (String word : text.trim().split("[;\\s]+")) {
            int equals = word.indexOf('=');
            if (equals <= 0 || word.startsWith("#")) continue;
            try {
                values.put(word.substring(0, equals).trim(), Double.valueOf(word.substring(equals + 1).trim()));
            } catch (NumberFormatException skipped) {
                // Not a number: left out.
            }
        }
        return values;
    }

    Setting named(String name) {
        return name == null ? null : byName.get(name);
    }

    Tab tab(String name) {
        for (Tab each : tabs) if (each.name.equalsIgnoreCase(name)) return each;
        return null;
    }

    Setup setup(String name) {
        for (Setup each : setups) if (each.name.equalsIgnoreCase(name)) return each;
        return null;
    }

    /** Whether a tab has anything to show in Simple. */
    static boolean hasSimple(Tab tab) {
        for (Part part : tab.parts) if (hasSimple(part)) return true;
        return false;
    }

    static boolean hasSimple(Part part) {
        for (Setting setting : part.settings) if (setting.simple) return true;
        return false;
    }

    /** A number as the DelverHD app writes it: up to four places, no trailing zeros, at least one place. */
    static String number(double value) {
        String text = String.format(Locale.ROOT, "%.4f", value).replaceAll("0+$", "");
        return text.endsWith(".") ? text + "0" : text;
    }
}
