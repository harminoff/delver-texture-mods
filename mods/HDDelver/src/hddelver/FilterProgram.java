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
        if (!quiet) owner.filterStarts(this);
    }

    @Override
    public void end() {
        if (!quiet) owner.filterEnds();
        super.end();
    }

    /**
     * Binds it for the mod's own use (setting its uniforms between frames) without telling the mod: the
     * hook is for the game drawing. Told, the mod put its models in outside any frame, and the game saved
     * them (with stairs taken, the save comes before the next frame is drawn).
     */
    static void beginQuietly(ShaderProgram shader) {
        if (shader instanceof FilterProgram) ((FilterProgram) shader).quiet = true;
        try {
            shader.begin();
        } finally {
            if (shader instanceof FilterProgram) ((FilterProgram) shader).quiet = false;
        }
    }

    private boolean quiet;

    /** Unbinds it, as beginQuietly bound it. */
    static void endQuietly(ShaderProgram shader) {
        if (shader instanceof FilterProgram) ((FilterProgram) shader).quiet = true;
        try {
            shader.end();
        } finally {
            if (shader instanceof FilterProgram) ((FilterProgram) shader).quiet = false;
        }
    }
}
