package hddelver;

import com.badlogic.gdx.graphics.glutils.ShaderProgram;

/**
 * The HD filter's shader, unchanged, except that it tells the mod each time the game starts drawing
 * with it. That is the moment the finished frame's camera is known, which is what the filter needs to
 * place the level's lights on the screen.
 */
final class FilterProgram extends ShaderProgram {
    private final Main owner;

    FilterProgram(String vertex, String fragment, Main owner) {
        super(vertex, fragment);
        this.owner = owner;
    }

    @Override
    public void begin() {
        super.begin();
        owner.filterStarts(this);
    }

    @Override
    public void end() {
        owner.filterEnds();
        super.end();
    }
}
