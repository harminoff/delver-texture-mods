package hddelver;

import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;

/**
 * An item made solid. The game hands a drawing the shader of the thing it draws, and a magic item's is a
 * shader for flat pictures (its glint round the picture's edge): on a model that draws it black. Here the
 * glint becomes the mod's own for models (hd-magic-item, with the same colour), and any other shader for
 * pictures is left off, so the model is drawn as models are.
 */
class ItemMesh extends DrawableMesh {
    ItemMesh(String mesh, String texture) {
        super(mesh, texture);
    }

    @Override
    public void update(Entity e) {
        super.update(e);
        shader = forModel(shader);
    }

    static String forModel(String shader) {
        if (shader == null || shader.isEmpty()) return null;
        if (shader.startsWith("magic-item")) return "hd-" + shader;
        return null;
    }
}
