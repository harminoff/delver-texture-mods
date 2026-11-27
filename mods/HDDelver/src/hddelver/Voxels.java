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

    /** The picture as a texture of its own, kept in the game's store of textures under the name. */
    static void texture(Picture picture, String name) {
        Pixmap own = new Pixmap(picture.size, picture.size, Pixmap.Format.RGBA8888);
        own.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < picture.size; y++) {
            for (int x = 0; x < picture.size; x++) {
                int at = y * picture.size + x;
                own.drawPixel(x, y, picture.solid[at] ? (picture.rgba[at] | 255) : 0);
            }
        }
        Texture texture = new Texture(own);
        texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        own.dispose();
        Art.cachedTextures.put(name, texture);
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
}
