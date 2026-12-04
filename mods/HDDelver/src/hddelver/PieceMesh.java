package hddelver;

import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;

/**
 * A broken-off bit made solid (see Pieces). A class of the mod's own so that one left on a thing can be told
 * from the game's models, and drawn as models are whatever shader the bit's picture had.
 */
public class PieceMesh extends DrawableMesh {
    /**
     * For the game's saves: should one ever catch a bit with its model in, the save still loads (and the bit
     * is given its own picture back, see Pieces.repair) instead of the level failing to load.
     */
    public PieceMesh() {
        super();
    }

    PieceMesh(String mesh, String texture) {
        super(mesh, texture);
    }

    @Override
    public void update(Entity e) {
        super.update(e);
        shader = null;
    }
}
