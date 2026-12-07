package hddelver;

import com.badlogic.gdx.graphics.glutils.ShaderProgram;

/**
 * The game's water shader, unchanged, except that it tells the mod each time the game starts drawing
 * water with it. That moment, with the room drawn and the water not yet, is when the scene is copied.
 */
final class WaterProgram extends ShaderProgram {
    private final Main owner;

    WaterProgram(String vertex, String fragment, Main owner) {
        super(vertex, fragment);
        this.owner = owner;
    }

    @Override
    public void begin() {
        owner.waterComes();
        super.begin();
        owner.waterStarts(this);
    }
}
