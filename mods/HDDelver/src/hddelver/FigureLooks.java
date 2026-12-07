package hddelver;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Corpse;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.drawables.DrawableSprite;
import com.interrupt.dungeoneer.gfx.shaders.ShaderInfo;
import com.interrupt.managers.ShaderManager;

/**
 * The looks for enemies (backlight, cel shading, paper cut-out, card standee, pop, comic dots), kept to enemies.
 * The game draws all its flat pictures together, so nothing tells a monster's from an item's: here, while a
 * frame is drawn, a monster's picture (and the body it leaves) asks for a shader of its own, the same one again
 * under another name, and that one is told it draws enemies. Enemies made solid (MonsterModels) are models,
 * and have a copy of the models' shader of their own in the same way, told of each as it is drawn.
 */
final class FigureLooks {
    /** The shader of flat enemies, and that of solid ones (data/shaders.dat). */
    static final String FLAT = "hd-figure", SOLID = "hd-monster";
    /** What a solid enemy stands on: nothing, a margin of paper, or card. */
    static final int BARE = 0, PAPER = 1, CARD = 2;
    /** How many copies the ink line is drawn with, each moved another way. */
    static final int INK = 8;

    float backlight, cel, pop, dots, side, rim;
    int card;

    private final Array<Entity> marked = new Array<Entity>();
    private final Array<String> had = new Array<String>();

    /** Whether flat enemies have any look at all; without one they are left with the game's other pictures. */
    private boolean any() {
        return backlight > 0f || cel > 0f || pop > 0f || dots > 0f || card != BARE;
    }

    /** Called as a frame starts to be drawn, after solid enemies are put in: marks those still flat. */
    void drawStarts(Level level) {
        if (level == null || !any()) return;
        mark(level.entities);
        mark(level.non_collidable_entities);
    }

    private void mark(Array<Entity> list) {
        for (int i = 0; list != null && i < list.size; i++) {
            Entity entity = list.get(i);
            if (!isEnemy(entity) || entity.fullbrite || !(entity.drawable instanceof DrawableSprite)) continue;
            // One with a shader of its own (an unseen one, one under a spell) keeps it. The enemy is asked, not
            // its picture: the game hands the picture the enemy's shader again just before drawing it.
            String now = entity.getShader();
            if (now != null && !now.isEmpty()) continue;
            marked.add(entity);
            had.add(entity.shader);
            entity.shader = FLAT;
        }
    }

    private static boolean isEnemy(Entity entity) {
        return entity instanceof Monster || entity instanceof Corpse || MonsterModels.standsIn(entity);
    }

    /** Called before the game runs again (and so before it can save): the enemies are as they were. */
    void drawEnds() {
        for (int i = 0; i < marked.size; i++) {
            Entity entity = marked.get(i);
            if (FLAT.equals(entity.shader)) entity.shader = had.get(i);
            if (entity.drawable != null && FLAT.equals(entity.drawable.shader)) entity.drawable.shader = had.get(i);
        }
        marked.clear();
        had.clear();
    }

    /** One of the two shaders if the game has made it, without having it made. */
    static ShaderInfo inUse(String name) {
        return ShaderManager.getShaderManager().loadedShaders.get(name);
    }

    /** The solid enemies' shader, or null when it isn't the mod's (its file wouldn't build). */
    private static ShaderProgram solid() {
        ShaderInfo info = ShaderManager.getShaderManager().getCompiledShader(SOLID);
        ShaderProgram shader = info == null ? null : info.shader;
        return shader != null && shader.isCompiled() && shader.hasUniform("u_figure") ? shader : null;
    }

    /** Tells the solid enemies' shader of the one about to be drawn. False if it can't be. */
    boolean give(MonsterMesh mesh, Matrix4 place) {
        ShaderProgram shader = solid();
        if (shader == null) return false;
        shader.begin();
        shader.setUniformf("u_figure", 1f);
        shader.setUniformMatrix("u_figurePlace", place);
        shader.setUniformf("u_figureLook", backlight, cel, pop, dots);
        shader.setUniformf("u_figureLight", side, rim, card != BARE ? 1f : 0f);
        shader.setUniformf("u_figureSize", (float) mesh.across, mesh.unit, mesh.perTile);
        shader.setUniformf("u_inkShift", 0f, 0f, 0f, 0f);
        shader.end();
        return true;
    }

    /**
     * Makes the next drawing one of the copies that make up the ink line: all ink, moved a little to one side,
     * and lying further off than the enemy, so it shows only past the enemy's outline.
     */
    void ink(MonsterMesh mesh, PerspectiveCamera camera, int which) {
        ShaderProgram shader = solid();
        if (shader == null) return;
        double turn = which * 2 * Math.PI / INK;
        float[] lens = camera.projection.val;
        shader.begin();
        shader.setUniformf("u_figure", 2f);
        shader.setUniformf("u_inkShift", (float) Math.cos(turn) * mesh.line * lens[Matrix4.M00],
                (float) Math.sin(turn) * mesh.line * lens[Matrix4.M11], mesh.behind,
                2f * camera.far * camera.near / (camera.far - camera.near));
        shader.end();
    }
}
