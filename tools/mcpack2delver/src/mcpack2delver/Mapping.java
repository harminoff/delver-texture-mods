package mcpack2delver;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The table of which Minecraft block goes in which Delver cell. The format is described in mapping.txt. */
final class Mapping {
    enum Mode { OVER, INSET, POST, TOP, CAP, LEFT, RIGHT }

    /** One picture drawn into a cell: the first block of {@link #blocks} that the pack has. */
    static final class Layer {
        final List<String> blocks = new ArrayList<String>();
        String tint;
        Mode mode = Mode.OVER;
        boolean flip;
        /** On a sprites sheet: shrunk, if need be, to fit the space Delver's own picture took in the cell. */
        boolean fit;
        /** As fit, with one size for every cell of the sheet with this picture: the frames of an animation. */
        boolean fitFrames;
    }

    /** A sheet of Delver's, by its path in delver.jar, and the cells of it that get a new picture. */
    static final class Sheet {
        final String path;
        /** How many cells across, as Delver's walltextures.dat and spritesheets.dat say. */
        int columns = 4;
        /** True for a sheet of things that stand in the world: a picture goes where Delver's was in the cell. */
        boolean sprites;
        /** True when every picture on the sheet is shrunk, if need be, to fit the space Delver's took. */
        boolean fit;
        final Map<Integer, List<Layer>> cells = new LinkedHashMap<Integer, List<Layer>>();

        Sheet(String path) {
            this.path = path;
        }
    }

    final List<Sheet> sheets = new ArrayList<Sheet>();
    final Map<String, String> oldNames = new HashMap<String, String>();
    final Map<String, Integer> tints = new HashMap<String, Integer>();

    static Mapping read(InputStream in, String label) throws IOException {
        Mapping mapping = new Mapping();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        Sheet sheet = null;
        int number = 0;
        for (String line; (line = reader.readLine()) != null;) {
            number++;
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) { // a comment is a whole line; "#rrggbb" inside one is a colour
                continue;
            }
            String where = label + " line " + number + ": ";
            String[] words = line.split("\\s+");
            if (words[0].equals("sheet") && words.length >= 2) {
                sheet = new Sheet(words[1]);
                for (int i = 2; i < words.length; i++) {
                    if (words[i].equals("sprites")) {
                        sheet.sprites = true;
                    } else if (words[i].equals("fit")) {
                        sheet.fit = true;
                    } else if (words[i].matches("columns=[1-9]\\d?")) {
                        sheet.columns = Integer.parseInt(words[i].substring(8));
                    } else {
                        throw new IOException(where + "unknown sheet option \"" + words[i] + "\"");
                    }
                }
                mapping.sheets.add(sheet);
            } else if (words[0].equals("alias") && words.length == 3) {
                mapping.oldNames.put(words[1], words[2]);
            } else if (words[0].equals("tint") && words.length == 3) {
                mapping.tints.put(words[1], parseColour(words[2], where));
            } else if (words[0].matches("\\d+")) {
                if (sheet == null) {
                    throw new IOException(where + "a cell before any \"sheet\" line");
                }
                List<Layer> layers = new ArrayList<Layer>();
                for (String part : line.substring(words[0].length()).split("\\+")) {
                    Layer layer = parseLayer(part.trim(), where);
                    layer.fit |= sheet.fit;
                    layers.add(layer);
                }
                if (sheet.cells.put(Integer.valueOf(words[0]), layers) != null) {
                    throw new IOException(where + "cell " + words[0] + " is listed twice");
                }
            } else {
                throw new IOException(where + "not understood: " + line);
            }
        }
        for (Sheet s : mapping.sheets) {
            for (List<Layer> layers : s.cells.values()) {
                for (Layer layer : layers) {
                    if (layer.tint != null && !mapping.tints.containsKey(layer.tint)) {
                        throw new IOException(label + ": tint \"" + layer.tint + "\" is used but never defined");
                    }
                }
            }
        }
        return mapping;
    }

    private static Layer parseLayer(String text, String where) throws IOException {
        Layer layer = new Layer();
        String[] options = text.split(":");
        text = options[0];
        for (int i = 1; i < options.length; i++) {
            String option = options[i].trim();
            if (option.equals("flip")) {
                layer.flip = true;
                continue;
            }
            if (option.equals("fit") || option.equals("fitframes")) {
                layer.fit = true;
                layer.fitFrames |= option.equals("fitframes");
                continue;
            }
            try {
                layer.mode = Mode.valueOf(option.toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new IOException(where + "unknown option \"" + option + "\"");
            }
        }
        int at = text.lastIndexOf('@');
        if (at >= 0) {
            layer.tint = text.substring(at + 1).trim();
            text = text.substring(0, at);
        }
        for (String block : text.split("\\|")) {
            block = block.trim();
            if (!block.matches("(item/)?[a-z0-9_]+|#[0-9a-fA-F]{6}")) {
                throw new IOException(where + "\"" + block + "\" is not a block, an item/ name or a #rrggbb colour");
            }
            layer.blocks.add(block);
        }
        return layer;
    }

    static int parseColour(String hex, String where) throws IOException {
        if (hex.startsWith("#")) {
            hex = hex.substring(1);
        }
        if (!hex.matches("[0-9a-fA-F]{6}")) {
            throw new IOException(where + "\"" + hex + "\" is not an rrggbb colour");
        }
        return Integer.parseInt(hex, 16);
    }
}
