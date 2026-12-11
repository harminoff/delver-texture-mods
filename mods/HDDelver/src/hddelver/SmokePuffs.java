package hddelver;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Particle;
import com.interrupt.dungeoneer.game.Level;

/**
 * Puffs of dust and smoke, no longer flat.
 *
 * The game draws a puff (where something lands, falls, is struck or bursts, and the smoke an explosion leaves)
 * as a small round picture turned to the eye, which wears away from the inside as it fades. While a frame is
 * drawn the nearest puffs' pictures are hidden and the HD filter draws each in their place as a lumpy ball of
 * smoke: lit as the place it is in, paler on top, wearing away as the game fades it, and thinning out softly
 * where it meets a wall or the floor rather than being cut off flat.
 *
 * Nothing of it is saved: the pictures are hidden only while a frame is drawn.
 */
final class SmokePuffs {
    static final int PUFFS = 24;
    /** Nearer than this, in tiles, a puff is drawn by the filter; further off, the game's picture is left. */
    private static final float REACH = 14f;

    private final Array<Particle> about = new Array<Particle>();
    private final Array<Particle> hidden = new Array<Particle>();
    private final Particle[] chosen = new Particle[PUFFS];
    private final float[] distances = new float[PUFFS];
    private int count;
    private Level level;
    private boolean failed, announced;
    private final Color lit = new Color();

    /** Called once a frame with the game's own drawings back in place. */
    void tick(Level now, boolean on) {
        if (failed) return;
        level = on ? now : null;
        if (!on) about.clear();
    }

    /** Whether a particle is one of the game's puffs of dust or smoke. */
    private static boolean isPuff(Entity entity) {
        if (!(entity instanceof Particle) || !entity.isActive || entity.hidden) return false;
        String shader = entity.shader;
        return shader != null && shader.startsWith("dust") && "dust_puffs".equals(entity.spriteAtlas) && entity.tex >= 0 && entity.tex <= 3;
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (isPuff(entity)) about.add((Particle) entity);
        }
    }

    /**
     * Called as a frame starts to be drawn: finds the puffs (looked for now, so one made since the game last
     * ran is caught too), and hides the pictures of the nearest.
     */
    void drawStarts(boolean on) {
        if (failed || !on || level == null) return;
        try {
            about.clear();
            take(level.non_collidable_entities);
            take(level.entities);
            take(level.static_entities);
            Vector3 eye = Main.centreOf(GameManager.renderer.camera);
            count = 0;
            for (int i = 0; i < about.size; i++) {
                Particle p = about.get(i);
                float distance = eye.dst(p.x, p.z + p.yOffset, p.y);
                if (distance > REACH) continue;
                int slot = count < PUFFS ? count++ : -1;
                if (slot < 0) {
                    float furthest = distance;
                    for (int k = 0; k < PUFFS; k++) {
                        if (distances[k] > furthest) {
                            furthest = distances[k];
                            slot = k;
                        }
                    }
                    if (slot < 0) continue;
                }
                distances[slot] = distance;
                chosen[slot] = p;
            }
            hidden.clear();
            for (int i = 0; i < count; i++) {
                chosen[i].hidden = true;
                hidden.add(chosen[i]);
            }
            if (!announced && count > 0) {
                announced = true;
                System.out.println("[Delver HD] puffs of dust and smoke are soft");
            }
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            System.out.println("[Delver HD] puffs of dust and smoke stay flat: " + problem);
        }
    }

    /** Called before the game runs again: the pictures are shown again. */
    void drawEnds() {
        for (int i = 0; i < hidden.size; i++) hidden.get(i).hidden = false;
        hidden.clear();
    }

    private final Vector3 puffSeen = new Vector3(), lightSeen = new Vector3();
    private static java.lang.reflect.Field lightPool;
    private static boolean poolUnreadable;

    /**
     * The game's moving lights (torches carried, spells, flames) on a puff, as its shader for puffs adds them:
     * each light's colour, falling off as one over one plus the square of the distance in thirds of its range,
     * the distance measured as the shader measures it (between the two as the eye's view projects them).
     */
    private void addMovingLights(float x, float up, float along) {
        com.badlogic.gdx.math.Matrix4 view = GameManager.renderer.camera.combined;
        puffSeen.set(x, up, along).mul(view);
        if (poolUnreadable) return;
        try {
            if (lightPool == null) {
                lightPool = com.interrupt.dungeoneer.gfx.GlRenderer.class.getDeclaredField("usedLightPool");
                lightPool.setAccessible(true);
            }
            @SuppressWarnings("unchecked")
            Array<com.interrupt.dungeoneer.gfx.DynamicLight> pool = (Array<com.interrupt.dungeoneer.gfx.DynamicLight>) lightPool.get(null);
            if (pool == null) return;
            int count = Math.min(pool.size, com.interrupt.dungeoneer.gfx.GlRenderer.MAX_DYNAMIC_LIGHTS);
            for (int i = 0; i < count; i++) {
                com.interrupt.dungeoneer.gfx.DynamicLight l = pool.get(i);
                float reach = Math.max(l.range * 0.3333f, 0.01f);
                float d = lightSeen.set(l.position).mul(view).dst(puffSeen) / reach;
                float share = 1f / (1f + d * d);
                lit.r += l.color.x * share;
                lit.g += l.color.y * share;
                lit.b += l.color.z * share;
            }
        } catch (Throwable unreadable) {
            poolUnreadable = true;
        }
    }

    /**
     * The puffs hidden this frame, for the filter: where each is in the level (across, up, along) and how
     * big (w, its radius); its colour as lit where it is, and how much of it is left (w, 1 new, 0 worn
     * away); and a number of its own (so its lumps stay its own) and how far through its life it is.
     */
    int puffs(float[] at, float[] colour, float[] info) {
        int n = 0;
        for (int i = 0; i < hidden.size; i++) {
            Particle p = hidden.get(i);
            if (!p.isActive) continue;
            at[n * 4] = p.x;
            at[n * 4 + 1] = p.z + p.yOffset;
            at[n * 4 + 2] = p.y;
            // The puff fills about a third of its picture's width, and the picture is a tile across at the
            // particle's scale.
            at[n * 4 + 3] = 0.16f * Math.max(p.scale, 0.05f);
            // Lit as the game lights its picture: by the light where it is, or in its own colour if it glows
            // or stands still (as the game draws a still thing).
            Color c = p.color != null ? p.color : Color.WHITE;
            boolean own = p.fullbrite || (p.drawable != null && p.drawable.fullbrite)
                    || (p.drawable instanceof com.interrupt.dungeoneer.gfx.drawables.DrawableSprite && ((com.interrupt.dungeoneer.gfx.drawables.DrawableSprite) p.drawable).isStatic);
            if (own || GameManager.renderer == null || GameManager.renderer.loadedLevel == null) {
                lit.set(c.r, c.g, c.b, 1f);
            } else {
                Color light = GameManager.renderer.GetLightmapAt(p.x, p.z, p.y);
                lit.set(light.r, light.g, light.b, 1f);
                addMovingLights(p.x, p.z + p.yOffset, p.y);
            }
            // As the game's: each part no brighter than full, times the picture's own light grey. (The filter
            // then shades it with the room, as it does the game's own puff.)
            colour[n * 4] = Math.min(lit.r, 1f) * 0.94f;
            colour[n * 4 + 1] = Math.min(lit.g, 1f) * 0.94f;
            colour[n * 4 + 2] = Math.min(lit.b, 1f) * 0.94f;
            colour[n * 4 + 3] = Math.max(0f, Math.min(1f, c.a));
            info[n * 2] = System.identityHashCode(p) % 89;
            info[n * 2 + 1] = p.starttime > 0f ? Math.max(0f, Math.min(1f, 1f - p.lifetime / p.starttime)) : 0f;
            n++;
        }
        return n;
    }
}
