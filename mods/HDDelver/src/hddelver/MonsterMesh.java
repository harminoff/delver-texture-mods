package hddelver;

import com.interrupt.dungeoneer.entities.Entity;

/**
 * A monster made solid (see MonsterModels). Placed as the game places the monster's picture: a model is
 * drawn from the thing's height plus its lift (yOffset), and the monster already puts its lift in the
 * drawing's offset, so here the lift is taken once only.
 */
public class MonsterMesh extends ItemMesh {
    /** For the game's saves (see ItemMesh). */
    public MonsterMesh() {
        super();
    }

    MonsterMesh(String mesh, String texture) {
        super(mesh, texture);
    }

    @Override
    public void update(Entity e) {
        super.update(e);
        z = e.z;
        update();
    }
}
