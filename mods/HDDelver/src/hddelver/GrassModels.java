package hddelver;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ShortArray;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Foliage;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.Drawable;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Grass, weeds and hanging plants (the game's Foliage: one flat picture turned to the eye) made solid: two
 * layers of the picture crossed at right angles, each solid pixel a little block, so that a tuft is the same
 * from every side and stands where it grows as the eye goes round it. Each is turned its own way and sways a
 * little from its root. Only those near enough to tell are made solid; further off the picture is as good.
 *
 * As with items, nothing of it is saved: the models go in as a frame starts to be drawn and the game's own
 * drawings are back before the game next runs.
 */
final class GrassModels {
    /** Beyond this many tiles from the eye a tuft keeps its picture. */
    private static final float NEAR = 14f;

    private static final class Made {
        Mesh mesh;
        String name, texture;
    }

    private static final class Swap {
        DrawableMesh mesh;
        int tex;
        Drawable drawable;
        String shader;
        float turn, seed;
        boolean in;
    }

    private final Map<String, Made> made = new HashMap<String, Made>();
    private final Map<Foliage, Swap> tufts = new java.util.HashMap<Foliage, Swap>();
    private Level level;
    private int age;
    private boolean failed, announced;

    /** The store of textures and models the models were made in (see Voxels.storeGeneration). */
    private int storeSeen = -1;

    /** Called once a frame with the game's own drawings back in place: finds the plants. */
    void tick(Level now, boolean on) {
        if (failed || now == null) return;
        try {
            // A new level, or the game has emptied its store of textures and models (as a level loads): begin again.
            int store = Voxels.storeGeneration();
            if (now != level || store != storeSeen) {
                storeSeen = store;
                level = now;
                made.clear();
                tufts.clear();
                age = 0;
            }
            if (!on) {
                tufts.clear();
                return;
            }
            if (age-- <= 0) {
                age = 60;
                take(now.entities);
                take(now.non_collidable_entities);
                take(now.static_entities);
            }
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] plants stay flat: " + problem);
        }
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (!(entity instanceof Foliage) || tufts.containsKey(entity) || !entity.isActive) continue;
            Foliage plant = (Foliage) entity;
            Made model = modelFor(TextureAtlas.getCachedRegion(plant.spriteAtlas != null ? plant.spriteAtlas : "sprite"), plant.tex, plant.scale);
            if (model == null) continue;
            Swap swap = new Swap();
            swap.tex = plant.tex;
            swap.mesh = new DrawableMesh(model.name, model.texture);
            swap.mesh.loadedMesh = model.mesh;
            swap.mesh.bbox = model.mesh.calculateBoundingBox();
            swap.seed = plant.x * 12.9f + plant.y * 78.2f;
            swap.turn = (float) ((Math.sin(swap.seed) * 43758.5453) % 1.0) * 180f;
            tufts.put(plant, swap);
        }
    }

    /** Called as a frame starts to be drawn: puts the models in for the plants near the eye. */
    void drawStarts(boolean on, float time) {
        if (failed || !on) return;
        // The game may have emptied its store of models since tick (a level loading in this frame): what was
        // made is freed, so nothing goes in until tick has begun again.
        if (Voxels.storeGeneration() != storeSeen) return;
        try {
            Vector3 eye = Main.centreOf(com.interrupt.dungeoneer.GameManager.renderer.camera);
            int count = 0;
            for (Map.Entry<Foliage, Swap> entry : tufts.entrySet()) {
                Foliage plant = entry.getKey();
                Swap swap = entry.getValue();
                if (swap.in || !plant.isActive || plant.tex != swap.tex || plant.drawable == null) continue;
                if (eye.dst(plant.x, eye.y, plant.y) > NEAR) continue;
                swap.drawable = plant.drawable;
                swap.shader = plant.shader;
                plant.shader = null;   // the picture's swaying shader is for pictures, not models
                swap.mesh.update(plant);
                swap.mesh.rotZ = swap.turn;
                // A little sway from the root, each in its own time.
                swap.mesh.rotX = 2.5f * (float) Math.sin(time * 1.3f + swap.seed);
                swap.mesh.rotY = 2.5f * (float) Math.cos(time * 1.1f + swap.seed * 1.7f);
                swap.mesh.update();
                plant.drawable = swap.mesh;
                swap.in = true;
                count++;
            }
            if (!announced && count > 0) {
                announced = true;
                System.out.println("[Delver HD] plants are solid");
            }
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            System.out.println("[Delver HD] plants stay flat: " + problem);
        }
    }

    /** Called before the game runs again (and so before it can save): puts its own drawings back. */
    void drawEnds() {
        for (Map.Entry<Foliage, Swap> each : tufts.entrySet()) {
            Swap swap = each.getValue();
            if (!swap.in) continue;
            Foliage plant = each.getKey();
            plant.drawable = swap.drawable;
            plant.shader = swap.shader;
            swap.in = false;
        }
    }

    /** A plant's picture as two crossed solid layers, placed and sized as the game draws the picture. */
    private Made modelFor(TextureAtlas atlas, int tex, float scale) {
        if (atlas == null || atlas.filename == null || atlas.filename.isEmpty()) return null;
        String key = atlas.name + "/" + tex + "/" + scale;
        if (made.containsKey(key)) return made.get(key);
        Made model = null;
        Pixmap sheet = Art.loadPixmap(atlas.filename);
        try {
            Voxels.Picture picture = Voxels.read(sheet, atlas.columns, tex);
            if (picture != null && tex < atlas.getClippedSizeMod().length) {
                int n = picture.size, left = n, right = -1;
                for (int y = 0; y < n; y++) {
                    for (int x = 0; x < n; x++) {
                        if (!picture.solid[y * n + x]) continue;
                        left = Math.min(left, x);
                        right = Math.max(right, x);
                    }
                }
                String textureName = "hd-item/plant/" + atlas.name + "/" + tex;
                Voxels.ensureTexture(picture, textureName);
                // As RoundModels: as big and as high as the game draws the picture. The whole cell is as tall as
                // the sheet's scale, and the game puts the middle of what it crops out of the cell at the atlas's
                // offset (not scaled) below the thing's height. Not sized by the rows made solid here: the game
                // crops to fainter pixels than those, and a picture with a soft edge (a pack's, or one made
                // smaller) would come out bigger than the game draws it, by as much as the edge is wide.
                float unit = atlas.scale;
                float middle = (0.5f - atlas.getSpriteOffsets()[tex].y - atlas.y_offset) / Math.max(scale, 0.01f);
                float originY = Voxels.cropMiddleRow(atlas, tex, n) + middle * n / unit;
                Mesh mesh = crossed(picture, unit, (left + right + 1) * 0.5f, originY);
                if (mesh != null) {
                    model = new Made();
                    model.mesh = mesh;
                    model.name = "hd-item/plant/" + key;
                    model.texture = textureName;
                    Voxels.remember(model.name, mesh);
                }
            }
        } finally {
            sheet.dispose();
        }
        made.put(key, model);
        return model;
    }

    /** Two layers of the picture, a pixel deep, crossed at right angles about the upright through originX. */
    private static Mesh crossed(Voxels.Picture picture, float unit, float originX, float originY) {
        int n = picture.size;
        float pixel = unit / n, half = pixel * 0.5f;
        FloatArray vertices = new FloatArray();
        ShortArray indices = new ShortArray();
        for (int layer = 0; layer < 2; layer++) {
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    if (!solid(picture, x, y)) continue;
                    float a0 = (x - originX) * pixel, a1 = a0 + pixel;
                    float y0 = (originY - y - 1) * pixel, y1 = y0 + pixel;
                    float u = (x + 0.5f) / n, v = (y + 0.5f) / n;
                    TorchModels.box(vertices, indices, layer, a0, a1, y0, y1, -half, half, u, v,
                            !solid(picture, x - 1, y), !solid(picture, x + 1, y), !solid(picture, x, y - 1), !solid(picture, x, y + 1));
                }
            }
        }
        if (vertices.size == 0 || vertices.size / 8 > 32000) return null;
        Mesh mesh = new Mesh(true, vertices.size / 8, indices.size,
                VertexAttribute.Position(), VertexAttribute.Normal(), VertexAttribute.TexCoords(0));
        mesh.setVertices(vertices.toArray());
        mesh.setIndices(indices.toArray());
        return mesh;
    }

    private static boolean solid(Voxels.Picture picture, int x, int y) {
        return x >= 0 && y >= 0 && x < picture.size && y < picture.size && picture.solid[y * picture.size + x];
    }
}
