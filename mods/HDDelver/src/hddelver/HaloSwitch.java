package hddelver;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashMap;
import java.util.Set;

/**
 * The game's halos round its lights (c_gameHalos): the round glow it lays over everything within reach of a
 * torch or a lamp, its edge a hard circle. The game gathers them each frame into a map, by colour, and draws
 * what the map holds; it draws them only with its own Shadows option on. Here the map is one of the mod's,
 * which holds them as before but, with the halos switched off, shows the game none to draw. The game empties
 * it each frame as it always has. The small glow pictures on the lights themselves are left as they are.
 */
final class HaloSwitch {
    /** The game's map, as the mod's: the same in every way but that it can show nothing to draw. */
    static final class Halos extends HashMap<Color, Array<DrawableMesh>> {
        volatile boolean hidden;

        @Override
        public Set<Color> keySet() {
            return hidden ? Collections.<Color>emptySet() : super.keySet();
        }
    }

    private static Field field;
    private boolean failed, announced;

    /** Called once a frame: makes sure the renderer has the mod's map, and shows or hides the halos. */
    @SuppressWarnings("unchecked")
    void everyFrame(boolean shown) {
        if (failed || GameManager.renderer == null) return;
        try {
            if (field == null) {
                field = com.interrupt.dungeoneer.gfx.GlRenderer.class.getDeclaredField("stencilHaloColors");
                field.setAccessible(true);
            }
            Object now = field.get(GameManager.renderer);
            Halos ours;
            if (now instanceof Halos) {
                ours = (Halos) now;
            } else {
                ours = new Halos();
                if (now != null) ours.putAll((java.util.Map<Color, Array<DrawableMesh>>) now);
                field.set(GameManager.renderer, ours);
            }
            ours.hidden = !shown;
            if (!shown && !announced) {
                announced = true;
                System.out.println("[HD Delver] the game's halos round lights are off");
            }
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[HD Delver] the game's halos stay as they are: " + problem);
        }
    }
}
