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
public final class HeldMesh extends ItemMesh {
    /** How far the picture is turned round its upright, as the game turns it: 150 for decorations, 100 else. */
    float turn = 100f;
    /** How big the picture is drawn, beyond the item's own size: half of its sheet's. */
    float size = 0.5f;

    private static java.lang.reflect.Field placing;
    private final Quaternion facing = new Quaternion();
    private final Vector3 across = new Vector3(), up = new Vector3();

    /** For the game's saves, as ItemMesh's. */
    public HeldMesh() {
        super();
    }

    HeldMesh(String mesh, String texture) {
        super(mesh, texture);
    }

    /** The game's own light positions, kept while the hand's are in their place; null when they are not. */
    private static float[] keptLights;
    private static java.lang.reflect.Field lightPool;
    private static final Vector3 lightWork = new Vector3();

    /**
     * The game works out where its moving lights are, as the shader takes them, once a frame for its view
     * of the level; then it draws what is held with a view of its own (a narrower field of view), and a
     * model's shader, reading those places back with the hand's view, finds them somewhere else (one may
     * land on the model and drown it in its colour). Here they are worked out again for the hand's view,
     * just before the held model is drawn; putLightsBack puts the game's own back.
     */
    private static void lightsForHand() {
        try {
            com.badlogic.gdx.graphics.PerspectiveCamera camera = GameManager.renderer != null ? GameManager.renderer.camera : null;
            if (camera == null) return;
            if (lightPool == null) {
                lightPool = com.interrupt.dungeoneer.gfx.GlRenderer.class.getDeclaredField("usedLightPool");
                lightPool.setAccessible(true);
            }
            @SuppressWarnings("unchecked")
            com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.gfx.DynamicLight> pool =
                    (com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.gfx.DynamicLight>) lightPool.get(null);
            float[] places = com.interrupt.dungeoneer.gfx.GlRenderer.lightPositions;
            if (pool == null || places == null) return;
            if (keptLights == null || keptLights.length != places.length) keptLights = new float[places.length];
            System.arraycopy(places, 0, keptLights, 0, places.length);
            int count = Math.min(pool.size, Math.min(com.interrupt.dungeoneer.gfx.GlRenderer.MAX_DYNAMIC_LIGHTS, places.length / 3));
            for (int i = 0; i < count; i++) {
                lightWork.set(pool.get(i).position).mul(camera.combined);
                places[i * 3] = lightWork.x;
                places[i * 3 + 1] = lightWork.y;
                places[i * 3 + 2] = lightWork.z;
            }
            holdingLights = true;
        } catch (Throwable cannot) {
            // Left as the game has them.
        }
    }

    private static boolean holdingLights;

    /** Puts the game's own light places back, once the held model has been drawn. */
    static void putLightsBack() {
        if (!holdingLights || keptLights == null) return;
        float[] places = com.interrupt.dungeoneer.gfx.GlRenderer.lightPositions;
        if (places != null && places.length == keptLights.length) System.arraycopy(keptLights, 0, places, 0, places.length);
        holdingLights = false;
    }

    @Override
    public void update() {
        super.update();   // loads what it needs, and places it as a model; the placing is redone here
        // Called by the renderer just before it draws the held model (the field of view is the hand's by
        // then): the lights are given for that view. Not while the game's own view is drawn.
        if (!holdingLights && GameManager.renderer != null && GameManager.renderer.camera != null
                && Math.abs(GameManager.renderer.camera.fieldOfView - 60f) < 0.01f) lightsForHand();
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
