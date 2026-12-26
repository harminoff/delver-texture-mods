package mcpack2delver;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/**
 * Turns a Minecraft Java Edition resource pack into a Delver mod that repaints the game's walls, floors
 * and ceilings.
 *
 * Delver draws every wall, floor and ceiling from a few sheets of equal cells, and a level names a cell
 * by sheet and number. A mod that has a file at the same path as one of the game's replaces it. So the
 * mod written here is nothing but those sheets, with the cells listed in mapping.txt redrawn from the
 * pack's block textures; every level, made by hand or generated, then shows the pack with no change to it.
 */
public final class Main {
    /** Delver's own cells are 32 pixels a side. */
    private static final int DELVER_CELL = 32;
    /**
     * The game lays a wall sheet out as one row, as wide as its cell count rounded up to a power of two
     * times the cell. The biggest sheet has 64 cells, so 128 pixels makes a row 8192 wide, which every
     * graphics card of the last decade takes.
     */
    private static final int SAFE_CELL = 128;
    private static final int MAX_CELL = 256;
    /**
     * The game takes a sprite to be the box round every pixel whose alpha is over this, and draws that box
     * as big as its share of the cell. So a picture is measured here by the same pixels: a faint fringe the
     * game counts makes the thing bigger in the level, whether or not anyone can see it.
     */
    static final int SEEN = 10;
    /**
     * Goes up whenever pictures come out a different size, in a different place or from a different texture
     * than before. It is written in the report, so Delver HD's window can say which packs are worth converting
     * again.
     *   1 (no line in the report)  plants and items as big as Minecraft draws them, later fitted to Delver's.
     *   2  an item is no longer than Delver's whichever way it lies; pots are fitted; a fit is exact.
     *   3  a texture made for a pack's own 3D model is passed over (see Model).
     */
    public static final int VERSION = 3;
    /** How a report says which converter made it. */
    private static final String VERSION_LINE = "Converter version ";

    /** Told how far a conversion is, from 0 to 1, and what is being done. Delver HD's own window shows it; by hand nothing is said. */
    public static java.util.function.BiConsumer<Double, String> progress = (part, doing) -> { };

    public static void main(String[] args) {
        try {
            System.exit(run(args));
        } catch (IOException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(1);
        }
    }

    /** The whole tool, returning what a command line would report: 0 for done. Also called by Delver HD (PackWork). */
    public static int run(String[] args) throws IOException {
        List<File> sources = new ArrayList<File>();
        File game = new File("C:\\Program Files (x86)\\Steam\\steamapps\\common\\Delver");
        File out = null;
        File mapFile = null;
        String name = null;
        int size = 0;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.equals("--game") || arg.equals("--out") || arg.equals("--name") || arg.equals("--size") || arg.equals("--map")) {
                if (++i >= args.length) {
                    throw new IOException(arg + " needs a value");
                }
                if (arg.equals("--game")) {
                    game = new File(args[i]);
                } else if (arg.equals("--out")) {
                    out = new File(args[i]);
                } else if (arg.equals("--name")) {
                    name = args[i];
                } else if (arg.equals("--map")) {
                    mapFile = new File(args[i]);
                } else {
                    try {
                        size = Integer.parseInt(args[i]);
                    } catch (NumberFormatException e) {
                        size = -1;
                    }
                    if (size < DELVER_CELL || size > MAX_CELL) {
                        throw new IOException("--size must be from " + DELVER_CELL + " to " + MAX_CELL);
                    }
                }
            } else if (arg.startsWith("--")) {
                throw new IOException("unknown option " + arg);
            } else {
                sources.add(new File(arg));
            }
        }
        if (sources.isEmpty()) {
            System.out.println("Usage: mcpack2delver <pack> [<fallback pack> ...] [--out <folder>] [--name <mod name>]");
            System.out.println("                     [--game <Delver folder>] [--size <pixels>] [--map <mapping.txt>]");
            System.out.println();
            System.out.println("A pack is a Minecraft Java Edition resource pack: a .zip, a folder, or a game .jar.");
            System.out.println("A texture the first pack lacks is taken from the next one, as Minecraft itself does.");
            System.out.println("The mod is written to <out>/<mod name>; copy or write it into <Delver>/mods.");
            return 2;
        }
        File delverJar = new File(game, "delver.jar");
        if (!delverJar.isFile()) {
            throw new IOException("delver.jar not found in " + game + " (pass --game <Delver folder>)");
        }
        if (name == null) {
            name = "MC-" + sources.get(0).getName().replaceFirst("\\.(zip|jar)$", "");
        }
        // The game takes each class name from the first "java" in a file's path, so a mod folder can't hold the word.
        name = name.replaceAll("[^A-Za-z0-9 ._-]", "").replaceAll("(?i)java", "").replaceAll(" +", " ").trim();
        if (name.isEmpty()) {
            throw new IOException("the mod name has no usable characters (pass --name)");
        }
        File modDir = new File(out == null ? new File("out") : out, name);

        Mapping mapping;
        InputStream mapIn = mapFile != null ? new FileInputStream(mapFile) : Main.class.getResourceAsStream("mapping.txt");
        if (mapIn == null) {
            throw new IOException("mapping.txt is missing from the tool");
        }
        try {
            mapping = Mapping.read(mapIn, mapFile != null ? mapFile.getName() : "mapping.txt");
        } finally {
            mapIn.close();
        }

        List<Pack> packs = new ArrayList<Pack>();
        ZipFile delver = null;
        try {
            for (File source : sources) {
                if (!source.exists()) {
                    throw new IOException("no such pack: " + source);
                }
                Pack pack;
                try {
                    pack = new Pack(source);
                } catch (IOException e) {
                    throw new IOException(source.getName() + " is not a zip file or a folder: " + e.getMessage());
                }
                packs.add(pack);
                if (!pack.looksLikeJavaPack()) {
                    throw new IOException(source.getName() + (pack.looksLikeBedrockPack()
                            ? " is a Bedrock Edition pack; only Java Edition packs can be read"
                            : " has no assets/minecraft/textures folder, so it isn't a Java Edition resource pack"));
                }
            }
            delver = new ZipFile(delverJar);
            return convert(mapping, packs, delver, modDir, size);
        } finally {
            for (Pack pack : packs) {
                pack.close();
            }
            if (delver != null) {
                delver.close();
            }
        }
    }

    private static int convert(Mapping mapping, List<Pack> packs, ZipFile delver, File modDir, int size) throws IOException {
        progress.accept(0.0, "Reading the pack");
        // The pack's resolution is the commonest width among the textures the table asks for.
        Map<Integer, Integer> widths = new HashMap<Integer, Integer>();
        for (Mapping.Sheet sheet : mapping.sheets) {
            for (List<Mapping.Layer> layers : sheet.cells.values()) {
                Found found = find(layers.get(0), sheet, mapping, packs, null);
                if (found != null && found.image != null) {
                    Integer count = widths.get(found.image.getWidth());
                    widths.put(found.image.getWidth(), count == null ? 1 : count + 1);
                }
            }
        }
        if (widths.isEmpty()) {
            throw new IOException("the pack has none of the block textures the table asks for; nothing was written");
        }
        int resolution = 0;
        for (Map.Entry<Integer, Integer> e : widths.entrySet()) {
            if (resolution == 0 || e.getValue() > widths.get(resolution)) {
                resolution = e.getKey();
            }
        }
        // Never go under Delver's own cell, so that the cells that keep Delver's picture lose nothing.
        int cell = size > 0 ? size : Math.min(SAFE_CELL, Math.max(DELVER_CELL, resolution));
        System.out.println("Pack resolution " + resolution + ", cells of " + cell + " pixels");
        if (size == 0 && resolution > SAFE_CELL) {
            System.out.println("  (scaled down to " + SAFE_CELL + ": a bigger cell makes a sheet too wide for some graphics cards; --size overrides)");
        }

        List<String> report = new ArrayList<String>();
        // Every texture some pack had but that was passed over as no picture of its thing, and why: see Model.
        Map<String, String> passedOver = new java.util.LinkedHashMap<String, String>();
        int drawn = 0, partial = 0, kept = 0, mapped = 0, sheetsDone = 0;
        for (Mapping.Sheet sheet : mapping.sheets) {
            progress.accept(0.05 + 0.95 * sheetsDone++ / mapping.sheets.size(), "Drawing " + sheet.path);
            ZipEntry entry = delver.getEntry(sheet.path);
            if (entry == null) {
                throw new IOException("delver.jar has no " + sheet.path);
            }
            BufferedImage base = ImageIO.read(new ByteArrayInputStream(Pack.readAll(delver.getInputStream(entry))));
            int columns = sheet.columns;
            if (base == null || base.getWidth() != columns * DELVER_CELL || base.getHeight() % DELVER_CELL != 0) {
                throw new IOException(sheet.path + " in delver.jar isn't the sheet this tool expects (a different game version?)");
            }
            int rows = base.getHeight() / DELVER_CELL;
            BufferedImage result = scale(base, columns * cell, rows * cell);
            // Beside a sheet of walls go two more, for packs that say how each surface is shaped and how
            // it shines (see maps below). A cell with no such maps is left marked as having none.
            BufferedImage normals = new BufferedImage(columns * cell, rows * cell, BufferedImage.TYPE_INT_ARGB);
            BufferedImage shines = new BufferedImage(columns * cell, rows * cell, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < rows * cell; y++) {
                for (int x = 0; x < columns * cell; x++) {
                    normals.setRGB(x, y, 0x008080FF);
                    shines.setRGB(x, y, 0xFF000000);
                }
            }
            int sheetMapped = 0;
            // The frames of an animation (a torch's flame) share one size, from the frame with most room:
            // Delver's frames differ by a pixel or two, and fitting each alone would make the picture pulse.
            // Frames are cells in a row with the same picture; the same picture elsewhere is another thing.
            Map<Integer, String> run = new HashMap<Integer, String>();
            Map<String, Double> frameFit = new HashMap<String, Double>();
            String runKey = null, runName = null;
            int last = -2;
            for (Map.Entry<Integer, List<Mapping.Layer>> e : sheet.cells.entrySet()) {
                Mapping.Layer layer = e.getValue().get(0);
                int index = e.getKey();
                Found found = layer.fitFrames && index < columns * rows ? find(layer, sheet, mapping, packs, null) : null;
                if (found == null) {
                    last = -2;
                    continue;
                }
                if (index != last + 1 || !found.name.equals(runName)) {
                    runKey = found.name + "@" + index;
                    runName = found.name;
                }
                last = index;
                run.put(index, runKey);
                double f = fitting(base, index % columns * DELVER_CELL, index / columns * DELVER_CELL, prepare(found, layer, mapping, cell), cell, !sheet.sprites);
                Double before = frameFit.get(runKey);
                frameFit.put(runKey, before == null ? f : Math.max(before, f));
            }
            report.add("");
            report.add(sheet.path);
            for (Map.Entry<Integer, List<Mapping.Layer>> e : sheet.cells.entrySet()) {
                int index = e.getKey();
                if (index >= columns * rows) {
                    throw new IOException(sheet.path + " has no cell " + index);
                }
                int cx = index % columns, cy = index / columns;
                int[] shift = null;
                double fit = 1;
                boolean first = true;
                StringBuilder line = new StringBuilder(String.format("  %2d  ", index));
                int[] pixels = null;
                int[][] cellMaps = null;
                boolean missedUpper = false;
                Map<String, String> passed = new java.util.LinkedHashMap<String, String>();
                for (Mapping.Layer layer : e.getValue()) {
                    Found found = find(layer, sheet, mapping, packs, passed);
                    if (found == null) {
                        if (pixels == null) {
                            break;
                        }
                        missedUpper = true;
                        line.append(" + (no ").append(layer.blocks.get(0)).append(')');
                        continue;
                    }
                    int[] picture = prepare(found, layer, mapping, cell);
                    if (first && layer.fit) {
                        fit = layer.fitFrames && run.containsKey(index) ? frameFit.get(run.get(index))
                                : fitting(base, cx * DELVER_CELL, cy * DELVER_CELL, picture, cell, !sheet.sprites);
                    }
                    first = false;
                    if (sheet.sprites) {
                        picture = shrunk(picture, fit, cell);
                        if (shift == null) {
                            shift = placement(base, cx * DELVER_CELL, cy * DELVER_CELL, picture, cell);
                        }
                        picture = moved(picture, shift[0], shift[1], cell);
                    } else if (fit < 1 && layer.mode == Mapping.Mode.OVER) {
                        // An item too big for the space Delver's took is made smaller and centred where Delver's was.
                        picture = shrunk(picture, fit, cell);
                        if (shift == null) {
                            shift = centring(base, cx * DELVER_CELL, cy * DELVER_CELL, picture, cell);
                        }
                        picture = moved(picture, shift[0], shift[1], cell);
                    }
                    if (pixels == null) {
                        pixels = picture;
                        line.append(found.name);
                        if (fit < 1) {
                            line.append(String.format(" (shrunk to %d%%, to fit Delver's)", Math.round(fit * 100)));
                        }
                        if (!sheet.sprites) {
                            cellMaps = maps(found, layer, cell);
                        }
                    } else {
                        overlay(pixels, picture, layer.mode, cell);
                        line.append(" + ").append(found.name).append(':').append(layer.mode.name().toLowerCase());
                    }
                }
                passedOver.putAll(passed);
                // Why is said once, at the top of the report; a cell names the texture and its pack.
                String aside = passed.isEmpty() ? "" : "  [passed over: " + String.join(", ", passed.keySet()) + "]";
                if (pixels == null) {
                    kept++;
                    report.add(line + "kept Delver's (" + (passed.isEmpty() ? "the pack has no " : "no pack has a picture of ")
                            + e.getValue().get(0).blocks + ")" + aside);
                    continue;
                }
                // A cell Delver draws solid must stay solid, or the level shows through it.
                if (opaque(base, cx * DELVER_CELL, cy * DELVER_CELL)) {
                    fill(pixels);
                }
                result.setRGB(cx * cell, cy * cell, cell, cell, pixels, 0, cell);
                if (cellMaps != null) {
                    normals.setRGB(cx * cell, cy * cell, cell, cell, cellMaps[0], 0, cell);
                    shines.setRGB(cx * cell, cy * cell, cell, cell, cellMaps[1], 0, cell);
                    sheetMapped++;
                    mapped++;
                    line.append("  [normal and shine maps]");
                }
                if (missedUpper) {
                    partial++;
                } else {
                    drawn++;
                }
                report.add(line + aside);
            }
            File file = new File(modDir, sheet.path);
            File parent = file.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("can't create " + parent);
            }
            ImageIO.write(result, "png", file);
            if (sheetMapped > 0) {
                String stem = file.getName().substring(0, file.getName().length() - 4);
                ImageIO.write(normals, "png", new File(parent, stem + "_n.png"));
                ImageIO.write(shines, "png", new File(parent, stem + "_s.png"));
            }
        }

        String summary = drawn + " cells redrawn, " + partial + " redrawn without one of their details, " + kept
                + " kept as Delver's because the pack lacks the block";
        String mapSummary = mapped == 0
                ? "The pack has no normal and shine maps for these blocks; Delver HD will work relief and shine out from the pictures."
                : mapped + " cells have the pack's normal and shine maps, which Delver HD uses with its code half running.";
        List<String> passSummary = new ArrayList<String>();
        if (!passedOver.isEmpty()) {
            passSummary.add(passedOver.size() + (passedOver.size() == 1 ? " texture was" : " textures were")
                    + " passed over as no picture of the thing, and the next choice used:");
            for (Map.Entry<String, String> e : passedOver.entrySet()) {
                passSummary.add("  " + e.getKey() + ": " + e.getValue());
            }
        }
        PrintWriter writer = new PrintWriter(new File(modDir, "mcpack2delver-report.txt"), "UTF-8");
        try {
            writer.println("Made by mcpack2delver from: " + labels(packs));
            writer.println(VERSION_LINE + VERSION);
            writer.println("Pack resolution " + resolution + ", cells of " + cell + " pixels");
            writer.println(summary);
            writer.println(mapSummary);
            for (String line : passSummary) {
                writer.println(line);
            }
            writer.println("Cells that aren't listed keep Delver's picture by design.");
            for (String line : report) {
                writer.println(line);
            }
        } finally {
            writer.close();
        }
        System.out.println(summary);
        System.out.println(mapSummary);
        for (String line : passSummary) {
            System.out.println(line);
        }
        System.out.println("Wrote " + modDir.getAbsolutePath());
        return 0;
    }

    /**
     * The version of the converter that made the mod in a folder: 1 for one made before reports said, 0 if
     * the folder holds no report. A pack made by a version under {@link #VERSION} has some things too big
     * or drawn from the wrong texture.
     */
    public static int versionOf(File modDir) {
        File report = new File(modDir, "mcpack2delver-report.txt");
        if (!report.isFile()) {
            return 0;
        }
        try {
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new FileInputStream(report), java.nio.charset.StandardCharsets.UTF_8));
            try {
                // It is among the first few lines; the cells come after a blank one.
                for (String line; (line = reader.readLine()) != null && !line.isEmpty();) {
                    if (line.startsWith(VERSION_LINE)) {
                        return Integer.parseInt(line.substring(VERSION_LINE.length()).trim());
                    }
                }
            } finally {
                reader.close();
            }
        } catch (IOException | NumberFormatException unreadable) {
            // Counts as made before reports said.
        }
        return 1;
    }

    private static String labels(List<Pack> packs) {
        StringBuilder text = new StringBuilder();
        for (Pack pack : packs) {
            text.append(text.length() == 0 ? "" : ", ").append(pack.label);
        }
        return text.toString();
    }

    /** What a layer resolved to: a block's texture, or a plain colour when {@link #image} is null. */
    private static final class Found {
        String name;
        BufferedImage image;
        int colour;
        /** The pack the texture came from, which is where its normal and shine maps are looked for. */
        Pack pack;
    }

    /**
     * What a layer is drawn from: the first of its blocks that some pack has, looking in the packs in order.
     * For a thing that stands in the world and for an item, the texture must also be a picture of the thing.
     * Where a pack's own 3D model shows that it isn't (see Model), the texture is passed over like a missing
     * one, and noted in {@code passed} if that is given, as "ladder of Some pack.zip" and why. Walls and
     * floors take any texture: theirs are plain surfaces, and a model that borrows a patch of one doesn't
     * make it less so.
     */
    private static Found find(Mapping.Layer layer, Mapping.Sheet sheet, Mapping mapping, List<Pack> packs, Map<String, String> passed)
            throws IOException {
        for (String block : layer.blocks) {
            Found found = new Found();
            found.name = block;
            if (block.startsWith("#")) {
                found.colour = Mapping.parseColour(block, "");
                return found;
            }
            for (Pack pack : packs) {
                BufferedImage image = pack.texture(block, mapping.oldNames.get(block));
                if (image == null) {
                    continue;
                }
                String why = sheet.sprites || block.startsWith("item/") ? pack.misfit(block) : null;
                if (why != null) {
                    if (passed != null) {
                        passed.put(block + " of " + pack.label, why);
                    }
                    continue;
                }
                found.image = image;
                found.pack = pack;
                return found;
            }
        }
        return null;
    }

    /**
     * A block's normal and shine maps as two cells of pixels, or null if its pack has none. Packs that
     * follow the LabPBR standard keep them beside the texture as name_n.png and name_s.png:
     *   _n  red and green: which way the surface tilts, across and up; blue: how open it is to light.
     *   _s  red: smoothness; green: how mirror-like (230 and over is metal); alpha under 255: glow.
     * They are written out for Delver HD as:
     *   normal sheet  red, green: tilt; blue: openness; alpha 255 (alpha 0 marks a cell with no maps).
     *   shine sheet   red: smoothness; green: mirror-likeness; blue: glow; alpha: depth (255 at the surface).
     * Nothing is blended between pixels: a tilt averaged with its neighbour's is a different tilt.
     */
    private static int[][] maps(Found found, Mapping.Layer layer, int cell) {
        if (found.image == null || found.pack == null) {
            return null;
        }
        BufferedImage normal = found.pack.texture(found.name + "_n", null);
        BufferedImage shine = found.pack.texture(found.name + "_s", null);
        if (normal == null || shine == null) {
            return null;
        }
        int[] normals = new int[cell * cell], shines = new int[cell * cell];
        int normalSide = Math.min(normal.getWidth(), normal.getHeight()), shineSide = Math.min(shine.getWidth(), shine.getHeight());
        for (int y = 0; y < cell; y++) {
            for (int x = 0; x < cell; x++) {
                int from = layer.flip ? cell - 1 - x : x;
                int n = normal.getRGB(from * normalSide / cell, y * normalSide / cell);
                int s = shine.getRGB(from * shineSide / cell, y * shineSide / cell);
                int tiltAcross = n >> 16 & 255, tiltDown = n >> 8 & 255, open = n & 255;
                // A picture turned left to right tilts the other way across.
                if (layer.flip) {
                    tiltAcross = 255 - tiltAcross;
                }
                // Some packs leave these maps empty (all zero) where they have nothing to say.
                if (tiltAcross == 0 && tiltDown == 0) {
                    tiltAcross = 128;
                    tiltDown = 128;
                    open = 255;
                }
                int glow = (s >>> 24) < 255 ? s >>> 24 : 0;
                normals[y * cell + x] = 0xFF000000 | tiltAcross << 16 | tiltDown << 8 | open;
                // The pack keeps depth in its normal map's alpha: 255 at the surface, less further in.
                int high = Math.max(n >>> 24, 1);
                shines[y * cell + x] = high << 24 | (s >> 16 & 255) << 16 | (s >> 8 & 255) << 8 | glow;
            }
        }
        return new int[][] {normals, shines};
    }

    /** A layer's picture as one cell of ARGB pixels: first animation frame, scaled, tinted. */
    private static int[] prepare(Found found, Mapping.Layer layer, Mapping mapping, int cell) {
        int[] pixels = new int[cell * cell];
        if (found.image == null) {
            java.util.Arrays.fill(pixels, 0xFF000000 | found.colour);
            return pixels;
        }
        // An animated texture is its frames stacked top to bottom; the first one is used.
        int side = Math.min(found.image.getWidth(), found.image.getHeight());
        BufferedImage frame = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = frame.createGraphics();
        g.drawImage(found.image, 0, 0, null);
        g.dispose();
        scale(frame, cell, cell).getRGB(0, 0, cell, cell, pixels, 0, cell);
        if (layer.flip) {
            for (int y = 0; y < cell; y++) {
                for (int x = 0; x < cell / 2; x++) {
                    int a = y * cell + x, b = y * cell + cell - 1 - x, swap = pixels[a];
                    pixels[a] = pixels[b];
                    pixels[b] = swap;
                }
            }
        }
        if (layer.tint != null && grey(pixels)) {
            int tint = mapping.tints.get(layer.tint);
            int tr = tint >> 16 & 255, tg = tint >> 8 & 255, tb = tint & 255;
            for (int i = 0; i < pixels.length; i++) {
                int p = pixels[i];
                pixels[i] = (p & 0xFF000000) | ((p >> 16 & 255) * tr / 255) << 16 | ((p >> 8 & 255) * tg / 255) << 8 | (p & 255) * tb / 255;
            }
        }
        return pixels;
    }

    /** The box round what the game sees in a cell of pixels, as {x0, y0, x1, y1} (the last two outside it), or null. */
    private static int[] box(int[] pixels, int cell) {
        int x0 = cell, y0 = cell, x1 = 0, y1 = 0;
        for (int y = 0; y < cell; y++) {
            for (int x = 0; x < cell; x++) {
                if ((pixels[y * cell + x] >>> 24) > SEEN) {
                    x0 = Math.min(x0, x);
                    y0 = Math.min(y0, y);
                    x1 = Math.max(x1, x + 1);
                    y1 = Math.max(y1, y + 1);
                }
            }
        }
        return x1 == 0 ? null : new int[] { x0, y0, x1, y1 };
    }

    /**
     * How far to move a picture so that it sits where Delver's did in its cell: centred on it, and on the
     * floor if Delver's stood on the floor, or against the ceiling if Delver's hung from it. A torch, a tuft
     * of grass or a root keeps Minecraft's own size but ends up where the level expects it.
     */
    private static int[] placement(BufferedImage sheet, int x, int y, int[] picture, int cell) {
        int[] old = new int[DELVER_CELL * DELVER_CELL];
        sheet.getRGB(x, y, DELVER_CELL, DELVER_CELL, old, 0, DELVER_CELL);
        int[] was = box(old, DELVER_CELL), is = box(picture, cell);
        if (was == null || is == null) {
            return new int[] { 0, 0 };
        }
        // What touches the top of its cell and ends well above the floor hangs; a torch whose sparks reach the top still stands.
        boolean hangs = was[1] == 0 && was[3] < DELVER_CELL * 3 / 4;
        // Centre on the end that is fixed (a torch's stem, a root's top), so the frames of an animation
        // whose other end moves all land in the same place.
        int rows = Math.max(1, (was[3] - was[1]) / 4), from = hangs ? was[1] : was[3] - rows;
        int left = DELVER_CELL, right = 0;
        for (int j = from; j < from + rows; j++) {
            for (int i = 0; i < DELVER_CELL; i++) {
                if ((old[j * DELVER_CELL + i] >>> 24) > SEEN) {
                    left = Math.min(left, i);
                    right = Math.max(right, i + 1);
                }
            }
        }
        if (right == 0) {
            left = was[0];
            right = was[2];
        }
        int dx = (left + right) * cell / DELVER_CELL / 2 - (is[0] + is[2]) / 2;
        int dy = hangs ? was[1] * cell / DELVER_CELL - is[1] : was[3] * cell / DELVER_CELL - is[3];
        // Keep all of it inside the cell where it fits.
        dx = Math.max(-is[0], Math.min(cell - is[2], dx));
        dy = Math.max(-is[1], Math.min(cell - is[3], dy));
        return new int[] { dx, dy };
    }

    /**
     * How much a picture must shrink to fit the space Delver's own picture took in its cell: a tuft of
     * Minecraft grass is most of a block tall, where Delver's is a small clump that levels are laid out
     * for (and some draw larger). 1 when it already fits; a picture is never made bigger.
     * An item may point another way than Delver's does, so the sides of the box round it say little: Minecraft's
     * arrow lies across the cell from corner to corner and Delver's from side to side, the boxes round them
     * are as wide, and the arrow in one is nearly half as long again. So an item must fit by the longer side
     * of its box, and also be no longer than Delver's whichever way it lies (see lengths).
     */
    private static double fitting(BufferedImage sheet, int x, int y, int[] picture, int cell, boolean item) {
        int[] old = new int[DELVER_CELL * DELVER_CELL];
        sheet.getRGB(x, y, DELVER_CELL, DELVER_CELL, old, 0, DELVER_CELL);
        int[] was = box(old, DELVER_CELL), is = box(picture, cell);
        if (was == null || is == null) {
            return 1;
        }
        double up = (double) cell / DELVER_CELL;
        double wide = (was[2] - was[0]) * up, tall = (was[3] - was[1]) * up, side = Math.max(wide, tall);
        double[] room = lengths(old, DELVER_CELL);
        room[0] *= up;
        room[1] *= up;
        double factor = item ? Math.min(side / Math.max(is[2] - is[0], is[3] - is[1]), longer(room, lengths(picture, cell)))
                : Math.min(wide / (is[2] - is[0]), tall / (is[3] - is[1]));
        factor = Math.min(1, factor);
        // Making a picture smaller smooths it, and the faint edge that leaves can still count with the game.
        // So what comes out is measured, and made a pixel smaller for as long as it is over by half a pixel.
        while (factor < 1 && factor * cell > 2) {
            int[] small = shrunk(picture, factor, cell);
            int[] now = box(small, cell);
            if (now == null) {
                break;
            }
            double[] over = { room[0] + 0.5, room[1] + 0.5 };
            if (item ? Math.max(now[2] - now[0], now[3] - now[1]) <= side + 0.5 && longer(over, lengths(small, cell)) >= 1
                    : now[2] - now[0] <= wide + 0.5 && now[3] - now[1] <= tall + 0.5) {
                break;
            }
            factor -= 1.0 / cell;
        }
        return factor;
    }

    /**
     * How much room one picture's lengths leave for another's: 1 or more when the other is no longer, less
     * when it is. Each way of measuring is fooled by some shape (see lengths), so the other picture counts
     * as longer only where both ways say so, and then by the lesser of the two.
     */
    private static double longer(double[] room, double[] lengths) {
        return Math.max(room[0] / lengths[0], room[1] / lengths[1]);
    }

    /**
     * How long what the game sees in a cell of pixels is, whichever way it lies, measured two ways:
     *   [0]  the distance between the two pixels of it that are furthest apart. Right for a sword, whose
     *        guard is no part of its length; too much for a breastplate that fills the corners of its cell,
     *        which this takes to be as long as the cell's diagonal.
     *   [1]  the longer side of the smallest rectangle, turned any way, that holds all of it. Right for the
     *        breastplate; too little for a short sword with a wide guard, which fits a square better than
     *        it fits a rectangle laid along its blade.
     * Both are right for what is long and thin, an arrow or a bone. An empty cell is {1, 1}.
     */
    private static double[] lengths(int[] pixels, int cell) {
        // What reaches furthest any way is the first or the last pixel of its row.
        int[] xs = new int[cell * 2], ys = new int[cell * 2];
        int count = 0;
        for (int y = 0; y < cell; y++) {
            int first = -1, last = -1;
            for (int x = 0; x < cell; x++) {
                if ((pixels[y * cell + x] >>> 24) > SEEN) {
                    if (first < 0) {
                        first = x;
                    }
                    last = x;
                }
            }
            if (first >= 0) {
                xs[count] = first;
                ys[count++] = y;
                xs[count] = last;
                ys[count++] = y;
            }
        }
        if (count == 0) {
            return new double[] { 1, 1 };
        }
        double apart = 0;
        for (int a = 0; a < count; a++) {
            for (int b = a; b < count; b++) {
                // Each pixel counted whole.
                apart = Math.max(apart, Math.hypot(Math.abs(xs[a] - xs[b]) + 1, Math.abs(ys[a] - ys[b]) + 1));
            }
        }
        double least = Double.MAX_VALUE, held = 0;
        for (int degrees = 0; degrees < 90; degrees++) {
            double c = Math.cos(Math.toRadians(degrees)), s = Math.sin(Math.toRadians(degrees));
            double low = Double.MAX_VALUE, high = -Double.MAX_VALUE, left = Double.MAX_VALUE, right = -Double.MAX_VALUE;
            for (int i = 0; i < count; i++) {
                double along = xs[i] * c + ys[i] * s, across = ys[i] * c - xs[i] * s;
                low = Math.min(low, along);
                high = Math.max(high, along);
                left = Math.min(left, across);
                right = Math.max(right, across);
            }
            // Each pixel counted whole: a square that, turned, reaches further from its middle.
            double a = high - low + c + s, b = right - left + c + s;
            if (a * b < least) {
                least = a * b;
                held = Math.max(a, b);
            }
        }
        return new double[] { apart, held };
    }

    /** How far to move a picture so that its middle is where the middle of Delver's was. */
    private static int[] centring(BufferedImage sheet, int x, int y, int[] picture, int cell) {
        int[] old = new int[DELVER_CELL * DELVER_CELL];
        sheet.getRGB(x, y, DELVER_CELL, DELVER_CELL, old, 0, DELVER_CELL);
        int[] was = box(old, DELVER_CELL), is = box(picture, cell);
        if (was == null || is == null) {
            return new int[] { 0, 0 };
        }
        int dx = (was[0] + was[2]) * cell / DELVER_CELL / 2 - (is[0] + is[2]) / 2;
        int dy = (was[1] + was[3]) * cell / DELVER_CELL / 2 - (is[1] + is[3]) / 2;
        dx = Math.max(-is[0], Math.min(cell - is[2], dx));
        dy = Math.max(-is[1], Math.min(cell - is[3], dy));
        return new int[] { dx, dy };
    }

    /** A cell's picture made smaller by a factor, in the top left of the cell; placement then moves it. */
    private static int[] shrunk(int[] pixels, double factor, int cell) {
        if (factor >= 1) {
            return pixels;
        }
        BufferedImage whole = new BufferedImage(cell, cell, BufferedImage.TYPE_INT_ARGB);
        whole.setRGB(0, 0, cell, cell, pixels, 0, cell);
        int size = Math.max(1, (int) Math.round(cell * factor));
        int[] small = new int[size * size];
        scale(whole, size, size).getRGB(0, 0, size, size, small, 0, size);
        int[] result = new int[cell * cell];
        for (int j = 0; j < size; j++) {
            System.arraycopy(small, j * size, result, j * cell, size);
        }
        return result;
    }

    private static int[] moved(int[] pixels, int dx, int dy, int cell) {
        if (dx == 0 && dy == 0) {
            return pixels;
        }
        int[] result = new int[pixels.length];
        for (int y = 0; y < cell; y++) {
            for (int x = 0; x < cell; x++) {
                int fromX = x - dx, fromY = y - dy;
                if (fromX >= 0 && fromX < cell && fromY >= 0 && fromY < cell) {
                    result[y * cell + x] = pixels[fromY * cell + fromX];
                }
            }
        }
        return result;
    }

    /**
     * True when a picture has little colour for its brightness, as the textures Minecraft tints in game do.
     * Some packs give those a faint cast of the colour they will be tinted (a grey-green grass), which
     * Minecraft tints all the same; a texture a pack has fully coloured itself is well above this.
     */
    private static boolean grey(int[] pixels) {
        long spread = 0, bright = 0;
        for (int p : pixels) {
            if ((p >>> 24) < 16) {
                continue;
            }
            int r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255;
            int most = Math.max(r, Math.max(g, b));
            spread += most - Math.min(r, Math.min(g, b));
            bright += most;
        }
        return bright > 0 && spread < 0.3 * bright;
    }

    /** Draws the part of {@code over} that {@code mode} names onto {@code under}. */
    private static void overlay(int[] under, int[] over, Mapping.Mode mode, int cell) {
        if (mode == Mapping.Mode.INSET) {
            BufferedImage whole = new BufferedImage(cell, cell, BufferedImage.TYPE_INT_ARGB);
            whole.setRGB(0, 0, cell, cell, over, 0, cell);
            int half = cell / 2;
            int[] small = new int[half * half];
            scale(whole, half, half).getRGB(0, 0, half, half, small, 0, half);
            for (int y = 0; y < half; y++) {
                for (int x = 0; x < half; x++) {
                    int at = (y + cell / 4) * cell + x + cell / 4;
                    under[at] = blend(under[at], small[y * half + x]);
                }
            }
            return;
        }
        int x0 = 0, x1 = cell, y0 = 0, y1 = cell;
        switch (mode) {
            case POST: x0 = cell * 3 / 8; x1 = cell * 5 / 8; break;
            case TOP: y1 = cell * 3 / 8; break;
            case CAP: y1 = cell / 4; break;
            case LEFT: x1 = cell / 2; break;
            case RIGHT: x0 = cell / 2; break;
            default: break;
        }
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                under[y * cell + x] = blend(under[y * cell + x], over[y * cell + x]);
            }
        }
    }

    private static int blend(int under, int over) {
        int a = over >>> 24;
        if (a == 255) {
            return over;
        }
        if (a == 0) {
            return under;
        }
        int ua = under >>> 24;
        int outA = a + ua * (255 - a) / 255;
        if (outA == 0) {
            return 0;
        }
        int result = outA << 24;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int o = over >> shift & 255, u = under >> shift & 255;
            result |= Math.min(255, (o * a + u * ua * (255 - a) / 255) / outA) << shift;
        }
        return result;
    }

    private static boolean opaque(BufferedImage sheet, int x, int y) {
        for (int j = 0; j < DELVER_CELL; j++) {
            for (int i = 0; i < DELVER_CELL; i++) {
                if ((sheet.getRGB(x + i, y + j) >>> 24) != 255) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Makes a cell solid: what shows through goes over a darker shade of the cell's own colour. */
    private static void fill(int[] pixels) {
        long r = 0, g = 0, b = 0, weight = 0;
        for (int p : pixels) {
            int a = p >>> 24;
            r += (p >> 16 & 255) * a;
            g += (p >> 8 & 255) * a;
            b += (p & 255) * a;
            weight += a;
        }
        int back = weight == 0 ? 0xFF000000 : 0xFF000000 | (int) (r / weight / 2) << 16 | (int) (g / weight / 2) << 8 | (int) (b / weight / 2);
        for (int i = 0; i < pixels.length; i++) {
            if ((pixels[i] >>> 24) != 255) {
                pixels[i] = blend(back, pixels[i]);
            }
        }
    }

    /** Pixel art scaled by a whole number keeps its hard pixels; anything else is smoothed. */
    private static BufferedImage scale(BufferedImage image, int width, int height) {
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = scaled.createGraphics();
        boolean whole = width % image.getWidth() == 0 && height % image.getHeight() == 0;
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                whole ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, 0, 0, width, height, null);
        g.dispose();
        return scaled;
    }
}
