package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.NinePatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.EventListener;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.CheckBox;
import com.badlogic.gdx.scenes.scene2d.ui.ImageButton;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Slider;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.utils.NinePatchDrawable;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.dungeoneer.gfx.GlRenderer;
import com.interrupt.dungeoneer.gfx.shaders.ShaderInfo;
import com.interrupt.dungeoneer.input.Actions;
import com.interrupt.dungeoneer.input.ControllerState;
import com.interrupt.dungeoneer.overlays.Overlay;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.overlays.PauseOverlay;
import com.interrupt.dungeoneer.overlays.WindowOverlay;
import com.interrupt.dungeoneer.screens.BaseScreen;
import com.interrupt.dungeoneer.screens.GameScreen;
import com.interrupt.dungeoneer.screens.MainMenuScreen;
import com.interrupt.dungeoneer.screens.OverlayWrapperScreen;
import com.interrupt.dungeoneer.ui.SpinnerButton;
import com.interrupt.dungeoneer.ui.UiSkin;
import com.interrupt.managers.ShaderManager;
import com.interrupt.managers.StringManager;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Delver HD's settings in the game itself: a "Delver HD" button on the main menu and on the pause menu opens a
 * window, made of the game's own menu parts, where every setting can be changed, with the mouse, the keys or a
 * game controller (SettingsStore writes them). A change shows within a second or so.
 *
 * The window: a list of tabs, each a page of settings under their headings (a tick box for one that is only on or
 * off, a slider with its number for the rest), Simple or Expert, the presets (to choose, save under a name, delete,
 * and copy or paste as one line to share), the Look (the texture pack: LookChoice), the tools (ToolLinks: converting
 * packs and the rest, which need the Mod Tools of Harminoff's Mod Loader), and a tick box for the game's own look
 * (F8). A line at its foot says what the setting under the mouse or the controller does, and why it does nothing if
 * it can't. From the pause menu the game stays in view beside the window, so a change can be seen as it is made.
 *
 * No game class is changed: the buttons are added to tables the game has already built, each time it builds
 * them, beside any another mod has added. If anything here fails, it says so once in the log and stops; the
 * rest of the mod and the game carry on.
 */
final class SettingsMenu {
    private static final String BUTTON = "Delver HD";
    /** What the main menu's button says where the row has no room for all of BUTTON. */
    private static final String SHORT_BUTTON = "HD";
    /** The name our buttons carry, so a menu is never given two. */
    private static final String MARK = "hddelver-settings";
    /** Steps a slider has from end to end. */
    static final int STEPS = 200;
    /** Steps one press of the controller (or an arrow key) moves a slider. */
    private static final int PRESS = 10;
    /** How long a slider moved by the controller waits for the next press before its value is written. */
    private static final float SETTLE = 0.45f;

    /** The window's width, and a setting's line: its name, its control, and its number (five characters at most). */
    private static final float WIDTH = 304f, LABEL = 170f, CONTROL = 82f, READING = 40f;
    /** How long, in seconds, the pointer rests on a setting or button before the hint is about it. */
    private static final float HOVER_REST = 0.2f;
    // Part headings in a warm brown, not the yellow the game marks the controller's choice with.
    private static final Color GOLD = new Color(0.82f, 0.56f, 0.32f, 1f), DIM = new Color(0.5f, 0.5f, 0.5f, 1f),
            HINT = new Color(0.82f, 0.82f, 0.82f, 1f), WARN = new Color(0.95f, 0.6f, 0.25f, 1f);
    private static final String[] AID = {"Off", "Red-weak", "Green-weak", "Blue-weak"};

    private final Main main;
    private boolean failed, tableTried;
    private SettingsTable table;
    private SettingsStore store;
    private Screen menuScreen;
    private TextButton menuButton;
    /**
     * How the main menu's button is fitted (keepClear): FIT_ROW in the row as it comes, FIT_SHORT in the row by a short
     * name, FIT_BESIDE by its short name on the row's line just past its left-hand end, FIT_CORNER in the top left-hand
     * corner.
     */
    private int menuFit;
    private static final int FIT_ROW = 0, FIT_SHORT = 1, FIT_BESIDE = 2, FIT_CORNER = 3;
    /** The main menu's row of buttons (the game's buttonTable), which ours is put in. */
    private Table menuRow;
    /** Frames to wait, after the button is changed or moved, before it is judged again (keepClear). */
    private int menuSettle;
    private static final int SETTLE_FRAMES = 3;
    private final Vector2 spot = new Vector2();
    private Overlay pauseSeen;
    private TextButton pauseButton;
    private Field buttonTableField, buttonOrderField, entriesField;
    private Window open;
    /** Whether the shortcut key (Tab, or F7) was down last frame: one press, one change. */
    private boolean shortcutWas;
    /** Where the window was when it last closed (its page, tab and how far its list was scrolled), to open there again. */
    private String placePage, placeScrollPage;
    private SettingsTable.Tab placeTab;
    private float placeScroll = -1f;
    /** A white pixel, made once, for the scroll bar and nothing else. */
    private static Texture white;
    private ScrollPane.ScrollPaneStyle paneStyle;

    SettingsMenu(Main main) {
        this.main = main;
    }

    /** The settings, or null before the window's table has been read (or if it can't be). */
    SettingsStore store() {
        return store;
    }

    /**
     * Makes a pack the look, or Delver's own textures for null, and chooses the preset that comes with it, if one
     * does. What to tell the player.
     */
    String takeLook(LookChoice.Pack pack) {
        String name = pack == null ? "Delver's own textures" : pack.name;
        String problem = LookChoice.choose(pack);
        if (problem != null) return "The look was not changed: " + problem + ".";
        String shows = Game.instance != null && Game.instance.player != null ? " It shows in a moment." : " It shows in the game once one is loaded.";
        String tied = LookChoice.tiedSetup(pack);
        if (tied == null || store == null) return name + (pack == null ? " are" : " is") + " the look." + shows;
        Map<String, Double> values = store.setup(tied);
        if (values == null) return name + " is the look." + shows + " Its preset " + tied + " is gone. Choose another under Tools, Presets for looks.";
        problem = store.apply(values);
        if (problem != null) return name + " is the look, but its preset " + tied + " was not kept: " + problem + ".";
        SettingsStore.remember("setup", tied);
        return name + " is the look, with its preset " + tied + "." + shows;
    }

    /** Once a frame, before the game runs: puts the buttons on the game's menus when they are up. */
    void everyFrame() {
        if (failed) return;
        try {
            if (table == null) {
                if (tableTried) return;
                File shaders = main.shaderFolder();
                if (shaders == null) return;
                tableTried = true;
                File mod = shaders.getParentFile();
                File file = new File(mod, SettingsTable.FILE);
                if (!file.isFile()) file = besideCode(file);
                table = SettingsTable.read(file);
                if (table == null) return;
                store = new SettingsStore(main, table, mod);
                makeWhite();
            }
            GameApplication app = GameApplication.instance;
            Screen screen = app == null ? null : app.getScreen();
            if (screen instanceof MainMenuScreen) onMainMenu((MainMenuScreen) screen);
            Overlay current = OverlayManager.instance == null ? null : OverlayManager.instance.current();
            if (current instanceof PauseOverlay) onPauseMenu((PauseOverlay) current);
            boolean down = Gdx.input != null && Gdx.input.isKeyPressed(shortcutKey());
            if (down && !shortcutWas) shortcut(screen, current);
            shortcutWas = down;
        } catch (Throwable problem) {
            fail("could not add its button to the game's menus", problem);
        }
    }

    /**
     * The shortcut key opens the window where it was last left, from play, the pause menu or the main menu, and
     * closes it again (in a game, straight back to play), so a change can be made, looked at and made again
     * without going through the menus. Says what it did.
     */
    private String shortcut(Screen screen, Overlay current) {
        if (open != null) {
            if (current != open) return "a tool is up";   // opened from the window, and over it
            if (open.typing()) return "typing";   // Tab moves on in the name field
            open.close();
            return "closed";
        }
        if (screen instanceof MainMenuScreen) {
            if (current != null) return "a menu is up";
            GameApplication.SetScreen(new OverlayWrapperScreen(new Window(false)));
            return "opened";
        }
        if (!(screen instanceof GameScreen) || Game.inEditor || Game.instance == null || Game.instance.player == null
                || Game.instance.player.isDead) return "not in a game";
        // The pause menu gives way to the window, as its button does; the inventory, the map or a message stays.
        if (current instanceof PauseOverlay) OverlayManager.instance.remove(current);
        else if (current != null) return "a menu is up";
        OverlayManager.instance.push(new Window(true));
        return "opened";
    }

    /** Tab, or F7 where the player has given Tab to one of the game's actions. */
    private static int shortcutKey() {
        for (Integer bound : Actions.keyBindings.values()) if (bound != null && bound == Input.Keys.TAB) return Input.Keys.F7;
        return Input.Keys.TAB;
    }

    /** What the hints call the shortcut key. */
    private static String shortcutName() {
        return shortcutKey() == Input.Keys.TAB ? "Tab" : "F7";
    }

    /** The table where the mod's code is, when the shaders are found somewhere else. */
    private static File besideCode(File otherwise) {
        try {
            File code = new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            for (File folder = code; folder != null; folder = folder.getParentFile()) {
                File table = new File(folder, SettingsTable.FILE);
                if (table.isFile()) return table;
            }
        } catch (Throwable unknown) {
            // Only the shaders' folder, then.
        }
        return otherwise;
    }

    /** Says once what went wrong, and stops: the window closes and no button is added again. */
    private void fail(String what, Throwable problem) {
        if (failed) return;
        failed = true;
        System.out.println("[Delver HD] the settings window is off: " + what + ": " + problem);
        try {
            if (open != null && OverlayManager.instance != null) OverlayManager.instance.remove(open);
        } catch (Throwable ignored) {
            // The game's own Back still closes it.
        }
    }

    private void safely(String what, Runnable action) {
        if (failed) return;
        try {
            action.run();
        } catch (Throwable problem) {
            fail(what, problem);
        }
    }

    private void makeWhite() {
        if (white != null) return;
        Pixmap dot = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        dot.setColor(Color.WHITE);
        dot.fill();
        white = new Texture(dot);
        dot.dispose();
        // Making it bound it: the game is told nothing is bound, so it binds its own again.
        Gdx.gl.glBindTexture(GL20.GL_TEXTURE_2D, 0);
        GlRenderer.clearBoundTexture();
    }

    private ScrollPane.ScrollPaneStyle paneStyle() {
        if (paneStyle != null) return paneStyle;
        ScrollPane.ScrollPaneStyle style = new ScrollPane.ScrollPaneStyle();
        if (white != null) {
            TextureRegionDrawable pixel = new TextureRegionDrawable(new TextureRegion(white));
            style.vScroll = pixel.tint(new Color(0f, 0f, 0f, 0.35f));
            style.vScroll.setMinWidth(3f);
            style.vScrollKnob = pixel.tint(new Color(0.75f, 0.68f, 0.52f, 1f));
            style.vScrollKnob.setMinWidth(3f);
            style.vScrollKnob.setMinHeight(8f);
        }
        paneStyle = style;
        return style;
    }

    // ---- The game's own menus --------------------------------------------------------------------------

    private void onMainMenu(MainMenuScreen screen) throws Exception {
        if (screen == menuScreen && menuButton != null && menuButton.getStage() != null) {
            keepClear();
            return;
        }
        if (screen != menuScreen) {
            menuFit = FIT_ROW;
            menuSettle = 0;
        }
        if (buttonTableField == null) {
            buttonTableField = MainMenuScreen.class.getDeclaredField("buttonTable");
            buttonTableField.setAccessible(true);
        }
        Table row = (Table) buttonTableField.get(screen);
        if (row == null || row.getChildren().size == 0 || row.getStage() == null) return;   // not built yet
        menuScreen = screen;
        menuRow = row;
        for (Actor child : row.getChildren()) {
            if (MARK.equals(child.getName())) {
                menuButton = (TextButton) child;
                return;
            }
        }
        menuButton = button(BUTTON, new Runnable() {
            @Override
            public void run() {
                if (!failed) GameApplication.SetScreen(new OverlayWrapperScreen(new Window(false)));
            }
        });
        menuButton.setName(MARK);
        row.add(menuButton).align(Align.right).height(20f);
        row.pack();
        menuSettle = SETTLE_FRAMES;
        gamepadEntry(screen, menuButton);
        System.out.println("[Delver HD] the Delver HD button is on the main menu");
    }

    /**
     * The main menu's row of buttons is centred under the save slots and grows both ways as mods add to it: with
     * another mod's button too (Delver Multiplayer's) it can reach the game's Discord button in the corner, or the
     * screen's edge on a squarer screen. Then ours stays in the row by a short name ("HD"); if even that doesn't fit, it
     * leaves the row, which shrinks back, and stands on the row's line just past its left-hand end, over the game's
     * version number. Only where there is no room there either does it go to the top left-hand corner, over the heading.
     * It stays as fitted while this menu lasts.
     */
    private void keepClear() {
        Stage stage = menuButton.getStage();
        if (stage == null) return;
        if (menuSettle > 0) {
            // The menu is laid out again as it is drawn: what was changed is judged once that is done.
            menuSettle--;
            if (menuFit == FIT_BESIDE || menuFit == FIT_CORNER) place(stage, false);
            return;
        }
        if (menuFit == FIT_BESIDE || menuFit == FIT_CORNER) {
            place(stage, true);
            return;
        }
        if (menuButton.getWidth() <= 0f || !clashes(stage)) return;   // not laid out yet, or clear
        if (menuFit == FIT_ROW) {
            menuFit = FIT_SHORT;
            menuSettle = SETTLE_FRAMES;
            menuButton.setText(SHORT_BUTTON);   // without the spaces the game puts round a button's words: every bit counts here
            System.out.println("[Delver HD] the main menu's Delver HD button says " + SHORT_BUTTON + ", to fit the row of buttons");
            return;
        }
        menuButton.remove();
        stage.addActor(menuButton);
        menuFit = FIT_BESIDE;
        menuSettle = SETTLE_FRAMES;
        place(stage, false);
        System.out.println("[Delver HD] the Delver HD button went to the left-hand end of the main menu's row of buttons, clear of the others");
    }

    /**
     * Where the button is once it has left the row: on the row's line just past its left-hand end, or, if it is judged to
     * clash there, in the corner.
     */
    private void place(Stage stage, boolean judge) {
        menuButton.setSize(menuButton.getPrefWidth(), 20f);
        if (menuFit == FIT_BESIDE) {
            Vector2 end = menuRow.localToStageCoordinates(spot.set(0f, menuRow.getHeight() / 2f));
            menuButton.setPosition(Math.round(end.x - 3f - menuButton.getWidth()), Math.round(end.y - menuButton.getHeight() / 2f));
            if (!judge || !clashes(stage)) return;
            menuFit = FIT_CORNER;
            System.out.println("[Delver HD] the Delver HD button moved to the main menu's top left corner, clear of the other buttons");
        }
        // Top left, over "Select Save Slot": the top right has the game's Erase button under it once a slot is chosen.
        menuButton.setPosition(8f, stage.getHeight() - menuButton.getHeight() - 4f);
    }

    /**
     * Whether the button runs off the screen, into the Discord button (the one picture button the menu puts straight on
     * its screen) or into the game's version number (the one line of words).
     */
    private boolean clashes(Stage stage) {
        Vector2 at = menuButton.localToStageCoordinates(spot.set(0f, 0f));
        float left = at.x, right = at.x + menuButton.getWidth(), bottom = at.y, top = at.y + menuButton.getHeight();
        boolean clash = left < 2f || right > stage.getWidth() - 2f || bottom < 2f || top > stage.getHeight() - 2f;
        for (Actor child : stage.getRoot().getChildren()) {
            if (!(child instanceof ImageButton || child instanceof Label) || !child.isVisible()) continue;
            clash |= right > child.getX() - 4f && left < child.getX() + child.getWidth()
                    && bottom < child.getY() + child.getHeight() && top > child.getY();
        }
        return clash;
    }

    /** The main menu's buttons are reached with a controller through a list of the screen's own; ours joins it. */
    private void gamepadEntry(MainMenuScreen screen, final TextButton button) {
        try {
            if (entriesField == null) {
                entriesField = BaseScreen.class.getDeclaredField("gamepadEntries");
                entriesField.setAccessible(true);
            }
            @SuppressWarnings("unchecked")
            Array<BaseScreen.GamepadEntry> entries = (Array<BaseScreen.GamepadEntry>) entriesField.get(screen);
            for (BaseScreen.GamepadEntry entry : entries) if (entry.table == button) return;
            BaseScreen.GamepadEntryListener press = screen.new GamepadEntryListener() {
                @Override
                public void onPress() {
                    click(button);
                }
            };
            entries.add(screen.new GamepadEntry(button, press, screen.new GamepadEntryListener()));
        } catch (Throwable noGamepad) {
            // The button still works with the mouse.
        }
    }

    private void onPauseMenu(final PauseOverlay pause) throws Exception {
        if (pause == pauseSeen && pauseButton != null && pauseButton.getStage() != null) return;
        if (pause.stageTable == null || pause.stageTable.getChildren().size == 0) return;
        Actor frame = pause.stageTable.getChildren().first();
        if (!(frame instanceof Table) || ((Table) frame).getChildren().size == 0) return;
        Actor inside = ((Table) frame).getChildren().first();
        if (!(inside instanceof Table)) return;
        Table content = (Table) inside;
        pauseSeen = pause;
        for (Actor child : content.getChildren()) {
            if (MARK.equals(child.getName())) {
                pauseButton = (TextButton) child;
                return;
            }
        }
        pauseButton = button(BUTTON, new Runnable() {
            @Override
            public void run() {
                if (failed) return;
                OverlayManager.instance.remove(pause);
                OverlayManager.instance.push(new Window(true));
            }
        });
        pauseButton.setName(MARK);
        Actor quit = addAboveQuit(content, pauseButton);
        try {
            if (buttonOrderField == null) {
                buttonOrderField = WindowOverlay.class.getDeclaredField("buttonOrder");
                buttonOrderField.setAccessible(true);
            }
            @SuppressWarnings("unchecked")
            Array<Actor> order = (Array<Actor>) buttonOrderField.get(pause);
            if (!order.contains(pauseButton, true)) {
                int at = quit == null ? -1 : order.indexOf(quit, true);
                if (at >= 0) order.insert(at, pauseButton);
                else order.add(pauseButton);
            }
        } catch (Throwable noGamepad) {
            // The button still works with the mouse.
        }
        System.out.println("[Delver HD] the Delver HD button is on the pause menu");
    }

    /**
     * Puts a button on the pause menu just above the game's Quit, so Quit stays the last button (a little apart) whatever
     * other mods add, and gives back Quit (null if it isn't found: the button then goes at the end). The game lays the
     * menu out as one column (its heading, Resume, Options, Quit), so the column is laid again with the button in place.
     */
    private static Actor addAboveQuit(Table content, Actor button) {
        String quitText = StringManager.get("overlays.PauseOverlay.quitButton").trim();
        Actor quit = null;
        for (Actor a : content.getChildren()) {
            if (a instanceof TextButton && ((TextButton) a).getText().toString().trim().equals(quitText)) quit = a;
        }
        if (quit == null) {
            content.row();
            content.add(button).padTop(1f).fillX();
            return null;
        }
        Array<Actor> was = new Array<Actor>(content.getChildren());
        content.clearChildren();
        for (Actor a : was) {
            if (a == quit) {
                content.add(button).padBottom(1f).fillX();
                content.row();
                content.add(a).padTop(6f).fillX();
            } else if (a instanceof Label) {
                content.add(a).padBottom(8f);
            } else {
                content.add(a).padBottom(1f).fillX();
            }
            content.row();
        }
        return quit;
    }

    private TextButton button(String text, final Runnable action) {
        TextButton made = new TextButton(" " + text + " ", UiSkin.getSkin().get(TextButton.TextButtonStyle.class));
        onClick(made, action);
        return made;
    }

    private void onClick(Actor actor, final Runnable action) {
        actor.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                safely("a button failed", action);
            }
        });
    }

    /** Presses a button, ticks a box, as a click or the controller's press does. */
    private static boolean click(Actor actor) {
        boolean any = false;
        for (EventListener listener : actor.getListeners()) {
            if (listener instanceof ClickListener) {
                ((ClickListener) listener).clicked(new InputEvent(), 0f, 0f);
                any = true;
            }
        }
        return any;
    }

    /** The game's font reads "[" as the start of a colour: written twice, it is itself. */
    private static String plain(String text) {
        // Nor does it draw ";": a comma stands in (the hints have a few).
        return text == null ? "" : text.replace("[", "[[").replace(";", ",");
    }

    private static Label label(String text, Color colour) {
        Label.LabelStyle style = new Label.LabelStyle(UiSkin.getSkin().get(Label.LabelStyle.class));
        style.fontColor = colour;
        return new Label(plain(text), style);
    }

    /** Whether the filter chosen in the game's options is one that does Delver HD's look. Not asked under F8. */
    boolean hdFilterChosen() {
        if (Options.instance == null || main.vanilla.on()) return true;
        if (!Options.instance.enablePostProcessing || Options.instance.postProcessingQuality <= 0) return false;
        String filter = Options.instance.postProcessFilter;
        if (filter == null) return false;
        if (filter.equalsIgnoreCase("post_filter_HD")) return true;
        ShaderInfo info = ShaderManager.getShaderManager().getCompiledShader(filter);
        return info != null && info.shader != null && info.shader.isCompiled() && info.shader.hasUniform("u_depth");
    }

    /** The name the game knows Delver HD's filter by, or null if it hasn't it. */
    static String hdFilterName() {
        ShaderManager shaders = ShaderManager.getShaderManager();
        if (shaders == null || shaders.shaders == null) return null;
        for (int i = 0; i < shaders.shaders.size; i++) {
            String name = shaders.shaders.getKeyAt(i);
            if (name != null && name.equalsIgnoreCase("post_filter_HD")) return name;
        }
        return null;
    }

    /** Chooses Delver HD's filter in the game's options, as choosing HD under Advanced Graphics does. */
    static boolean chooseHdFilter() {
        String name = hdFilterName();
        if (name == null || Options.instance == null) return false;
        Options options = Options.instance;
        boolean was = options.enablePostProcessing;
        options.postProcessFilter = name;
        if (options.postProcessingQuality <= 0) options.postProcessingQuality = 3;
        options.enablePostProcessing = true;
        if (!was && GameManager.renderer != null) GameManager.renderer.CreateFrameBuffers(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        Options.saveOptions();
        System.out.println("[Delver HD] Delver HD's filter chosen in the game's options");
        return true;
    }

    // ---- For the dev tools (DevTools: /hdmenu) ---------------------------------------------------------

    /** Works the window as a player would, and says what it shows, as JSON. */
    String dev(Map<String, String> ask) {
        String what = ask.get("do") == null ? "report" : ask.get("do");
        if (failed) return "{\"error\":\"the settings window is off (see the log)\"}";
        if (table == null) return "{\"error\":\"no settings table yet\"}";
        String done = null;
        if (what.equals("open")) {
            if (open != null) done = "already open";
            else {
                Overlay current = OverlayManager.instance == null ? null : OverlayManager.instance.current();
                TextButton target = current instanceof PauseOverlay ? pauseButton : current == null ? menuButton : null;
                if (target == null || target.getStage() == null) return "{\"error\":\"no Delver HD button showing (open the main menu or the pause menu first)\"}";
                click(target);
                done = "pressed";
            }
        } else if (what.equals("shortcut")) {
            // As a press of the shortcut key (Tab) does.
            Screen screen = GameApplication.instance == null ? null : GameApplication.instance.getScreen();
            done = "shortcut: " + shortcut(screen, OverlayManager.instance == null ? null : OverlayManager.instance.current());
        } else if (what.equals("pause")) {
            if (Game.instance == null || Game.instance.player == null) return "{\"error\":\"no game\"}";
            if (OverlayManager.instance.current() != null) return "{\"error\":\"a menu is already up\"}";
            OverlayManager.instance.push(new PauseOverlay());
            done = "paused";
        } else if (what.equals("menus")) {
            return menus();
        } else if (what.equals("menupress")) {
            // A button of the game's own menu under the window (Options, Resume, Mods...), to see it still works.
            if (open != null) return "{\"error\":\"the window is open\"}";
            Overlay current = OverlayManager.instance == null ? null : OverlayManager.instance.current();
            String text = ask.get("text") == null ? "" : ask.get("text").trim();
            Actor found = null;
            try {
                Screen screen = GameApplication.instance == null ? null : GameApplication.instance.getScreen();
                if (current == null && screen instanceof MainMenuScreen && text.matches("slot [123]")) {
                    // A save slot chosen, as a click on it does: Play and Erase show.
                    int slot = text.charAt(5) - '1';
                    java.lang.reflect.Field slots = MainMenuScreen.class.getDeclaredField("saveSlotUi");
                    slots.setAccessible(true);
                    @SuppressWarnings("unchecked")
                    Array<Table> all = (Array<Table>) slots.get(screen);
                    ((MainMenuScreen) screen).selectSaveButtonEvent(slot, all.get(slot));
                    return "{\"did\":" + DevTools.quote("chose " + text) + "}";
                }
                if (current != null) {
                    java.lang.reflect.Field ui = Overlay.class.getDeclaredField("ui");
                    ui.setAccessible(true);
                    com.badlogic.gdx.scenes.scene2d.Stage stage = (com.badlogic.gdx.scenes.scene2d.Stage) ui.get(current);
                    if (stage != null) found = buttonIn(stage.getRoot(), text);
                } else if (menuButton != null && menuButton.getParent() != null) {
                    found = buttonIn(menuButton.getParent(), text);
                }
            } catch (Throwable problem) {
                return "{\"error\":" + DevTools.quote(String.valueOf(problem)) + "}";
            }
            if (found == null) return "{\"error\":" + DevTools.quote("no button " + text) + ",\"menus\":" + menus() + "}";
            click(found);
            Overlay now = OverlayManager.instance == null ? null : OverlayManager.instance.current();
            return "{\"did\":" + DevTools.quote("pressed " + text) + ",\"overlay\":" + DevTools.quote(now == null ? "none" : now.getClass().getSimpleName()) + "}";
        } else if (what.equals("overlay")) {
            Overlay now = OverlayManager.instance == null ? null : OverlayManager.instance.current();
            Screen screen = GameApplication.instance == null ? null : GameApplication.instance.getScreen();
            return "{\"overlay\":" + DevTools.quote(now == null ? "none" : now.getClass().getSimpleName())
                    + ",\"screen\":" + DevTools.quote(screen == null ? "none" : screen.getClass().getSimpleName()) + "}";
        } else if (what.equals("mainmenu")) {
            if (Game.instance != null && Game.instance.player != null) return "{\"error\":\"a game is being played: leave it from the pause menu\"}";
            GameApplication.ShowMainMenuScreen();   // from the title screen, as any key does
            done = "main menu";
        } else {
            if (open == null) return "{\"error\":\"the window is not open\",\"menus\":" + menus() + "}";
            done = open.dev(what, ask);
            if (done != null && done.startsWith("!")) return "{\"error\":" + DevTools.quote(done.substring(1)) + ",\"window\":" + open.report() + "}";
        }
        return "{\"did\":" + DevTools.quote(done) + ",\"window\":" + (open == null ? "null" : open.report()) + "}";
    }

    /** How many of our buttons each of the game's menus holds (never more than one), and what else is beside them. */
    private String menus() {
        StringBuilder out = new StringBuilder("{");
        try {
            Screen screen = GameApplication.instance == null ? null : GameApplication.instance.getScreen();
            if (screen instanceof MainMenuScreen && buttonTableField != null) {
                Table row = (Table) buttonTableField.get(screen);
                out.append("\"mainMenu\":").append(listed(row));
            }
            Overlay current = OverlayManager.instance == null ? null : OverlayManager.instance.current();
            if (current instanceof PauseOverlay && pauseButton != null && pauseButton.getParent() != null) {
                if (out.length() > 1) out.append(',');
                out.append("\"pauseMenu\":").append(listed(pauseButton.getParent()));
            }
        } catch (Throwable problem) {
            out.append(out.length() > 1 ? "," : "").append("\"error\":").append(DevTools.quote(String.valueOf(problem)));
        }
        return out.append('}').toString();
    }

    private static Actor buttonIn(com.badlogic.gdx.scenes.scene2d.Group group, String text) {
        for (Actor child : group.getChildren()) {
            if (child instanceof TextButton && ((TextButton) child).getText().toString().trim().equalsIgnoreCase(text)) return child;
            if (child instanceof com.badlogic.gdx.scenes.scene2d.Group) {
                Actor found = buttonIn((com.badlogic.gdx.scenes.scene2d.Group) child, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String listed(com.badlogic.gdx.scenes.scene2d.Group group) {
        StringBuilder out = new StringBuilder("[");
        if (group != null) {
            for (Actor child : group.getChildren()) {
                if (!(child instanceof TextButton)) continue;
                if (out.length() > 1) out.append(',');
                out.append(DevTools.quote(((TextButton) child).getText().toString().trim()));
            }
        }
        return out.append(']').toString();
    }

    // ---- The window ------------------------------------------------------------------------------------

    /** A slider whose controller and arrow-key steps are a twentieth of the way, while the mouse can set any of its steps. */
    private static final class StepSlider extends Slider {
        StepSlider() {
            super(0f, STEPS, 1f, false, UiSkin.getSkin().get(Slider.SliderStyle.class));
        }

        @Override
        public float getStepSize() {
            return PRESS;
        }
    }

    /** One setting's line on a page: its name, its control and its number. */
    private static final class Row {
        final SettingsTable.Setting setting;
        Table line;
        Label name, reading;
        StepSlider slider;
        CheckBox tick;
        SpinnerButton<String> chooser;
        Actor control;
        /** The exact value shown, which a slider's step may only come near. */
        double exact;
        int chooserShown;
        String idle;

        Row(SettingsTable.Setting setting) {
            this.setting = setting;
        }

        static int stepOf(SettingsTable.Setting setting, double value) {
            int step = (int) Math.round((value - setting.low) / (setting.high - setting.low) * STEPS);
            return Math.max(0, Math.min(STEPS, step));
        }

        /** What the slider says now: the exact value while it is still at that value's step. */
        double sliderValue() {
            int step = Math.round(slider.getValue());
            if (step == stepOf(setting, exact)) return exact;
            return setting.low + (setting.high - setting.low) * step / STEPS;
        }
    }

    /** Marks the look in use: the game's font has no arrow or tick to mark it with. */
    private static final String IN_USE = " (in use)";
    private static final String LIST = "list", TAB = "tab", SETUPS = "setups", LOOK = "look", SAVE = "save";

    /** A text field from the game's font and button art: its skin has none of its own. */
    private TextField.TextFieldStyle fieldStyle;
    /** The menu art it was made from: the game loads that again with a new level or look, and the old goes black. */
    private Skin fieldSkin;

    private TextField.TextFieldStyle fieldStyle() {
        if (fieldStyle != null && fieldSkin == UiSkin.getSkin()) return fieldStyle;
        fieldSkin = UiSkin.getSkin();
        TextField.TextFieldStyle style = new TextField.TextFieldStyle();
        style.font = UiSkin.getFont();
        style.fontColor = Color.WHITE;
        if (white != null) {
            TextureRegionDrawable pixel = new TextureRegionDrawable(new TextureRegion(white));
            style.cursor = pixel.tint(Color.WHITE);
            style.cursor.setMinWidth(1f);
            style.selection = pixel.tint(new Color(0.3f, 0.4f, 0.7f, 1f));
        }
        style.background = UiSkin.getSkin().getDrawable("down");
        fieldStyle = style;
        return style;
    }

    final class Window extends WindowOverlay {
        private final boolean inGame;
        private String page = LIST;
        private SettingsTable.Tab tab;
        /** The tool opened last from the list, chosen again when its window closes, until a tab is opened. */
        private String lastTool;
        private boolean expert;
        private boolean building;
        private boolean maps = true, pack = true;
        private final List<Row> rows = new ArrayList<Row>();
        /** What each control and line is about: a setting, or the words to show for it. */
        private final Map<Actor, Object> about = new IdentityHashMap<Actor, Object>();
        private Object hovered;
        private long hoveredAt, selectedAt, frames;
        private Integer selectionSeen;
        private ScrollPane pane;
        private Table inner;
        private Label hint;
        private String hintShown;
        /** The hint shown in pages when it is longer than its lines: which page shows, and for how long it has. */
        private List<String> hintPages = new ArrayList<String>();
        private int hintPage;
        private float hintClock;
        /** Whether the player has turned the hint's page by hand, which stops it turning by itself. */
        private boolean hintHeld;
        /** A change the game is about to stop a moment for ("change" or "look", from Main), and for how long it has waited. */
        private String coming;
        private float comingClock;
        /** Whether the hint is in the warning colour, as it is while a change is coming. */
        private boolean hintWarn;
        /** What the pointer is on and for how long, before the hint is given to it (settleHover). */
        private Object pendingHover;
        private float pendingClock;
        private String pageHint = "";
        private String note;
        private float noteClock;
        private Row waiting;
        private float waited;
        private boolean dragged;
        private float lastScroll = -1f;
        private String scrollPage;
        /** One of the player's setups waiting for its second press of Delete, and one waiting to be saved over. */
        private String deleting, overwriting;
        private boolean keepDeleting;
        /** Reset all has been pressed once and waits for Sure?; as with Delete, anything else forgets it. */
        private boolean resetting, keepResetting;
        /** The name typed on the Save as page, and its Save button. */
        private TextField nameField;
        private TextButton saveButton;
        private String typed;
        /** The game's menu art the window was made with. */
        private Skin skinThen = UiSkin.getSkin();
        /** Whether it was in front as it last ticked: a tool opened over it may have changed what it shows. */
        private boolean wasFront = true;
        /** The size of the game's menu stage the window was last laid out for. */
        private float laidOutW, laidOutH;

        Window(boolean inGame) {
            this.inGame = inGame;
            this.dimScreen = false;   // the game, or the menu's level, stays in plain view
            if (inGame) this.align = Align.right;
            String mode = SettingsStore.remembered("mode", null);
            expert = mode == null ? SettingsStore.appExpert() : mode.equals("expert");
            // It opens where it was last left: the same page, tab and place in the list (Save as: its setups).
            if (placePage != null) {
                page = placePage.equals(SAVE) ? SETUPS : placePage;
                tab = placeTab;
                if (page.equals(TAB) && tab == null) page = LIST;
                scrollPage = placeScrollPage;
                lastScroll = placeScroll;
            }
        }

        /** Whether a name is being typed, where Tab belongs to the text field. */
        boolean typing() {
            return ui != null && ui.getKeyboardFocus() instanceof TextField;
        }

        @Override
        public void onShow() {
            super.onShow();
            ui.addListener(new InputListener() {
                @Override
                public boolean keyDown(InputEvent event, int keycode) {
                    if (keycode == 131 || keycode == 4) close();   // Escape, or Back on a phone
                    return false;
                }
            });
            open = this;
            System.out.println("[Delver HD] settings window: open" + (inGame ? " (in a game)" : ""));
        }

        @Override
        public void onHide() {
            super.onHide();
            placePage = page;
            placeTab = tab;
            placeScrollPage = pane != null ? page : null;
            placeScroll = pane != null ? pane.getScrollY() : -1f;
            safely("could not keep the last change", new Runnable() {
                @Override
                public void run() {
                    settle(true);
                    // Closed (Tab) before a change was applied: the game says it, as the window would have.
                    String now = inGame ? main.changeComing() : null;
                    if (now != null) Game.ShowMessage("look".equals(now) ? "Loading the new look..." : "Applying the change...", 1.5f);
                }
            });
            if (open == this) open = null;
        }

        @Override
        protected void makeLayout() {
            super.makeLayout();
            if (inGame) stageTable.padRight(8f);
            // Laid out now, so the list can be put back where it was scrolled to before the page was made again.
            stageTable.validate();
            fitScreen();
            if (pane != null && lastScroll > 0f) {
                pane.setScrollY(lastScroll);
                pane.updateVisualScroll();
            }
            // The name is ready to type over, and Enter (or the controller's press) saves it.
            if (page.equals(SAVE) && nameField != null && nameField.getStage() != null) {
                ui.setKeyboardFocus(nameField);
                nameField.selectAll();
            }
        }

        /**
         * The game's menus are drawn larger with its UI size option, and a squarer screen is narrower: where the
         * window would be bigger than the screen, it is drawn smaller to fit, whole, rather than cut off.
         */
        private void fitScreen() {
            laidOutW = ui.getWidth();
            laidOutH = ui.getHeight();
            if (stageTable.getChildren().size == 0 || !(stageTable.getChildren().first() instanceof Table)) return;
            Table frame = (Table) stageTable.getChildren().first();
            float width = frame.getPrefWidth(), height = frame.getPrefHeight();
            if (width <= 0f || height <= 0f) return;
            float room = 4f;
            float scale = Math.min(1f, Math.min((laidOutW - (inGame ? 8f : 0f) - room) / width, (laidOutH - room) / height));
            frame.setTransform(scale < 1f);
            frame.setScale(scale);
            // In a game the window keeps to the right, beside the game; from the main menu it stays in the middle.
            frame.setOrigin(inGame ? width : width / 2f, height / 2f);
        }

        void close() {
            OverlayManager.instance.remove(this);
        }

        /**
         * The controller's back button (B on an Xbox pad) goes back a page, as in the tools' windows, and from the list
         * it closes the window. Before the game's own window hears of it, which would close it from any page.
         */
        private void pageBack() {
            Array<ControllerState.MenuButtons> pressed = Game.gamepadManager.controllerState.menuButtonEvents;
            if (failed || page.equals(LIST) || !pressed.contains(ControllerState.MenuButtons.CANCEL, true)) return;
            Game.gamepadManager.controllerState.clearEvents();
            Game.gamepadManager.controllerState.resetState();
            settle(true);
            page = page.equals(SAVE) ? SETUPS : LIST;
            makeLayout();
        }

        @Override
        public void tick(float delta) {
            // The game ticks every window that is open, not only the one in front: with a tool's window over this one,
            // the keys and the controller are that one's.
            boolean front = OverlayManager.instance.current() == this;
            int turn = 0;
            if (front) {
                turn = controllerTurn();
                pageBack();
                super.tick(delta);
            }
            if (failed) return;
            try {
                // A new look loads the game's art again, its menu art too: the window's frame is made afresh from it.
                Skin now = UiSkin.getSkin();
                if (now != skinThen) {
                    skinThen = now;
                    fieldStyle = null;
                    background = new NinePatchDrawable(new NinePatch(now.getRegion("window"), 11, 11, 11, 11));
                    makeLayout();
                }
                // The game's window was made bigger or smaller: the list and the window's size are worked out again.
                if (ui != null && stageTable != null && (ui.getWidth() != laidOutW || ui.getHeight() != laidOutH)) makeLayout();
                if (front && !wasFront) makeLayout();
                wasFront = front;
                frames++;
                noteClock += delta;
                if (!java.util.Objects.equals(selectionSeen, gamepadSelectionIndex)) {
                    selectionSeen = gamepadSelectionIndex;
                    selectedAt = frames;
                    showSelected();
                }
                for (Row row : rows) {
                    if (row.chooser != null && chooserIndex(row) != row.chooserShown) {
                        row.chooserShown = chooserIndex(row);
                        moved(row);
                    }
                }
                if (waiting != null) {
                    waited += delta;
                    if (waiting.slider != null && waiting.slider.isDragging()) dragged = true;
                    else if (dragged || waited >= SETTLE) settle(false);
                }
                settleHover(delta);
                watchChange(delta);
                showHint(delta);
                if (turn != 0) turnHint(turn, true);
            } catch (Throwable problem) {
                fail("the window stopped working", problem);
            }
        }

        // ---- Pages ----

        @Override
        public Table makeContent() {
            boolean controller = gamepadSelectionIndex != null;
            if (pane != null && page.equals(scrollPage)) lastScroll = pane.getScrollY();
            building = true;
            try {
                buttonOrder.clear();
                buttonLabels.clear();
                about.clear();
                rows.clear();
                pane = null;
                inner = null;
                hovered = null;
                pendingHover = null;
                waiting = null;
                nameField = null;
                saveButton = null;
                // A second press of Delete must come straight after the first.
                if (!keepDeleting) deleting = null;
                keepDeleting = false;
                if (!keepResetting) resetting = false;
                keepResetting = false;
                if (!page.equals(SAVE)) {
                    overwriting = null;
                    typed = null;
                }
                boolean[] looks = SettingsStore.looks();
                maps = looks[0];
                pack = looks[1];
                Table content = new Table();
                if (page.equals(TAB) && tab != null) tabPage(content);
                else if (page.equals(SETUPS)) setupsPage(content);
                else if (page.equals(LOOK)) lookPage(content);
                else if (page.equals(SAVE)) savePage(content);
                else listPage(content);
                // The line that says what the thing under the mouse or the controller does.
                hint = label("", HINT);
                hint.setWrap(true);
                hint.setAlignment(Align.topLeft);
                // A click on a hint of several pages turns to its next page.
                hint.setTouchable(Touchable.enabled);
                hint.addListener(new ClickListener() {
                    @Override
                    public void clicked(InputEvent event, float x, float y) {
                        turnHint(1, true);
                    }
                });
                content.row();
                content.add(hint).width(WIDTH).height(hintLines() * lineHeight() + 2f).padTop(4f).colspan(2);
                hintShown = null;
                hintWarn = false;
                content.row();
                content.add(foot()).width(WIDTH).padTop(4f).colspan(2);
                if (pane != null) {
                    ui.setScrollFocus(pane);
                    if (!page.equals(scrollPage)) lastScroll = -1f;
                    scrollPage = page;
                }
                refreshIdle();
                // A controller in use keeps a place on the new page.
                lastGamepadSelectionIndex = null;
                // On the Save as page Save is always chosen, so Enter saves as typing ends.
                gamepadSelectionIndex = (controller || page.equals(SAVE)) && buttonOrder.size > 0 ? Math.min(firstChoice(), buttonOrder.size - 1) : null;
                selectionSeen = null;
                return content;
            } catch (Throwable problem) {
                fail("the window could not be drawn", problem);
                buttonOrder.clear();
                Table broken = new Table();
                broken.add(label("Delver HD's settings window failed. The log says why.", WARN)).width(WIDTH);
                return broken;
            } finally {
                building = false;
            }
        }

        /** Where the controller starts on a page: its first setting, or its first button. */
        private int firstChoice() {
            // A button that asked Sure? keeps the controller on it, so the second press is the same press again.
            String asking = resetting ? "reset" : deleting != null ? "delete:" + deleting : null;
            if (asking != null) for (int i = 0; i < buttonOrder.size; i++) if (asking.equals(buttonOrder.get(i).getName())) return i;
            if (page.equals(SAVE) && saveButton != null && buttonOrder.indexOf(saveButton, true) >= 0) return buttonOrder.indexOf(saveButton, true);
            if (page.equals(LOOK)) for (int i = 0; i < buttonOrder.size; i++) if (buttonOrder.get(i).getName() != null && buttonOrder.get(i).getName().startsWith("look:")
                    && ((TextButton) buttonOrder.get(i)).getText().toString().trim().endsWith(IN_USE)) return i;
            if (page.equals(TAB)) for (int i = 0; i < buttonOrder.size; i++) if (about.get(buttonOrder.get(i)) instanceof SettingsTable.Setting) return i;
            if (page.equals(LIST)) {
                for (int i = 0; i < buttonOrder.size; i++) if (lastTool != null && ("tool:" + lastTool).equals(buttonOrder.get(i).getName())) return i;
                for (int i = 0; i < buttonOrder.size; i++) if (tab != null && ("tab:" + tab.name).equals(buttonOrder.get(i).getName())) return i;
                for (int i = 0; i < buttonOrder.size; i++) if (buttonOrder.get(i).getName() != null && buttonOrder.get(i).getName().startsWith("tab:")) return i;
            }
            return 0;
        }

        private float lineHeight() {
            return UiSkin.getFont().getLineHeight();
        }

        /**
         * Five lines of hint where there is room, four on a short screen, three on a very short one (a large UI size),
         * where a line more of the list is worth more than a line of hint: a longer hint turns over in pages anyway.
         */
        private int hintLines() {
            float height = ui == null ? 300f : ui.getHeight();
            return height >= 300f ? 5 : height >= 230f ? 4 : 3;
        }

        /** The height of the list that scrolls: what the screen leaves once the rest of the window is drawn. */
        private float listHeight(float above) {
            float screen = ui == null ? 288f : ui.getHeight();
            float rest = above + hintLines() * lineHeight() + 6f + 24f + 30f;
            return Math.max(56f, Math.min(200f, screen - rest - 16f));
        }

        private Table title(String text) {
            Table top = new Table();
            Label head = label(text, Color.WHITE);
            top.add(head).expandX().align(Align.left);
            return top;
        }

        /** The list that scrolls, under what the page has above it (that many units high). */
        private void scrolling(Table content, float above) {
            inner = new Table();
            inner.align(Align.topLeft);
            pane = new ScrollPane(inner, paneStyle());
            pane.setFlickScroll(false);
            pane.setFadeScrollBars(false);
            pane.setScrollingDisabled(true, false);
            pane.setScrollbarsOnTop(false);
            content.row();
            content.add(pane).width(WIDTH).height(listHeight(above)).padTop(3f).colspan(2).align(Align.topLeft);
        }

        /** The first page: the tabs, Simple or Expert, the setups, the game's own look, and the filter if it isn't chosen. */
        private void listPage(Table content) {
            pageHint = "Choose what to change. A change shows at once and is kept. " + shortcutName()
                    + " closes this window and opens it again where it was.";
            content.add(title("Delver HD")).width(WIDTH).colspan(2);
            boolean filterChosen = hdFilterChosen();
            if (!filterChosen) {
                content.row();
                Label warn = label("Delver HD's filter is not chosen in the game's graphics options, so much of its look is missing.", WARN);
                warn.setWrap(true);
                content.add(warn).width(WIDTH).padTop(3f).colspan(2);
                if (hdFilterName() != null) {
                    content.row();
                    TextButton choose = choice("Choose Delver HD's filter", "filter", new Runnable() {
                        @Override
                        public void run() {
                            say(chooseHdFilter() ? "Delver HD's filter is chosen, as HD under the game's Advanced Graphics options." : "The game has no Delver HD filter to choose.");
                            makeLayout();
                        }
                    }, "Chooses HD as the filter in the game's own graphics options, as choosing it there does.");
                    content.add(choose).fillX().padTop(2f).colspan(2);
                }
            }
            content.row();
            content.add(vanillaTick()).align(Align.left).padTop(4f).colspan(2);
            content.row();
            Table pair = new Table();
            pair.add(modeButton()).width(WIDTH / 2f - 2f).padRight(4f);
            pair.add(choice("Presets", "setups", new Runnable() {
                @Override
                public void run() {
                    page = SETUPS;
                    makeLayout();
                }
            }, "Ready-made looks: each sets every setting at once, from Off to Infernal, and the presets you saved.")).width(WIDTH / 2f - 2f);
            content.add(pair).width(WIDTH).padTop(3f).colspan(2);
            scrolling(content, filterChosen ? 54f : 108f);
            // The Look first: the texture pack, or the game's own textures.
            List<LookChoice.Pack> packs = LookChoice.packs();
            if (packs.isEmpty()) {
                Label none = label("Look: Delver's own textures. There are no converted texture packs to choose yet: see Tools, below.", HINT);
                none.setWrap(true);
                inner.add(none).width(WIDTH - 8f).padBottom(3f).align(Align.left);
                inner.row();
            } else {
                LookChoice.Pack look = LookChoice.current(packs);
                TextButton choose = choice("Look: " + (look == null ? "Delver's own textures" : look.name), "look", new Runnable() {
                    @Override
                    public void run() {
                        page = LOOK;
                        makeLayout();
                    }
                }, "The Look: Delver's own textures, or " + (packs.size() == 1 ? "the texture pack you converted" : "one of the " + packs.size() + " converted texture packs")
                        + ". Press to choose.");
                inner.add(narrow(choose, WIDTH - 8f)).width(WIDTH - 8f).padBottom(3f).align(Align.left);
                inner.row();
            }
            for (final SettingsTable.Tab each : table.tabs) {
                if (!expert && !SettingsTable.hasSimple(each)) continue;
                StringBuilder parts = new StringBuilder();
                int count = 0;
                for (SettingsTable.Part part : each.parts) {
                    if (!expert && !SettingsTable.hasSimple(part)) continue;
                    parts.append(parts.length() == 0 ? "" : ", ").append(part.name);
                    for (SettingsTable.Setting setting : part.settings) if (expert || setting.simple) count++;
                }
                TextButton go = choice(each.name, "tab:" + each.name, new Runnable() {
                    @Override
                    public void run() {
                        showTab(each);
                    }
                }, each.name + ": " + count + (count == 1 ? " setting" : " settings") + ". " + parts + ".");
                inner.add(go).width(WIDTH - 8f).padBottom(1f).align(Align.left);
                inner.row();
            }
            toolsPart();
        }

        /** The tools, in windows of their own; or where to get what they need. */
        private void toolsPart() {
            inner.add(label("Tools", GOLD)).align(Align.left).padTop(5f).padBottom(1f);
            inner.row();
            if (!Startup.tools()) {
                final String where = "Subscribe to Harminoff's Mod Loader on Delver's Steam Workshop and start Delver again. "
                        + "Then you can convert Minecraft packs and more here.";
                Label missing = label("The tools need Harminoff's Mod Loader, which is not on.", HINT);
                missing.setWrap(true);
                inner.add(missing).width(WIDTH - 8f).padBottom(3f).align(Align.left);
                inner.row();
                // Something to choose, or a controller could not come down here to read it.
                TextButton go = choice("Where to get the tools", "tool:none", new Runnable() {
                    @Override
                    public void run() {
                        say(where);
                    }
                }, where);
                inner.add(go).width(WIDTH - 8f).padBottom(1f).align(Align.left);
                inner.row();
                return;
            }
            tool("Minecraft texture packs", ToolLinks.PACKS, "Turns a Minecraft Java Edition resource pack into a Look for Delver, and lists the packs you have made, to use or delete.");
            tool("Maps for textures", ToolLinks.MAPS, "Works out how Delver's own textures, and your imported Doom ones, are shaped and how they shine, for Delver HD to light them by.");
            tool("Presets for looks", ToolLinks.LOOKS, "A preset that is chosen along with a Look, and presets someone sent you as a file.");
            tool("Other mods", ToolLinks.MODS, "Switches your other mods on and off, and says how each gets along with Delver HD.");
        }

        private void tool(String text, final String which, String says) {
            TextButton go = choice(text, "tool:" + which, new Runnable() {
                @Override
                public void run() {
                    settle(true);
                    lastTool = which;
                    ToolLinks.open(which);
                }
            }, says);
            inner.add(go).width(WIDTH - 8f).padBottom(1f).align(Align.left);
            inner.row();
        }

        /** A button whose words are cut with "..." rather than running past its width. */
        private TextButton narrow(TextButton button, float width) {
            button.getLabel().setEllipsis(true);
            button.getLabelCell().width(width - 12f);
            return button;
        }

        /** The Look: Delver's own textures, or one of the converted packs. */
        private void lookPage(Table content) {
            List<LookChoice.Pack> packs = LookChoice.packs();
            LookChoice.Pack look = LookChoice.current(packs);
            pageHint = packs.isEmpty() ? "There are no converted texture packs to choose. They are made under Tools, on the page before."
                    : "The texture pack the game is drawn with. It changes at once" + (inGame ? "" : " (in the game itself, once one is loaded)") + ".";
            content.add(title("Look")).width(WIDTH).colspan(2);
            scrolling(content, 14f);
            lookButton(null, look == null, LookChoice.mapsThere()
                    ? "Delver's own textures, with the relief and shine of the maps made for them."
                    : "Delver's own textures. Maps can be made for them, for more relief and shine: Tools, Maps for textures.");
            for (LookChoice.Pack each : packs) {
                lookButton(each, each == look, each.name + ": a converted texture pack, in mods/" + each.folder.getName() + ".");
            }
        }

        private void lookButton(final LookChoice.Pack pack, boolean chosen, String says) {
            String name = pack == null ? "Delver's own textures" : pack.name;
            String tied = LookChoice.tiedSetup(pack);
            if (tied != null) says += " It brings the preset " + tied + " along.";
            TextButton use = choice(name + (chosen ? IN_USE : ""), "look:" + (pack == null ? "own" : pack.key), new Runnable() {
                @Override
                public void run() {
                    chooseLook(pack);
                }
            }, says);
            inner.add(narrow(use, WIDTH - 8f)).width(WIDTH - 8f).padBottom(1f).align(Align.left);
            inner.row();
        }

        private void chooseLook(LookChoice.Pack pack) {
            settle(true);
            say(takeLook(pack));
            makeLayout();
        }

        /** Saving the settings as they are now under a name. */
        private void savePage(Table content) {
            pageHint = "Type a name, or keep the one given, and press Save. The preset is kept among yours.";
            content.add(title("Save as a preset")).width(WIDTH).colspan(2);
            content.row();
            if (typed == null) typed = store.freeName();
            nameField = new TextField(typed, fieldStyle());
            nameField.setMaxLength(60);
            nameField.setTextFieldListener(new TextField.TextFieldListener() {
                @Override
                public void keyTyped(TextField field, char c) {
                    typed = field.getText();
                    // A changed name must be asked about afresh before it is saved over.
                    if (overwriting != null && !overwriting.equalsIgnoreCase(SettingsStore.safeName(typed))) {
                        overwriting = null;
                        if (saveButton != null) saveButton.setText(" Save ");
                    }
                }
            });
            content.add(nameField).width(WIDTH).height(16f).padTop(6f).colspan(2);
            about.put(nameField, "The name it is saved under. Letters, numbers, spaces, dots, dashes and underscores are kept, and anything else is left out.");
            hoverable(nameField);
            content.row();
            Label note = label("A controller can't type: the name given will do.", HINT);
            note.setWrap(true);
            content.add(note).width(WIDTH).padTop(4f).colspan(2);
        }

        /** Saves under the name typed; a name the player already has is saved over only at the second press. */
        private void saveTyped() {
            settle(true);
            String name = SettingsStore.safeName(nameField != null ? nameField.getText() : typed);
            if (name.isEmpty()) {
                say("Type a name with letters or numbers in it.");
                return;
            }
            if (store.builtIn(name)) {
                say(name + " is one of the presets Delver HD comes with. Choose another name.");
                return;
            }
            if (SettingsStore.saved(name) && !name.equalsIgnoreCase(overwriting)) {
                overwriting = name;
                if (saveButton != null) saveButton.setText(" Save over it ");
                say("You already have a preset called " + name + ". Press Save over it to replace it, or change the name.");
                return;
            }
            try {
                String saved = store.save(name, store.values());
                SettingsStore.remember("setup", saved);
                page = SETUPS;
                makeLayout();
                say("Saved as " + saved + ".");
            } catch (Throwable problem) {
                say("Not saved: " + problem.getMessage() + ".");
            }
        }

        private void deleteSetup(String name) {
            if (!name.equals(deleting)) {
                deleting = name;
                keepDeleting = true;
                makeLayout();
                say("Press Sure? to delete " + name + " for good. Anything else keeps it.");
                return;
            }
            deleting = null;
            String problem = store.delete(name);
            if (problem == null && name.equalsIgnoreCase(SettingsStore.remembered("setup", null))) SettingsStore.remember("setup", SettingsStore.ASCOMES);
            makeLayout();
            say(problem != null ? "Not deleted: " + problem + "." : "Deleted " + name + ". The settings stay as they are.");
        }

        /** Reset all: the first press asks Sure?, the second puts every setting back as the mod comes (the Full setup). */
        private void resetAll() {
            if (!resetting) {
                resetting = true;
                keepResetting = true;
                makeLayout();
                say("Press Sure? to put every setting back as Delver HD comes. Anything else keeps them.");
                return;
            }
            resetting = false;
            useSetup(SettingsStore.ASCOMES);
            String chosen = SettingsStore.ASCOMES + " is chosen";
            if (note != null && note.startsWith(chosen)) say("Every setting is back as Delver HD comes" + note.substring(chosen.length()));
        }

        /** The one line to paste to someone: every setting. */
        private String shareText() {
            settle(true);
            return store.toText(store.values(), true);
        }

        private void copyToShare() {
            String text = shareText();
            Gdx.app.getClipboard().setContents(text);
            deleting = null;
            makeLayout();
            say("Copied, on one line. Paste it to someone: they choose Paste here, in theirs.");
        }

        /** Takes the settings it knows from shared text and uses them at once. How many it took, or -1. */
        private int pasteText(String text) {
            settle(true);
            Map<String, Double> values = store.fromText(text);
            deleting = null;
            if (values.isEmpty()) {
                makeLayout();
                say(text == null || text.trim().isEmpty() ? "There is no text on the clipboard." : "What is on the clipboard isn't a Delver HD preset.");
                return -1;
            }
            String problem = store.apply(values);
            makeLayout();
            say(problem != null ? "Not kept: " + problem + "."
                    : "Took " + values.size() + (values.size() == 1 ? " setting" : " settings") + " from the clipboard"
                    + (main.vanilla.on() ? ". They show once the game's own look (F8) is off." : "."));
            return values.size();
        }

        private void showTab(SettingsTable.Tab chosen) {
            tab = chosen;
            lastTool = null;
            page = TAB;
            lastScroll = -1f;
            scrollPage = null;
            makeLayout();
        }

        /** One tab's settings under their headings. */
        private void tabPage(Table content) {
            pageHint = main.vanilla.on() ? "The game's own look is on (F8): changes are kept, and show once it is off."
                    : "Point at a setting, or move to it with the controller, to see what it does. " + shortcutName()
                    + " closes this window, to look, and opens it here again.";
            Table top = title(tab.name);
            top.add(modeButton()).align(Align.right);
            content.add(top).width(WIDTH).colspan(2);
            scrolling(content, 20f);
            boolean first = true;
            for (SettingsTable.Part part : tab.parts) {
                if (!expert && !SettingsTable.hasSimple(part)) continue;
                Label head = label(part.name, GOLD);
                inner.add(head).align(Align.left).padTop(first ? 0f : 5f).padBottom(1f);
                inner.row();
                first = false;
                for (SettingsTable.Setting setting : part.settings) {
                    if (!expert && !setting.simple) continue;
                    inner.add(row(setting)).align(Align.left).padBottom(1f);
                    inner.row();
                }
            }
        }

        /** The presets Delver HD comes with, then the player's own. */
        private void setupsPage(Table content) {
            pageHint = "Choosing a preset sets every setting at once, and shows it now.";
            content.add(title("Presets")).width(WIDTH).colspan(2);
            scrolling(content, 38f);
            String chosen = SettingsStore.remembered("setup", null);
            for (final String name : store.setupNames()) {
                boolean mine = !store.builtIn(name);
                String says = store.says(name);
                TextButton use = choice(name + (mine && name.equalsIgnoreCase(chosen) ? " (yours, chosen)" : mine ? " (yours)" : name.equalsIgnoreCase(chosen) ? " (chosen)" : ""), "setup:" + name, new Runnable() {
                    @Override
                    public void run() {
                        useSetup(name);
                    }
                }, name + ": " + says);
                if (!mine) {
                    inner.add(narrow(use, WIDTH - 8f)).width(WIDTH - 8f).padBottom(1f).align(Align.left);
                } else {
                    // The player's own: Delete beside it, pressed twice, since the file is gone for good.
                    Table line = new Table();
                    line.add(narrow(use, WIDTH - 66f)).width(WIDTH - 66f).padRight(2f);
                    boolean sure = name.equals(deleting);
                    line.add(choice(sure ? "Sure?" : "Delete", "delete:" + name, new Runnable() {
                        @Override
                        public void run() {
                            deleteSetup(name);
                        }
                    }, sure ? "Press again to delete " + name + " for good." : "Deletes " + name + " for good, after a second press. The settings stay as they are."))
                            .width(56f);
                    inner.add(line).width(WIDTH - 8f).padBottom(1f).align(Align.left);
                }
                inner.row();
            }
            // Keeping and sharing.
            content.row();
            Table keep = new Table();
            keep.add(choice("Save as", "saveas", new Runnable() {
                @Override
                public void run() {
                    page = SAVE;
                    overwriting = null;
                    typed = null;
                    makeLayout();
                }
            }, "Saves the settings as they are now as a preset of yours, under a name.")).expandX().fillX().padRight(3f);
            keep.add(choice("Copy to share", "copy", new Runnable() {
                @Override
                public void run() {
                    copyToShare();
                }
            }, "Puts every setting on the clipboard as one line, to paste to someone (in a message, say).")).expandX().fillX().padRight(3f);
            keep.add(choice("Paste", "paste", new Runnable() {
                @Override
                public void run() {
                    String text;
                    try {
                        text = Gdx.app.getClipboard().getContents();
                    } catch (Throwable none) {
                        text = null;
                    }
                    pasteText(text);
                }
            }, "Uses a preset someone shared: the one line copied with Copy to share, from the clipboard.")).expandX().fillX();
            content.add(keep).width(WIDTH).padTop(4f).colspan(2);
        }

        private Table foot() {
            Table foot = new Table();
            if (page.equals(LIST)) {
                foot.add(choice("Back", "back", new Runnable() {
                    @Override
                    public void run() {
                        close();
                    }
                }, "Back to the " + (inGame ? "game." : "main menu."))).align(Align.left).expandX();
                foot.add(choice(resetting ? "Sure?" : "Reset all", "reset", new Runnable() {
                    @Override
                    public void run() {
                        resetAll();
                    }
                }, resetting ? "Press again to put every setting back as Delver HD comes. Anything else keeps them as they are."
                        : "Puts every setting, on every page, back as Delver HD comes (the Full preset), after a second press. Save yours first with Presets, Save as, to keep them."))
                        .align(Align.right);
            } else if (page.equals(SAVE)) {
                foot.add(choice("Back", "back", new Runnable() {
                    @Override
                    public void run() {
                        page = SETUPS;
                        makeLayout();
                    }
                }, "Back to the presets, saving nothing.")).align(Align.left).expandX();
                saveButton = choice(overwriting != null ? "Save over it" : "Save", "save", new Runnable() {
                    @Override
                    public void run() {
                        saveTyped();
                    }
                }, "Saves the settings as they are now under the name above.");
                foot.add(saveButton).align(Align.right);
            } else {
                foot.add(choice("Back", "back", new Runnable() {
                    @Override
                    public void run() {
                        page = LIST;
                        makeLayout();
                    }
                }, "Back to the list of tabs.")).align(Align.left).expandX();
                if (page.equals(TAB)) {
                    foot.add(choice("Next tab", "next", new Runnable() {
                        @Override
                        public void run() {
                            List<SettingsTable.Tab> shown = new ArrayList<SettingsTable.Tab>();
                            for (SettingsTable.Tab each : table.tabs) if (expert || SettingsTable.hasSimple(each)) shown.add(each);
                            int at = shown.indexOf(tab);
                            if (!shown.isEmpty()) showTab(shown.get((at + 1) % shown.size()));
                        }
                    }, "The next tab's settings.")).align(Align.right);
                }
            }
            return foot;
        }

        private TextButton modeButton() {
            return choice(expert ? "Showing: Expert" : "Showing: Simple", "mode", new Runnable() {
                @Override
                public void run() {
                    expert = !expert;
                    SettingsStore.remember("mode", expert ? "expert" : "simple");
                    if (page.equals(TAB) && !expert && !SettingsTable.hasSimple(tab)) page = LIST;
                    makeLayout();
                }
            }, "Simple shows the settings most worth changing, and Expert shows every one. Press to switch.");
        }

        private CheckBox vanillaTick() {
            final CheckBox tick = new CheckBox(" The game's own look (F8)", UiSkin.getSkin());
            tick.setName("vanilla");
            tick.setChecked(main.vanilla.on());
            tick.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    if (building) return;
                    safely("F8 could not be switched", new Runnable() {
                        @Override
                        public void run() {
                            main.vanilla.set(tick.isChecked());
                            say(main.vanilla.on() ? "The game's own look: Delver HD is set aside until this is off. Changes are kept meanwhile." : "Delver HD's look again.");
                            makeLayout();
                        }
                    });
                }
            });
            addGamepadButtonOrder(tick, tick.getLabel());
            about.put(tick, "Shows the game as it comes, to compare, as F8 does. Changes made here are kept, and show once it is off again.");
            hoverable(tick);
            return tick;
        }

        /** A button of the window: reached by the controller, and saying what it does when pointed at. */
        private TextButton choice(String text, String name, Runnable action, String says) {
            TextButton made = button(text, action);
            made.setName(name);
            addGamepadButtonOrder(made, null);
            about.put(made, says);
            hoverable(made);
            return made;
        }

        private void hoverable(final Actor actor) {
            actor.setTouchable(Touchable.enabled);
            actor.addListener(new InputListener() {
                @Override
                public void enter(InputEvent event, float x, float y, int pointer, Actor from) {
                    if (pointer != -1) return;
                    pendingHover = about.get(actor);
                    pendingClock = 0f;
                }

                @Override
                public void exit(InputEvent event, float x, float y, int pointer, Actor to) {
                    if (pointer != -1 || (to != null && to.isDescendantOf(actor))) return;
                    if (pendingHover == about.get(actor)) pendingHover = null;
                }
            });
        }

        /** A setting's line: its name, a tick box, slider or chooser, and its number. */
        private Table row(final SettingsTable.Setting setting) {
            final Row row = new Row(setting);
            rows.add(row);
            row.exact = store.value(setting);
            Table line = new Table();
            row.line = line;
            row.name = label(setting.label, Color.WHITE);
            row.name.setWrap(true);
            line.add(row.name).width(LABEL).align(Align.left).padRight(4f);
            row.reading = label("", Color.WHITE);
            row.reading.setAlignment(Align.right);
            if (setting.name.equals("c_colourAid")) {
                row.chooser = new SpinnerButton<String>(new Array<String>(AID), UiSkin.getSkin().get(TextButton.TextButtonStyle.class));
                row.chooserShown = (int) Math.max(0, Math.min(AID.length - 1, Math.round(row.exact)));
                row.chooser.setValue(AID[row.chooserShown]);
                row.control = row.chooser;
                line.add(row.chooser).width(CONTROL + READING + 4f).height(16f).colspan(2);
            } else if (setting.toggle) {
                row.tick = new CheckBox("", UiSkin.getSkin());
                row.tick.setChecked(row.exact > (setting.low + setting.high) * 0.5);
                row.control = row.tick;
                row.tick.addListener(new ChangeListener() {
                    @Override
                    public void changed(ChangeEvent event, Actor actor) {
                        if (building) return;
                        row.reading.setText(row.tick.isChecked() ? "on" : "off");
                        moved(row);
                        settle(true);   // one press, one change: written at once
                    }
                });
                line.add(row.tick).width(CONTROL).align(Align.left);
                line.add(row.reading).width(READING).align(Align.right);
                row.reading.setText(row.tick.isChecked() ? "on" : "off");
            } else {
                row.slider = new StepSlider();
                row.slider.setValue(Row.stepOf(setting, row.exact));
                row.control = row.slider;
                row.slider.addListener(new ChangeListener() {
                    @Override
                    public void changed(ChangeEvent event, Actor actor) {
                        if (building) return;
                        row.reading.setText(reading(setting, row.sliderValue()));
                        moved(row);
                    }
                });
                line.add(row.slider).width(CONTROL).height(16f);
                line.add(row.reading).width(READING).align(Align.right);
                row.reading.setText(reading(setting, row.exact));
            }
            addGamepadButtonOrder(row.control, row.name);
            about.put(row.control, setting);
            about.put(line, setting);
            hoverable(line);
            return line;
        }

        private int chooserIndex(Row row) {
            String value = row.chooser.getValue();
            for (int i = 0; i < AID.length; i++) if (AID[i].equals(value)) return i;
            return 0;
        }

        /**
         * The number beside a slider, short enough for its place: whole numbers for one that goes past 10 (degrees),
         * three places for one whose whole range is a tenth or less, two for the rest ("1.14", "0.035", "45").
         */
        private String reading(SettingsTable.Setting setting, double value) {
            if (value <= 0 && setting.low <= 0 && !setting.name.equals("c_canvas")) return "off";
            int places = setting.high >= 10 ? 0 : setting.high - setting.low <= 0.1 ? 3 : 2;
            String text = String.format(java.util.Locale.ROOT, "%." + places + "f", value);
            if (places == 0) return text;
            text = text.replaceAll("0+$", "");
            return text.endsWith(".") ? text + "0" : text;
        }

        // ---- Changes ----

        /** A control was moved: written once it is let go, or once the controller has paused. */
        private void moved(Row row) {
            if (waiting != null && waiting != row) settle(true);
            waiting = row;
            waited = 0f;
            dragged = row.slider != null && row.slider.isDragging();
        }

        /** Writes the waiting change; with now, whether or not a slider is still held. */
        private void settle(boolean now) {
            Row row = waiting;
            if (row == null) return;
            if (!now && row.slider != null && row.slider.isDragging()) return;
            waiting = null;
            dragged = false;
            double value = row.slider != null ? row.sliderValue()
                    : row.tick != null ? (row.tick.isChecked() ? row.setting.high : row.setting.low)
                    : row.setting.clamp(chooserIndex(row));
            if (Math.abs(value - row.exact) < 1e-9 && Math.abs(value - store.value(row.setting)) < 1e-9) return;
            write(row, value);
        }

        private void write(Row row, double value) {
            Map<String, Double> one = new LinkedHashMap<String, Double>();
            one.put(row.setting.name, value);
            String problem = store.apply(one);
            row.exact = row.setting.clamp(value);
            if (problem != null) say("Not kept: " + problem + ".");
            else if (main.vanilla.on()) say(row.setting.label + " is kept, and shows once the game's own look (F8) is off.");
            refreshIdle();
        }

        private void useSetup(String name) {
            settle(true);
            Map<String, Double> values = name == null ? null : store.setup(name);
            if (values == null) {
                say("There is no preset called " + name + ".");
                return;
            }
            String problem = store.apply(values);
            if (problem == null) SettingsStore.remember("setup", name);
            System.out.println("[Delver HD] settings window: the " + name + " preset chosen");
            say(problem != null ? "Not kept: " + problem + "."
                    : name + " is chosen" + (main.vanilla.on() ? ". It shows once the game's own look (F8) is off." : "."));
            makeLayout();
        }

        private void say(String text) {
            note = text;
            noteClock = 0f;
        }

        /** Dims the settings that can do nothing as the others stand. */
        private void refreshIdle() {
            for (Row row : rows) {
                String idle = store.idle(row.setting, maps, pack);
                row.idle = idle;
                Color colour = idle == null ? Color.WHITE : DIM;
                row.name.getStyle().fontColor = colour;
                row.reading.getStyle().fontColor = colour;
                if (row.control != null) row.control.setColor(idle == null ? Color.WHITE : DIM);
            }
            hintShown = null;
        }

        // ---- The hint line ----

        /** What the controller has chosen: scrolled into view. */
        private void showSelected() {
            Actor chosen = selected();
            if (chosen == null || pane == null || inner == null || !chosen.isDescendantOf(inner)) return;
            Actor line = chosen;
            while (line.getParent() != null && line.getParent() != inner) line = line.getParent();
            if (line.getParent() != inner) return;
            pane.scrollTo(line.getX(), line.getY() - 4f, line.getWidth(), line.getHeight() + 14f);
        }

        private Actor selected() {
            if (gamepadSelectionIndex == null || gamepadSelectionIndex < 0 || gamepadSelectionIndex >= buttonOrder.size) return null;
            return buttonOrder.get(gamepadSelectionIndex);
        }

        /**
         * A change is written at once, but the game builds its shaders again (or loads a new look's textures) a
         * moment later and stops while it does, for half a second or so. From the moment it is written until it
         * is done, the hint says so, in the warning colour, so the window is not taken to have frozen: it is
         * drawn before the game stops, and stays on the screen while it is stopped.
         */
        private void watchChange(float delta) {
            String now = main.changeComing();
            if (now == null) {
                coming = null;
                comingClock = 0f;
                return;
            }
            comingClock += delta;
            coming = comingClock < 10f ? now : null;   // never left up for good
        }

        private String comingText() {
            return "look".equals(coming) ? "Loading the new look... The game stops for a moment while its textures load."
                    : "Applying the change... The game stops for a moment while its picture is built again.";
        }

        private void showHint(float delta) {
            if (hint == null) return;
            boolean warn = coming != null;
            if (warn != hintWarn) {
                hintWarn = warn;
                hint.getStyle().fontColor = warn ? WARN : HINT;
                hint.setStyle(hint.getStyle());
            }
            Object focus = selectedAt >= hoveredAt && selected() != null ? about.get(selected()) : hovered;
            String text = warn ? comingText() : note != null && noteClock < 3.5f ? note : focus == null ? pageHint : hintOf(focus);
            if (!text.equals(hintShown)) {
                hintShown = text;
                hintPages = paged(text);
                hintPage = 0;
                hintClock = 0f;
                hintHeld = false;
                hint.setText(plain(hintPages.get(0)));
                return;
            }
            // A hint longer than its lines turns over a page at a time and starts again, until the player turns
            // a page by hand: then it waits for them.
            if (hintPages.size() < 2 || hintHeld) return;
            hintClock += delta;
            if (hintClock >= readingTime(hintPages.get(hintPage))) turnHint(1, false);
        }

        /** The next page of the hint (or the one before), by a click on it, a controller's button, or the clock. */
        private void turnHint(int by, boolean byHand) {
            if (hint == null || hintPages.size() < 2) return;
            hintPage = (hintPage + by + hintPages.size()) % hintPages.size();
            hintClock = 0f;
            if (byHand) hintHeld = true;
            hint.setText(plain(hintPages.get(hintPage)));
        }

        /** How long a page of hint stays: a moment, a little more for each word on it, between 3 and 5.5 seconds. */
        private float readingTime(String page) {
            return Math.max(3f, Math.min(5.5f, 1.5f + 0.12f * page.split(" ").length));
        }

        /**
         * The controller's map button (Y on an Xbox pad) or its right shoulder button turns the hint to its next
         * page (1), the left shoulder button back (-1): in the window they do nothing else. Read before the game's
         * own window ticks, which clears the controller's presses at its end.
         */
        private int controllerTurn() {
            if (failed || Game.gamepadManager == null || Game.gamepadManager.controllerState == null) return 0;
            Array<Actions.Action> pressed = Game.gamepadManager.controllerState.buttonEvents;
            if (pressed.contains(Actions.Action.MAP, true) || pressed.contains(Actions.Action.ITEM_NEXT, true)) return 1;
            return pressed.contains(Actions.Action.ITEM_PREVIOUS, true) ? -1 : 0;
        }

        /**
         * The pointer takes the hint to what it rests on, not to everything it crosses: on its way down to the hint
         * (to turn a page) it passes over other settings, which must not take the hint from the one it was on.
         */
        private void settleHover(float delta) {
            if (pendingHover == null) return;
            pendingClock += delta;
            if (pendingClock < HOVER_REST || pendingHover == hovered) return;
            hovered = pendingHover;
            hoveredAt = frames;
        }

        private String hintOf(Object focus) {
            if (!(focus instanceof SettingsTable.Setting)) return String.valueOf(focus);
            SettingsTable.Setting setting = (SettingsTable.Setting) focus;
            // A tick box has no 0: its hint says "off" where a slider's says "0".
            String says = setting.toggle ? setting.hint.replace("; 0 ", "; off ").replace(". 0 ", ". Off ") : setting.hint;
            // The colour-blind aid is a chooser here, not the numbers 0 to 3.
            if (setting.name.equals("c_colourAid")) {
                says = "For eyes that tell some colours apart poorly: choose Red-weak, Green-weak or Blue-weak, and the differences "
                        + "those eyes miss are moved into colours they see. Off as the mod comes.";
            }
            String idle = null;
            for (Row row : rows) if (row.setting == setting) idle = row.idle;
            return (idle != null ? "Does nothing now: " + idle + " " : "") + says;
        }

        /**
         * The words in pages of as many lines as the hint has: one page if they fit, or else each but the last
         * ending "..." and each but the first starting "...", and each ending with its place, "(1/2)", so nothing
         * of a long hint is lost and it shows there is more.
         */
        private List<String> paged(String text) {
            List<String> pages = new ArrayList<String>();
            BitmapFont font = UiSkin.getFont();
            GlyphLayout layout = new GlyphLayout();
            StringBuilder most = new StringBuilder("A");
            for (int i = 1; i < hintLines(); i++) most.append("\nA");
            layout.setText(font, most.toString());
            float room = layout.height + 0.5f;
            if (fits(layout, font, text, room)) {
                pages.add(text);
                return pages;
            }
            // Each page ends with where it stands, "(1/2)": room is kept for it (the font's figures are all as wide).
            String mark = " (9/9)";
            String[] words = text.split(" ");
            int from = 0;
            while (from < words.length) {
                String before = pages.isEmpty() ? "" : "...";
                String rest = before + join(words, from, words.length);
                if (fits(layout, font, rest + mark, room)) {
                    pages.add(rest);
                    break;
                }
                int to = from + 1;   // a word at least, however long
                while (to < words.length && fits(layout, font, before + join(words, from, to + 1) + "..." + mark, room)) to++;
                pages.add(before + join(words, from, to) + "...");
                from = to;
            }
            if (pages.isEmpty()) pages.add(text);
            if (pages.size() > 1) for (int i = 0; i < pages.size(); i++) pages.set(i, pages.get(i) + " (" + (i + 1) + "/" + pages.size() + ")");
            return pages;
        }

        private boolean fits(GlyphLayout layout, BitmapFont font, String text, float room) {
            layout.setText(font, plain(text), Color.WHITE, WIDTH, Align.left, true);
            return layout.height <= room;
        }

        private String join(String[] words, int from, int to) {
            StringBuilder text = new StringBuilder();
            for (int i = from; i < to; i++) text.append(i == from ? "" : " ").append(words[i]);
            return text.toString();
        }

        // ---- For the dev tools ----

        /** Does one thing as a player would; what was done, or "!" and why not. */
        String dev(String what, Map<String, String> ask) {
            String name = ask.get("name"), text = ask.get("text");
            if (what.equals("report")) return "report";
            if (what.equals("close")) {
                close();
                return "closed";
            }
            if (what.equals("press")) {
                Actor found = find(text != null ? text : name);
                if (found == null) return "!nothing to press called " + (text != null ? text : name);
                click(found);
                return "pressed " + (text != null ? text : name);
            }
            if (what.equals("tab")) {
                SettingsTable.Tab chosen = table.tab(name);
                if (chosen == null) return "!no tab called " + name;
                showTab(chosen);
                return "tab " + chosen.name;
            }
            if (what.equals("setup")) {
                if (name == null || store.setup(name) == null) return "!no preset called " + name;
                useSetup(name);
                return "setup " + name;
            }
            if (what.equals("mode")) {
                boolean wanted = "expert".equalsIgnoreCase(name);
                if (wanted != expert) click(find("mode"));
                return expert ? "expert" : "simple";
            }
            if (what.equals("set")) {
                SettingsTable.Setting setting = table.named(name);
                if (setting == null) return "!no setting called " + name;
                double value;
                try {
                    value = Double.parseDouble(ask.get("value"));
                } catch (Throwable notNumber) {
                    return "!set needs a value";
                }
                Row row = rowOf(setting);
                if (row == null) {
                    showTab(table.tab(setting.tab));
                    row = rowOf(setting);
                }
                if (row == null) return "!" + setting.label + " is not shown in Simple";
                value = setting.clamp(value);
                if (row.slider != null) {
                    row.exact = value;
                    row.slider.setValue(Row.stepOf(setting, value));
                    row.reading.setText(reading(setting, value));
                    waiting = null;
                    write(row, value);
                } else if (row.tick != null) {
                    boolean on = value > (setting.low + setting.high) * 0.5;
                    if (row.tick.isChecked() != on) click(row.tick);
                } else if (row.chooser != null) {
                    row.chooser.setValue(AID[(int) Math.max(0, Math.min(AID.length - 1, Math.round(value)))]);
                    row.chooserShown = chooserIndex(row);
                    waiting = row;
                    settle(true);
                }
                return "set " + setting.name + " to " + SettingsTable.number(store.value(setting));
            }
            if (what.equals("hover") || what.equals("focus")) {
                Actor found = null;
                SettingsTable.Setting setting = table.named(name);
                Row row = setting == null ? null : rowOf(setting);
                if (row != null) found = what.equals("hover") ? row.line : row.control;
                if (found == null) found = find(text != null ? text : name);
                if (found == null) return "!nothing called " + (text != null ? text : name) + " on this page";
                if (what.equals("hover")) {
                    hovered = about.get(found);
                    hoveredAt = ++frames;
                    pendingHover = null;
                } else {
                    int index = buttonOrder.indexOf(found, true);
                    if (index < 0) return "!" + name + " can't be reached with the controller";
                    gamepadSelectionIndex = index;
                }
                return what + " " + name;
            }
            if (what.equals("look")) {
                // Pressed on the Look page, by the pack's name, its key, or "own".
                if (!page.equals(LOOK)) {
                    Actor go = find("look");
                    if (go == null) return "!no Look button (no converted packs?)";
                    click(go);
                }
                if (name == null) return "look page";
                for (Actor actor : buttonOrder) {
                    String key = actor.getName();
                    if (key == null || !key.startsWith("look:")) continue;
                    String words = ((TextButton) actor).getText().toString().trim().replace(IN_USE, "");
                    if (key.substring(5).equalsIgnoreCase(name) || words.equalsIgnoreCase(name)) {
                        click(actor);
                        return "look " + words;
                    }
                }
                return "!no look called " + name;
            }
            if (what.equals("saveas")) {
                // Save as, then (with a name) the name typed, then Save: a second call with the same name saves over it.
                if (!page.equals(SAVE)) {
                    if (!page.equals(SETUPS)) {
                        page = SETUPS;
                        makeLayout();
                    }
                    click(find("saveas"));
                }
                if (name != null && nameField != null && !name.equals(nameField.getText())) {
                    nameField.setText(name);
                    typed = name;
                    if (overwriting != null && !overwriting.equalsIgnoreCase(SettingsStore.safeName(name))) {
                        overwriting = null;
                        saveButton.setText(" Save ");
                    }
                }
                if (saveButton == null) return "!no Save button";
                String pressed = "pressed " + saveButton.getText().toString().trim() + " with " + (nameField != null ? nameField.getText() : typed);
                click(saveButton);
                return pressed;
            }
            if (what.equals("delete")) {
                if (!page.equals(SETUPS)) {
                    page = SETUPS;
                    makeLayout();
                }
                Actor button = find("delete:" + name);
                if (button == null) return "!no Delete for " + name + " (only your own presets have one)";
                String words = ((TextButton) button).getText().toString().trim();
                click(button);
                return "pressed " + words + " for " + name;
            }
            if (what.equals("copytext")) return shareText();
            if (what.equals("copy")) {
                if (!page.equals(SETUPS)) {
                    page = SETUPS;
                    makeLayout();
                }
                Actor copy = find("copy");
                if (copy == null) return "!no Copy to share button";
                click(copy);
                return "copied to the clipboard";
            }
            if (what.equals("paste")) {
                if (text != null) return "pasted text: took " + pasteText(text);
                if (!page.equals(SETUPS)) {
                    page = SETUPS;
                    makeLayout();
                }
                click(find("paste"));
                return "pasted the clipboard";
            }
            if (what.equals("key") && "escape".equals(name)) {
                ui.keyDown(131);   // as the keyboard sends it
                ui.keyUp(131);
                return "key escape";
            }
            if (what.equals("hintclick")) {
                click(hint);
                return "clicked the hint";
            }
            if (what.equals("key") && ("map".equals(name) || "next".equals(name) || "previous".equals(name))) {
                // The controller's map button, or its right or left shoulder button, as the game hears them.
                Game.gamepadManager.controllerState.buttonEvents.add("map".equals(name) ? Actions.Action.MAP
                        : "next".equals(name) ? Actions.Action.ITEM_NEXT : Actions.Action.ITEM_PREVIOUS);
                return "button " + name;
            }
            if (what.equals("key") && "use".equals(name)) {
                // The controller's press (A on an Xbox pad), on what it has chosen.
                Game.gamepadManager.controllerState.buttonEvents.add(Actions.Action.USE);
                return "button use";
            }
            if (what.equals("key")) {
                ControllerState.DPAD way = "up".equals(name) ? ControllerState.DPAD.UP : "down".equals(name) ? ControllerState.DPAD.DOWN
                        : "left".equals(name) ? ControllerState.DPAD.LEFT : "right".equals(name) ? ControllerState.DPAD.RIGHT : null;
                if (way == null) return "!key needs name=up, down, left, right, use, map, next or previous";
                Game.gamepadManager.controllerState.dpadEvents.add(way);
                return "key " + name;
            }
            return "!unknown: " + what + " (report, close, press, tab, setup, mode, set, hover, focus, key, hintclick, look, saveas, delete, copytext, copy, paste)";
        }

        private Row rowOf(SettingsTable.Setting setting) {
            for (Row row : rows) if (row.setting == setting) return row;
            return null;
        }

        /** A button or tick box of the window by its words or its name. */
        private Actor find(String text) {
            if (text == null) return null;
            String wanted = text.trim();
            for (Actor actor : buttonOrder) {
                String words = actor instanceof TextButton ? ((TextButton) actor).getText().toString().trim() : "";
                String name = actor.getName();
                if (words.equalsIgnoreCase(wanted) || (name != null && (name.equalsIgnoreCase(wanted) || name.equalsIgnoreCase("tab:" + wanted)
                        || name.equalsIgnoreCase("setup:" + wanted)))) return actor;
            }
            return null;
        }

        /** What the window shows now, as JSON. */
        String report() {
            StringBuilder out = new StringBuilder("{\"page\":").append(DevTools.quote(page));
            out.append(",\"tab\":").append(DevTools.quote(page.equals(TAB) && tab != null ? tab.name : null));
            out.append(",\"mode\":").append(DevTools.quote(expert ? "expert" : "simple"));
            out.append(",\"inGame\":").append(inGame);
            out.append(",\"vanilla\":").append(main.vanilla.on());
            out.append(",\"filterChosen\":").append(hdFilterChosen());
            List<LookChoice.Pack> packs = LookChoice.packs();
            LookChoice.Pack look = LookChoice.current(packs);
            out.append(",\"look\":").append(DevTools.quote(look == null ? "Delver's own textures" : look.name));
            out.append(",\"packs\":[");
            for (int i = 0; i < packs.size(); i++) out.append(i == 0 ? "" : ",").append(DevTools.quote(packs.get(i).name));
            out.append("]");
            if (nameField != null) out.append(",\"name\":").append(DevTools.quote(nameField.getText()));
            out.append(",\"note\":").append(DevTools.quote(note));
            out.append(",\"hint\":").append(DevTools.quote(hintShown));
            out.append(",\"hintShowing\":").append(DevTools.quote(hintPages.isEmpty() ? null : hintPages.get(Math.min(hintPage, hintPages.size() - 1))));
            out.append(",\"hintHeld\":").append(hintHeld);
            Actor chosen = selected();
            out.append(",\"selected\":").append(DevTools.quote(chosen == null ? null : chosen instanceof TextButton ? ((TextButton) chosen).getText().toString().trim()
                    : about.get(chosen) instanceof SettingsTable.Setting ? ((SettingsTable.Setting) about.get(chosen)).name : chosen.getName()));
            out.append(",\"buttons\":[");
            boolean first = true;
            for (Actor actor : buttonOrder) {
                if (!(actor instanceof TextButton) || actor instanceof CheckBox) continue;
                out.append(first ? "" : ",").append(DevTools.quote(((TextButton) actor).getText().toString().trim()));
                first = false;
            }
            out.append("],\"rows\":[");
            first = true;
            for (Row row : rows) {
                out.append(first ? "" : ",").append("{\"name\":").append(DevTools.quote(row.setting.name))
                        .append(",\"label\":").append(DevTools.quote(row.setting.label))
                        .append(",\"shows\":").append(DevTools.quote(row.chooser != null ? row.chooser.getValue() : row.reading.getText().toString()))
                        .append(",\"value\":").append(DevTools.quote(SettingsTable.number(store.value(row.setting))))
                        .append(",\"dimmed\":").append(row.idle != null).append('}');
                first = false;
            }
            return out.append("]}").toString();
        }
    }
}
