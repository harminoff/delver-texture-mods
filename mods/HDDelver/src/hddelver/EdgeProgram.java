package hddelver;

import com.badlogic.gdx.graphics.glutils.ShaderProgram;

/**
 * The game's shader for the edges of water, unchanged, except that it tells the mod when the game starts
 * and stops drawing with it: the mod then says which sheet the edges come from, and lets the foam it
 * draws fade softly into the water instead of stopping in hard steps.
 */
final class EdgeProgram extends ShaderProgram {
    private final Main owner;

    EdgeProgram(String vertex, String fragment, Main owner) {
        super(vertex, fragment);
        this.owner = owner;
    }

    @Override
    public void begin() {
        super.begin();
        owner.edgesStart(this);
    }

    @Override
    public void end() {
        owner.edgesEnd();
        super.end();
    }
}
