package delverhd;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/**
 * Works out normal and shine maps for wall, floor and ceiling textures from the pictures themselves, for
 * textures that come with none: Delver's own, and texture mods without them. Delver HD then lights those
 * textures from the maps, as it does a pack that brought its own.
 *
 * It is a guess from a picture, made once and with the whole texture to look at, which is what makes it
 * better than the guess the shader otherwise makes afresh for every pixel of every frame:
 *
 *   Shape    Light and dark are read as height, but smoothed at several scales first, so that the shapes
 *            that matter (the edge of a brick, the gap between planks) come through and speckle doesn't.
 *            A texture is taken to tile, so nothing is lost at its edges.
 *   Shade    A texel lower than what is round it is marked as less open to light.
 *   Shine    Flat, bright, strongly coloured parts are smooth; busy, dull parts are rough. Gold counts
 *            as metal.
 *
 * The maps are written in the form Delver HD reads (see its README): name_n.png and name_s.png beside
 * name.png. Maps made from Delver's own art go in a mod folder of their own on the player's PC; they are
 * made there and never shipped, being made from the game's art.
 */
final class MapMaker {
    /** The mod folder that holds maps made from Delver's own textures. */
    static final String MOD = "HD-Maps";

    private MapMaker() {
    }

    /** Sheet path to how many textures it has across, from the game's own list of wall sheets. */
    private static Map<String, Integer> sheets(ZipFile delver) throws IOException {
        ZipEntry entry = delver.getEntry("data/walltextures.dat");
        if (entry == null) throw new IOException("delver.jar has no data/walltextures.dat (a different game version?)");
        String text = new String(Payload.bytesOf(delver.getInputStream(entry)), "UTF-8");
        Map<String, Integer> found = new LinkedHashMap<String, Integer>();
        Matcher each = Pattern.compile("\\{[^{}]*\\}").matcher(text);
        while (each.find()) {
            Matcher columns = Pattern.compile("\"columns\"\\s*:\\s*(\\d+)").matcher(each.group());
            Matcher file = Pattern.compile("\"filename\"\\s*:\\s*\"([^\"]+)\"").matcher(each.group());
            if (file.find()) found.put(file.group(1), columns.find() ? Integer.parseInt(columns.group(1)) : 4);
        }
        if (found.isEmpty()) throw new IOException("data/walltextures.dat lists no sheets");
        return found;
    }

    /** Makes maps for Delver's own wall sheets, into the HD-Maps mod. Returns what it did, a line a sheet. */
    static List<String> forGame(Game game) throws IOException {
        File jar = game.backup().isFile() ? game.backup() : game.jar();
        File mod = new File(game.folder, "mods/" + MOD);
        List<String> report = new ArrayList<String>();
        ZipFile delver = new ZipFile(jar);
        try {
            for (Map.Entry<String, Integer> sheet : sheets(delver).entrySet()) {
                ZipEntry entry = delver.getEntry(sheet.getKey());
                if (entry == null) continue;
                BufferedImage picture = ImageIO.read(new ByteArrayInputStream(Payload.bytesOf(delver.getInputStream(entry))));
                if (picture == null) continue;
                report.add(write(picture, sheet.getValue(), new File(mod, sheet.getKey())));
            }
        } finally {
            delver.close();
        }
        Game.write(new File(mod, "about.txt"), "Normal and shine maps for Delver's own wall, floor and ceiling textures, worked out from the\n"
                + "pictures by the DelverHD app on this PC. Delver HD uses them, with its code half running, wherever\n"
                + "no other mod has replaced the texture sheet they were made from. Delete this folder to go without.\n");
        return report;
    }

    /** Makes maps for the wall sheets a texture mod has, beside them in the mod's own folder. */
    static List<String> forMod(Game game, File mod) throws IOException {
        if (!mod.isDirectory()) throw new IOException("no such mod folder: " + mod);
        List<String> report = new ArrayList<String>();
        ZipFile delver = new ZipFile(game.backup().isFile() ? game.backup() : game.jar());
        try {
            for (Map.Entry<String, Integer> sheet : sheets(delver).entrySet()) {
                File file = new File(mod, sheet.getKey());
                if (!file.isFile()) continue;
                BufferedImage picture = ImageIO.read(file);
                if (picture == null) continue;
                report.add(write(picture, sheet.getValue(), file));
            }
        } finally {
            delver.close();
        }
        if (report.isEmpty()) report.add(mod.getName() + " has none of the game's wall sheets; nothing was made.");
        return report;
    }

    private static String write(BufferedImage picture, int columns, File sheet) throws IOException {
        BufferedImage[] maps = make(picture, columns);
        File folder = sheet.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("could not make " + folder);
        String stem = sheet.getName().substring(0, sheet.getName().length() - 4);
        ImageIO.write(maps[0], "png", new File(folder, stem + "_n.png"));
        ImageIO.write(maps[1], "png", new File(folder, stem + "_s.png"));
        int cell = picture.getWidth() / columns;
        return sheet.getName() + " in " + folder.getName() + ": " + columns * (picture.getHeight() / cell) + " textures of " + cell + " pixels";
    }

    /** The normal sheet and the shine sheet for a sheet of square textures, so many across. */
    static BufferedImage[] make(BufferedImage picture, int columns) {
        int cell = picture.getWidth() / columns, rows = picture.getHeight() / cell;
        BufferedImage normals = new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB);
        BufferedImage shines = new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < picture.getHeight(); y++) {
            for (int x = 0; x < picture.getWidth(); x++) {
                normals.setRGB(x, y, 0xFF8080FF);
                shines.setRGB(x, y, 0xFF000000);
            }
        }
        int[] pixels = new int[cell * cell];
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                picture.getRGB(column * cell, row * cell, cell, cell, pixels, 0, cell);
                int[][] made = texture(pixels, cell);
                normals.setRGB(column * cell, row * cell, cell, cell, made[0], 0, cell);
                shines.setRGB(column * cell, row * cell, cell, cell, made[1], 0, cell);
            }
        }
        return new BufferedImage[] {normals, shines};
    }

    private static int[][] texture(int[] pixels, int n) {
        int count = n * n;
        float[] light = new float[count], colourful = new float[count];
        boolean[] there = new boolean[count], gold = new boolean[count];
        for (int i = 0; i < count; i++) {
            int p = pixels[i];
            float r = (p >> 16 & 255) / 255f, g = (p >> 8 & 255) / 255f, b = (p & 255) / 255f;
            there[i] = (p >>> 24) > 25;
            light[i] = 0.299f * r + 0.587f * g + 0.114f * b;
            float most = Math.max(r, Math.max(g, b)), least = Math.min(r, Math.min(g, b));
            colourful[i] = most <= 0f ? 0f : (most - least) / most;
            // Gold: bright, strongly coloured, red over green over blue with green not far behind red.
            gold[i] = there[i] && light[i] > 0.5f && colourful[i] > 0.45f && r >= g && g > b && g > r * 0.6f && g < r * 0.92f;
        }

        // Height: the picture's light and dark, mostly as seen through three widths of blur.
        int fine = Math.max(1, n / 32);
        float[] near = blurred(light, n, fine), mid = blurred(light, n, fine * 2), wide = blurred(light, n, fine * 4);
        float[] height = new float[count];
        for (int i = 0; i < count; i++) height[i] = 0.15f * light[i] + 0.4f * near[i] + 0.3f * mid[i] + 0.15f * wide[i];

        float[] across = new float[count], down = new float[count], steep = new float[count];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int i = y * n + x;
                across[i] = (height[y * n + (x + 1) % n] - height[y * n + (x + n - 1) % n]) * 0.5f;
                down[i] = (height[((y + 1) % n) * n + x] - height[((y + n - 1) % n) * n + x]) * 0.5f;
                steep[i] = (float) Math.sqrt(across[i] * across[i] + down[i] * down[i]);
            }
        }
        // Every texture's steepest parts are brought to about the same tilt, except that a nearly flat
        // texture is not blown up into a rough one.
        float[] sorted = steep.clone();
        Arrays.sort(sorted);
        float scale = Math.min(0.11f / Math.max(sorted[(int) (count * 0.95f)], 1e-4f), 4f);

        // How busy the picture is round each texel, for telling smooth from rough.
        float[] differs = new float[count];
        for (int i = 0; i < count; i++) differs[i] = Math.abs(light[i] - near[i]);
        float[] busy = blurred(differs, n, fine * 2);

        // Depth: how far each texel lies under the texture's high parts.
        float[] byHeight = height.clone();
        Arrays.sort(byHeight);
        float top = byHeight[(int) (count * 0.85f)];
        int[] normals = new int[count], shines = new int[count];
        for (int i = 0; i < count; i++) {
            if (!there[i]) {
                normals[i] = 0xFF8080FF;
                shines[i] = 0xFF000000;
                continue;
            }
            // A surface rising to the right leans to the left; green is how far it leans up the texture.
            int tiltAcross = level(0.5f - across[i] * scale * 0.5f), tiltUp = level(0.5f + down[i] * scale * 0.5f);
            int open = level(1f - 0.3f * clamp((wide[i] - height[i]) * 4f));
            float flat = 1f - clamp(busy[i] * 12f);
            float smooth = clamp(0.10f + 0.45f * flat * light[i] + 0.25f * colourful[i] * light[i]);
            if (gold[i]) smooth = Math.max(smooth, 0.65f);
            normals[i] = 0xFF000000 | tiltAcross << 16 | tiltUp << 8 | open;
            int high = Math.max(level(1f - clamp((top - height[i]) * 3.5f)), 1);
            shines[i] = high << 24 | level(Math.min(smooth, 0.9f)) << 16 | (gold[i] ? 240 : 10) << 8;
        }
        return new int[][] {normals, shines};
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private static int level(float value) {
        return Math.round(clamp(value) * 255f);
    }

    /** A soft blur of a square of values that wraps round at its edges, as a tiling texture does. */
    private static float[] blurred(float[] values, int n, int radius) {
        float[] once = boxed(values, n, radius, true);
        once = boxed(once, n, radius, false);
        once = boxed(once, n, radius, true);
        return boxed(once, n, radius, false);
    }

    private static float[] boxed(float[] values, int n, int radius, boolean alongRows) {
        float[] out = new float[n * n];
        int width = radius * 2 + 1;
        for (int line = 0; line < n; line++) {
            for (int at = 0; at < n; at++) {
                float sum = 0f;
                for (int k = -radius; k <= radius; k++) {
                    int other = ((at + k) % n + n) % n;
                    sum += alongRows ? values[line * n + other] : values[other * n + line];
                }
                if (alongRows) out[line * n + at] = sum / width;
                else out[at * n + line] = sum / width;
            }
        }
        return out;
    }
}
