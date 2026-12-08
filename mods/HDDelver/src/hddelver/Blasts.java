package hddelver;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Particle;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.GlRenderer;

/**
 * Explosions (bombs, and the bolts of fire wands), no longer flat.
 *
 * The game draws one as a picture played once and turned to the eye: a white flash, a ball of fire, soot (the
 * first nine of its sheet of large particles). While a frame is drawn the picture is hidden and the HD filter
 * draws a ball of fire in its place: a flash, then flame that swells and rolls outward, cooling from its edges to
 * red and to soot, and wearing away. It is round, so it goes round what stands in it and into corners. The light,
 * smoke, sparks, sound and scorch marks stay the game's.
 *
 * A ball of fire lasts a little longer than the picture, so each is kept from when its picture is first seen.
 * Nothing of it is saved: the pictures are hidden only while a frame is drawn.
 */
final class Blasts {
    static final int BLASTS = 4;
    /** How long a blast lasts, in seconds (the game's picture is half a second). */
    private static final float TIME = 0.85f;
    private static final int LAST = 8;

    /** Blasts going off: across, up, along, size, colour, a number of its own, and when it began (the game's clock). */
    private final float[] blasts = new float[BLASTS * 7];
    private int next;
    private final Array<Particle> found = new Array<Particle>(), known = new Array<Particle>(), hidden = new Array<Particle>();
    private Level level;
    private boolean failed, announced;

    Blasts() {
        forget();
    }

    private void forget() {
        for (int i = 0; i < BLASTS; i++) blasts[i * 7 + 6] = -100f;
        known.clear();
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (entity instanceof Particle && entity.isActive && !entity.hidden && "particle_large".equals(entity.spriteAtlas)
                    && entity.tex >= 0 && entity.tex <= LAST) found.add((Particle) entity);
        }
    }

    /** Called as a frame starts to be drawn, before anything else hides particles: finds explosions' pictures and hides them. */
    void drawStarts(Level now, boolean on) {
        found.clear();
        if (now != level || !on) {
            level = now;
            forget();
        }
        if (failed || now == null || !on) return;
        try {
            take(now.non_collidable_entities);
            take(now.entities);
            for (int i = 0; i < found.size; i++) {
                Particle p = found.get(i);
                if (!known.contains(p, true)) begin(p);
                p.hidden = true;
                hidden.add(p);
            }
            known.clear();
            known.addAll(found);
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            System.out.println("[Delver HD] explosions stay flat: " + problem);
        }
    }

    private void begin(Particle p) {
        int at = next * 7;
        next = (next + 1) % BLASTS;
        blasts[at] = p.x;
        blasts[at + 1] = ProjectileModels.drawnAt(p);
        blasts[at + 2] = p.y;
        blasts[at + 3] = Math.max(0.2f, Math.min(4f, p.scale));
        // The picture has its own colours: one given another colour burns in that.
        Color c = p.color;
        boolean plain = c == null || Math.min(c.r, Math.min(c.g, c.b)) > 0.7f * Math.max(c.r, Math.max(c.g, c.b));
        blasts[at + 4] = plain ? 0f : FireFlames.kindOf(c);
        blasts[at + 5] = Math.abs(p.x * 12.7f + p.y * 31.1f + GlRenderer.time * 7.3f) % 89f;
        blasts[at + 6] = GlRenderer.time;
        if (!announced) {
            announced = true;
            System.out.println("[Delver HD] explosions are balls of fire");
        }
    }

    /** Called before the game runs again: the pictures are shown again. */
    void drawEnds() {
        for (int i = 0; i < hidden.size; i++) hidden.get(i).hidden = false;
        hidden.clear();
    }

    /**
     * The blasts going off, for the filter and the water: where each is in the level (across, up, along) and how
     * far through it is (w, 0 to 1); and its size, its number and its colour. Returns how many.
     */
    int blasts(float[] at, float[] look) {
        int count = 0;
        for (int i = 0; i < BLASTS; i++) {
            float age = (GlRenderer.time - blasts[i * 7 + 6]) / TIME;
            if (age < 0f || age >= 1f) continue;
            at[count * 4] = blasts[i * 7];
            at[count * 4 + 1] = blasts[i * 7 + 1];
            at[count * 4 + 2] = blasts[i * 7 + 2];
            at[count * 4 + 3] = age;
            look[count * 3] = blasts[i * 7 + 3];
            look[count * 3 + 1] = blasts[i * 7 + 5];
            look[count * 3 + 2] = blasts[i * 7 + 4];
            count++;
        }
        return count;
    }
}
