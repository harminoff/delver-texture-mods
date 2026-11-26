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
        owner.worldStarts(this);
    }
}
