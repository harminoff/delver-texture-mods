package mcpack2delver;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tells whether a pack's texture is a picture of its block or item, by the pack's own model of that name.
 *
 * Minecraft draws a block or an item from a model: boxes, each face of which shows a rectangle of a texture.
 * Its own models for plants, ladders, torches and items show the texture whole, so the texture is a picture
 * of the thing, and mapping.txt counts on that. A pack may bring a model of its own, and then the texture is
 * whatever that model needs. Often it is a sheet with the sides of every box laid out beside each other: a
 * ladder's is a strip of wood for the rails and a dark patch for the ends. Copied into a cell that is nonsense.
 *
 * A texture is a picture when the model, seen from one side, shows all of it with every part where it is in
 * the texture. One face that shows the whole texture is the plain case (a plant on crossed planes, however
 * many planes). A sword built of boxes for blade, guard and grip, each showing its own part of a picture of
 * a sword, is another. A layout fails this: each face has its patch, and no side of the model shows more
 * than some of them in place.
 */
final class Model {
    /** A model of a pack's own draws the texture in pieces: a layout of the model's sides. */
    static final String LAYOUT = "the pack's own model draws it in pieces, so it is a layout of the model's sides and no picture";
    /** A model of a pack's own takes the rest of the thing from other textures: an axe's head, with the handle elsewhere. */
    static final String PART = "the pack's own model draws the rest of the thing from other textures, so it is a picture of a part";

    private static final String MODELS = "assets/minecraft/models/";
    /** How much of what can be seen in a texture one side of the model must show for it to be a picture. */
    private static final double WHOLE = 0.85;
    /** How far, in sixteenths of the texture, a face may be from where its neighbours put it and still be in place. */
    private static final double CLOSE = 0.5;
    /** The texture is looked at no finer than this many points a side. */
    private static final int GRID = 64;

    private Model() {
    }

    /**
     * Why a texture is no picture of its thing, or null when it is one as far as the pack says.
     * {@code name} is both the texture and the model, as "block/ladder" or "item/mace". A pack with no model
     * of that name, or one that only names one of Minecraft's own as its parent, leaves Minecraft's model in
     * use, and that shows a picture.
     */
    static String misfit(Pack pack, String name, BufferedImage image) {
        Map<String, String> textures = new HashMap<String, String>();
        List<?> boxes = read(pack, name, textures, 0);
        if (boxes == null) {
            return null;
        }
        Map<String, List<Face>> faces = new HashMap<String, List<Face>>();
        boolean drawn = false, others = false;
        for (Object o : boxes) {
            if (!(o instanceof Map)) {
                continue;
            }
            Map<?, ?> box = (Map<?, ?>) o;
            double[] from = numbers(box.get("from"), 3), to = numbers(box.get("to"), 3);
            if (from == null || to == null || !(box.get("faces") instanceof Map)) {
                continue;
            }
            for (Map.Entry<?, ?> e : ((Map<?, ?>) box.get("faces")).entrySet()) {
                if (!(e.getValue() instanceof Map)) {
                    continue;
                }
                Map<?, ?> face = (Map<?, ?>) e.getValue();
                String shows = texture(face.get("texture"), textures);
                if (shows == null) {
                    continue;
                }
                if (!shows.equals(name)) {
                    others = true;
                    continue;
                }
                String side = String.valueOf(e.getKey());
                Object turn = face.get("rotation");
                Face f = Face.of(side, from, to, numbers(face.get("uv"), 4), turn instanceof Double ? ((Double) turn).intValue() : 0);
                if (f != null) {
                    drawn = true;
                    if (!faces.containsKey(side)) {
                        faces.put(side, new ArrayList<Face>());
                    }
                    faces.get(side).add(f);
                }
            }
        }
        if (!drawn) {
            return null;
        }

        // What can be seen in the first frame of the texture, as the game would count it.
        int side = Math.min(image.getWidth(), image.getHeight()), grid = Math.min(side, GRID);
        boolean[] seen = new boolean[grid * grid];
        int total = 0;
        for (int y = 0; y < grid; y++) {
            for (int x = 0; x < grid; x++) {
                int px = x * side / grid + side / grid / 2, py = y * side / grid + side / grid / 2;
                if ((image.getRGB(px, py) >>> 24) > Main.SEEN) {
                    seen[y * grid + x] = true;
                    total++;
                }
            }
        }
        if (total == 0) {
            return null;
        }
        int best = 0;
        int[] marked = new int[grid * grid];
        int stamp = 0;
        for (List<Face> list : faces.values()) {
            for (int i = 0; i < list.size(); i++) {
                // Every face on this side that lies in the texture where this one's place in the model puts it.
                // Each face is tried as the one to go by: two may agree one way round and not the other.
                stamp++;
                int count = 0;
                for (int j = 0; j < list.size(); j++) {
                    if (list.get(i).agrees(list.get(j))) {
                        count += list.get(j).mark(seen, marked, stamp, grid);
                    }
                }
                best = Math.max(best, count);
            }
        }
        if (best < WHOLE * total) {
            return LAYOUT;
        }
        return others ? PART : null;
    }

    /**
     * A model's boxes, its own or those of the nearest parent that has any, or null. Parents are followed
     * within the pack only. Fills in what each texture name of the model stands for, a child's over its parent's.
     */
    private static List<?> read(Pack pack, String name, Map<String, String> textures, int depth) {
        // Another mod's model is not in the pack, and a name is never followed out of the pack's folder.
        if (depth > 16 || name.indexOf(':') >= 0 || name.contains("..")) {
            return null;
        }
        byte[] bytes = pack.bytes(MODELS + name + ".json");
        if (bytes == null) {
            return null;
        }
        Object root;
        try {
            root = Json.parse(new String(bytes, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return null; // a model that can't be read counts as a missing one
        }
        if (!(root instanceof Map)) {
            return null;
        }
        Map<?, ?> model = (Map<?, ?>) root;
        List<?> boxes = null;
        if (model.get("parent") instanceof String) {
            boxes = read(pack, plain((String) model.get("parent")), textures, depth + 1);
        }
        if (model.get("textures") instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) model.get("textures")).entrySet()) {
                Object value = e.getValue();
                // Later versions of Minecraft also take a texture as an object that names its sprite.
                if (value instanceof Map) {
                    value = ((Map<?, ?>) value).get("sprite");
                }
                if (value instanceof String) {
                    textures.put(String.valueOf(e.getKey()), (String) value);
                }
            }
        }
        if (model.get("elements") instanceof List) {
            boxes = (List<?>) model.get("elements");
        }
        return boxes;
    }

    /** A name without the "minecraft:" that may come before it. */
    private static String plain(String name) {
        return name.startsWith("minecraft:") ? name.substring(10) : name;
    }

    /** The texture a face shows, as "block/ladder", or null if the model doesn't say. A face names it as "#0". */
    private static String texture(Object named, Map<String, String> textures) {
        for (int i = 0; i < 10 && named instanceof String; i++) {
            String text = (String) named;
            if (!text.startsWith("#")) {
                text = plain(text);
                // Packs made before Minecraft 1.13 say "blocks" and "items".
                return text.startsWith("blocks/") ? "block/" + text.substring(7)
                        : text.startsWith("items/") ? "item/" + text.substring(6) : text;
            }
            named = textures.get(text.substring(1));
        }
        return null;
    }

    private static double[] numbers(Object list, int count) {
        if (!(list instanceof List) || ((List<?>) list).size() != count) {
            return null;
        }
        double[] result = new double[count];
        for (int i = 0; i < count; i++) {
            Object o = ((List<?>) list).get(i);
            if (!(o instanceof Double)) {
                return null;
            }
            result[i] = (Double) o;
        }
        return result;
    }

    /**
     * One face of a box, as seen from outside: where its four edges are in the model, and which line of the
     * texture falls on each. The texture is measured in sixteenths, as models measure it.
     */
    private static final class Face {
        /** The face's edges in the model, across and down as the face is looked at. */
        double left, right, top, bottom;
        /** The texture's place at each edge: across the texture for left and right, down it for top and bottom. */
        double atLeft, atRight, atTop, atBottom;
        /** True when the texture is turned a quarter on the face, so that its across runs down the face. */
        boolean turned;

        static Face of(String side, double[] from, double[] to, double[] uv, int turn) {
            Face f = new Face();
            // Without a place given, a face shows the part of the texture that lies where the face does.
            double[] own;
            if (side.equals("north")) {
                f.set(to[0], from[0], to[1], from[1]);
                own = new double[] { 16 - to[0], 16 - to[1], 16 - from[0], 16 - from[1] };
            } else if (side.equals("south")) {
                f.set(from[0], to[0], to[1], from[1]);
                own = new double[] { from[0], 16 - to[1], to[0], 16 - from[1] };
            } else if (side.equals("west")) {
                f.set(from[2], to[2], to[1], from[1]);
                own = new double[] { from[2], 16 - to[1], to[2], 16 - from[1] };
            } else if (side.equals("east")) {
                f.set(to[2], from[2], to[1], from[1]);
                own = new double[] { 16 - to[2], 16 - to[1], 16 - from[2], 16 - from[1] };
            } else if (side.equals("up")) {
                f.set(from[0], to[0], from[2], to[2]);
                own = new double[] { from[0], from[2], to[0], to[2] };
            } else if (side.equals("down")) {
                f.set(from[0], to[0], to[2], from[2]);
                own = new double[] { from[0], 16 - to[2], to[0], 16 - from[2] };
            } else {
                return null;
            }
            if (uv == null) {
                uv = own;
            }
            // A face or a patch with no width or no height shows nothing.
            if (same(f.left, f.right) || same(f.top, f.bottom) || same(uv[0], uv[2]) || same(uv[1], uv[3])) {
                return null;
            }
            switch ((turn % 360 + 360) % 360) {
                case 90: f.turned = true; f.at(uv[3], uv[1], uv[0], uv[2]); break;
                case 180: f.at(uv[2], uv[0], uv[3], uv[1]); break;
                case 270: f.turned = true; f.at(uv[1], uv[3], uv[2], uv[0]); break;
                default: f.at(uv[0], uv[2], uv[1], uv[3]);
            }
            return f;
        }

        private void set(double left, double right, double top, double bottom) {
            this.left = left;
            this.right = right;
            this.top = top;
            this.bottom = bottom;
        }

        private void at(double atLeft, double atRight, double atTop, double atBottom) {
            this.atLeft = atLeft;
            this.atRight = atRight;
            this.atTop = atTop;
            this.atBottom = atBottom;
        }

        private static boolean same(double a, double b) {
            return Math.abs(a - b) < 1e-6;
        }

        /**
         * True when another face on the same side shows the part of the texture that this face's place and
         * scale give for where the other is: the two are parts of one picture, in place.
         */
        boolean agrees(Face other) {
            if (other == this) {
                return true;
            }
            if (turned != other.turned) {
                return false;
            }
            double across = (atRight - atLeft) / (right - left), down = (atBottom - atTop) / (bottom - top);
            return Math.abs(atLeft + across * (other.left - left) - other.atLeft) <= CLOSE
                    && Math.abs(atLeft + across * (other.right - left) - other.atRight) <= CLOSE
                    && Math.abs(atTop + down * (other.top - top) - other.atTop) <= CLOSE
                    && Math.abs(atTop + down * (other.bottom - top) - other.atBottom) <= CLOSE;
        }

        /** Marks what this face shows of a texture, and returns how much of what can be seen was not yet marked. */
        int mark(boolean[] seen, int[] marked, int stamp, int grid) {
            double u0 = turned ? atTop : atLeft, u1 = turned ? atBottom : atRight;
            double v0 = turned ? atLeft : atTop, v1 = turned ? atRight : atBottom;
            int x0 = point(Math.min(u0, u1), grid), x1 = point(Math.max(u0, u1), grid);
            int y0 = point(Math.min(v0, v1), grid), y1 = point(Math.max(v0, v1), grid);
            int count = 0;
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    if (seen[y * grid + x] && marked[y * grid + x] != stamp) {
                        marked[y * grid + x] = stamp;
                        count++;
                    }
                }
            }
            return count;
        }

        private static int point(double sixteenths, int grid) {
            return Math.max(0, Math.min(grid, (int) Math.round(sixteenths * grid / 16)));
        }
    }
}
