package hddelver;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Fire;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;

/**
 * Fires burning on the floor (the game's Fire: a flat picture of flames, played over and over) given the
 * living flames the HD filter draws on torches: a cluster of tongues rooted on the floor where the fire is,
 * a tall one in the middle and two smaller beside it, as big as the fire is now (it dies down as it burns
 * out). While a frame is drawn its picture alone is hidden; its light, halo, embers and sound stay the
 * game's. Nothing of it is saved: the picture is back before the game next runs.
 */
final class FireFlames {
    private final Array<Fire> fires = new Array<Fire>();
    private final Array<Fire> hidden = new Array<Fire>();
    private final Array<Entity.ArtType> was = new Array<Entity.ArtType>();
    private boolean failed, announced;

    /** Called once a frame with the game's own drawings back in place: finds the fires. */
    void tick(Level level, boolean on) {
        fires.clear();
        if (failed || level == null || !on) return;
        try {
            take(level.entities);
            take(level.non_collidable_entities);
            take(level.static_entities);
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] fires stay flat: " + problem);
        }
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (entity instanceof Fire && entity.isActive && !entity.hidden) fires.add((Fire) entity);
        }
    }

    /** Called as a frame starts to be drawn: hides the pictures of the fires the filter draws. */
    void drawStarts(boolean on) {
        if (failed || !on) return;
        try {
            for (int i = 0; i < fires.size; i++) {
                Fire fire = fires.get(i);
                if (fire.drawable == null || fire.drawable.artType == Entity.ArtType.hidden) continue;
                was.add(fire.drawable.artType);
                hidden.add(fire);
                fire.drawable.artType = Entity.ArtType.hidden;
            }
            if (!announced && hidden.size > 0) {
                announced = true;
                System.out.println("[Delver HD] fires burn with living flames");
            }
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            System.out.println("[Delver HD] fires stay flat: " + problem);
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
    }

    /**
     * Adds the tongues of the nearest fires to the filter's list of flames after the torches' (count of them
     * already): where each is rooted (across, up, along), how big, and its beat and own time. Returns the
     * new count.
     */
    int flames(float[] out, float[] beat, int count, Vector3 eye, float reach, Level level, float time) {
        int most = out.length / 4;
        for (int i = 0; i < fires.size && count < most; i++) {
            Fire fire = fires.get(i);
            if (!fire.isActive) continue;
            if (eye.dst(fire.x, eye.y, fire.y) > reach) continue;
            Tile tile = level != null ? level.getTileOrNull((int) Math.floor(fire.x), (int) Math.floor(fire.y)) : null;
            float floor = tile != null ? tile.floorHeight : fire.z - 0.5f;
            float size = 0.55f * Math.max(fire.scale, 0.05f);
            float seed = fire.x * 12.9f + fire.y * 78.2f;
            // A tall tongue in the middle, and two smaller ones either side, a little apart.
            for (int k = 0; k < 3 && count < most; k++) {
                float side = k == 0 ? 0f : (k == 1 ? -1f : 1f);
                float a = seed * 0.37f;
                out[count * 4] = fire.x + side * 0.13f * size / 0.55f * (float) Math.cos(a);
                out[count * 4 + 1] = floor;
                out[count * 4 + 2] = fire.y + side * 0.13f * size / 0.55f * (float) Math.sin(a);
                out[count * 4 + 3] = size * (k == 0 ? 1f : 0.62f);
                beat[count * 2] = 0.6f * (float) Math.sin(time * 6.3f + seed + k * 2.1f) + 0.3f * (float) Math.sin(time * 11.7f + seed * 1.3f + k);
                beat[count * 2 + 1] = (seed + k * 17.3f) % 100f;
                count++;
            }
        }
        return count;
    }
}
