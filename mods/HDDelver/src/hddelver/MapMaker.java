package hddelver;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/**
 * Works out normal and shine maps for wall, floor and ceiling textures from the pictures themselves, for
 * textures that come with none: Delver's own, texture mods without them, and the Doom textures Doom
 * Delver's importer brings into a player's My Maps. Delver HD then lights those textures from the maps, as
 * it does a pack that brought its own.
 *
 * It is a guess from a picture, made once and with the whole texture to look at:
 *
 *   Shape    Light and dark are read as height, smoothed at several scales first. A texture is taken to
 *            tile: everything wraps round at the texture's own width and height, which for a tall sheet
 *            (rowScale 2) is twice its width, and for a Doom texture wider than a tile is the whole
 *            texture, not the strip of it in one cell. Nothing is resampled: a Doom texel is as tall as it
 *            is wide on Delver's walls.
 *   Shade    A texel lower than what is round it is marked as less open to light.
 *   Shine    Flat, bright, strongly coloured parts are smooth; busy, dull parts are rough; gold is metal.
 *            A Doom texture's name says more than its colours: metal, tech, stone, wood or liquid, and
 *            whether it has lights or screens in it, which glow.
 *
 * Written in Delver HD's own form, not LabPBR's: name_n.png (red across, green up, blue openness, alpha
 * "has maps") and name_s.png (red smoothness, green reflectance, blue glow, alpha depth), beside name.png.
 * An empty texture slot gets alpha 0, so Delver HD's own guess covers whatever is put there later.
 * See docs/research/doom-texture-maps-research.md.
 *
 * It takes a while and a good deal of memory, so it runs in a process of its own (MapsWork), and names nothing of
 * the game's or of Mod Tools'.
 */
final class MapMaker {
    /** The mod folder that holds maps made from Delver's own textures. */
    static final String MOD = "HD-Maps";
    /** Doom Delver's folder of a player's imported maps, and its list of what each texture cell holds. */
    static final String DOOM_MAPS = "DoomDelver-MyMaps";
    static final String DOOM_ART = "data/doomdelver-art.txt";

    /** How steep a texture's steepest parts are made: Delver's art, and Doom's (its light painted in). */
    // Doom's are made to come out as Delver's own do, measured over the made maps (tilt at the 90th percentile
    // about 0.095, mean depth about 0.22): with twice the pixels to a tile and its light painted in, the same
    // settings left Doom's walls about a quarter less tilted and half as deep.
    private static final float TILT = 0.11f, DOOM_TILT = 0.17f;
    /** How much of Delver HD's depth scale a Doom texture's deepest parts use: all of it, as Delver's. */
    private static final float DOOM_DEPTH = 1.0f;
    /**
     * How much smoother a Doom floor or ceiling (a flat) is than its picture says: enough for Delver HD to let
     * floors mirror the room, as it does where a floor has no maps. Without it Doom's floors read as rough
     * stone and HD's look all but went from them.
     */
    private static final float DOOM_FLAT_SHINE = 0.38f;   // floors then mirror about half as much as one without maps

    private MapMaker() {
    }

    /** Told how far it is: from 0 to 1, and what is being done. */
    interface Progress {
        void at(double part, String doing);
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), "UTF-8");
    }

    private static byte[] bytesOf(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[65536];
            for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) out.write(buffer, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    /** The game's own jar, untouched if a loader was put into it. */
    static File jar(File delver) {
        File original = new File(delver, "delver.jar.original");
        return original.isFile() ? original : new File(delver, "delver.jar");
    }

    /** One wall sheet: its file, how many textures across, how many tiles up each reaches. */
    private static final class Sheet {
        final String file;
        final int columns, rowScale;

        Sheet(String file, int columns, int rowScale) {
            this.file = file;
            this.columns = columns;
            this.rowScale = rowScale;
        }
    }

    private static List<Sheet> sheets(String text) {
        List<Sheet> found = new ArrayList<Sheet>();
        Matcher each = Pattern.compile("\\{[^{}]*\\}").matcher(text);
        while (each.find()) {
            Matcher columns = Pattern.compile("\"columns\"\\s*:\\s*(\\d+)").matcher(each.group());
            Matcher file = Pattern.compile("\"filename\"\\s*:\\s*\"([^\"]+)\"").matcher(each.group());
            Matcher rows = Pattern.compile("\"rowScale\"\\s*:\\s*(\\d+)").matcher(each.group());
            if (file.find()) {
                found.add(new Sheet(file.group(1), columns.find() ? Integer.parseInt(columns.group(1)) : 4,
                        rows.find() ? Math.max(1, Integer.parseInt(rows.group(1))) : 1));
            }
        }
        return found;
    }

    private static List<Sheet> gameSheets(ZipFile delver) throws IOException {
        ZipEntry entry = delver.getEntry("data/walltextures.dat");
        if (entry == null) throw new IOException("delver.jar has no data/walltextures.dat (a different game version?)");
        List<Sheet> found = sheets(new String(bytesOf(delver.getInputStream(entry)), "UTF-8"));
        if (found.isEmpty()) throw new IOException("data/walltextures.dat lists no sheets");
        return found;
    }

    /** Makes maps for Delver's own wall sheets, into the HD-Maps mod of the game in this folder. Returns what it did, a line a sheet. */
    static List<String> forGame(File game, Progress progress) throws IOException {
        File mod = new File(game, "mods/" + MOD);
        List<String> report = new ArrayList<String>();
        ZipFile delver = new ZipFile(jar(game));
        try {
            List<Sheet> sheets = gameSheets(delver);
            int done = 0;
            for (Sheet sheet : sheets) {
                progress.at(done++ / (double) sheets.size(), "Making maps for " + new File(sheet.file).getName());
                ZipEntry entry = delver.getEntry(sheet.file);
                if (entry == null) continue;
                BufferedImage picture = ImageIO.read(new ByteArrayInputStream(bytesOf(delver.getInputStream(entry))));
                if (picture == null) continue;
                report.add(write(picture, sheet, new File(mod, sheet.file)));
            }
        } finally {
            delver.close();
        }
        Files.write(new File(mod, "about.txt").toPath(), ("Normal and shine maps for Delver's own wall, floor and ceiling textures, worked out from the\n"
                + "pictures by Delver HD on this PC. Delver HD uses them, with its code half running, wherever\n"
                + "no other mod has replaced the texture sheet they were made from. Delete this folder to go without.\n").getBytes("UTF-8"));
        return report;
    }

    /**
     * Makes maps for a texture mod's wall sheets, beside them: the game's sheets it replaces and the sheets of
     * its own its walltextures.dat lists. A folder of Doom Delver's imported maps is done as Doom textures.
     */
    static List<String> forMod(File game, File mod) throws IOException {
        if (!mod.isDirectory()) throw new IOException("no such mod folder: " + mod);
        if (new File(mod, DOOM_ART).isFile()) return forDoom(mod, (part, doing) -> { });
        List<String> report = new ArrayList<String>();
        Map<String, Sheet> wanted = new LinkedHashMap<String, Sheet>();
        ZipFile delver = new ZipFile(jar(game));
        try {
            for (Sheet sheet : gameSheets(delver)) wanted.put(sheet.file, sheet);
        } finally {
            delver.close();
        }
        File own = new File(mod, "data/walltextures.dat");
        if (own.isFile()) for (Sheet sheet : sheets(read(own))) wanted.put(sheet.file, sheet);
        for (Sheet sheet : wanted.values()) {
            File file = new File(mod, sheet.file);
            if (!file.isFile()) continue;
            BufferedImage picture = ImageIO.read(file);
            if (picture == null) continue;
            report.add(write(picture, sheet, file));
        }
        if (report.isEmpty()) report.add(mod.getName() + " has no wall sheets; nothing was made.");
        return report;
    }

    private static String write(BufferedImage picture, Sheet sheet, File file) throws IOException {
        save(make(picture, sheet.columns, sheet.rowScale), file);
        int cell = picture.getWidth() / sheet.columns;
        return file.getName() + " in " + file.getParentFile().getName() + ": " + sheet.columns * (picture.getHeight() / (cell * sheet.rowScale))
                + " textures of " + cell + "x" + cell * sheet.rowScale + " pixels";
    }

    private static void save(BufferedImage[] maps, File sheet) throws IOException {
        File folder = sheet.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("could not make " + folder);
        String stem = sheet.getName().substring(0, sheet.getName().length() - 4);
        save(maps[0], new File(folder, stem + "_n.png"));
        save(maps[1], new File(folder, stem + "_s.png"));
    }

    /** Under another name first: the game may be reading the picture there now, and must never see half of one. */
    private static void save(BufferedImage picture, File file) throws IOException {
        File part = File.createTempFile("hd-", ".new", file.getAbsoluteFile().getParentFile());
        try {
            ImageIO.write(picture, "png", part);
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part.toPath());
        }
    }

    /**
     * The normal and shine sheets for a sheet of textures so many across, each reaching rowScale tiles up
     * (rowScale times as tall as wide). An empty slot is left without maps (alpha 0).
     */
    static BufferedImage[] make(BufferedImage picture, int columns, int rowScale) {
        int wide = picture.getWidth() / columns, tall = wide * Math.max(1, rowScale), rows = picture.getHeight() / tall;
        BufferedImage normals = new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB);
        BufferedImage shines = new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB);
        int[] pixels = new int[wide * tall];
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                picture.getRGB(column * wide, row * tall, wide, tall, pixels, 0, wide);
                if (empty(pixels)) continue;
                int[][] made = texture(pixels, wide, tall, null, 0, TILT, 0f);
                normals.setRGB(column * wide, row * tall, wide, tall, made[0], 0, wide);
                shines.setRGB(column * wide, row * tall, wide, tall, made[1], 0, wide);
            }
        }
        return new BufferedImage[] {normals, shines};
    }

    private static boolean empty(int[] pixels) {
        for (int p : pixels) if ((p >>> 24) > 25) return false;
        return true;
    }

    // ---- Doom's textures, as Doom Delver imports them -------------------------------------------------

    /**
     * Whether a folder of Doom Delver's imported maps needs its maps made (again): a sheet has none, or its
     * sheet or the list of what is in it changed after. Doom Delver never changes a used texture slot, so
     * this only happens when an import adds textures or sheets.
     */
    static boolean doomStale(File mod) {
        try {
            File art = new File(mod, DOOM_ART), list = new File(mod, "data/walltextures.dat");
            if (!art.isFile() || !list.isFile()) return false;
            File stamp = new File(mod, DOOM_MAPS_STAMP);
            if (!stamp.isFile() || !read(stamp).trim().equals(String.valueOf(DOOM_MAPS_RULES))) return true;
            for (Sheet sheet : sheets(read(list))) {
                if (!isDoomSheet(sheet.file)) continue;
                File picture = new File(mod, sheet.file);
                if (!picture.isFile()) continue;
                String stem = sheet.file.substring(0, sheet.file.length() - 4);
                File normal = new File(mod, stem + "_n.png"), shine = new File(mod, stem + "_s.png");
                if (!normal.isFile() || !shine.isFile()) return true;
                long made = Math.min(normal.lastModified(), shine.lastModified());
                if (made < picture.lastModified() || made < art.lastModified()) return true;
            }
            return false;
        } catch (IOException unreadable) {
            return false;
        }
    }

    private static boolean isDoomSheet(String file) {
        return file.startsWith("doomdelver-walls-") || file.startsWith("doomdelver-flats-");
    }

    /** One texture cell Doom Delver made: Doom texture name, name and crc, which strip, its number in its kind. */
    private static final class Cell {
        final String name, key;
        final int strip, nth;

        Cell(String name, String key, int strip, int nth) {
            this.name = name;
            this.key = key;
            this.strip = strip;
            this.nth = nth;
        }
    }

    /**
     * Maps for the wall and flat sheets of a folder of Doom Delver's imported maps, beside them.
     *
     * data/doomdelver-art.txt lists every cell in the order Doom Delver numbered them ("W NAME crc strip" for
     * a 64-wide strip of a wall texture, "F NAME crc" for a flat, other letters for pictures that aren't
     * walls), each kind counted apart and laid in sheets of 128, so many across. A wall texture wider than a
     * tile is cut into strips in consecutive cells, each running on into the next and the last into the
     * first: they are put back together, made into maps as the whole texture, and cut apart again, so the
     * strips' maps meet as the strips do. Walls are 64x128 (rowScale 2) and wrap at 128 up.
     */
    static List<String> forDoom(File mod, Progress progress) throws IOException {
        File list = new File(mod, "data/walltextures.dat");
        if (!list.isFile()) throw new IOException(mod.getName() + " has no data/walltextures.dat");
        Map<String, Sheet> byFile = new LinkedHashMap<String, Sheet>();
        for (Sheet sheet : sheets(read(list))) byFile.put(sheet.file, sheet);

        List<Cell> walls = new ArrayList<Cell>(), flats = new ArrayList<Cell>();
        for (String line : read(new File(mod, DOOM_ART)).split("\\r?\\n")) {
            String[] word = line.trim().split("\\s+");
            if (word.length < 3) continue;
            if (word[0].equals("W") && word.length >= 4) walls.add(new Cell(word[1], word[1] + " " + word[2], number(word[3]), walls.size()));
            else if (word[0].equals("F")) flats.add(new Cell(word[1], word[1] + " " + word[2], 0, flats.size()));
        }

        Map<String, BufferedImage> pictures = new LinkedHashMap<String, BufferedImage>();
        Map<String, BufferedImage[]> maps = new LinkedHashMap<String, BufferedImage[]>();
        for (Sheet sheet : byFile.values()) {
            if (!isDoomSheet(sheet.file)) continue;
            File file = new File(mod, sheet.file);
            BufferedImage picture = file.isFile() ? ImageIO.read(file) : null;
            if (picture == null) continue;
            pictures.put(sheet.file, picture);
            maps.put(sheet.file, new BufferedImage[] {
                new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB),
                new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB)});
        }

        int textures = 0, tried = 0;
        Map<String, List<Cell>> byTexture = new LinkedHashMap<String, List<Cell>>();
        for (Cell cell : walls) {
            List<Cell> strips = byTexture.get(cell.key);
            if (strips == null) byTexture.put(cell.key, strips = new ArrayList<Cell>());
            strips.add(cell);
        }
        double all = Math.max(1, byTexture.size() + flats.size() + maps.size());
        for (List<Cell> strips : byTexture.values()) {
            progress.at(tried++ / all, "Making maps for Doom's walls");
            Collections.sort(strips, (a, b) -> Integer.compare(a.strip, b.strip));
            if (doomTexture(strips, "walls", byFile, pictures, maps)) textures++;
        }
        for (Cell cell : flats) {
            progress.at(tried++ / all, "Making maps for Doom's floors and ceilings");
            if (doomTexture(Collections.singletonList(cell), "flats", byFile, pictures, maps)) textures++;
        }
        for (Map.Entry<String, BufferedImage[]> made : maps.entrySet()) {
            progress.at(tried++ / all, "Writing the maps");
            save(made.getValue(), new File(mod, made.getKey()));
        }
        Files.write(new File(mod, DOOM_MAPS_STAMP).toPath(),
                (DOOM_MAPS_RULES + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        List<String> report = new ArrayList<String>();
        report.add(mod.getName() + ": maps for " + textures + " Doom textures in " + maps.size() + " sheets");
        return report;
    }

    private static int number(String word) {
        try {
            return Integer.parseInt(word);
        } catch (NumberFormatException not) {
            return 0;
        }
    }

    /** Where Doom Delver put a cell: {x, y, wide, tall} in its sheet, whose file goes in file[0]; or null. */
    private static int[] place(Cell cell, String kind, Map<String, Sheet> byFile, Map<String, BufferedImage> pictures, String[] file) {
        file[0] = "doomdelver-" + kind + "-" + (cell.nth / 128 + 1) + ".png";
        Sheet sheet = byFile.get(file[0]);
        BufferedImage picture = pictures.get(file[0]);
        if (sheet == null || picture == null) return null;
        int wide = picture.getWidth() / sheet.columns, tall = wide * sheet.rowScale;
        int at = cell.nth % 128, x = (at % sheet.columns) * wide, y = (at / sheet.columns) * tall;
        if (y + tall > picture.getHeight()) return null;
        return new int[] {x, y, wide, tall};
    }

    /** One Doom texture's maps, all its strips at once, into the sheets' maps. */
    private static boolean doomTexture(List<Cell> strips, String kind, Map<String, Sheet> byFile,
                                       Map<String, BufferedImage> pictures, Map<String, BufferedImage[]> maps) {
        int count = strips.size();
        String[][] files = new String[count][1];
        int[][] places = new int[count][];
        for (int s = 0; s < count; s++) {
            places[s] = place(strips.get(s), kind, byFile, pictures, files[s]);
            if (places[s] == null) return false;
        }
        int wide = places[0][2], tall = places[0][3];
        for (int[] p : places) if (p[2] != wide || p[3] != tall) return false;
        int total = wide * count;
        int[] whole = new int[total * tall], part = new int[wide * tall];
        for (int s = 0; s < count; s++) {
            pictures.get(files[s][0]).getRGB(places[s][0], places[s][1], wide, tall, part, 0, wide);
            for (int y = 0; y < tall; y++) System.arraycopy(part, y * wide, whole, y * total + s * wide, wide);
        }
        if (empty(whole)) return false;
        String name = strips.get(0).name.toUpperCase(Locale.ROOT);
        int[][] made = texture(whole, total, tall, Material.of(name), glowOf(name), DOOM_TILT, kind.equals("flats") ? DOOM_FLAT_SHINE : 0f);
        for (int s = 0; s < count; s++) {
            BufferedImage[] into = maps.get(files[s][0]);
            for (int which = 0; which < 2; which++) {
                for (int y = 0; y < tall; y++) System.arraycopy(made[which], y * total + s * wide, part, y * wide, wide);
                into[which].setRGB(places[s][0], places[s][1], wide, tall, part, 0, wide);
            }
        }
        return true;
    }

    /** What a Doom texture is made of, from its name's family. */
    enum Material {
        PLAIN(0f, false), METAL(0.2f, true), TECH(0.15f, false), STONE(-0.08f, false), WOOD(0f, false), LIQUID(0.6f, false);

        /** How much smoother than the picture alone says. */
        final float smoother;
        final boolean metal;

        Material(float smoother, boolean metal) {
            this.smoother = smoother;
            this.metal = metal;
        }

        static Material of(String n) {
            // A switch is a small plate on the wall it is cut into (SW1WOOD, SW2STON1): made of what that is.
            if (starts(n, "SW1", "SW2") && n.length() > 3) return n.startsWith("METAL", 3) ? METAL : of(n.substring(3));
            if (starts(n, "NUKAGE", "FWATER", "LAVA", "SLIME", "BLOOD", "SFALL", "BFALL", "FIRELAV", "FIREBLU", "FIREMAG", "FIREWALL")) return LIQUID;
            if (starts(n, "BIGDOOR5", "BIGDOOR6", "BIGDOOR7")) return WOOD;
            if (starts(n, "LITESTON")) return STONE;
            if (starts(n, "METAL", "SUPPORT", "SILVER", "BRONZE", "DOOR", "BIGDOOR", "EXITDOOR", "SPCDOOR", "PIPE", "SHAWN", "LITEMET", "PLAT", "CEIL5", "GATE")) return METAL;
            if (starts(n, "LITE", "COMP", "TEK", "PANEL", "SPACEW", "STARTAN", "STARG", "STARBR", "TLITE", "CEIL1_2", "CEIL1_3", "CEIL3", "FLAT2", "FLAT17", "FLOOR1_7", "GRNLITE", "EXITSIGN", "PLANET", "BRNPOIS", "GRAYPOIS", "BRNSMAL", "BROWNGRN")) return TECH;
            if (starts(n, "WOOD", "FLOOR0_", "FLAT5_1", "FLAT5_2", "CEIL1_1")) return WOOD;
            if (starts(n, "BRICK", "STONE", "GSTONE", "ROCK", "ASHWALL", "SP_ROCK", "SP_HOT", "CEMENT", "MARB", "SKIN", "GRAY", "BROWN", "FLAT1", "FLAT5", "FLAT10", "GRASS", "RROCK", "MFLR", "FLOOR")) return STONE;
            return PLAIN;
        }
    }

    /**
     * How a Doom texture glows, much as the Brightmaps Plus pack for GZDoom marks them: 0 not at all, 1 where
     * its lights are (lamps, light strips, switches, exit signs, the ceilings' light panels), 2 all over
     * (nukage, lava, slime, blood, fire), 3 a computer's screens and readouts, whose glowing parts are dark
     * blues, greens and reds as much as bright ones. The ceilings' light panels glow, unlike in that pack:
     * Doom Delver puts a light under each (its moody lighting), so the panel is where that light comes from.
     */
    static int glowOf(String n) {
        if (starts(n, "NUKAGE", "LAVA", "SLIME", "BLOOD", "SFALL", "BFALL", "FIRELAV", "FIREBLU", "FIREMAG", "FIREWALL")) return 2;
        if (starts(n, "COMPSTA", "COMPTALL", "COMPWERD", "COMPUTE", "COMPBLUE", "COMPOHSO", "COMP2", "SPACEW", "PLANET1",
                "SW1COMP", "SW2COMP", "SW1CMT", "SW2CMT")) return 3;
        if (starts(n, "COMP", "TEKLITE", "LITE", "EXITSIGN", "SW1", "SW2", "TLITE", "RROCK0", "CEIL1_2", "CEIL1_3",
                "CEIL3_4", "CEIL3_6", "FLAT2", "FLAT17", "FLOOR1_7", "GRNLITE1")) return 1;
        return 0;
    }

    /**
     * Which rules Doom's maps were made by: maps made by older ones are made again (doomStale), as Doom Delver
     * never touches a sheet it has made and so would never ask for that itself. Raise it when the rules change.
     */
    static final int DOOM_MAPS_RULES = 3;
    static final String DOOM_MAPS_STAMP = "data/delverhd-doom-maps.txt";

    private static boolean starts(String n, String... prefixes) {
        for (String p : prefixes) if (n.startsWith(p)) return true;
        return false;
    }

    // ---- The maps for one texture ---------------------------------------------------------------------

    /**
     * Normal and shine for one texture, w across and h up, wrapping round at both. look is what it is made
     * of when known (a Doom texture's name), else null; glow as glowOf; tilt how steep its steepest parts are.
     */
    private static int[][] texture(int[] pixels, int w, int h, Material look, int glow, float tilt, float shinier) {
        int count = w * h;
        float[] light = new float[count], colourful = new float[count], bright = new float[count];
        boolean[] there = new boolean[count], gold = new boolean[count], gap = new boolean[count];
        double lightSum = 0;
        int lit = 0;
        for (int i = 0; i < count; i++) {
            int p = pixels[i];
            float r = (p >> 16 & 255) / 255f, g = (p >> 8 & 255) / 255f, b = (p & 255) / 255f;
            there[i] = (p >>> 24) > 25;
            light[i] = 0.299f * r + 0.587f * g + 0.114f * b;
            float most = Math.max(r, Math.max(g, b)), least = Math.min(r, Math.min(g, b));
            colourful[i] = most <= 0f ? 0f : (most - least) / most;
            bright[i] = most;
            // Gold is Delver's own art's one metal told by its colour. Doom's oranges and yellows are paint and
            // rust (STARTAN's trim, BROWN's stains): a Doom texture is metal only by its name.
            gold[i] = look == null && there[i] && light[i] > 0.5f && colourful[i] > 0.45f && r >= g && g > b && g > r * 0.6f && g < r * 0.92f;
            // Doom Delver fills the holes between a Doom texture's patches with pure black; as height that
            // would be a pit, so it is taken at the texture's middle height instead.
            gap[i] = look != null && there[i] && (p & 0xFFFFFF) == 0;
            if (there[i] && !gap[i]) {
                lightSum += light[i];
                lit++;
            }
        }
        float middle = lit > 0 ? (float) (lightSum / lit) : 0.5f;
        float[] shape = light.clone();
        for (int i = 0; i < count; i++) if (gap[i]) shape[i] = middle;

        int fine = Math.max(1, Math.min(w, h) / 32);
        float[] near = blurred(shape, w, h, fine), mid = blurred(shape, w, h, fine * 2), wide = blurred(shape, w, h, fine * 4);
        float[] height = new float[count];
        for (int i = 0; i < count; i++) height[i] = 0.15f * shape[i] + 0.4f * near[i] + 0.3f * mid[i] + 0.15f * wide[i];
        // A Doom texture's relief is built in blocks the size of a Delver texture's pixels (16 to a tile, so 4
        // of Doom's): Delver's walls stand out because each of their big pixels is a flat step with a sharp
        // edge, where Doom's fine, softly shaded pixels made only gentle ripples, and walls that read as flat.
        // Its colour keeps all its detail; only the shape is blocky.
        int block = look != null ? Math.max(1, Math.min(w, h) / 16) : 1;
        if (block > 1) {
            // From the picture nearly as it is: the blocks themselves do the smoothing, and blurred first their
            // steps would be too small to see.
            for (int i = 0; i < count; i++) height[i] = 0.6f * shape[i] + 0.4f * near[i];
            height = blocks(height, w, h, block);
        }

        float[] across = new float[count], down = new float[count], steep = new float[count];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                across[i] = (height[y * w + (x + 1) % w] - height[y * w + (x + w - 1) % w]) * 0.5f;
                down[i] = (height[((y + 1) % h) * w + x] - height[((y + h - 1) % h) * w + x]) * 0.5f;
                steep[i] = (float) Math.sqrt(across[i] * across[i] + down[i] * down[i]);
            }
        }
        float[] sorted = steep.clone();
        Arrays.sort(sorted);
        // A Doom texture of little contrast (BROWN144, the Hangar's streaky brown) needs its slight shading
        // raised a long way to stand out as the others do; its blocks keep that from raising fine noise.
        float scale = Math.min(tilt / Math.max(sorted[(int) (count * 0.95f)], 1e-4f), look != null ? 20f : 4f);
        if (look == Material.LIQUID) scale *= 0.5f;

        float[] differs = new float[count];
        for (int i = 0; i < count; i++) differs[i] = Math.abs(shape[i] - near[i]);
        float[] busy = blurred(differs, w, h, fine * 2);
        float[] glows = glowing(light, bright, colourful, there, w, h, glow);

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
            int tiltAcross = level(0.5f - across[i] * scale * 0.5f), tiltUp = level(0.5f + down[i] * scale * 0.5f);
            int open = level(1f - 0.3f * clamp((wide[i] - height[i]) * 4f));
            float flat = 1f - clamp(busy[i] * 12f);
            // Strong colour is read as paint or glaze, so smoother; on a Doom texture of stone, wood or what isn't
            // known it is rust, moss or blood, as rough as what is round it.
            float glaze = look == null || look == Material.TECH || look == Material.METAL || look == Material.LIQUID ? 0.25f : 0f;
            float smooth = clamp(0.10f + 0.45f * flat * light[i] + glaze * colourful[i] * light[i]);
            boolean metal = gold[i];
            if (look != null) {
                smooth = clamp(smooth + look.smoother * (0.5f + 0.5f * flat));
                metal = metal || look.metal;
                if (look == Material.LIQUID) smooth = Math.max(smooth, 0.8f);
            }
            smooth = clamp(smooth + shinier * (0.5f + 0.5f * flat));
            if (gold[i]) smooth = Math.max(smooth, 0.65f);
            normals[i] = 0xFF000000 | tiltAcross << 16 | tiltUp << 8 | open;
            int high = Math.max(level(1f - (look != null ? DOOM_DEPTH : 1f) * clamp((top - height[i]) * 3.5f)), 1);
            shines[i] = high << 24 | level(Math.min(smooth, 0.9f)) << 16 | (metal ? 240 : 10) << 8 | level(glows[i]);
        }
        return new int[][] {normals, shines};
    }

    /**
     * Glow per texel: none; where bright texels gather (screens, lamps), spread a texel at half; or all over.
     * Where lights are goes by the brightest of red, green and blue, not luma, so blue lamps and coloured screens count.
     */
    private static float[] glowing(float[] light, float[] value, float[] colourful, boolean[] there, int w, int h, int kind) {
        int count = w * h;
        float[] glow = new float[count];
        if (kind == 0) return glow;
        if (kind == 2) {
            for (int i = 0; i < count; i++) if (there[i]) glow[i] = clamp(0.35f + 0.5f * light[i]);
            return glow;
        }
        boolean[] bright = new boolean[count];
        // A screen's readouts are lit whatever their colour: plain dark blues and greens as much as white.
        boolean screen = kind == 3;
        for (int i = 0; i < count; i++) {
            bright[i] = there[i] && (screen ? (colourful[i] > 0.45f && value[i] > 0.28f) || value[i] > 0.7f
                    : value[i] > 0.55f && (colourful[i] > 0.35f || value[i] > 0.8f));
        }
        float[] kept = new float[count];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (!bright[i]) continue;
                int round = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if ((dx != 0 || dy != 0) && bright[((y + dy + h) % h) * w + (x + dx + w) % w]) round++;
                    }
                }
                if (round >= 2) kept[i] = screen ? clamp(0.45f + value[i]) : clamp((value[i] - 0.45f) * 2f);
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float most = kept[i];
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) most = Math.max(most, kept[((y + dy + h) % h) * w + (x + dx + w) % w] * 0.5f);
                }
                glow[i] = there[i] ? most : 0f;
            }
        }
        return glow;
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private static int level(float value) {
        return Math.round(clamp(value) * 255f);
    }

    /** Each size by size block of a w by h picture's values set to their mean (a block cut by the edge is smaller). */
    private static float[] blocks(float[] values, int w, int h, int size) {
        float[] out = new float[w * h];
        for (int by = 0; by < h; by += size) {
            for (int bx = 0; bx < w; bx += size) {
                float sum = 0f;
                int n = 0;
                for (int y = by; y < Math.min(by + size, h); y++) {
                    for (int x = bx; x < Math.min(bx + size, w); x++) {
                        sum += values[y * w + x];
                        n++;
                    }
                }
                for (int y = by; y < Math.min(by + size, h); y++) {
                    for (int x = bx; x < Math.min(bx + size, w); x++) out[y * w + x] = sum / n;
                }
            }
        }
        return out;
    }

    /** A soft blur of a w by h block of values that wraps round at its edges, as a tiling texture does. */
    private static float[] blurred(float[] values, int w, int h, int radius) {
        float[] once = boxed(values, w, h, radius, true);
        once = boxed(once, w, h, radius, false);
        once = boxed(once, w, h, radius, true);
        return boxed(once, w, h, radius, false);
    }

    private static float[] boxed(float[] values, int w, int h, int radius, boolean alongRows) {
        float[] out = new float[w * h];
        int width = radius * 2 + 1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float sum = 0f;
                for (int k = -radius; k <= radius; k++) {
                    sum += alongRows ? values[y * w + ((x + k) % w + w) % w] : values[(((y + k) % h + h) % h) * w + x];
                }
                out[y * w + x] = sum / width;
            }
        }
        return out;
    }
}
