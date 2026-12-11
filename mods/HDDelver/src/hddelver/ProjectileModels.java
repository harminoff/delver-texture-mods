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
    static final int SPARKS = 32;
    static final int BURSTS = 4;
    static final int BEAMS = 6;
    /** Kept rather than made each frame: the garbage collector has less to clear. */
    private final float[] boltDistances = new float[BOLTS], sparkDistances = new float[SPARKS], beamDistances = new float[BEAMS];
    /** How long a burst lasts, in seconds. */
    static final float BURST_TIME = 0.5f;
    /** For the test room: where a burst goes off, again and again (across, up, along, and r, g, b). */
    static float[] testBurst;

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
    private final Map<Missile, Swap> missiles = new java.util.HashMap<Missile, Swap>();
    private final java.util.Set<Missile> missilesAbout = java.util.Collections.newSetFromMap(new java.util.HashMap<Missile, Boolean>());
    private final Array<Projectile> magic = new Array<Projectile>();
    /** Beams of magic (the Storm wand's lightning, the Demonhorn Staff's beam): drawn whole by the filter. */
    private final Array<com.interrupt.dungeoneer.entities.projectiles.BeamProjectile> beams = new Array<com.interrupt.dungeoneer.entities.projectiles.BeamProjectile>();
    /** The beams that have hit something (and so burst), and the way each was last seen going. */
    private final java.util.Set<Projectile> burstBeams = java.util.Collections.newSetFromMap(new java.util.HashMap<Projectile, Boolean>());
    private final Map<Projectile, float[]> beamWays = new java.util.HashMap<Projectile, float[]>();
    private final Array<Projectile> hidden = new Array<Projectile>();
    /** Each bolt seen last frame, and where it was and its colour: one gone since has hit something. */
    private final Map<Projectile, float[]> lastBolts = new java.util.HashMap<Projectile, float[]>();
    private final java.util.Set<Projectile> seenBolts = java.util.Collections.newSetFromMap(new java.util.HashMap<Projectile, Boolean>());
    /** Bursts going off: across, up, along, r, g, b, and when (the game's clock), one after another. */
    private final float[] bursts = new float[BURSTS * 7];
    private int nextBurst;
    private float testBurstAt = -10f;
    /** Glowing particles round about (sparks, and the game's flat flashes and rings), and those hidden. */
    private final Array<com.interrupt.dungeoneer.entities.Particle> glowing = new Array<com.interrupt.dungeoneer.entities.Particle>();
    private final Array<com.interrupt.dungeoneer.entities.Particle> hiddenGlow = new Array<com.interrupt.dungeoneer.entities.Particle>();
    private final com.interrupt.dungeoneer.entities.Particle[] chosenSparks = new com.interrupt.dungeoneer.entities.Particle[SPARKS];
    private int sparkCount;
    private java.lang.reflect.Field animationField;
    private boolean animationUnreadable;
    private Level level;
    private boolean failed, announced;
    private final Vector3 work = new Vector3();

    /** The store of textures and models the models were made in (see Voxels.storeGeneration). */
    private int storeSeen = -1;

    /** Called once a frame with the game's own drawings back in place: finds what is flying. */
    void tick(Level now, boolean on) {
        if (failed || now == null) return;
        try {
            // A new level, or the game has emptied its store of textures and models (as a level loads): begin again.
            int store = Voxels.storeGeneration();
            if (now != level || store != storeSeen) {
                storeSeen = store;
                level = now;
                made.clear();
                missiles.clear();
            }
            magic.clear();
            beams.clear();
            glowing.clear();
            if (!on) {
                burstBeams.clear();
                beamWays.clear();
                missiles.clear();
                lastBolts.clear();
                return;
            }
            // Every frame: things in flight come and go quickly.
            missilesAbout.clear();
            take(now.entities);
            take(now.non_collidable_entities);
            take(now.static_entities);
            // Picked up (or otherwise gone from the level) but still "active": left alone.
            missiles.keySet().retainAll(missilesAbout);
            // A bolt seen last frame and gone now (the game puts out a bolt that hits) bursts where it was.
            seenBolts.clear();
            for (int i = 0; i < magic.size; i++) seenBolts.add(magic.get(i));
            for (Map.Entry<Projectile, float[]> each : lastBolts.entrySet()) {
                if (!seenBolts.contains(each.getKey())) burst(each.getValue());
            }
            lastBolts.clear();
            noteBeams();
            for (int i = 0; i < magic.size; i++) {
                Projectile bolt = magic.get(i);
                com.badlogic.gdx.graphics.Color c = bolt.color != null ? bolt.color : com.badlogic.gdx.graphics.Color.WHITE;
                lastBolts.put(bolt, new float[] {bolt.x, bolt.z + bolt.yOffset, bolt.y, c.r, c.g, c.b});
            }
            shotsTick();
            if (testBurst != null && com.interrupt.dungeoneer.gfx.GlRenderer.time - testBurstAt > BURST_TIME * 1.77f) burst(testBurst);
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] things in flight stay flat: " + problem);
        }
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            // A gun's shot: the game puts out its flash and its puff as soon as they have gone off.
            if (entity instanceof com.interrupt.dungeoneer.entities.Explosion) noteShot((com.interrupt.dungeoneer.entities.Explosion) entity);
            if (!entity.isActive) continue;
            if (entity instanceof Missile) {
                Missile missile = (Missile) entity;
                missilesAbout.add(missile);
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
            } else if (entity instanceof com.interrupt.dungeoneer.entities.projectiles.BeamProjectile && !entity.hidden) {
                beams.add((com.interrupt.dungeoneer.entities.projectiles.BeamProjectile) entity);
            } else if (entity instanceof Projectile && entity.fullbrite && !entity.hidden) {
                magic.add((Projectile) entity);
            } else if (entity instanceof com.interrupt.dungeoneer.entities.Particle && entity.fullbrite && !entity.hidden) {
                glowing.add((com.interrupt.dungeoneer.entities.Particle) entity);
            }
        }
    }

    private void burst(float[] at) {
        int slot = nextBurst;
        nextBurst = (nextBurst + 1) % BURSTS;
        System.arraycopy(at, 0, bursts, slot * 7, 6);
        bursts[slot * 7 + 6] = com.interrupt.dungeoneer.gfx.GlRenderer.time;
        if (at == testBurst) testBurstAt = com.interrupt.dungeoneer.gfx.GlRenderer.time;
    }

    /** How far through a burst is, 0 to 1; more than 1 when it is over. */
    private float burstAge(int i) {
        return (com.interrupt.dungeoneer.gfx.GlRenderer.time - bursts[i * 7 + 6]) / BURST_TIME;
    }

    /** Whether a particle is a spark (a small point of light), not a flash played as pictures, or a ring laid flat. */
    private boolean isSpark(com.interrupt.dungeoneer.entities.Particle p) {
        if (p.scale > 1.6f) return false;
        if (p.drawable instanceof com.interrupt.dungeoneer.gfx.drawables.DrawableSprite
                && !((com.interrupt.dungeoneer.gfx.drawables.DrawableSprite) p.drawable).billboard) return false;
        if (!animationUnreadable) {
            try {
                if (animationField == null) {
                    animationField = com.interrupt.dungeoneer.entities.Sprite.class.getDeclaredField("animation");
                    animationField.setAccessible(true);
                }
                Object animation = animationField.get(p);
                if (animation instanceof com.interrupt.dungeoneer.gfx.animation.SpriteAnimation
                        && ((com.interrupt.dungeoneer.gfx.animation.SpriteAnimation) animation).playing) return false;
            } catch (Exception unreadable) {
                animationUnreadable = true;
            }
        }
        return true;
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

    /**
     * The way each beam runs and whether it has hit: the way is from where it was cast to its head (a beam
     * that hits something at once stops before it is ever seen moving), else the way it moves. A beam bursts
     * where it hits, as it hits; it lingers, fading, a while after.
     */
    private final java.util.Set<Projectile> beamsSeen = java.util.Collections.newSetFromMap(new java.util.HashMap<Projectile, Boolean>());

    private void noteBeams() {
        java.util.Set<Projectile> seen = beamsSeen;
        seen.clear();
        for (int i = 0; i < beams.size; i++) {
            com.interrupt.dungeoneer.entities.projectiles.BeamProjectile beam = beams.get(i);
            seen.add(beam);
            work.set(beam.x - beam.startPos.x, beam.z - beam.startPos.z, beam.y - beam.startPos.y);
            if (work.len2() < 0.05f * 0.05f) work.set(beam.xa, beam.za, beam.ya);
            if (!work.isZero(0.000001f)) {
                float[] way = beamWays.get(beam);
                if (way == null) beamWays.put(beam, way = new float[3]);
                work.nor();
                way[0] = work.x;
                way[1] = work.y;
                way[2] = work.z;
            }
            if (beam.destroyTimer != null && burstBeams.add(beam)) {
                com.badlogic.gdx.graphics.Color c = beam.color != null ? beam.color : com.badlogic.gdx.graphics.Color.WHITE;
                burst(new float[] {beam.x, beam.z + beam.yOffset, beam.y, c.r, c.g, c.b});
            }
        }
        burstBeams.retainAll(seen);
        beamWays.keySet().retainAll(seen);
    }

    /** Called as a frame starts to be drawn: puts the models in, and hides the pictures of magic. */
    void drawStarts(boolean on) {
        if (failed || !on) return;
        // The game may have emptied its store of models since tick (a level loading in this frame): what was
        // made is freed, so nothing goes in until tick has begun again.
        if (Voxels.storeGeneration() != storeSeen) return;
        try {
            // Looked for again: what was cast or thrown out since the game last ran (a beam, a bolt, the ring
            // and sparks where one hit) is in the level now and would show as the game's picture for a frame.
            if (level != null) {
                magic.clear();
                beams.clear();
                glowing.clear();
                take(level.entities);
                take(level.non_collidable_entities);
                take(level.static_entities);
                noteBeams();
            }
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
            for (int i = 0; i < beams.size; i++) {
                Projectile beam = beams.get(i);
                if (!beam.isActive || beam.hidden) continue;
                beam.hidden = true;
                hidden.add(beam);
            }
            // The nearest sparks are drawn by the filter instead, and near a burst still going off the game's
            // flat flash and ring are hidden: the filter's burst is drawn in their place.
            Vector3 eye = Main.centreOf(com.interrupt.dungeoneer.GameManager.renderer.camera);
            hiddenGlow.clear();
            sparkCount = 0;
            float[] sparkDistance = sparkDistances;
            for (int i = 0; i < glowing.size; i++) {
                com.interrupt.dungeoneer.entities.Particle p = glowing.get(i);
                if (!p.isActive || p.hidden) continue;
                if (isSpark(p)) {
                    float distance = eye.dst(p.x, drawnAt(p), p.y);
                    if (distance > 12f) continue;
                    int slot = sparkCount < SPARKS - SHOT_SPARKS ? sparkCount++ : -1;
                    if (slot < 0) {
                        float furthest = distance;
                        for (int k = 0; k < sparkCount; k++) {
                            if (sparkDistance[k] > furthest) {
                                furthest = sparkDistance[k];
                                slot = k;
                            }
                        }
                        if (slot < 0) continue;
                    }
                    sparkDistance[slot] = distance;
                    chosenSparks[slot] = p;
                } else {
                    for (int b = 0; b < BURSTS; b++) {
                        float age = burstAge(b);
                        if (age < 0f || age > 1.2f) continue;
                        float dx = p.x - bursts[b * 7], dz = p.y - bursts[b * 7 + 2], dy = p.z + p.yOffset - bursts[b * 7 + 1];
                        if (dx * dx + dy * dy + dz * dz < 1.5f * 1.5f) {
                            p.hidden = true;
                            hiddenGlow.add(p);
                            break;
                        }
                    }
                }
            }
            for (int i = 0; i < sparkCount; i++) {
                chosenSparks[i].hidden = true;
                hiddenGlow.add(chosenSparks[i]);
            }
            if (!announced && (!missiles.isEmpty() || hidden.size > 0 || beams.size > 0)) {
                announced = true;
                System.out.println("[Delver HD] things in flight are solid");
            }
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            System.out.println("[Delver HD] things in flight stay flat: " + problem);
        }
    }

    private static void putIn(Missile missile, Swap swap) {
        if (swap.in) return;   // in already: what it keeps to put back would be our own model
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
        for (int i = 0; i < hiddenGlow.size; i++) hiddenGlow.get(i).hidden = false;
        hiddenGlow.clear();
    }

    /**
     * The nearest glowing bolts, for the HD filter: where each is in the level (across, up, along) and how
     * big (w); which way and how far it travels in a fiftieth of a second (its streak); and its colour.
     */
    int bolts(float[] at, float[] way, float[] colour, Vector3 eye, float reach) {
        int count = 0;
        float[] distances = boltDistances;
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
     * The nearest beams, for the HD filter: where its head is (across, up, along) and how thick (w); where it
     * starts, as the game draws it (no further back than its length), and how bright it still is (w: 1 in
     * flight, fading to 0 after it hits); its colour, and w: twice a number of its own (so it keeps its
     * shape from frame to frame), plus 1 for lightning.
     */
    int beams(float[] head, float[] tail, float[] colour, float[] fromHand, Vector3 eye, float reach) {
        int count = 0;
        float[] distances = beamDistances;
        for (int i = 0; i < beams.size; i++) {
            com.interrupt.dungeoneer.entities.projectiles.BeamProjectile beam = beams.get(i);
            if (!beam.isActive) continue;
            float[] way = beamWays.get(beam);
            if (way == null) continue;
            float x = beam.x, up = beam.z + beam.yOffset, along = beam.y;
            float length = Math.min(beam.startPos.dst(beam.x, beam.y, beam.z), beam.length);
            // Near enough if any of it is: the nearest of its head, its middle and its start.
            float distance = Math.min(eye.dst(x, up, along), Math.min(
                    eye.dst(x - way[0] * length * 0.5f, up - way[1] * length * 0.5f, along - way[2] * length * 0.5f),
                    eye.dst(x - way[0] * length, up - way[1] * length, along - way[2] * length)));
            if (distance > reach) continue;
            int slot = count < BEAMS ? count++ : -1;
            if (slot < 0) {
                float furthest = distance;
                for (int k = 0; k < BEAMS; k++) {
                    if (distances[k] > furthest) {
                        furthest = distances[k];
                        slot = k;
                    }
                }
                if (slot < 0) continue;
            }
            distances[slot] = distance;
            head[slot * 4] = x;
            head[slot * 4 + 1] = up;
            head[slot * 4 + 2] = along;
            head[slot * 4 + 3] = 0.05f * Math.max(beam.scale, 0.5f);
            tail[slot * 4] = x - way[0] * length;
            tail[slot * 4 + 1] = up - way[1] * length;
            tail[slot * 4 + 2] = along - way[2] * length;
            float fade = 1f;
            if (beam.destroyTimer != null && beam.destroyDelay != null && beam.destroyDelay > 0f) {
                fade = Math.max(0f, Math.min(1f, beam.destroyTimer / beam.destroyDelay));
            }
            tail[slot * 4 + 3] = fade;
            com.badlogic.gdx.graphics.Color c = beam.color != null ? beam.color : com.badlogic.gdx.graphics.Color.WHITE;
            colour[slot * 4] = c.r;
            colour[slot * 4 + 1] = c.g;
            colour[slot * 4 + 2] = c.b;
            boolean lightning = beam.damageType == com.interrupt.dungeoneer.entities.items.Weapon.DamageType.LIGHTNING;
            // Cast by the player: the game starts it at the eye; it is drawn from the wand in the hand instead.
            fromHand[slot] = com.interrupt.dungeoneer.game.Game.instance != null && beam.owner != null
                    && beam.owner == com.interrupt.dungeoneer.game.Game.instance.player ? 1f : 0f;
            colour[slot * 4 + 3] = (System.identityHashCode(beam) % 61) * 2f + (lightning ? 1f : 0f);
        }
        return count;
    }

    /**
     * The sparks drawn by the filter: where each is (across, up, along) and how big (w), the way it is
     * moving (as far as a few frames take it: its streak), and its colour as bright as it still is.
     */
    /**
     * How high the game draws a particle: at its height less its picture's crop offset (scaled by its sheet and
     * its size), as GlRenderer.renderDrawableSprite does. A spark lying on the floor is half a tile above it by
     * its own height, and drawn on the floor because its dot sits low in its picture.
     */
    static float drawnAt(com.interrupt.dungeoneer.entities.Particle p) {
        float up = p.z + p.yOffset;
        try {
            String name = p.spriteAtlas != null ? p.spriteAtlas : p.artType != null ? p.artType.toString() : "particle";
            com.interrupt.dungeoneer.gfx.TextureAtlas atlas = com.interrupt.dungeoneer.gfx.TextureAtlas.getCachedRegion(name);
            if (atlas == null) return up;
            com.badlogic.gdx.math.Vector2[] offsets = atlas.getSpriteOffsets();
            if (offsets == null || p.tex < 0 || p.tex >= offsets.length) return up - atlas.y_offset;
            return up - offsets[p.tex].y * atlas.scale * p.scale - atlas.y_offset;
        } catch (RuntimeException unknown) {
            return up;
        }
    }

    int sparks(float[] at, float[] way, float[] colour) {
        int count = 0;
        for (int i = 0; i < sparkCount; i++) {
            com.interrupt.dungeoneer.entities.Particle p = chosenSparks[i];
            if (p == null || !p.isActive) continue;
            // The game shrinks a spark to nothing well before it is gone: it fades and shrinks with it.
            float shrink = Math.min(1f, p.scale / Math.max(p.startScale, 0.01f));
            if (p.scale < 0.02f || shrink < 0.02f) continue;
            at[count * 4] = p.x;
            at[count * 4 + 1] = drawnAt(p);
            at[count * 4 + 2] = p.y;
            at[count * 4 + 3] = 0.014f * p.scale;
            way[count * 3] = p.xa * 4f;
            way[count * 3 + 1] = p.za * 4f;
            way[count * 3 + 2] = p.ya * 4f;
            float left = p.starttime > 0f ? Math.max(0f, Math.min(1f, p.lifetime / p.starttime)) : 1f;
            com.badlogic.gdx.graphics.Color c = p.color != null ? p.color : com.badlogic.gdx.graphics.Color.WHITE;
            float bright = c.a * (0.3f + 0.7f * left) * shrink;
            colour[count * 3] = c.r * bright;
            colour[count * 3 + 1] = c.g * bright;
            colour[count * 3 + 2] = c.b * bright;
            count++;
        }
        return shotSparks(at, way, colour, count);
    }

    // ---- Shots: a gun's bullet seen in flight -------------------------------------------------------

    /**
     * A gun fires at once (hit-scan): nothing flies, the game hides the flash at the muzzle, and the puff where
     * the shot hits is too small to see across a room. So a shot is drawn: a bright tracer racing from the
     * muzzle to where it hit, a flash at the muzzle, and hot sparks thrown back from the hit. All are sparks of
     * the filter's, made here from the game's flash and puff; the game itself is not changed.
     */
    static final int SHOT_SPARKS = 8;
    private static final int SHOT_MOST = 24, SHOT_FIELDS = 14;
    /** Each: from (x, up, y), velocity (tiles a second), born, life, size, red, green, blue, falls, streak. */
    private final float[] shots = new float[SHOT_MOST * SHOT_FIELDS];
    private int nextShot;
    private static final float SLOW_SHOTS = slowShots();

    private static float slowShots() {
        try {
            String slow = System.getenv("HDDELVER_SLOW_SHOTS");
            return slow == null ? 1f : Math.max(1f, Float.parseFloat(slow));
        } catch (RuntimeException unreadable) {
            return 1f;
        }
    }
    private final java.util.Set<com.interrupt.dungeoneer.entities.Explosion> shotsSeen =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<com.interrupt.dungeoneer.entities.Explosion, Boolean>());
    private final float[] muzzle = new float[3], hitAt = new float[3];
    private float muzzleAt = -10f, hitWhen = -10f;

    /**
     * The game's gun leaves two explosions, both hidden: its flash, small (scale 0.25), put where the gun
     * item is (which in the hand is nowhere: the level's corner), and its puff where the shot hit. Either may be
     * seen first. The muzzle is taken from the eye, where the gun is drawn.
     */
    private void noteShot(com.interrupt.dungeoneer.entities.Explosion e) {
        if (!shotsSeen.add(e)) return;
        if (e.damage != 0f || e.explosionStartTex != 18) return;
        float now = com.interrupt.dungeoneer.gfx.GlRenderer.time;
        boolean flash = e.hidden && e.particleCount == 0 && e.scale <= 0.3f;
        if (flash) {
            if (muzzleAt > 0f) shotInto(null);
            com.badlogic.gdx.graphics.PerspectiveCamera camera = com.interrupt.dungeoneer.GameManager.renderer.camera;
            Vector3 d = camera.direction, u = Main.upOf(camera);
            muzzle[0] = camera.position.x + d.x * 0.4f - u.x * 0.12f;
            muzzle[1] = camera.position.y + d.y * 0.4f - u.y * 0.12f;
            muzzle[2] = camera.position.z + d.z * 0.4f - u.z * 0.12f;
            muzzleAt = now;
            addShot(muzzle[0], muzzle[1], muzzle[2], 0f, 0f, 0f, 0.07f, 0.07f, 2.2f, 1.4f, 0.55f, false, 0f);
            if (hitWhen > 0f && now - hitWhen < 0.15f) {
                hitWhen = -10f;
                shotInto(hitAt.clone());
            }
        } else if (e.scale <= 1.5f) {
            hitAt[0] = e.x;
            hitAt[1] = e.z;
            hitAt[2] = e.y;
            hitWhen = now;
            if (muzzleAt > 0f && now - muzzleAt < 0.15f) {
                hitWhen = -10f;
                shotInto(hitAt.clone());
            }
        }
    }

    private void shotsTick() {
        if (muzzleAt > 0f && com.interrupt.dungeoneer.gfx.GlRenderer.time - muzzleAt > 0.12f) shotInto(null);
    }

    /** The tracer of the shot whose muzzle was noted, to where it hit (null: straight ahead, into the distance). */
    private void shotInto(float[] hit) {
        if (muzzleAt < 0f) return;
        muzzleAt = -10f;
        float mx = muzzle[0], my = muzzle[1], mz = muzzle[2];
        float hx, hy, hz;
        if (hit != null) {
            hx = hit[0];
            hy = hit[1];
            hz = hit[2];
        } else {
            Vector3 d = com.interrupt.dungeoneer.GameManager.renderer.camera.direction;
            hx = mx + d.x * 12f;
            hy = my + d.y * 12f;
            hz = mz + d.z * 12f;
        }
        float dx = hx - mx, dy = hy - my, dz = hz - mz, span = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (span < 0.05f) return;
        float ux = dx / span, uy = dy / span, uz = dz / span;
        // Fast, but seen: across a room in a few frames, with a streak behind it a tile long at most.
        float life = Math.max(0.035f, Math.min(span / 70f, 0.14f)), speed = span / life;
        addShot(mx, my, mz, ux * speed, uy * speed, uz * speed, life, 0.02f, 2.2f, 1.7f, 0.95f, false, Math.min(1.5f, span));
        if (hit == null) return;
        // Hot sparks thrown back from where it hit.
        for (int k = 0; k < 5; k++) {
            double a = Math.random() * Math.PI * 2, rise = 0.4 + Math.random() * 0.9;
            float sx = (float) Math.cos(a) * 1.4f - ux * 1.6f, sz = (float) Math.sin(a) * 1.4f - uz * 1.6f;
            addShot(hx - ux * 0.05f, hy - uy * 0.05f, hz - uz * 0.05f, sx, (float) rise * 2.2f, sz,
                    0.2f + (float) Math.random() * 0.15f, 0.014f, 2.0f, 1.2f, 0.45f, true, 0f);
        }
    }

    private void addShot(float x, float up, float y, float vx, float vup, float vy, float life, float size,
                         float r, float g, float b, boolean falls, float streak) {
        int at = nextShot * SHOT_FIELDS;
        nextShot = (nextShot + 1) % SHOT_MOST;
        // HDDELVER_SLOW_SHOTS (dev only): shots last that many times longer, to be photographed.
        float slow = SLOW_SHOTS;
        float[] v = {x, up, y, vx / slow, vup / slow, vy / slow, com.interrupt.dungeoneer.gfx.GlRenderer.time, life * slow, size, r, g, b, falls ? 1f : 0f, streak};
        System.arraycopy(v, 0, shots, at, SHOT_FIELDS);
    }

    private int shotSparks(float[] at, float[] way, float[] colour, int count) {
        float now = com.interrupt.dungeoneer.gfx.GlRenderer.time;
        int most = Math.min(at.length / 4, way.length / 3);
        for (int i = 0; i < SHOT_MOST && count < most; i++) {
            int s = i * SHOT_FIELDS;
            float age = now - shots[s + 6], life = shots[s + 7];
            if (life <= 0f || age < 0f || age > life) continue;
            boolean falls = shots[s + 12] > 0.5f;
            float g = 9.8f / (SLOW_SHOTS * SLOW_SHOTS);
            float vx = shots[s + 3], vup = shots[s + 4] - (falls ? g * age : 0f), vy = shots[s + 5];
            at[count * 4] = shots[s] + vx * age;
            at[count * 4 + 1] = shots[s + 1] + shots[s + 4] * age - (falls ? 0.5f * g * age * age : 0f);
            at[count * 4 + 2] = shots[s + 2] + vy * age;
            at[count * 4 + 3] = shots[s + 8];
            // The streak behind it: a spark's is four frames of its flight; a tracer's is its own length.
            float speed = (float) Math.sqrt(vx * vx + vup * vup + vy * vy);
            float scale = shots[s + 13] > 0f && speed > 0f ? shots[s + 13] / speed : 4f / 60f;
            way[count * 3] = vx * scale;
            way[count * 3 + 1] = vup * scale;
            way[count * 3 + 2] = vy * scale;
            float fade = 1f - age / life;
            colour[count * 3] = shots[s + 9] * fade;
            colour[count * 3 + 1] = shots[s + 10] * fade;
            colour[count * 3 + 2] = shots[s + 11] * fade;
            count++;
        }
        return count;
    }

    /** The bursts still going off: where (across, up, along) and how far through (w, 0 to 1), and colour. */
    int bursts(float[] at, float[] colour) {
        int count = 0;
        for (int i = 0; i < BURSTS; i++) {
            float age = burstAge(i);
            if (age < 0f || age >= 1f) continue;
            at[count * 4] = bursts[i * 7];
            at[count * 4 + 1] = bursts[i * 7 + 1];
            at[count * 4 + 2] = bursts[i * 7 + 2];
            at[count * 4 + 3] = age;
            colour[count * 3] = bursts[i * 7 + 3];
            colour[count * 3 + 1] = bursts[i * 7 + 4];
            colour[count * 3 + 2] = bursts[i * 7 + 5];
            count++;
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
                Voxels.ensureTexture(picture, textureName);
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
