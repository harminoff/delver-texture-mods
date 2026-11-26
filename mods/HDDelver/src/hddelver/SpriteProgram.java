package hddelver;

import com.badlogic.gdx.graphics.glutils.ShaderProgram;

/**
 * The game's shader for monsters, items, smoke and the like, unchanged, except that it tells the mod
 * each time the game starts drawing with it. The mod then hands it the depth of the room as drawn so
 * far, so that smoke and dust can fade out where they meet a wall or the floor.
 */
final class SpriteProgram extends ShaderProgram {
    private final Main owner;

    SpriteProgram(String vertex, String fragment, Main owner) {
        super(vertex, fragment);
        this.owner = owner;
    }

    @Override
    public void begin() {
        super.begin();
        owner.spritesStart(this);
    }
}
