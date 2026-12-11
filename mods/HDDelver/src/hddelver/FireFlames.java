package hddelver;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Interpolation;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Actor;
import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.DynamicLight;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Fire;
import com.interrupt.dungeoneer.entities.Group;
import com.interrupt.dungeoneer.entities.Light;
import com.interrupt.dungeoneer.entities.Model;
import com.interrupt.dungeoneer.entities.Particle;
import com.interrupt.dungeoneer.entities.ParticleEmitter;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;

/**
 * Everything that burns, but torches, given the living flames the HD filter draws on them.
 *
 * The game's fire (Fire) is on the floor, or attached to what it has set alight: a monster, the player, a door,
 * a crate. What is seen of it is a stream of flat puffs from its emitters ("Fire Effect": the first four
 * pictures of the vfx sheet, with the game's fire shader); braziers have the emitters alone, and a camp's fire
 * is a heap of glowing logs with no flame at all. Each gets sheets of living fire instead (blazeLight in the
 * filter), torn into licks:
 *
 * - on the floor, in a brazier, on logs, a door or a crate, a tall one and a lower one before it, as big as the
 *   fire is now (it dies down as it burns out);
 * - on a monster, one behind it, so its whole shape stands against the fire, and a lower one over its legs;
 * - on the player, one whose licks come up into the foot of the view.
 *
 * The End's purple fire burns purple. While a frame is drawn the flat puffs are hidden; a fire's light, halo,
 * embers and sound stay the game's. Nothing of it is saved: the puffs are back before the game next runs.
 */
final class FireFlames {
    private static final int FLOOR = 0, BRAZIER = 1, CAMP = 2, THING = 3, BODY = 4, SELF = 5;

    /** Something burning: the fire itself, or its emitter or logs; and what it is on, if anything. */
    private static final class Blaze {
        Entity at, on;
        int what;
        float kind;
    }

    private final Array<Blaze> blazes = new Array<Blaze>(), spare = new Array<Blaze>();
    private final Array<Fire> hidden = new Array<Fire>();
    private final Array<Entity.ArtType> was = new Array<Entity.ArtType>();
    private final Array<Particle> hiddenPuffs = new Array<Particle>();
    private boolean failed, announced;

    /** Called once a frame with the game's own drawings back in place: finds what burns. */
    void tick(Level level, boolean on) {
        spare.addAll(blazes);
        blazes.clear();
        if (failed || level == null || !on) return;
        try {
            take(level.entities);
            take(level.non_collidable_entities);
            take(level.static_entities);
            Player player = Game.instance != null ? Game.instance.player : null;
            if (player != null) takeAttached(player, 0);
            // Logs with a fire of the game's own on them need no other, and those with no light on them are cold.
            for (int i = blazes.size - 1; i >= 0; i--) {
                if (blazes.get(i).what != CAMP) continue;
                Entity logs = blazes.get(i).at;
                boolean burns = lit(level.non_collidable_entities, logs) || lit(level.entities, logs) || lit(level.static_entities, logs);
                for (int k = 0; k < blazes.size && burns; k++) burns = k == i || !near(logs, blazes.get(k).at, 0.5f, 1.5f);
                if (!burns) spare.add(blazes.removeIndex(i));
            }
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] fires stay flat: " + problem);
        }
    }

    private static boolean lit(Array<Entity> list, Entity logs) {
        for (int i = 0; list != null && i < list.size; i++) {
            Entity entity = list.get(i);
            if ((entity instanceof DynamicLight || entity instanceof Light) && entity.isActive && near(logs, entity, 0.6f, 1.2f)) return true;
        }
        return false;
    }

    private static boolean near(Entity a, Entity b, float across, float up) {
        return Math.abs(a.x - b.x) < across && Math.abs(a.y - b.y) < across && Math.abs(a.z - b.z) < up;
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (entity == null || !entity.isActive) continue;
            if (entity instanceof Fire) {
                if (!entity.hidden) add(entity, null, FLOOR, kindOf((Fire) entity));
                continue;
            }
            if (entity instanceof ParticleEmitter) takeEmitter((ParticleEmitter) entity, null);
            else if (entity instanceof Model && ((Model) entity).meshFile != null && ((Model) entity).meshFile.endsWith("campfire.obj")) add(entity, null, CAMP, 0f);
            if (entity.getAttached() != null) takeAttached(entity, 0);
        }
    }

    /** What is alight on something: fires attached to it, and emitters of fire a mod may have given it. */
    private void takeAttached(Entity on, int deep) {
        Array<Entity> attached = on.getAttached();
        if (attached == null || deep > 3) return;
        for (int i = 0; i < attached.size; i++) {
            Entity entity = attached.get(i);
            if (entity == null || !entity.isActive) continue;
            if (entity instanceof Fire) {
                // Bits thrown out by a fire bomb burn as a fire on the floor does.
                int what = on instanceof Player ? SELF : on instanceof Actor ? BODY : on instanceof Particle ? FLOOR : THING;
                add(entity, on, what, kindOf((Fire) entity));
            } else if (entity instanceof ParticleEmitter) {
                takeEmitter((ParticleEmitter) entity, on);
            } else if (entity instanceof Group) {
                Array<Entity> inside = ((Group) entity).entities;
                for (int k = 0; inside != null && k < inside.size; k++) {
                    if (inside.get(k) instanceof ParticleEmitter) takeEmitter((ParticleEmitter) inside.get(k), on);
                }
            } else {
                takeAttached(entity, deep + 1);
            }
        }
    }

    private void takeEmitter(ParticleEmitter emitter, Entity on) {
        if (!"fire".equals(emitter.shader) || !"vfx".equals(emitter.particleAtlas) || emitter.particleStartTex > 3
                || emitter.startMode != ParticleEmitter.StartMode.IMMEDIATELY) return;
        // A fire is two emitters, one just above the other: the lower is kept.
        for (int i = 0; i < blazes.size; i++) {
            Blaze other = blazes.get(i);
            if (other.what != BRAZIER || !near(other.at, emitter, 0.12f, 0.3f)) continue;
            if (emitter.z < other.at.z) other.at = emitter;
            return;
        }
        add(emitter, on, BRAZIER, kindOf(emitter.particleColor));
    }

    private void add(Entity at, Entity on, int what, float kind) {
        Blaze blaze = spare.size > 0 ? spare.pop() : new Blaze();
        blaze.at = at;
        blaze.on = on;
        blaze.what = what;
        blaze.kind = kind;
        blazes.add(blaze);
    }

    private static float kindOf(Fire fire) {
        return fire.particleEffect != null && fire.particleEffect.startsWith("Magic") ? 3f : 0f;
    }

    /** The living flame nearest a colour: 0 a fire's, 1 blue, 2 green, 3 purple, 4 teal. */
    static float kindOf(Color c) {
        return c == null ? 0f : kindOf(c.r, c.g, c.b);
    }

    static float kindOf(float r, float g, float b) {
        float most = Math.max(r, Math.max(g, b)), least = Math.min(r, Math.min(g, b));
        if (most - least < 0.15f * most) return 1f;   // white, as lightning is
        if (r >= most) return b > 0.75f * r ? 3f : 0f;
        if (g >= most && b < most) return b > 0.45f * g ? 4f : 2f;
        return g > 0.9f * b ? 4f : r > 0.35f * b ? 3f : 1f;
    }

    /** Whether a particle is one of the flat puffs a fire is made of (and not the flash of an enchanted weapon's hit). */
    static boolean isFirePuff(Entity entity) {
        return entity instanceof Particle && entity.isActive && !entity.hidden && "fire".equals(entity.shader)
                && "vfx".equals(entity.spriteAtlas) && !isHit((Particle) entity);
    }

    /** Whether a particle of the fire shader's is the flash where an enchanted weapon hit: it alone shrinks to a fifth. */
    static boolean isHit(Particle p) {
        return p.endScale < 0.3f;
    }

    /** Called as a frame starts to be drawn: hides the flat puffs, and the fires' own pictures. */
    void drawStarts(Level level, boolean on) {
        if (failed || !on) return;
        try {
            for (int i = 0; i < blazes.size; i++) {
                if (!(blazes.get(i).at instanceof Fire)) continue;
                Fire fire = (Fire) blazes.get(i).at;
                if (fire.drawable == null || fire.drawable.artType == Entity.ArtType.hidden) continue;
                was.add(fire.drawable.artType);
                hidden.add(fire);
                fire.drawable.artType = Entity.ArtType.hidden;
            }
            if (level != null) {
                hide(level.non_collidable_entities);
                hide(level.entities);
            }
            if (!announced && blazes.size > 0) {
                announced = true;
                System.out.println("[Delver HD] fires burn with living flames");
            }
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            System.out.println("[Delver HD] fires stay flat: " + problem);
        }
    }

    private void hide(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            if (!isFirePuff(list.get(i))) continue;
            list.get(i).hidden = true;
            hiddenPuffs.add((Particle) list.get(i));
        }
    }

    /** Called before the game runs again: gives the fires their pictures back. */
    void drawEnds() {
        for (int i = 0; i < hidden.size; i++) {
            Fire fire = hidden.get(i);
            if (fire.drawable != null) fire.drawable.artType = was.get(i);
        }
        hidden.clear();
        was.clear();
        for (int i = 0; i < hiddenPuffs.size; i++) hiddenPuffs.get(i).hidden = false;
        hiddenPuffs.clear();
    }

    // ---- The blazes -------------------------------------------------------------------------------------

    /** The sheets of fire of everything burning about, to choose from: seven numbers each (across, up, along, height, half its width, kind, seed). */
    private static final int MOST = 128, EACH = 7;
    private final float[] sheet = new float[MOST * EACH], rank = new float[MOST];
    private int sheets;

    private void sheet(float x, float height, float y, float size, float wide, float kind, float seed, float rank_) {
        if (sheets >= MOST || size < 0.03f) return;
        int i = sheets++ * EACH;
        sheet[i] = x;
        sheet[i + 1] = height;
        sheet[i + 2] = y;
        sheet[i + 3] = size;
        sheet[i + 4] = wide;
        sheet[i + 5] = kind;
        sheet[i + 6] = seed;
        rank[sheets - 1] = rank_;
    }

    /**
     * Adds the sheets of fire about to the filter's list of flames after the torches' (count of them already):
     * where each is rooted (across, up, along) and how tall; half its width as a part of that, and its own time;
     * and its colour, with 8 more to tell the filter what it is. When there isn't room for all, the nearest
     * fires keep theirs, and each its main one before any keeps its second. Returns the new count.
     */
    int flames(float[] out, float[] beat, float[] kinds, int count, Vector3 near, Vector3 eye, Vector3 looking, float reach, Level level) {
        sheets = 0;
        for (int i = 0; i < blazes.size; i++) {
            Blaze blaze = blazes.get(i);
            if (!blaze.at.isActive || (blaze.on != null && blaze.on != player() && !blaze.on.isActive)) continue;
            // Which are near enough is by the middle of the view (Main.centreOf); which way they face, by the eye.
            float distance = near.dst(blaze.at.x, near.y, blaze.at.y);
            if (distance <= reach) burn(blaze, eye, looking, distance, level, near != eye);
        }
        int most = out.length / 4;
        while (count < most) {
            int best = -1;
            for (int i = 0; i < sheets; i++) if (rank[i] < 1e8f && (best < 0 || rank[i] < rank[best])) best = i;
            if (best < 0) break;
            rank[best] = 1e9f;
            System.arraycopy(sheet, best * EACH, out, count * 4, 4);
            beat[count * 2] = sheet[best * EACH + 4] / sheet[best * EACH + 3];
            beat[count * 2 + 1] = sheet[best * EACH + 6];
            kinds[count] = 8f + sheet[best * EACH + 5];
            count++;
        }
        return count;
    }

    private static Player player() {
        return Game.instance != null ? Game.instance.player : null;
    }

    private void burn(Blaze blaze, Vector3 eye, Vector3 looking, float distance, Level level, boolean fromAfar) {
        Entity at = blaze.at;
        float scale = 1f;
        if (at instanceof Fire) {
            Fire fire = (Fire) at;
            // The End's fire has no size of its own, for its picture not to show: it dies down all the same.
            scale = fire.scaleMod > 0f ? fire.scale
                    : fire.lifeTime > 0f ? Interpolation.circleOut.apply(Math.max(0f, Math.min(1f, 1f - fire.lifeTimeTimer / fire.lifeTime))) : 1f;
            scale = Math.max(scale, 0.05f);
        }
        float kind = blaze.kind;
        // From the fire to the eye, level.
        float toX = eye.x - at.x, toY = eye.z - at.y, away = (float) Math.sqrt(toX * toX + toY * toY);
        toX = away > 1e-4f ? toX / away : 1f;
        toY = away > 1e-4f ? toY / away : 0f;
        float seed = System.identityHashCode(at) % 97;

        if (blaze.what == SELF && fromAfar && player() != null) {
            // Seen from far off the player is a figure like any other: the fire stands behind and before them.
            Player on = player();
            float foot = on.z - 0.5f, big = Math.min(1f, 0.3f + 0.7f * scale);
            sheet(on.x - toX * 0.16f, foot, on.y - toY * 0.16f, 1.2f * big, 0.5f, kind, seed, distance);
            sheet(on.x + toX * 0.16f, foot - 0.02f, on.y + toY * 0.16f, 0.45f * big, 0.4f, kind, seed + 31f, distance + 2f);
            return;
        }
        if (blaze.what == SELF) {
            // Before the player's own middle, below the eye: the licks come up into the foot of the view.
            // Seen from above they would be a ring round the feet, so they sink as the player looks down.
            float ahead = (float) Math.sqrt(looking.x * looking.x + looking.z * looking.z);
            float goX = ahead > 1e-3f ? looking.x / ahead : 1f, goY = ahead > 1e-3f ? looking.z / ahead : 0f;
            float down = Math.max(0f, Math.min(1f, (-looking.y - 0.1f) / 0.28f));
            sheet(eye.x + goX * 0.6f, eye.y - 0.76f - 0.1f * down, eye.z + goY * 0.6f, 0.44f * Math.min(scale * 1.2f, 1f) * (1f - down), 1.1f, kind, seed, 0f);
            return;
        }
        if (blaze.what == BODY) {
            // Behind it, so its whole shape stands against fire; and a lower one over its legs.
            Entity on = blaze.on;
            float tall = tallOf(on), wide = Math.max(Math.min(on.collision.x, 0.8f), 0.4f * tall), foot = on.z + on.yOffset - 0.5f;
            float big = Math.min(1f, 0.3f + 0.7f * scale), deep = Math.max(0.16f, 0.4f * wide);
            sheet(on.x - toX * deep, foot, on.y - toY * deep, 1.5f * tall * big, 1.5f * wide, kind, seed, distance);
            sheet(on.x + toX * deep, foot - 0.02f, on.y + toY * deep, 0.55f * tall * big, 1.1f * wide, kind, seed + 31f, distance + 2f);
            return;
        }

        float root, size, x = at.x, y = at.y, wide = 0.36f;
        if (blaze.what == BRAZIER) {
            root = at.z + 0.02f;
            size = 0.75f;
            wide = 0.42f;
        } else if (blaze.what == CAMP) {
            root = at.z - 0.5f + 0.06f;
            size = 0.6f;
        } else {
            root = at.z - 0.5f;
            size = 0.75f * scale;
            Tile tile = blaze.what == FLOOR && level != null ? level.getTileOrNull((int) Math.floor(x), (int) Math.floor(y)) : null;
            if (tile != null && root - tile.floorHeight < 0.2f) root = tile.floorHeight;
            if (blaze.on instanceof Door) {
                // Out from the face of the door that is seen.
                x += toX * 0.14f;
                y += toY * 0.14f;
            }
        }
        sheet(x, root, y, size, wide * size, kind, seed, distance);
        sheet(x + toX * 0.12f * size, root - 0.02f, y + toY * 0.12f * size, 0.55f * size, 0.85f * wide * size, kind, seed + 31f, distance + 4f);
    }

    /** How tall something burning is seen to be: its picture's height, less the empty part above it; or what it takes up, if it is a model. */
    private static float tallOf(Entity on) {
        float tall = on.collision.z;
        if (on.drawable instanceof com.interrupt.dungeoneer.gfx.drawables.DrawableSprite) {
            com.interrupt.dungeoneer.gfx.TextureAtlas atlas = on.spriteAtlas != null ? com.interrupt.dungeoneer.gfx.TextureAtlas.getCachedRegion(on.spriteAtlas)
                    : on.artType != null ? com.interrupt.dungeoneer.gfx.TextureAtlas.getCachedRegion(on.artType.toString()) : null;
            if (atlas != null) tall = Math.max(tall, 0.8f * atlas.scale * on.scale);
        }
        return Math.max(0.35f, Math.min(2f, tall));
    }
}
