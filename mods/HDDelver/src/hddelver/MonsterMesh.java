package hddelver;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Matrix4;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.gfx.shaders.ShaderInfo;

/**
 * A monster made solid (see MonsterModels). Placed as the game places the monster's picture: a model is
 * drawn from the thing's height plus its lift (yOffset), and the monster already puts its lift in the
 * drawing's offset, so here the lift is taken once only. Drawn with the looks chosen for enemies (FigureLooks).
 */
public class MonsterMesh extends ItemMesh {
    private static java.lang.reflect.Field placing;

    transient FigureLooks looks;
    /** Its picture's pixels across, how many make one of a 16-pixel picture's, and how many of those make a tile. */
    transient int across;
    transient float unit, perTile;
    /** How wide its ink line is and how much further off than it the line lies, in tiles. */
    transient float line, behind;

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

    @Override
    public void draw(PerspectiveCamera camera, Color color, ShaderInfo shader, float fogStart, float fogEnd, Color fogColor, float time) {
        boolean plain = looks == null || this.shader != null || GameManager.renderer.renderingForPicking;
        Matrix4 place = plain ? null : place();
        if (place == null || !looks.give(this, place)) {
            super.draw(camera, color, shader, fogStart, fogEnd, fogColor, time);
            return;
        }
        this.shader = FigureLooks.SOLID;
        try {
            super.draw(camera, color, shader, fogStart, fogEnd, fogColor, time);
            for (int i = 0; i < FigureLooks.INK && looks.cel > 0f; i++) {
                looks.ink(this, camera, i);
                super.draw(camera, color, shader, fogStart, fogEnd, fogColor, time);
            }
        } finally {
            this.shader = null;
        }
    }

    /** From the model to the level, as the game has worked it out; null if that can't be had. */
    private Matrix4 place() {
        try {
            if (placing == null) {
                placing = DrawableMesh.class.getDeclaredField("modelView");
                placing.setAccessible(true);
            }
            return (Matrix4) placing.get(this);
        } catch (Exception cannot) {
            return null;
        }
    }
}
