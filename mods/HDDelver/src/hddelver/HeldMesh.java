package hddelver;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;

/**
 * The model of what is held in the hand, posed exactly as the game poses its flat picture there. The game
 * has a way to draw a held model, but it turns a model differently from the picture (the hand's swings
 * would turn it about other axes), so this puts the model where the picture would be: facing as the
 * picture faces, turned the same quarter-and-a-bit round, swung by the same turns in the same order, and
 * as big. The renderer sets where it is and how the hand is swinging just before it is drawn.
 */
final class HeldMesh extends DrawableMesh {
    /** How far the picture is turned round its upright, as the game turns it: 150 for decorations, 100 else. */
    float turn = 100f;
    /** How big the picture is drawn, beyond the item's own size: half of its sheet's. */
    float size = 0.5f;

    private static java.lang.reflect.Field placing;
    private final Quaternion facing = new Quaternion();
    private final Vector3 across = new Vector3(), up = new Vector3();

    HeldMesh(String mesh, String texture) {
        super(mesh, texture);
    }

    @Override
    public void update() {
        super.update();   // loads what it needs, and places it as a model; the placing is redone here
        try {
            if (placing == null) {
                placing = DrawableMesh.class.getDeclaredField("modelView");
                placing.setAccessible(true);
            }
            Matrix4 place = (Matrix4) placing.get(this);
            if (place == null) return;
            Vector3 cameraUp = GameManager.renderer != null && GameManager.renderer.camera != null ? GameManager.renderer.camera.up : Vector3.Y;
            across.set(cameraUp).crs(dir).nor();
            up.set(dir).crs(across).nor();
            facing.setFromAxes(across.x, up.x, dir.x, across.y, up.y, dir.y, across.z, up.z, dir.z);
            place.setToTranslation(x + drawOffset.x, z - 0.5f + drawOffset.z, y + drawOffset.y);
            place.rotate(facing);
            place.rotate(Vector3.Y, turn);
            place.rotate(Vector3.X, rotX);
            place.rotate(Vector3.Y, rotY);
            place.rotate(Vector3.Z, rotZ);
            place.scale(scale * size, scale * size, scale * size);
        } catch (Exception cannot) {
            // Left as the game places a model.
        }
    }
}
