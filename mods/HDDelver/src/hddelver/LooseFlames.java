package hddelver;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Particle;
import com.interrupt.dungeoneer.game.Level;

/**
 * The puffs of fire the game sends up from its torches every second or two, and off anything that is burning,
 * no longer flat.
 *
 * Each is a small flat picture of one red, played as it rises (64 to 69 in the sheet of particles). It is sent
 * up where the flame in the game's picture of a torch is; the solid torch leans out from its wall, so the puff
 * stood beside its flame as a red shape. While a frame is drawn the pictures are hidden and the HD filter draws
 * a small living flame for each: a torch's tears off the top of the torch's own flame, rises, cools to red and
 * is gone as the game's is; any other is where the game has it.
 *
 * The flash where an enchanted weapon hits is such a picture too, in the enchantment's colour: a quick flare of
 * living fire of that colour.
 *
 * Nothing of it is saved: the pictures are hidden only while a frame is drawn.
 */
final class LooseFlames {
    /** The puff's pictures in the game's sheet of particles. */
    private static final int FIRST = 64, LAST = 69;

    private final Array<Particle> puffs = new Array<Particle>(), hits = new Array<Particle>();
    private final Array<Particle> hidden = new Array<Particle>();
    private final float[] tip = new float[7];
    private Vector3 eye;
    private boolean failed, announced;

    private final java.util.Comparator<Particle> nearestFirst = new java.util.Comparator<Particle>() {
        @Override
        public int compare(Particle a, Particle b) {
            return Float.compare(eye.dst2(a.x, a.z, a.y), eye.dst2(b.x, b.z, b.y));
        }
    };

    private static boolean isPuff(Entity entity) {
        return entity instanceof Particle && entity.isActive && !entity.hidden && entity.fullbrite
                && entity.tex >= FIRST && entity.tex <= LAST && entity.artType == Entity.ArtType.particle
                && (entity.spriteAtlas == null || "particle".equals(entity.spriteAtlas));
    }

    private static boolean isFlash(Entity entity) {
        return entity instanceof Particle && entity.isActive && !entity.hidden && "fire".equals(entity.shader)
                && "vfx".equals(entity.spriteAtlas) && FireFlames.isHit((Particle) entity);
    }

    private void take(Array<Entity> list, boolean puffsToo, boolean hitsToo) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (puffsToo && isPuff(entity)) puffs.add((Particle) entity);
            else if (hitsToo && isFlash(entity)) hits.add((Particle) entity);
        }
    }

    /**
     * Called as a frame starts to be drawn: finds the puffs, and the flashes of hits, if each is wanted (one made
     * since the game last ran too), and hides them.
     */
    void drawStarts(Level level, boolean on, boolean hitsToo) {
        puffs.clear();
        hits.clear();
        if (failed || level == null || !(on || hitsToo)) return;
        try {
            take(level.non_collidable_entities, on, hitsToo);
            take(level.entities, on, hitsToo);
            take(level.static_entities, on, hitsToo);
            for (int i = 0; i < puffs.size; i++) {
                puffs.get(i).hidden = true;
                hidden.add(puffs.get(i));
            }
            for (int i = 0; i < hits.size; i++) {
                hits.get(i).hidden = true;
                hidden.add(hits.get(i));
            }
            if (!announced && puffs.size > 0) {
                announced = true;
                System.out.println("[Delver HD] puffs of fire are living flames");
            }
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            puffs.clear();
            hits.clear();
            System.out.println("[Delver HD] puffs of fire stay flat: " + problem);
        }
    }

    /** Called before the game runs again: the pictures are shown again. */
    void drawEnds() {
        for (int i = 0; i < hidden.size; i++) hidden.get(i).hidden = false;
        hidden.clear();
    }

    /**
     * Adds the nearest puffs to the filter's list of flames, after the others' (count of them already), while
     * there is room: where each is rooted (across, up, along), how big (amount makes them all bigger or
     * smaller; 0 leaves them out), its own time, and as its kind how far it has cooled (to 0.4: a fire's).
     * Returns the new count.
     */
    int flames(float[] out, float[] beat, float[] kind, int count, Vector3 from, float reach, float amount, TorchModels torches) {
        int most = out.length / 4;
        count = flares(out, beat, kind, count, from, reach);
        if (amount <= 0f || puffs.size == 0) return count;
        eye = from;
        puffs.sort(nearestFirst);
        for (int i = 0; i < puffs.size && count < most; i++) {
            Particle p = puffs.get(i);
            float age = ageOf(p);
            float swell = Math.min(1f, age / 0.3f);
            float x = p.x, y = p.y, height, size, colour;
            if (torches.tipNear(p.x, p.y, p.z, tip)) {
                // Off the top of the torch's flame, to the side the game's puff is on, a little further as it rises.
                float flame = Main.underCeiling(tip[0], tip[1], tip[2], tip[3]);
                float aside = 0.3f + 0.5f * age;
                x = tip[0] + (p.x - tip[4]) * aside;
                y = tip[2] + (p.y - tip[5]) * aside;
                height = tip[1] + flame * (0.5f + 0.8f * age);
                size = flame * 0.6f;
                colour = tip[6];
            } else {
                // The picture is red: one given a colour of its own burns in that.
                boolean plain = p.color == null || Math.min(p.color.r, Math.min(p.color.g, p.color.b)) > 0.7f * Math.max(p.color.r, Math.max(p.color.g, p.color.b));
                colour = plain ? 0f : FireFlames.kindOf(p.color);
                size = 0.36f * p.scale;
                height = ProjectileModels.drawnAt(p) - 0.4f * size;
            }
            size *= amount * swell * (1f - 0.6f * age);
            float distance = from.dst(x, height, y);
            if (distance > reach) continue;
            // Off the player themself, burning: not across the whole screen.
            size *= Math.max(0f, Math.min(1f, (distance - 0.35f) / 0.3f));
            size = Math.min(size, Main.roomAbove(x, height, y) / 1.05f);
            if (size < 0.01f) continue;
            out[count * 4] = x;
            out[count * 4 + 1] = height;
            out[count * 4 + 2] = y;
            out[count * 4 + 3] = size;
            beat[count * 2] = 0f;
            beat[count * 2 + 1] = Math.abs(p.x * 127.1f + p.y * 311.7f) % 100f;
            kind[count] = colour + 0.4f * (0.4f + 0.6f * age);   // it starts as cool as the tip it tears off
            count++;
        }
        return count;
    }

    /** How far through its life a particle is, 0 to 1. (One used before has its old life until it first runs.) */
    private static float ageOf(Particle p) {
        return p.initialized && p.starttime > 0f ? Math.max(0f, Math.min(1f, 1f - p.lifetime / p.starttime)) : 0f;
    }

    /** Adds the flare of each hit: a small sheet of fire that leaps up and is gone, in the enchantment's colour. */
    private int flares(float[] out, float[] beat, float[] kind, int count, Vector3 from, float reach) {
        for (int i = 0; i < hits.size && count < out.length / 4; i++) {
            Particle p = hits.get(i);
            com.badlogic.gdx.graphics.Color c = p.endColor != null ? p.endColor : p.color;
            float height = ProjectileModels.drawnAt(p), age = ageOf(p);
            if (c == null || Math.max(c.r, Math.max(c.g, c.b)) < 0.03f || from.dst(p.x, height, p.y) > reach) continue;
            float size = 0.55f * (0.45f + 0.55f * Math.min(1f, age / 0.25f)) * (1f - age * age);
            if (size < 0.03f) continue;
            out[count * 4] = p.x;
            out[count * 4 + 1] = height - 0.35f * size;
            out[count * 4 + 2] = p.y;
            out[count * 4 + 3] = size;
            beat[count * 2] = 0.4f;
            beat[count * 2 + 1] = Math.abs(p.x * 127.1f + p.y * 311.7f) % 100f;
            kind[count] = 8f + FireFlames.kindOf(c);
            count++;
        }
        return count;
    }
}
