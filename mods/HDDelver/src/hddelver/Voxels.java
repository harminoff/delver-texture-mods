package hddelver;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ShortArray;
import com.interrupt.dungeoneer.Art;

import java.util.Map;

/**
 * Pictures made solid: each solid pixel of a picture becomes a little block, as Minecraft draws items in
 * the hand. Used for items lying about and the one in the hand (TorchModels has its own, crossed, kind).
 */
final class Voxels {
    private Voxels() {
    }

    /** One picture: its size in pixels, which pixels are solid, and their colours. */
    static final class Picture {
        int size;
        boolean[] solid;
        int[] rgba;
        /** Pixels that glow by themselves (a lamp's light), or null: the world's shader is told so by the texture. */
        boolean[] glow;
        /** Pixels of the paper or card a figure stands on, round the figure itself, or null (see onPaper). */
        boolean[] paper;
        /** The colour of the paper's or card's own sides. */
        int paperSide;
    }

    /**
     * A figure's picture with a margin of paper round it, cut by hand: a little wider or narrower in short
     * straight runs. The picture grows on every side to make room, so its middle stays its middle. unit is how
     * many of its pixels make one of a 16-pixel picture's. With card, the sides are card's brown.
     */
    static Picture onPaper(Picture figure, float unit, boolean card) {
        int room = (int) Math.ceil(2f * unit) + 1, size = figure.size + room * 2;
        Picture picture = new Picture();
        picture.size = size;
        picture.solid = new boolean[size * size];
        picture.rgba = new int[size * size];
        picture.paper = new boolean[size * size];
        picture.paperSide = card ? 0x8f7d63ff : 0xbdb5a2ff;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int at = y * size + x, fx = x - room, fy = y - room;
                if (solid(figure, fx, fy)) {
                    picture.solid[at] = true;
                    picture.rgba[at] = figure.rgba[fy * figure.size + fx];
                    continue;
                }
                float reach = (1.2f + 0.8f * scatter((int) (x / (2f * unit)), (int) (y / (2f * unit)))) * unit + 0.5f;
                int span = (int) Math.ceil(reach);
                boolean near = false;
                for (int dy = -span; dy <= span && !near; dy++) {
                    for (int dx = -span; dx <= span && !near; dx++) {
                        near = dx * dx + dy * dy <= reach * reach && solid(figure, fx + dx, fy + dy);
                    }
                }
                if (!near) continue;
                float grain = 0.95f + 0.08f * scatter(x + 31, y + 17);
                picture.solid[at] = picture.paper[at] = true;
                picture.rgba[at] = (int) (237 * grain) << 24 | (int) (227 * grain) << 16 | (int) (204 * grain) << 8 | 255;
            }
        }
        return picture;
    }

    /** A number from 0 to 1 for a place, the same each time. */
    private static float scatter(int x, int y) {
        double many = Math.sin(x * 127.1 + y * 311.7) * 43758.5453;
        return (float) (many - Math.floor(many));
    }

    /** A picture's cell of a sheet of the given number of columns, numbered row by row; null if outside it. */
    static Picture read(Pixmap sheet, int columns, int cell) {
        int size = sheet.getWidth() / columns;
        if (size <= 0) return null;
        int cx = (cell % columns) * size, cy = (cell / columns) * size;
        if (cell < 0 || cy + size > sheet.getHeight()) return null;
        Picture picture = new Picture();
        picture.size = size;
        picture.solid = new boolean[size * size];
        picture.rgba = new int[size * size];
        boolean any = false;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int rgba = sheet.getPixel(cx + x, cy + y);
                picture.rgba[y * size + x] = rgba;
                picture.solid[y * size + x] = (rgba & 255) > 127;
                any |= (rgba & 255) > 127;
            }
        }
        return any ? picture : null;
    }

    /**
     * The row of a picture, counted from its top, where the middle of the game's crop of it lies. The game
     * crops a sprite to every pixel it can see at all (alpha over 10), which takes in fainter pixels than are
     * made solid here (alpha over 127), and places and sizes the sprite by that crop. A model placed by its
     * own solid rows instead sits off, and sized by them comes out too big, wherever a picture has a soft edge.
     */
    static float cropMiddleRow(com.interrupt.dungeoneer.gfx.TextureAtlas atlas, int tex, int size) {
        return (0.5f + atlas.getSpriteOffsets()[tex].y) * size;
    }

    /** The picture as a texture of its own, kept in the game's store of textures under the name. */
    static void texture(Picture picture, String name) {
        Pixmap own = new Pixmap(picture.size, picture.size, Pixmap.Format.RGBA8888);
        own.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < picture.size; y++) {
            for (int x = 0; x < picture.size; x++) {
                int at = y * picture.size + x;
                int pixel = picture.solid[at] ? (picture.rgba[at] | 255) : 0;
                if (pixel != 0 && picture.glow != null && picture.glow[at]) {
                    // The world's shader takes a texel that is partly see-through as glowing by itself, its colour
                    // as already multiplied by how see-through it is (as TorchModels' flames).
                    float keep = 0.3f;
                    pixel = ((int) ((pixel >>> 24) * keep) << 24) | ((int) ((pixel >> 16 & 255) * keep) << 16)
                            | ((int) ((pixel >> 8 & 255) * keep) << 8) | (int) (keep * 255);
                }
                own.drawPixel(x, y, pixel);
            }
        }
        Texture texture = new Texture(own);
        texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        own.dispose();
        Art.cachedTextures.put(name, texture);
        made.put(texture, Boolean.TRUE);
    }

    /**
     * For meshRounded: the picture, and below it the same picture darker (by shade), for the sides of its
     * blocks. Kept and replaced as ensureTexture does. Paper round a figure has an alpha just short of full, by
     * which the shader tells it from the figure, and its own colour for its sides.
     */
    static void ensureTextureWithSides(Picture picture, String name, float shade) {
        Texture there = Art.cachedTextures.get(name);
        if (there != null && made.containsKey(there)) return;
        int size = picture.size;
        Pixmap own = new Pixmap(size, size * 2, Pixmap.Format.RGBA8888);
        own.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int at = y * size + x;
                int pixel = picture.solid[at] ? (picture.rgba[at] | 255) : 0;
                boolean paper = picture.paper != null && picture.paper[at];
                own.drawPixel(x, y, paper ? pixel & ~1 : pixel);
                if (paper) {
                    pixel = picture.paperSide;
                } else if (pixel != 0) {
                    pixel = ((int) ((pixel >>> 24) * shade) << 24) | ((int) ((pixel >> 16 & 255) * shade) << 16)
                            | ((int) ((pixel >> 8 & 255) * shade) << 8) | 255;
                }
                own.drawPixel(x, y + size, pixel);
            }
        }
        Texture texture = new Texture(own);
        texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        own.dispose();
        Art.cachedTextures.put(name, texture);
        made.put(texture, Boolean.TRUE);
    }

    /** The textures the mod has made (a texture under one of its names that isn't among them isn't its own). */
    private static final java.util.Map<Texture, Boolean> made = new java.util.WeakHashMap<Texture, Boolean>();

    /**
     * Makes sure the picture's texture is in the store under the name, made by the mod. The game, asked to
     * draw a model whose texture isn't in its store (between its emptying the store as a level loads and
     * the mod making its models again), tries to load a file of that name, finds none and keeps a 2 by 2
     * stand-in under the name instead: a texture found there that the mod didn't make is replaced.
     */
    static void ensureTexture(Picture picture, String name) {
        Texture there = Art.cachedTextures.get(name);
        if (there != null && made.containsKey(there)) return;
        texture(picture, name);
    }

    /**
     * The picture made solid, one layer deep pixels deep. A pixel is one part in the picture's size of
     * unit, and (originX, originY) in pixels (from the picture's left and top) is the model's origin.
     */
    static Mesh mesh(Picture picture, float unit, float originX, float originY, float deep) {
        int size = picture.size;
        FloatArray vertices = new FloatArray();
        ShortArray indices = new ShortArray();
        float pixel = unit / size, half = pixel * deep * 0.5f;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (!solid(picture, x, y)) continue;
                float a0 = (x - originX) * pixel, a1 = a0 + pixel;
                float y0 = (originY - y - 1) * pixel, y1 = y0 + pixel;
                float u = (x + 0.5f) / size, v = (y + 0.5f) / size;
                TorchModels.box(vertices, indices, 0, a0, a1, y0, y1, -half, half, u, v,
                        !solid(picture, x - 1, y), !solid(picture, x + 1, y), !solid(picture, x, y - 1), !solid(picture, x, y + 1));
            }
        }
        if (vertices.size == 0 || vertices.size / 8 > 32000) return null;
        Mesh mesh = new Mesh(true, vertices.size / 8, indices.size,
                VertexAttribute.Position(), VertexAttribute.Normal(), VertexAttribute.TexCoords(0));
        mesh.setVertices(vertices.toArray());
        mesh.setIndices(indices.toArray());
        return mesh;
    }

    /**
     * A gun as first-person art draws it: seen from behind, so made solid the usual way it is a slab facing
     * the eye. Here each pixel runs back from the picture's plane, the higher up the drawing the further (the
     * hands and grip at the bottom are short, the sights and barrel at the top run longest), so the top and
     * sides of the gun show as it recedes. extra is how far the top row runs beyond deep, in pixels; back is
     * the way it runs (1 or -1 along the model's z).
     */
    static Mesh meshReceding(Picture picture, float unit, float originX, float originY, float deep, float extra, float back) {
        int size = picture.size, top = size, bottom = -1;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (!solid(picture, x, y)) continue;
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
            }
        }
        if (bottom < 0) return null;
        float[] runs = new float[size];
        for (int y = 0; y < size; y++) {
            float up = bottom == top ? 1f : (bottom - y) / (float) (bottom - top);
            runs[y] = deep + extra * Math.max(0f, Math.min(1f, up));
        }
        FloatArray vertices = new FloatArray();
        ShortArray indices = new ShortArray();
        float pixel = unit / size, front = -pixel * deep * 0.5f * back;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (!solid(picture, x, y)) continue;
                float a0 = (x - originX) * pixel, a1 = a0 + pixel;
                float y0 = (originY - y - 1) * pixel, y1 = y0 + pixel;
                float u = (x + 0.5f) / size, v = (y + 0.5f) / size;
                float end = front + pixel * runs[y] * back;
                float d0 = Math.min(front, end), d1 = Math.max(front, end);
                // A side shows where the picture ends, and above where the row over this one runs less far.
                boolean aboveShorter = !solid(picture, x, y - 1) || runs[y - 1 < 0 ? 0 : y - 1] < runs[y];
                boolean belowShorter = !solid(picture, x, y + 1) || runs[y + 1 >= size ? size - 1 : y + 1] < runs[y];
                TorchModels.box(vertices, indices, 0, a0, a1, y0, y1, d0, d1, u, v,
                        !solid(picture, x - 1, y), !solid(picture, x + 1, y), aboveShorter, belowShorter);
            }
        }
        if (vertices.size == 0 || vertices.size / 8 > 32000) return null;
        Mesh mesh = new Mesh(true, vertices.size / 8, indices.size,
                VertexAttribute.Position(), VertexAttribute.Normal(), VertexAttribute.TexCoords(0));
        mesh.setVertices(vertices.toArray());
        mesh.setIndices(indices.toArray());
        return mesh;
    }

    /**
     * How thick a rounded figure is at each pixel, in pixels (0 where see-through): edge at the outline,
     * growing by grow for each pixel further in, up to steps of them.
     */
    static float[] thickness(Picture picture, float edge, float grow, int steps) {
        int size = picture.size;
        // How far each solid pixel is from the nearest see-through one (or the cell's edge), counting diagonals.
        int[] inside = new int[size * size];
        java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<Integer>();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (!solid(picture, x, y)) continue;
                boolean rim = false;
                for (int dy = -1; dy <= 1 && !rim; dy++) for (int dx = -1; dx <= 1; dx++) if (!solid(picture, x + dx, y + dy)) rim = true;
                inside[y * size + x] = rim ? 1 : 0;
                if (rim) queue.add(y * size + x);
            }
        }
        while (!queue.isEmpty()) {
            int at = queue.poll(), x = at % size, y = at / size;
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx, ny = y + dy;
                    if (!solid(picture, nx, ny) || inside[ny * size + nx] != 0) continue;
                    inside[ny * size + nx] = inside[at] + 1;
                    queue.add(ny * size + nx);
                }
            }
        }
        float[] thick = new float[size * size];
        for (int i = 0; i < thick.length; i++) {
            if (inside[i] > 0) thick[i] = edge + grow * (Math.min(inside[i], steps) - 1);
        }
        return thick;
    }

    /**
     * A picture made solid and rounded, as a figure is: each pixel runs back and forth from the picture's
     * plane the further the deeper it lies inside the shape, so the outline is thin and the middle full (thick
     * is how deep each pixel is, in pixels; see thickness). Seen from in front it is the picture; turned, it
     * has a body. Sizes and origin as in mesh.
     */
    static Mesh meshRounded(Picture picture, float unit, float originX, float originY, float[] thick) {
        int size = picture.size;
        float[] half = new float[size * size];
        float pixel = unit / size;
        for (int i = 0; i < half.length; i++) half[i] = pixel * 0.5f * thick[i];
        FloatArray vertices = new FloatArray();
        ShortArray indices = new ShortArray();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (!solid(picture, x, y)) continue;
                float a0 = (x - originX) * pixel, a1 = a0 + pixel;
                float y0 = (originY - y - 1) * pixel, y1 = y0 + pixel;
                // The texture (see ensureTextureWithSides) has the picture above and a darker copy below: the
                // front and back take the picture, the outline's sides the darker copy, so edges read as edges.
                float u = (x + 0.5f) / size, v = (y + 0.5f) / (size * 2f), side = (y + size + 0.5f) / (size * 2f);
                float h = half[y * size + x], d0 = -h, d1 = h;
                TorchModels.quad(vertices, indices, 0, new float[] {a0, y0, d1, a1, y0, d1, a1, y1, d1, a0, y1, d1}, 0, 0, 1, u, v);
                TorchModels.quad(vertices, indices, 0, new float[] {a1, y0, d0, a0, y0, d0, a0, y1, d0, a1, y1, d0}, 0, 0, -1, u, v);
                // A side shows where the picture ends, or where the pixel beside it is thinner. Only the
                // outline's sides are dark: a step inside the figure, where it rounds, keeps its colour.
                if (thinner(picture, half, x - 1, y, h)) TorchModels.quad(vertices, indices, 0, new float[] {a0, y0, d0, a0, y0, d1, a0, y1, d1, a0, y1, d0}, -1, 0, 0, u, inside(picture, x, y, x - 1, y) ? v : side);
                if (thinner(picture, half, x + 1, y, h)) TorchModels.quad(vertices, indices, 0, new float[] {a1, y0, d1, a1, y0, d0, a1, y1, d0, a1, y1, d1}, 1, 0, 0, u, inside(picture, x, y, x + 1, y) ? v : side);
                if (thinner(picture, half, x, y - 1, h)) TorchModels.quad(vertices, indices, 0, new float[] {a0, y1, d1, a1, y1, d1, a1, y1, d0, a0, y1, d0}, 0, 1, 0, u, inside(picture, x, y, x, y - 1) ? v : side);
                if (thinner(picture, half, x, y + 1, h)) TorchModels.quad(vertices, indices, 0, new float[] {a0, y0, d0, a1, y0, d0, a1, y0, d1, a0, y0, d1}, 0, -1, 0, u, inside(picture, x, y, x, y + 1) ? v : side);
            }
        }
        if (vertices.size == 0 || vertices.size / 8 > 32000) return null;
        Mesh mesh = new Mesh(true, vertices.size / 8, indices.size,
                VertexAttribute.Position(), VertexAttribute.Normal(), VertexAttribute.TexCoords(0));
        mesh.setVertices(vertices.toArray());
        mesh.setIndices(indices.toArray());
        return mesh;
    }

    /** Whether the shape goes on from a pixel to the one beside it: a figure ends where the paper round it starts. */
    private static boolean inside(Picture picture, int x, int y, int besideX, int besideY) {
        if (!solid(picture, besideX, besideY)) return false;
        return picture.paper == null || picture.paper[y * picture.size + x] == picture.paper[besideY * picture.size + besideX];
    }

    private static boolean thinner(Picture picture, float[] half, int x, int y, float than) {
        return !solid(picture, x, y) || half[y * picture.size + x] < than - 0.00001f;
    }

    /**
     * Turns a model made from a picture (in the picture's plane) so that the long way of what is drawn in it
     * runs across: an arrow drawn corner to corner, as item pictures are, then lies straight. The long way is
     * found from the spread of the solid pixels; of its two ends, the one towards the picture's right stays
     * so. Positions and normals alike.
     */
    static void alignLongWay(Mesh mesh, Picture picture) {
        double sx = 0, sy = 0, n = 0;
        for (int y = 0; y < picture.size; y++) {
            for (int x = 0; x < picture.size; x++) {
                if (!picture.solid[y * picture.size + x]) continue;
                sx += x;
                sy += -y;
                n++;
            }
        }
        if (n < 2) return;
        double mx = sx / n, my = sy / n, xx = 0, yy = 0, xy = 0;
        for (int y = 0; y < picture.size; y++) {
            for (int x = 0; x < picture.size; x++) {
                if (!picture.solid[y * picture.size + x]) continue;
                double dx = x - mx, dy = -y - my;
                xx += dx * dx;
                yy += dy * dy;
                xy += dx * dy;
            }
        }
        double angle = 0.5 * Math.atan2(2 * xy, xx - yy);   // the long way, from across, between -90 and 90 degrees
        float c = (float) Math.cos(-angle), s = (float) Math.sin(-angle);
        int stride = mesh.getVertexSize() / 4;
        float[] v = new float[mesh.getNumVertices() * stride];
        mesh.getVertices(v);
        for (int i = 0; i < v.length; i += stride) {
            for (int k = 0; k < 6; k += 3) {
                float x = v[i + k], y = v[i + k + 1];
                v[i + k] = x * c - y * s;
                v[i + k + 1] = x * s + y * c;
            }
        }
        mesh.setVertices(v);
    }

    /**
     * Turns a model a quarter round about its upright, so that what ran across its picture runs along its
     * length (z), as a thing that flies is drawn along the way it goes. Positions and normals alike.
     */
    static void turnLengthwise(Mesh mesh) {
        int stride = mesh.getVertexSize() / 4;
        float[] v = new float[mesh.getNumVertices() * stride];
        mesh.getVertices(v);
        for (int i = 0; i < v.length; i += stride) {
            for (int k = 0; k < 6; k += 3) {   // position, then normal
                float x = v[i + k], z = v[i + k + 2];
                v[i + k] = -z;
                v[i + k + 2] = x;
            }
        }
        mesh.setVertices(v);
    }

    private static boolean solid(Picture picture, int x, int y) {
        return x >= 0 && y >= 0 && x < picture.size && y < picture.size && picture.solid[y * picture.size + x];
    }

    /** The lowest solid row of a picture, from the top; -1 if none. */
    static int lowestRow(Picture picture) {
        for (int y = picture.size - 1; y >= 0; y--) {
            for (int x = 0; x < picture.size; x++) if (picture.solid[y * picture.size + x]) return y;
        }
        return -1;
    }

    private static com.badlogic.gdx.graphics.Texture storeMark;
    private static int storeGeneration;

    /**
     * A number that changes each time the game empties its store of textures and models (it does as a
     * level loads, more than once, and disposes of all in it): a model made before then is gone, its texture
     * freed and perhaps reused for something else. Those who make models compare it with the number they
     * last saw and make them again when it has changed. Kept by a small mark of the mod's own in the store.
     */
    static int storeGeneration() {
        com.badlogic.gdx.graphics.Texture there = Art.cachedTextures.get("hd-store-mark");
        if (there == null || there != storeMark) {
            Pixmap one = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
            storeMark = new com.badlogic.gdx.graphics.Texture(one);
            one.dispose();
            Art.cachedTextures.put("hd-store-mark", storeMark);
            storeGeneration++;
        }
        return storeGeneration;
    }

    /** Puts a model into the game's own store of models under a name, so things that ask for it find it. */
    @SuppressWarnings("unchecked")
    static void remember(String name, Mesh mesh) {
        try {
            java.lang.reflect.Field meshes = Art.class.getDeclaredField("cachedMeshes");
            java.lang.reflect.Field bounds = Art.class.getDeclaredField("cachedMeshBounds");
            meshes.setAccessible(true);
            bounds.setAccessible(true);
            ((Map<String, Mesh>) meshes.get(null)).put(name, mesh);
            ((Map<String, com.badlogic.gdx.math.collision.BoundingBox>) bounds.get(null)).put(name, mesh.calculateBoundingBox());
        } catch (Exception notThere) {
            // Those that use it are given the model directly as well.
        }
    }

    /**
     * Frees a model that was put in the game's store, taking it out of there first: the game frees all in
     * its store as it empties it (on a new game, say), and freeing a model twice ends the game.
     */
    static void forget(String name, Mesh mesh) {
        try {
            java.lang.reflect.Field meshes = Art.class.getDeclaredField("cachedMeshes");
            java.lang.reflect.Field bounds = Art.class.getDeclaredField("cachedMeshBounds");
            meshes.setAccessible(true);
            bounds.setAccessible(true);
            Map<?, ?> store = (Map<?, ?>) meshes.get(null);
            if (store.get(name) == mesh) {
                store.remove(name);
                ((Map<?, ?>) bounds.get(null)).remove(name);
            }
        } catch (Exception notThere) {
            return;   // It may still be in the store, so it is left for the game to free.
        }
        mesh.dispose();
    }
}
