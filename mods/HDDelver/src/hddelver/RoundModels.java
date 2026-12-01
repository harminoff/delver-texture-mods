package hddelver;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ShortArray;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.entities.Breakable;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.Drawable;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.gfx.drawables.DrawableSprite;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Pots, urns and eggs (the game's breakables drawn as a flat picture turned to the eye) made round: the
 * outline of the picture, row by row, is spun about its middle into a solid shape, and the picture is
 * wrapped round it, the front of it on the front and the same again behind. As big as the picture, where
 * it stands, and shaking as it does when struck. A picture that isn't near enough the same on both sides
 * (a bush, say) is left flat.
 *
 * Doom's own upright round things, as Doom Delver brings them in (columns, lamps, torches, candles, burning
 * barrels: flat pictures that are no more than Sprites), are spun round the same way, picked by the name
 * of their picture in Doom Delver's list (see DoomFlames). Its others (candelabras, trees, bodies) and
 * Delver's own pictures are left as they are.
 *
 * As with items, nothing of it is saved: the models go in as a frame starts to be drawn and the game's own
 * drawings are back before the game next runs.
 */
final class RoundModels {
    /** Sides round a shape. */
    private static final int SIDES = 16;

    private static final class Made {
        Mesh mesh;
        String name, texture;
    }

    private static final class Swap {
        DrawableMesh mesh;
        Made made;
        int tex;
        Drawable drawable;
        String meshFile, textureFile, lastMeshFile, lastTextureFile;
        float yOffset, turned;
        boolean in, plain;   // plain: a Sprite of Doom's, whose drawing alone is swapped
    }

    private final Map<String, Made> made = new HashMap<String, Made>();
    private final Map<Entity, Swap> round = new java.util.HashMap<Entity, Swap>();
    /** Doom Delver's names for its pictures, to know Doom's round things by. */
    private DoomFlames doom;

    void useDoomNames(DoomFlames names) {
        doom = names;
    }
    private Level level;
    private int age;
    private boolean failed, announced;

    /** The store of textures and models the models were made in (see Voxels.storeGeneration). */
    private int storeSeen = -1;

    /** Called once a frame with the game's own drawings back in place: finds pots and the like about. */
    void tick(Level now, boolean on) {
        if (failed || now == null) return;
        try {
            // A new level, or the game has emptied its store of textures and models (as a level loads): begin again.
            int store = Voxels.storeGeneration();
            if (now != level || store != storeSeen) {
                storeSeen = store;
                level = now;
                made.clear();
                round.clear();
                age = 0;
            }
            if (!on) {
                round.clear();
                return;
            }
            if (age-- <= 0) {
                age = 30;
                take(now.entities);
                take(now.non_collidable_entities);
                take(now.static_entities);
            }
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] pots stay flat: " + problem);
        }
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (entity == null || !entity.isActive || round.containsKey(entity)) continue;
            boolean plain = entity.getClass() == com.interrupt.dungeoneer.entities.Sprite.class;
            if (plain) {
                if (doom == null || entity.spriteAtlas == null || !doom.isRound(entity.spriteAtlas, entity.tex)) continue;
            } else if (!(entity instanceof Breakable) || !((Breakable) entity).drawAsSprite) {
                continue;
            }
            Made model = modelFor(TextureAtlas.getCachedRegion(entity.spriteAtlas != null ? entity.spriteAtlas : "sprite"), entity.tex, entity.scale, plain);
            if (model == null) continue;
            Swap swap = new Swap();
            swap.made = model;
            swap.plain = plain;
            swap.tex = entity.tex;
            swap.mesh = new DrawableMesh(model.name, model.texture);
            swap.mesh.loadedMesh = model.mesh;
            swap.mesh.bbox = model.mesh.calculateBoundingBox();
            round.put(entity, swap);
        }
    }

    /** Called as a frame starts to be drawn: puts the round shapes in. */
    void drawStarts(boolean on) {
        if (failed || !on) return;
        // The game may have emptied its store of models since tick (a level loading in this frame): what was
        // made is freed, so nothing goes in until tick has begun again.
        if (Voxels.storeGeneration() != storeSeen) return;
        try {
            for (Iterator<Map.Entry<Entity, Swap>> each = round.entrySet().iterator(); each.hasNext(); ) {
                Map.Entry<Entity, Swap> entry = each.next();
                Swap swap = entry.getValue();
                if (swap.in) continue;   // in already: what it keeps to put back would be our own model
                if (swap.plain) {
                    // A Sprite of Doom's asks its drawing to follow it and nothing more: for the frame the drawing is ours.
                    Entity thing = entry.getKey();
                    if (!thing.isActive || thing.tex != swap.tex || !(thing.drawable instanceof DrawableSprite)) {
                        each.remove();
                        continue;
                    }
                    swap.drawable = thing.drawable;
                    thing.drawable = swap.mesh;
                    swap.in = true;
                    continue;
                }
                Breakable pot = (Breakable) entry.getKey();
                if (!pot.isActive || pot.tex != swap.tex || !pot.drawAsSprite || (pot.drawable != null && !(pot.drawable instanceof DrawableSprite))) {
                    each.remove();   // broken, gone, or changed: found again if it is still about
                    continue;
                }
                // The game asks each thing for its drawing again just before drawing it, and one drawn as a
                // picture makes a picture again. For the frame it is a model of ours, which the game then keeps
                // as it keeps its own (barrels, crates): its files are ours, already loaded.
                swap.drawable = pot.drawable;
                swap.meshFile = pot.meshFile;
                swap.textureFile = pot.textureFile;
                swap.lastMeshFile = pot.lastMeshFile;
                swap.lastTextureFile = pot.lastTextureFile;
                swap.yOffset = pot.yOffset;
                swap.turned = pot.rotation.y;
                pot.drawAsSprite = false;
                pot.meshFile = swap.made.name;
                pot.textureFile = swap.made.texture;
                pot.lastMeshFile = pot.meshFile;
                pot.lastTextureFile = pot.textureFile;
                // A model's drawing takes the thing's height offset twice over (a picture's once): half of it each time.
                pot.yOffset = swap.yOffset * 0.5f;
                // Shaken when struck: the game rolls the picture; the shape is tipped the same way.
                pot.rotation.y = swap.turned + pot.roll;
                pot.drawable = swap.mesh;
                swap.in = true;
            }
            if (!announced && !round.isEmpty()) {
                announced = true;
                System.out.println("[Delver HD] pots are round");
            }
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            System.out.println("[Delver HD] pots stay flat: " + problem);
        }
    }

    /** Called before the game runs again (and so before it can save): puts its own drawings back. */
    void drawEnds() {
        for (Map.Entry<Entity, Swap> each : round.entrySet()) {
            Swap swap = each.getValue();
            if (!swap.in) continue;
            if (swap.plain) {
                each.getKey().drawable = swap.drawable;
                swap.in = false;
                continue;
            }
            Breakable pot = (Breakable) each.getKey();
            pot.drawable = swap.drawable;
            pot.drawAsSprite = true;
            pot.meshFile = swap.meshFile;
            pot.textureFile = swap.textureFile;
            pot.lastMeshFile = swap.lastMeshFile;
            pot.lastTextureFile = swap.lastTextureFile;
            pot.yOffset = swap.yOffset;
            pot.rotation.y = swap.turned;
            swap.in = false;
        }
    }

    /** A picture spun round, or null if it isn't round (or has nothing in it). */
    private Made modelFor(TextureAtlas atlas, int tex, float scale, boolean chosen) {
        if (atlas == null || atlas.filename == null || atlas.filename.isEmpty()) return null;
        String key = atlas.name + "/" + tex + "/" + scale;
        if (made.containsKey(key)) return made.get(key);
        Made model = null;
        Pixmap sheet = Art.loadPixmap(atlas.filename);
        try {
            Voxels.Picture picture = Voxels.read(sheet, atlas.columns, tex);
            // Doom's are chosen by name: a lamp's glow or a torch's flame is not drawn the same on both sides.
            if (picture != null && (chosen || symmetric(picture))) {
                String textureName = "hd-item/round/" + key;
                // Doom's lamps glow by themselves; Doom's fires leave their flames out of the shape, so that the
                // living flame (DoomFlames) burns on top of it rather than inside it.
                boolean[] burning = chosen && doom != null ? doom.burningPixels(picture, atlas.name, tex) : null;
                boolean lamp = burning != null && doom.isLamp(atlas.name, tex);
                if (lamp) picture.glow = burning;
                Voxels.ensureTexture(picture, textureName);
                // Placed as the game places the picture: its middle at the thing's height less the sheet's offset.
                // As big and as high as the game draws the picture: cropped to what is drawn in it, that is as
                // tall as the atlas says, scaled by the thing's scale (applied to the model when drawn), with its
                // middle at the atlas's offset (not scaled) below the thing's height.
                int top = -1, bottom = -1;
                for (int y = 0; y < picture.size; y++) {
                    for (int x = 0; x < picture.size; x++) {
                        if (!picture.solid[y * picture.size + x]) continue;
                        if (top < 0) top = y;
                        bottom = y;
                    }
                }
                float tall = atlas.getClippedSizeMod()[tex].y * atlas.scale;          // the cropped picture, before the thing's scale
                float unit = tall * picture.size / (bottom - top + 1);                 // the whole picture's height
                // The game draws a picture's crop offset scaled by the sheet's scale and the thing's (Doom's sheets
                // are drawn twice as big): Doom's things are placed as it does, or a lamp low in its picture floats.
                // Pots (the sheet and the thing at scale 1, nearly always) stay as they were made.
                float offset = atlas.getSpriteOffsets()[tex].y * (chosen ? atlas.scale * scale : 1f);
                float middle = (0.5f - offset - atlas.y_offset) / Math.max(scale, 0.01f);
                float middleRow = (top + bottom + 1) * 0.5f;
                if (burning != null && !lamp) {
                    for (int i = 0; i < burning.length; i++) if (burning[i]) picture.solid[i] = false;
                }
                Mesh mesh = lathe(picture, unit, middleRow + middle * picture.size / unit);
                if (mesh != null) {
                    model = new Made();
                    model.mesh = mesh;
                    model.name = "hd-item/round/" + key;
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

    /** Whether nearly all of a picture's solid pixels have a solid pixel opposite them about its middle. */
    private static boolean symmetric(Voxels.Picture picture) {
        int n = picture.size, left = n, right = -1;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (!picture.solid[y * n + x]) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
            }
        }
        if (right < 0) return false;
        int solid = 0, matched = 0;
        for (int y = 0; y < n; y++) {
            for (int x = left; x <= right; x++) {
                if (!picture.solid[y * n + x]) continue;
                solid++;
                int mirror = left + right - x;
                if (mirror >= 0 && mirror < n && picture.solid[y * n + mirror]) matched++;
            }
        }
        return solid > 8 && matched >= solid * 0.85f;
    }

    /**
     * The outline of a picture spun about its middle: each row of the picture a band round the shape, as
     * wide as the row's solid pixels, with flat ends top and bottom. The picture is wrapped round it so that
     * seen from any side it looks as the picture does from the front. A pixel is one part in the picture's
     * size of unit; originY in pixels from the picture's top is the model's origin.
     */
    static Mesh lathe(Voxels.Picture picture, float unit, float originY) {
        int n = picture.size;
        float pixel = unit / n;
        // Each row's left and right (solid pixels), and the middle the whole is spun about.
        float[] radius = new float[n];
        float[] middle = new float[n];
        int top = -1, bottom = -1;
        float axis = 0f;
        int rows = 0;
        for (int y = 0; y < n; y++) {
            int l = -1, r = -1;
            for (int x = 0; x < n; x++) {
                if (!picture.solid[y * n + x]) continue;
                if (l < 0) l = x;
                r = x;
            }
            if (l < 0) {
                radius[y] = 0f;
                continue;
            }
            radius[y] = (r - l + 1) * 0.5f;
            middle[y] = (l + r + 1) * 0.5f;
            axis += middle[y];
            rows++;
            if (top < 0) top = y;
            bottom = y;
        }
        if (rows < 2) return null;
        axis /= rows;
        FloatArray vertices = new FloatArray();
        ShortArray indices = new ShortArray();
        float ax = (axis - n * 0.5f) * pixel;
        // Rings at the middle of each row, plus the top of the first and the bottom of the last.
        int ringCount = bottom - top + 3;
        float[] ringY = new float[ringCount];
        float[] ringR = new float[ringCount];
        float[] ringV = new float[ringCount];
        for (int k = 0; k < ringCount; k++) {
            float row;
            if (k == 0) row = top;
            else if (k == ringCount - 1) row = bottom + 1;
            else row = top + (k - 1) + 0.5f;
            int y = Math.min(Math.max((int) Math.floor(row == bottom + 1 ? bottom : row), top), bottom);
            ringY[k] = (originY - row) * pixel;
            ringR[k] = Math.max(radius[y], 0.5f) * pixel;
            ringV[k] = (Math.min(Math.max(row, top + 0.5f), bottom + 0.5f)) / n;
        }
        // The sides.
        for (int k = 0; k < ringCount; k++) {
            float slope = 0f;
            if (k > 0 && k < ringCount - 1) slope = (ringR[k + 1] - ringR[k - 1]) / Math.max(ringY[k - 1] - ringY[k + 1], 0.0001f);
            for (int s = 0; s <= SIDES; s++) {
                double a = s * Math.PI * 2.0 / SIDES;
                float c = (float) Math.cos(a), sn = (float) Math.sin(a);
                float x = ax + ringR[k] * sn, z = ringR[k] * c;
                // The picture seen from the front: across it is how far across the shape this point lies. Not
                // out to the picture's edge, where the dark outline is drawn: seen from the side, that would be
                // drawn out round the whole curve in dark bands. The outline is the shape's own edge now.
                int row = Math.min(Math.max((int) (ringV[k] * n), top), bottom);
                float u = (middle[row] + sn * Math.max(radius[row] - 1.5f, radius[row] * 0.5f)) / n;
                u = Math.min(Math.max(u, 0.5f / n), 1f - 0.5f / n);
                float nx = sn, ny = slope, nz = c;
                float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                vertices.addAll(x, ringY[k], z, nx / len, ny / len, nz / len, u, ringV[k]);
            }
        }
        for (int k = 0; k < ringCount - 1; k++) {
            for (int s = 0; s < SIDES; s++) {
                short a = (short) (k * (SIDES + 1) + s), b = (short) (a + 1), c = (short) (a + SIDES + 1), d = (short) (c + 1);
                indices.addAll(a, c, b, b, c, d);   // wound so the outside faces out (the game culls the back)
            }
        }
        // The ends: flat discs, coloured from the middle of the top and bottom rows.
        for (int end = 0; end < 2; end++) {
            int k = end == 0 ? 0 : ringCount - 1;
            float ny = end == 0 ? 1f : -1f;
            int row = end == 0 ? top : bottom;
            float u = middle[row] / n, v = (row + 0.5f) / n;
            short centre = (short) (vertices.size / 8);
            vertices.addAll(ax, ringY[k], 0f, 0f, ny, 0f, u, v);
            for (int s = 0; s <= SIDES; s++) {
                double a = s * Math.PI * 2.0 / SIDES;
                vertices.addAll(ax + ringR[k] * (float) Math.sin(a), ringY[k], ringR[k] * (float) Math.cos(a), 0f, ny, 0f, u, v);
            }
            for (int s = 0; s < SIDES; s++) {
                short a = (short) (centre + 1 + s), b = (short) (a + 1);
                // The top faces up and the bottom down (the game culls faces turned away).
                if (end == 0) indices.addAll(centre, a, b);
                else indices.addAll(centre, b, a);
            }
        }
        Mesh mesh = new Mesh(true, vertices.size / 8, indices.size,
                VertexAttribute.Position(), VertexAttribute.Normal(), VertexAttribute.TexCoords(0));
        mesh.setVertices(vertices.toArray());
        mesh.setIndices(indices.toArray());
        return mesh;
    }
}
