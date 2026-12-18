package hddelver;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.math.collision.BoundingBox;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The bounds of the mod's models, worked out once per model. Mesh.calculateBoundingBox reads the model's
 * vertices through its buffer, which marks the buffer as changed, so the whole model was sent to the
 * graphics card again on its next draw: for every monster, plant and item swapped in, every frame. The game
 * only reads a drawing's bounds (to leave out what is off the screen, and to size its shadow), as its own
 * Art.getCachedMeshBounds does, so one box is shared by every drawing of a model.
 */
final class MeshBounds {
    private static final Map<Mesh, BoundingBox> known = new WeakHashMap<Mesh, BoundingBox>();

    private MeshBounds() {
    }

    static BoundingBox of(Mesh mesh) {
        BoundingBox box = known.get(mesh);
        if (box == null) {
            box = mesh.calculateBoundingBox();
            known.put(mesh, box);
        }
        return box;
    }
}
