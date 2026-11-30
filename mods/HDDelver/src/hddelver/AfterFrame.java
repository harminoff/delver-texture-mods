package hddelver;

import com.badlogic.gdx.ApplicationListener;
import com.badlogic.gdx.Gdx;

/**
 * Stands in for the game in its window's loop, passing everything on, so the mod's drawings go back the
 * moment each frame is drawn. The game saves from the start of a frame (taking stairs, leaving to the
 * title) as well as from its middle: a frame that drew the world without the filter (the level-change
 * screen draws a level behind its text) left the models in until the next frame, and the save that frame
 * made had them in it, which no copy of the game without Delver HD can load.
 */
final class AfterFrame implements ApplicationListener {
    private final ApplicationListener game;
    private final Main main;

    private AfterFrame(ApplicationListener game, Main main) {
        this.game = game;
        this.main = main;
    }

    /** Puts itself between the window and the game; false if this version of the game does not allow it. */
    static boolean wrap(Main main) {
        try {
            java.lang.reflect.Field field = null;
            for (Class<?> c = Gdx.app.getClass(); c != null && field == null; c = c.getSuperclass()) {
                try {
                    field = c.getDeclaredField("listener");
                } catch (NoSuchFieldException notHere) {
                    // further up
                }
            }
            if (field == null) return false;
            field.setAccessible(true);
            Object was = field.get(Gdx.app);
            if (was instanceof AfterFrame) return true;
            if (!(was instanceof ApplicationListener)) return false;
            field.set(Gdx.app, new AfterFrame((ApplicationListener) was, main));
            return true;
        } catch (Throwable notAllowed) {
            return false;
        }
    }

    @Override
    public void render() {
        try {
            game.render();
        } finally {
            main.putDrawingsBack("after");
        }
    }

    @Override
    public void create() {
        game.create();
    }

    @Override
    public void resize(int width, int height) {
        game.resize(width, height);
    }

    @Override
    public void pause() {
        main.putDrawingsBack("pause");
        game.pause();
    }

    @Override
    public void resume() {
        game.resume();
    }

    @Override
    public void dispose() {
        main.putDrawingsBack("dispose");
        game.dispose();
    }
}
