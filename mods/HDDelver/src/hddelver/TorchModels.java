package hddelver;

import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ShortArray;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Torch;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.tiles.Tile;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Torches as small solid things instead of flat pictures. The game draws a torch as its picture turned to
 * face the eye, lit by nothing, so beside lit stone it looks like paper. Here each torch is given a model
 * built from that same picture (the pack's, or Delver's own): every solid pixel becomes a little block,
 * one layer deep, and two such layers cross at the stick, as a Minecraft torch's stick is a square post.
 * So it has sides and depth, its stick is lit as walls are, and its flame glows. A torch by a wall leans
 * out from it with its foot against it. The torch is otherwise the game's: its light, sound, sparks,
 * halo and flicker between its two pictures are kept. Nothing is written to disk or saved with a game.
 */
final class TorchModels {
    /** How far a torch by a wall leans out from it, in degrees. */
    private static final float LEAN = 22f;

    /** A torch's two pictures made solid: the model for each, and the texture both use. */
    private static final class Made {
        Mesh first, second;
        String textureName;

        String meshName(boolean second_) {
            return textureName + (second_ && second != null ? "-second" : "-first");
        }
        float footHeight;   // how high the stick's foot is above the bottom of the picture, in tiles
        float top;          // how high its top is above its foot, in tiles
    }

    private final Map<String, Made> made = new HashMap<String, Made>();
    private final Map<Torch, Made> torches = new IdentityHashMap<Torch, Made>();
    private Level level;
    private int age;
    private boolean failed, announced;

    /** Called once a frame; with on false, torches go back to the game's pictures. */
    void tick(Level now, boolean on) {
        if (failed || now == null) return;
        try {
            if (!on) {
                for (Torch torch : torches.keySet()) {
                    torch.drawable = null;     // the game makes its picture again
                    torch.fullbrite = true;
                }
                torches.clear();
                return;
            }
            if (now != level) {
                // A new level: the game clears its cached textures between levels, so begin again.
                level = now;
                made.clear();
                torches.clear();
                age = 0;
            }
            if (age-- <= 0) {
                age = 60;
                take(now.entities);
                take(now.non_collidable_entities);
                take(now.static_entities);
            }
            // Keep each torch on its model, showing the picture the game has it on now.
            for (Map.Entry<Torch, Made> each : torches.entrySet()) {
                Torch torch = each.getKey();
                Made model = each.getValue();
                if (!(torch.drawable instanceof DrawableMesh)) continue;
                DrawableMesh mesh = (DrawableMesh) torch.drawable;
                boolean second = torch.tex == torch.texAnimEnd && model.second != null;
                mesh.loadedMesh = second ? model.second : model.first;
                mesh.meshFile = model.meshName(second);
                torch.fullbrite = false;   // the flame glows by itself; the stick is lit as walls are
            }
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[HD Delver] torches stay flat: " + problem);
        }
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (!(entity instanceof Torch) || torches.containsKey(entity)) continue;
            Torch torch = (Torch) entity;
            if (torch.drawable != null && !(torch.drawable instanceof com.interrupt.dungeoneer.gfx.drawables.DrawableSprite)) continue;
            String atlasName = torch.spriteAtlas != null ? torch.spriteAtlas : "sprite";
            Made model = modelFor(atlasName, torch.texAnimStart, torch.texAnimEnd);
            if (model == null) continue;

            DrawableMesh mesh = new DrawableMesh(model.meshName(torch.tex == torch.texAnimEnd), model.textureName);
            mesh.loadedMesh = model.first;
            mesh.bbox = model.first.calculateBoundingBox();
            mesh.drawOffset.z = model.footHeight;
            lean(torch, mesh, model);
            torch.drawable = mesh;
            torch.fullbrite = false;
            mesh.update(torch);
            torches.put(torch, model);
            if (!announced) {
                announced = true;
                System.out.println("[HD Delver] torches are solid");
            }
        }
    }

    /**
     * A torch within reach of a wall leans out from it, with its foot moved in against it, as a torch in
     * a bracket does. One in the open stands upright.
     */
    private void lean(Torch torch, DrawableMesh mesh, Made model) {
        float awayX = 0f, awayY = 0f, gap = 1f;
        for (int way = 0; way < 4; way++) {
            int dx = way == 0 ? 1 : way == 1 ? -1 : 0, dy = way == 2 ? 1 : way == 3 ? -1 : 0;
            Tile tile = level.getTileOrNull((int) Math.floor(torch.x + dx * 0.45f), (int) Math.floor(torch.y + dy * 0.45f));
            if (tile != null && !tile.blockMotion) continue;   // nothing there (past the map's edge) is rock too
            // How far the torch stands from that wall's face.
            float face = dx > 0 ? (float) Math.floor(torch.x) + 1f - torch.x : dx < 0 ? torch.x - (float) Math.floor(torch.x)
                    : dy > 0 ? (float) Math.floor(torch.y) + 1f - torch.y : torch.y - (float) Math.floor(torch.y);
            if (face < gap) {
                gap = face;
                awayX = -dx;
                awayY = -dy;
            }
        }
        if (awayX == 0f && awayY == 0f) return;
        // The model's own depth runs along dir; it is tipped about its own across, so its top goes out.
        mesh.dir.set(awayX, 0f, awayY);
        mesh.rotX = -LEAN;
        // The foot goes in to the wall: a little short of it, so the stick seems to come out of it.
        float inward = Math.max(gap - 0.04f, 0f);
        mesh.drawOffset.x = -awayX * inward;
        mesh.drawOffset.y = -awayY * inward;
    }

    private Made modelFor(String atlasName, int start, int end) {
        String key = atlasName + "/" + start + "/" + end;
        if (made.containsKey(key)) return made.get(key);
        Made model = null;
        TextureAtlas atlas = TextureAtlas.getCachedRegion(atlasName);
        if (atlas != null && atlas.filename != null && !atlas.filename.isEmpty()) {
            Pixmap sheet = Art.loadPixmap(atlas.filename);
            try {
                model = build(sheet, atlas, start, end, key);
            } finally {
                sheet.dispose();
            }
        }
        made.put(key, model);
        return model;
    }

    /** Both pictures side by side in a texture of their own, and a model of each. */
    private Made build(Pixmap sheet, TextureAtlas atlas, int start, int end, String key) {
        int size = sheet.getWidth() / atlas.columns;
        if (size <= 0) return null;
        int[] cells = start == end ? new int[] {start} : new int[] {start, end};
        Pixmap own = new Pixmap(size * cells.length, size, Pixmap.Format.RGBA8888);
        own.setBlending(Pixmap.Blending.None);
        boolean[][] solid = new boolean[cells.length][size * size];
        for (int c = 0; c < cells.length; c++) {
            int cx = (cells[c] % atlas.columns) * size, cy = (cells[c] / atlas.columns) * size;
            if (cy + size > sheet.getHeight()) return null;
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    int rgba = sheet.getPixel(cx + x, cy + y);
                    float r = ((rgba >>> 24) & 255) / 255f, g = ((rgba >>> 16) & 255) / 255f, b = ((rgba >>> 8) & 255) / 255f;
                    boolean there = (rgba & 255) > 127;
                    solid[c][y * size + x] = there;
                    // Flame: bright and warm. It glows by itself, which the world's shader is told by a
                    // texture's see-through part, with the colour taken as already multiplied by it.
                    float bright = Math.max(r, Math.max(g, b));
                    boolean flame = there && bright > 0.72f && r >= b && (r + g) * 0.5f > 0.5f;
                    float alpha = !there ? 0f : flame ? 0.3f : 1f;
                    float keep = flame ? alpha : 1f;
                    own.drawPixel(c * size + x, y, ((int) (r * keep * 255) << 24) | ((int) (g * keep * 255) << 16)
                            | ((int) (b * keep * 255) << 8) | (int) (alpha * 255));
                }
            }
        }

        // Where the stick is: the middle of the solid pixels of the lower half, and its foot.
        int columnSum = 0, columnCount = 0, foot = -1, topRow = size;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (!solid[0][y * size + x]) continue;
                if (y >= size / 2) {
                    columnSum += x;
                    columnCount++;
                }
                foot = Math.max(foot, y);
                topRow = Math.min(topRow, y);
            }
        }
        if (foot < 0 || columnCount == 0) return null;
        float middle = (float) columnSum / columnCount + 0.5f;

        Texture texture = new Texture(own);
        texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        own.dispose();
        String textureName = "hd-torch/" + key;
        Art.cachedTextures.put(textureName, texture);

        Made model = new Made();
        model.textureName = textureName;
        model.footHeight = (size - 1 - foot) / (float) size * atlas.scale;
        model.top = (foot - topRow + 1) / (float) size * atlas.scale;
        model.first = mesh(solid[0], size, 0, cells.length, middle, foot, atlas.scale);
        model.second = cells.length > 1 ? mesh(solid[1], size, 1, cells.length, middle, foot, atlas.scale) : null;
        // Into the game's own store of models, under the names the torches ask for, so it finds them.
        remember(model.meshName(false), model.first);
        if (model.second != null) remember(model.meshName(true), model.second);
        return model;
    }

    @SuppressWarnings("unchecked")
    private static void remember(String name, Mesh mesh) {
        try {
            java.lang.reflect.Field meshes = Art.class.getDeclaredField("cachedMeshes");
            java.lang.reflect.Field bounds = Art.class.getDeclaredField("cachedMeshBounds");
            meshes.setAccessible(true);
            bounds.setAccessible(true);
            ((Map<String, Mesh>) meshes.get(null)).put(name, mesh);
            ((Map<String, com.badlogic.gdx.math.collision.BoundingBox>) bounds.get(null)).put(name, mesh.calculateBoundingBox());
        } catch (Exception notThere) {
            // The torches set their model themselves each frame anyway.
        }
    }

    /**
     * One picture made solid, as two crossed layers each two pixels deep: one across, one along. Its
     * foot is at the origin, up is up, and a pixel is one part in the picture's size of a tile.
     */
    private static Mesh mesh(boolean[] solid, int size, int frame, int frames, float middle, int foot, float scale) {
        FloatArray vertices = new FloatArray();
        ShortArray indices = new ShortArray();
        float pixel = scale / size, half = pixel;   // each layer is two pixels deep
        for (int layer = 0; layer < 2; layer++) {
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    if (!solid[y * size + x]) continue;
                    float a0 = (x - middle) * pixel, a1 = a0 + pixel;
                    float y0 = (foot - y) * pixel, y1 = y0 + pixel;
                    // Where in the texture this pixel's colour is: its middle, so nothing bleeds.
                    float u = (frame * size + x + 0.5f) / (size * frames), v = (y + 0.5f) / size;
                    boolean left = x == 0 || !solid[y * size + x - 1], right = x == size - 1 || !solid[y * size + x + 1];
                    boolean above = y == 0 || !solid[(y - 1) * size + x], below = y == size - 1 || !solid[(y + 1) * size + x];
                    // Faces as (across, up, depth) boxes; the second layer swaps across and depth.
                    box(vertices, indices, layer, a0, a1, y0, y1, -half, half, u, v, left, right, above, below);
                }
            }
        }
        Mesh mesh = new Mesh(true, vertices.size / 8, indices.size,
                VertexAttribute.Position(), VertexAttribute.Normal(), VertexAttribute.TexCoords(0));
        mesh.setVertices(vertices.toArray());
        mesh.setIndices(indices.toArray());
        return mesh;
    }

    private static void box(FloatArray v, ShortArray i, int layer, float a0, float a1, float y0, float y1, float d0, float d1,
                            float u, float t, boolean left, boolean right, boolean above, boolean below) {
        // Front and back always; sides, top and bottom only where the picture ends.
        quad(v, i, layer, new float[] {a0, y0, d1, a1, y0, d1, a1, y1, d1, a0, y1, d1}, 0, 0, 1, u, t);
        quad(v, i, layer, new float[] {a1, y0, d0, a0, y0, d0, a0, y1, d0, a1, y1, d0}, 0, 0, -1, u, t);
        if (left) quad(v, i, layer, new float[] {a0, y0, d0, a0, y0, d1, a0, y1, d1, a0, y1, d0}, -1, 0, 0, u, t);
        if (right) quad(v, i, layer, new float[] {a1, y0, d1, a1, y0, d0, a1, y1, d0, a1, y1, d1}, 1, 0, 0, u, t);
        if (above) quad(v, i, layer, new float[] {a0, y1, d1, a1, y1, d1, a1, y1, d0, a0, y1, d0}, 0, 1, 0, u, t);
        if (below) quad(v, i, layer, new float[] {a0, y0, d0, a1, y0, d0, a1, y0, d1, a0, y0, d1}, 0, -1, 0, u, t);
    }

    private static void quad(FloatArray v, ShortArray i, int layer, float[] corners, float nx, float ny, float nz, float u, float t) {
        int first = v.size / 8;
        for (int k = 0; k < 4; k++) {
            float a = corners[k * 3], y = corners[k * 3 + 1], d = corners[k * 3 + 2];
            if (layer == 0) v.addAll(a, y, d, nx, ny, nz, u, t);
            else v.addAll(d, y, -a, nz, ny, -nx, u, t);   // turned a quarter round the upright
        }
        i.addAll((short) first, (short) (first + 1), (short) (first + 2), (short) first, (short) (first + 2), (short) (first + 3));
    }
}
