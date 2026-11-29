package hddelver;

import com.badlogic.gdx.graphics.glutils.ShaderProgram;

/**
 * The game's shader for walls, floors and ceilings, unchanged, except that it tells the mod each time
 * the game starts drawing with it. The game has by then chosen the sheet of textures it is about to
 * draw from, which is the moment to hand the shader that sheet's normal and shine maps, if a texture
 * mod came with any.
 */
final class WorldProgram extends ShaderProgram {
    private final Main owner;

    WorldProgram(String vertex, String fragment, Main owner) {
        super(vertex, fragment);
        this.owner = owner;
    }

    @Override
    public void begin() {
        super.begin();
        if (!quiet) owner.worldStarts(this);
    }

    /**
     * Binds it for the mod's own use (setting its uniforms between frames) without telling the mod: the
     * hook is for the game drawing. Told, the mod put its models in outside any frame, and the game saved
     * them (with stairs taken, the save comes before the next frame is drawn).
     */
    static void beginQuietly(ShaderProgram shader) {
        if (shader instanceof WorldProgram) ((WorldProgram) shader).quiet = true;
        try {
            shader.begin();
        } finally {
            if (shader instanceof WorldProgram) ((WorldProgram) shader).quiet = false;
        }
    }

    private boolean quiet;
}
