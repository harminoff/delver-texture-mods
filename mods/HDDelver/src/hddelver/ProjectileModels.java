package hddelver;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.projectiles.Missile;
import com.interrupt.dungeoneer.entities.projectiles.Projectile;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.Drawable;
import com.interrupt.dungeoneer.gfx.drawables.DrawableBeam;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Things in flight, no longer flat.
 *
 * Arrows, bolts and thrown things (the game's Missile) are drawn by the game as two flat pictures crossed
 * along the way they fly. Here each is made solid from its own picture, every pixel a little block, as
 * long and as tall as the game draws it and pointing the same way: in flight, stuck in a wall, lying on
 * the floor.
 *
 * Magic (the game's Projectile that glows) is a flat picture turned to the eye. While a frame is drawn
 * the picture is hidden, and the HD filter draws the bolt in its place: a hot core with a glow round it
 * and a streak left behind along its flight (bolts). Its light, halo and sparks stay the game's.
 *
 * As with items, nothing of it is ever saved: the models go in as a frame starts to be drawn and the
 * game's own drawings are back before the game next runs.
 */
final class ProjectileModels {
    static final int BOLTS = 8;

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
        boolean in;
    }

    private final Map<String, Made> made = new HashMap<String, Made>();
    private final Map<Missile, Swap> missiles = new IdentityHashMap<Missile, Swap>();
    private final Array<Projectile> magic = new Array<Projectile>();
    private final Array<Projectile> hidden = new Array<Projectile>();
    private Level level;
    private boolean failed, announced;
    private final Vector3 work = new Vector3();

    /** Called once a frame with the game's own drawings back in place: finds what is flying. */
    void tick(Level now, boolean on) {
        if (failed || now == null) return;
        try {
            if (now != level) {
                level = now;
                made.clear();
                missiles.clear();
            }
            magic.clear();
            if (!on) {
                missiles.clear();
                return;
            }
            // Every frame: things in flight come and go quickly.
            take(now.entities);
            take(now.non_collidable_entities);
            take(now.static_entities);
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[HD Delver] things in flight stay flat: " + problem);
        }
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (!entity.isActive) continue;
            if (entity instanceof Missile) {
                Missile missile = (Missile) entity;
                if (missiles.containsKey(missile)) continue;
                repair(missile);
                if (!(missile.drawable instanceof DrawableBeam)) continue;   // the game, or a mod, gave it a model
                Made model = modelFor(missile.getTextureAtlas(), missile.tex);
                if (model == null) continue;
                Swap swap = new Swap();
                swap.made = model;
                swap.tex = missile.tex;
                swap.mesh = new DrawableMesh(model.name, model.texture);
                swap.mesh.loadedMesh = model.mesh;
                swap.mesh.bbox = model.mesh.calculateBoundingBox();
                swap.mesh.scaleVector = new Vector3(1f, 1f, 1f);
                missiles.put(missile, swap);
            } else if (entity instanceof Projectile && entity.fullbrite && !entity.hidden) {
                magic.add((Projectile) entity);
            }
        }
    }

    /** Should a save ever have caught a missile with its model in, it is given its own drawing back. */
    private static void repair(Missile missile) {
        if (missile.meshFile != null && missile.meshFile.startsWith("hd-item/")) {
            missile.meshFile = null;
            missile.textureFile = "";
            missile.lastMeshFile = null;
            missile.lastTextureFile = null;
            missile.drawable = null;
            missile.setDirection();
        }
    }

    /** Called as a frame starts to be drawn: puts the models in, and hides the pictures of magic. */
    void drawStarts(boolean on) {
        if (failed || !on) return;
        try {
            for (Iterator<Map.Entry<Missile, Swap>> each = missiles.entrySet().iterator(); each.hasNext(); ) {
                Map.Entry<Missile, Swap> entry = each.next();
                Missile missile = entry.getKey();
                Swap swap = entry.getValue();
                if (!missile.isActive || missile.tex != swap.tex || !(missile.drawable instanceof DrawableBeam)) {
                    each.remove();
                    continue;
                }
                DrawableBeam beam = (DrawableBeam) missile.drawable;
                TextureAtlas atlas = beam.atlas != null ? beam.atlas : missile.getTextureAtlas();
                // The game scales the crossed pictures by the sheet's scale twice over.
                float unit = atlas != null ? atlas.scale * atlas.scale : 1f;
                // As long and as tall as the crossed pictures, pointing their way, and centred where they are.
                float length = beam.size * unit, tall = beam.scale * unit;
                work.set(beam.dir);
                if (work.isZero(0.0001f)) work.set(1f, 0f, 0f);
                work.nor();
                swap.mesh.update(missile);
                swap.mesh.dir.set(work);
                swap.mesh.scaleVector.set(tall, tall, length);
                float back = beam.size * 0.5f * beam.centerOffset;
                swap.mesh.drawOffset.set(-work.x * back, -work.z * back, 0.5f - work.y * back);
                swap.mesh.fullbrite = beam.fullbrite;
                swap.mesh.update();
                putIn(missile, swap);
            }
            hidden.clear();
            for (int i = 0; i < magic.size; i++) {
                Projectile bolt = magic.get(i);
                if (!bolt.isActive || bolt.hidden) continue;
                bolt.hidden = true;
                hidden.add(bolt);
            }
            if (!announced && (!missiles.isEmpty() || hidden.size > 0)) {
                announced = true;
                System.out.println("[HD Delver] things in flight are solid");
            }
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            System.out.println("[HD Delver] things in flight stay flat: " + problem);
        }
    }

    private static void putIn(Missile missile, Swap swap) {
        swap.drawable = missile.drawable;
        swap.meshFile = missile.meshFile;
        swap.textureFile = missile.textureFile;
        swap.lastMeshFile = missile.lastMeshFile;
        swap.lastTextureFile = missile.lastTextureFile;
        missile.meshFile = swap.made.name;
        missile.textureFile = swap.made.texture;
        missile.lastMeshFile = swap.made.name;
        missile.lastTextureFile = swap.made.texture;
        missile.drawable = swap.mesh;
        swap.in = true;
    }

    /** Called before the game runs again (and so before it can save): puts its own drawings back. */
    void drawEnds() {
        for (Map.Entry<Missile, Swap> each : missiles.entrySet()) {
            Missile missile = each.getKey();
            Swap swap = each.getValue();
            if (!swap.in) continue;
            missile.drawable = swap.drawable;
            missile.meshFile = swap.meshFile;
            missile.textureFile = swap.textureFile;
            missile.lastMeshFile = swap.lastMeshFile;
            missile.lastTextureFile = swap.lastTextureFile;
            swap.in = false;
        }
        for (int i = 0; i < hidden.size; i++) hidden.get(i).hidden = false;
        hidden.clear();
    }

    /**
     * The nearest glowing bolts, for the HD filter: where each is in the level (across, up, along) and how
     * big (w); which way and how far it travels in a fiftieth of a second (its streak); and its colour.
     */
    int bolts(float[] at, float[] way, float[] colour, Vector3 eye, float reach) {
        int count = 0;
        float[] distances = new float[BOLTS];
        for (int i = 0; i < magic.size; i++) {
            Projectile bolt = magic.get(i);
            if (!bolt.isActive) continue;
            float x = bolt.x, up = bolt.z + bolt.yOffset, along = bolt.y;
            float distance = eye.dst(x, up, along);
            if (distance > reach) continue;
            int slot = count < BOLTS ? count++ : -1;
            if (slot < 0) {
                float furthest = distance;
                for (int k = 0; k < BOLTS; k++) {
                    if (distances[k] > furthest) {
                        furthest = distances[k];
                        slot = k;
                    }
                }
                if (slot < 0) continue;
            }
            distances[slot] = distance;
            at[slot * 4] = x;
            at[slot * 4 + 1] = up;
            at[slot * 4 + 2] = along;
            at[slot * 4 + 3] = 0.13f * Math.max(bolt.scale, 0.3f);
            // The game moves things this much each sixtieth of a second; the streak is a few of those long.
            way[slot * 3] = bolt.xa * 3f;
            way[slot * 3 + 1] = bolt.za * 3f;
            way[slot * 3 + 2] = bolt.ya * 3f;
            com.badlogic.gdx.graphics.Color c = bolt.color != null ? bolt.color : com.badlogic.gdx.graphics.Color.WHITE;
            colour[slot * 3] = c.r;
            colour[slot * 3 + 1] = c.g;
            colour[slot * 3 + 2] = c.b;
        }
        return count;
    }

    /**
     * A missile's picture made solid, a unit long and a unit high, its picture's width along its length and
     * what is drawn in it (an arrow corner to corner, as item pictures have it) turned straight along it.
     */
    private Made modelFor(TextureAtlas atlas, int tex) {
        if (atlas == null || atlas.filename == null || atlas.filename.isEmpty()) return null;
        String key = atlas.name + "/" + tex;
        if (made.containsKey(key)) return made.get(key);
        Made model = null;
        Pixmap sheet = Art.loadPixmap(atlas.filename);
        try {
            Voxels.Picture picture = Voxels.read(sheet, atlas.columns, tex);
            if (picture != null) {
                String textureName = "hd-item/missile/" + key;
                if (!Art.cachedTextures.containsKey(textureName)) Voxels.texture(picture, textureName);
                Mesh mesh = Voxels.mesh(picture, 1f, picture.size * 0.5f, picture.size * 0.5f, 1f);
                if (mesh != null) {
                    Voxels.alignLongWay(mesh, picture);
                    Voxels.turnLengthwise(mesh);
                    model = new Made();
                    model.mesh = mesh;
                    model.name = "hd-item/missile/" + key;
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
}
