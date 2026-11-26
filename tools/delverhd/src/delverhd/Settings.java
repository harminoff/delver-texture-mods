package delverhd;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HD Delver's strengths. Each is a number written near the top of one of the mod's shader files, as
 * "const float c_name = 0.5;". The app changes those numbers in the installed mod, which works with or
 * without the code mod loader, and the game reads them the next time it starts.
 *
 * What was chosen here is also kept in the mod's folder (hd-settings.txt), so that it survives the mod
 * being installed again.
 */
final class Settings {
    static final String FILE = "hd-settings.txt";

    static final class Setting {
        final String group, label, name, hint;
        final String[] files;
        final double low, high;
        final boolean needsLoader;

        Setting(String group, String label, String name, double low, double high, boolean needsLoader, String hint, String... files) {
            this.group = group;
            this.label = label;
            this.name = name;
            this.low = low;
            this.high = high;
            this.needsLoader = needsLoader;
            this.hint = hint;
            this.files = files;
        }
    }

    private static final String[] WORLD = {"shaders/main.frag", "shaders/main-transparent.frag"};
    private static final String FILTER = "shaders/post_filter_hd.frag";
    private static final String WATER = "shaders/water.frag";
    private static final String SPRITE = "shaders/sprite.frag";

    static final List<Setting> ALL = new ArrayList<Setting>();

    static {
        add("Picture", "Glow round bright things", "c_glow", 0, 2, false, "Light spilling from flames and bright surfaces.", FILTER);
        add("Picture", "Clarity", "c_clarity", 0, 0.8, false, "Local contrast: makes detail stand out.", FILTER);
        add("Picture", "Film look", "c_film", 0, 1, false, "A film-like response to light: soft highlights, firm darks.", FILTER);
        add("Picture", "Colour", "c_colour", 0.5, 1.6, false, "1 leaves colour as the game has it.", FILTER);
        add("Picture", "Dark screen corners", "c_corners", 0, 0.8, false, "How much darker the corners of the screen are.", FILTER);

        add("Shade and air", "Shade where surfaces meet", "c_occlusion", 0, 6, true, "Corners, the foot of walls, doorways.", FILTER);
        add("Shade and air", "Shadows in torchlight", "c_shadows", 0, 1, true, "Things between a surface and a torch shade it.", FILTER);
        add("Shade and air", "Light passed between surfaces", "c_bounce", 0, 3, true, "A surface picks up light and colour from lit ones beside it.", FILTER);
        add("Shade and air", "Haze round torches", "c_haze", 0, 0.06, true, "A glow in the air near each torch.", FILTER);
        add("Shade and air", "Shafts in the haze", "c_shafts", 0, 1, true, "Things in front of a torch cut into its haze.", FILTER);
        add("Shade and air", "Dust in torchlight", "c_dust", 0, 4, true, "Specks drifting in the air near torches.", FILTER);
        add("Shade and air", "Heat shimmer", "c_shimmer", 0, 3, true, "The air wavers above flames and lava.", FILTER);
        add("Shade and air", "Mist on the floor", "c_mist", 0, 0.4, true, "A thin mist lying on the lowest floor near you.", FILTER);
        add("Shade and air", "Reflections in floors", "c_wet", 0, 1, true, "Floors mirror the room a little.", FILTER);

        add("Surfaces", "Relief", "c_relief", 0, 0.15, false, "How deep the light and dark of a texture are taken to be.", WORLD);
        add("Surfaces", "Relief from torches", "c_torchRelief", 0, 5, true, "How strongly stone catches torchlight on the side facing it.", WORLD);
        add("Surfaces", "Shade facing away from torches", "c_torchFacing", 0, 1, true, "Surfaces turned away from every torch are darker.", WORLD);
        add("Surfaces", "Pool of light near torches", "c_torchGlow", 0, 0.6, true, "Extra light close to a torch, pixel by pixel.", WORLD);
        add("Surfaces", "Highlights from torches", "c_torchShine", 0, 3, true, "Small bright highlights from fixed lights.", WORLD);
        add("Surfaces", "Highlights from moving lights", "c_shine", 0, 1.5, false, "Highlights from a torch you carry, fireballs and the like.", WORLD);

        add("Water", "Reflections", "c_mirror", 0, 1.5, true, "Water mirrors what stands above it.", WATER);
        add("Water", "Waves in reflections", "c_waves", 0, 0.04, true, "How much the swell disturbs reflections.", WATER);
        add("Water", "Light on the bed", "c_bedLight", 0, 1.2, true, "Rippling light under the surface.", WATER);
        add("Water", "Glints", "c_glint", 0, 1.2, false, "Sparkle where ripples meet.", WATER);

        add("Monsters and items", "Light from the side", "c_side", 0, 1.5, true, "Brighter towards a torch, darker away from it.", SPRITE);
        add("Monsters and items", "Rim light", "c_rim", 0, 1.5, true, "A lit outline when a torch is behind a figure.", SPRITE);
    }

    private static void add(String group, String label, String name, double low, double high, boolean loader, String hint, String... files) {
        ALL.add(new Setting(group, label, name, low, high, loader, hint, files));
    }

    private Settings() {
    }

    static Setting named(String name) {
        for (Setting setting : ALL) if (setting.name.equals(name)) return setting;
        return null;
    }

    private static Pattern line(String name) {
        return Pattern.compile("(const\\s+float\\s+" + Pattern.quote(name) + "\\s*=\\s*)([0-9.]+)(\\s*;)");
    }

    private static Double in(String shader, String name) {
        Matcher found = line(name).matcher(shader);
        return found.find() ? Double.valueOf(found.group(2)) : null;
    }

    /** The value the mod ships with. */
    static double shipped(Setting setting) throws IOException {
        Double value = in(Payload.text("HDDelver/" + setting.files[0]), setting.name);
        if (value == null) throw new IOException(setting.name + " is not in the app's copy of " + setting.files[0]);
        return value;
    }

    /** The value in the installed mod, or null if the mod there has no such setting. */
    static Double installed(Game game, Setting setting) {
        try {
            File shader = new File(game.hdFolder(), setting.files[0]);
            return shader.isFile() ? in(Game.read(shader), setting.name) : null;
        } catch (IOException unreadable) {
            return null;
        }
    }

    static String number(double value) {
        String text = String.format(Locale.ROOT, "%.4f", value).replaceAll("0+$", "");
        return text.endsWith(".") ? text + "0" : text;
    }

    /** Writes values into the installed mod and records those that differ from what it ships with. */
    static void apply(Game game, Map<String, Double> values) throws IOException {
        Map<String, String> shaders = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Double> each : values.entrySet()) {
            Setting setting = named(each.getKey());
            if (setting == null) continue;
            double value = Math.max(setting.low, Math.min(setting.high, each.getValue()));
            for (String file : setting.files) {
                String shader = shaders.get(file);
                if (shader == null) {
                    File on = new File(game.hdFolder(), file);
                    if (!on.isFile()) throw new IOException("HD Delver is not installed, or is an older copy: " + file + " is missing");
                    shader = Game.read(on);
                }
                Matcher found = line(setting.name).matcher(shader);
                if (!found.find()) throw new IOException("the installed HD Delver has no " + setting.label + " setting; install it again from the Setup tab");
                shaders.put(file, shader.substring(0, found.start(2)) + number(value) + shader.substring(found.end(2)));
            }
        }
        for (Map.Entry<String, String> each : shaders.entrySet()) {
            Game.write(new File(game.hdFolder(), each.getKey()), each.getValue());
        }

        Map<String, Double> chosen = saved(game);
        chosen.putAll(values);
        StringBuilder text = new StringBuilder("# Chosen in the DelverHD app; kept when the mod is installed again.\n");
        for (Map.Entry<String, Double> each : chosen.entrySet()) {
            Setting setting = named(each.getKey());
            if (setting == null || Math.abs(shipped(setting) - each.getValue()) < 1e-6) continue;
            text.append(each.getKey()).append(" = ").append(number(each.getValue())).append('\n');
        }
        Game.write(new File(game.hdFolder(), FILE), text.toString());
    }

    static Map<String, Double> saved(Game game) throws IOException {
        Map<String, Double> chosen = new LinkedHashMap<String, Double>();
        File file = new File(game.hdFolder(), FILE);
        if (!file.isFile()) return chosen;
        for (String line : Game.read(file).split("\\r?\\n")) {
            int equals = line.indexOf('=');
            if (line.trim().startsWith("#") || equals < 0) continue;
            try {
                chosen.put(line.substring(0, equals).trim(), Double.valueOf(line.substring(equals + 1).trim()));
            } catch (NumberFormatException skipped) {
                // A line someone edited by hand into something else is left out.
            }
        }
        return chosen;
    }

    static void applySaved(Game game) throws IOException {
        Map<String, Double> chosen = saved(game);
        if (!chosen.isEmpty()) apply(game, chosen);
    }

    /**
     * A named set of values: "high" is what the mod ships with; "medium" drops the most costly effect;
     * "low" keeps only what costs little. Settings a preset doesn't mention go back to what the mod
     * ships with.
     */
    static Map<String, Double> preset(String name) throws IOException {
        Map<String, Double> values = new LinkedHashMap<String, Double>();
        for (Setting setting : ALL) values.put(setting.name, shipped(setting));
        if (name.equals("medium") || name.equals("low")) {
            values.put("c_bounce", 0.0);
        }
        if (name.equals("low")) {
            values.put("c_shadows", 0.0);
            values.put("c_wet", 0.0);
            values.put("c_shafts", 0.0);
            values.put("c_mirror", 0.0);
            values.put("c_occlusion", 0.0);
            values.put("c_dust", 0.0);
        }
        return values;
    }
}
