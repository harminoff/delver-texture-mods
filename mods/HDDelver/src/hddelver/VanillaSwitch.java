package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.ArrayMap;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.dungeoneer.gfx.GlRenderer;
import com.interrupt.dungeoneer.gfx.shaders.ShaderInfo;
import com.interrupt.managers.ShaderManager;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * F8 switches between Delver HD and the game as it comes, at once and without a restart, for comparing the
 * two (a before-and-after video, say). Off, the game draws with its own shaders from delver.jar, built for
 * its own 4 moving lights; the filter is the game's "Off"; and every effect of the code half reads as off
 * (Main.tuned), so the solid models, half-float picture, light spread and the rest give the game's own
 * drawings back. The mod's shaders are kept aside and put back as they were on the next press.
 */
final class VanillaSwitch {
    /** The game's own number of moving lights. */
    private static final short GAME_LIGHTS = 4;

    private final Main main;
    private boolean on, keyWas, failed;
    private int tick;

    /** The mod's shader programs set aside, by the game's program made in their place. */
    private final Map<ShaderProgram, ShaderProgram> modFor = new IdentityHashMap<ShaderProgram, ShaderProgram>();
    /** The game's program for each of the mod's, made once a switch. */
    private final Map<ShaderProgram, ShaderProgram> gameFor = new IdentityHashMap<ShaderProgram, ShaderProgram>();
    /** Programs looked at that are not the mod's (another mod's, or the game's own): left alone. */
    private final Map<ShaderProgram, Boolean> notOurs = new IdentityHashMap<ShaderProgram, Boolean>();
    /** Each holder of a program that was swapped, and the mod's program it held. */
    private final List<Object[]> swapped = new ArrayList<Object[]>();
    /** The mod's shader texts with {{MAX_DYNAMIC_LIGHTS}} filled in, by file name, at the mod's and the game's count. */
    private final Map<String, String> modTexts = new LinkedHashMap<String, String>();
    private final Map<String, String> modTextsAtGameLights = new LinkedHashMap<String, String>();

    private short lightsWere;
    private boolean postWas;
    private String filterWas;

    VanillaSwitch(Main main) {
        this.main = main;
    }

    boolean on() {
        return on;
    }

    /** Once a frame, before the rest of the mod: F8 switches; while off, shaders the game makes anew are swapped too. */
    void everyFrame() {
        boolean down = Gdx.input != null && Gdx.input.isKeyPressed(Input.Keys.F8);
        if (down && !keyWas) set(!on);
        keyWas = down;
        if (on && ++tick % 20 == 0) swapIn();
    }

    /** Switches to the game's own look (true) or back to Delver HD's. Says what it did. */
    String set(boolean vanilla) {
        if (vanilla == on) return on ? "vanilla" : "hd";
        if (failed) return "failed";
        try {
            if (vanilla) goVanilla();
            else goHd();
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] F8 switch failed and is off for this session: " + problem);
            try {
                if (on) goHd();
            } catch (Throwable worse) {
                System.out.println("[Delver HD] F8 switch could not put Delver HD back: " + worse);
            }
            return "failed";
        }
        return on ? "vanilla" : "hd";
    }

    private void goVanilla() {
        java.io.File folder = main.shaderFolder();
        if (folder == null || GameManager.renderer == null || Options.instance == null) {
            System.out.println("[Delver HD] F8: not ready yet; try again once a level is showing");
            return;
        }
        readModTexts(folder);
        on = true;
        lightsWere = GlRenderer.MAX_DYNAMIC_LIGHTS;
        GlRenderer.MAX_DYNAMIC_LIGHTS = GAME_LIGHTS;
        postWas = Options.instance.enablePostProcessing;
        filterWas = Options.instance.postProcessFilter;
        // The game's "Off" filter: only its edge smoothing, if that is chosen, still needs the canvas.
        Options.instance.postProcessFilter = null;
        Options.instance.enablePostProcessing = Options.instance.fxaaEnabled;
        main.sheetsAsTheGameHas(true);
        int count = swapIn();
        System.out.println("[Delver HD] F8: the game's own look (" + count + " shader(s) swapped for the game's, "
                + GAME_LIGHTS + " moving lights, no filter). F8 again for Delver HD.");
    }

    private void goHd() {
        on = false;
        int back = 0;
        for (Object[] each : swapped) {
            ShaderProgram mod = (ShaderProgram) each[1];
            if (each[0] instanceof ShaderInfo) {
                ShaderInfo info = (ShaderInfo) each[0];
                if (modFor.containsKey(info.shader)) {
                    rebind(info, withModLights(mod));
                    back++;
                }
            }
        }
        if (GlRenderer.smoothLighting != null && modFor.containsKey(GlRenderer.smoothLighting)) GlRenderer.smoothLighting = modFor.get(GlRenderer.smoothLighting);
        if (GlRenderer.smoothLightingTransparent != null && modFor.containsKey(GlRenderer.smoothLightingTransparent)) GlRenderer.smoothLightingTransparent = modFor.get(GlRenderer.smoothLightingTransparent);
        if (GlRenderer.spriteShader != null && modFor.containsKey(GlRenderer.spriteShader)) GlRenderer.spriteShader = modFor.get(GlRenderer.spriteShader);
        if (GlRenderer.waterShader != null && modFor.containsKey(GlRenderer.waterShader)) GlRenderer.waterShader = modFor.get(GlRenderer.waterShader);
        for (ShaderProgram game : modFor.keySet()) game.dispose();
        modFor.clear();
        gameFor.clear();
        notOurs.clear();
        swapped.clear();
        GlRenderer.MAX_DYNAMIC_LIGHTS = lightsWere;
        main.sheetsAsTheGameHas(false);
        Options.instance.enablePostProcessing = postWas;
        Options.instance.postProcessFilter = filterWas;
        // The canvas comes back if it went while the filter was off (the window changed size, say); the
        // mod puts its own in its place next frame, as it always does.
        if (GameManager.renderer != null) GameManager.renderer.CreateFrameBuffers(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        System.out.println("[Delver HD] F8: Delver HD again (" + back + " shader(s) put back)");
    }

    /** Puts the game's program in place of each of the mod's still in use. How many it swapped. */
    private int swapIn() {
        int count = 0;
        List<ShaderInfo> infos = new ArrayList<ShaderInfo>();
        infos.add(GlRenderer.worldShaderInfo);
        infos.add(GlRenderer.modelShaderInfo);
        infos.add(GlRenderer.spriteShaderInfo);
        infos.add(GlRenderer.waterShaderInfo);
        infos.add(GlRenderer.waterEdgeShaderInfo);
        infos.add(GlRenderer.fogShaderInfo);
        for (ShaderInfo cached : ShaderManager.getShaderManager().loadedShaders.values()) infos.add(cached);
        for (ShaderInfo info : infos) {
            if (info == null || info.shader == null || modFor.containsKey(info.shader)) continue;
            ShaderProgram mod = info.shader;
            ShaderProgram game = gameProgramFor(mod);
            if (game == null) continue;
            swapped.add(new Object[] {info, mod});
            rebind(info, game);
            count++;
        }
        GlRenderer.smoothLighting = swapStatic(GlRenderer.smoothLighting);
        GlRenderer.smoothLightingTransparent = swapStatic(GlRenderer.smoothLightingTransparent);
        GlRenderer.spriteShader = swapStatic(GlRenderer.spriteShader);
        GlRenderer.waterShader = swapStatic(GlRenderer.waterShader);
        return count;
    }

    private ShaderProgram swapStatic(ShaderProgram now) {
        if (now == null || modFor.containsKey(now)) return now;
        ShaderProgram game = gameProgramFor(now);
        return game == null ? now : game;
    }

    /** The game's own program in place of one of the mod's, or null for one that isn't the mod's or has no game twin. */
    private ShaderProgram gameProgramFor(ShaderProgram mod) {
        ShaderProgram made = gameFor.get(mod);
        if (made != null) return made;
        if (notOurs.containsKey(mod)) return null;
        String vertex = mod.getVertexShaderSource(), fragment = mod.getFragmentShaderSource();
        String vertexName = modFile(vertex), fragmentName = modFile(fragment);
        if (vertexName == null && fragmentName == null) {
            notOurs.put(mod, Boolean.TRUE);
            return null;
        }
        String gameVertex = vertexName == null ? vertex : gameText(vertexName);
        String gameFragment = fragmentName == null ? fragment : gameText(fragmentName);
        if (gameVertex == null || gameFragment == null) {   // one of the mod's own, such as its filter
            notOurs.put(mod, Boolean.TRUE);
            return null;
        }
        ShaderProgram game = new ShaderProgram(gameVertex, gameFragment);
        if (!game.isCompiled()) {
            System.out.println("[Delver HD] F8: the game's " + vertexName + "/" + fragmentName + " would not build: " + game.getLog());
            game.dispose();
            notOurs.put(mod, Boolean.TRUE);
            return null;
        }
        gameFor.put(mod, game);
        modFor.put(game, mod);
        return game;
    }

    /**
     * A shader the game first made while the switch was off was built for its 4 lights; built again here
     * for the mod's. Any other comes back as it was.
     */
    private ShaderProgram withModLights(ShaderProgram mod) {
        String vertex = mod.getVertexShaderSource(), fragment = mod.getFragmentShaderSource();
        String vertexName = nameIn(modTextsAtGameLights, vertex), fragmentName = nameIn(modTextsAtGameLights, fragment);
        boolean fewer = (vertexName != null && !modTexts.get(vertexName).equals(vertex))
                || (fragmentName != null && !modTexts.get(fragmentName).equals(fragment));
        if (!fewer) return mod;
        ShaderProgram again = new ShaderProgram(vertexName != null ? modTexts.get(vertexName) : vertex,
                fragmentName != null ? modTexts.get(fragmentName) : fragment);
        if (!again.isCompiled()) {
            again.dispose();
            return mod;
        }
        mod.dispose();
        return again;
    }

    private static String nameIn(Map<String, String> texts, String source) {
        if (source == null) return null;
        for (Map.Entry<String, String> each : texts.entrySet()) if (each.getValue().equals(source)) return each.getKey();
        return null;
    }

    private void readModTexts(java.io.File folder) {
        modTexts.clear();
        modTextsAtGameLights.clear();
        java.io.File[] files = folder.listFiles();
        if (files == null) return;
        for (java.io.File file : files) {
            String name = file.getName();
            if (!name.endsWith(".vert") && !name.endsWith(".frag")) continue;
            String raw = new FileHandle(file).readString();
            modTexts.put(name, raw.replace("{{MAX_DYNAMIC_LIGHTS}}", Integer.toString(GlRenderer.MAX_DYNAMIC_LIGHTS)));
            modTextsAtGameLights.put(name, raw.replace("{{MAX_DYNAMIC_LIGHTS}}", Integer.toString(GAME_LIGHTS)));
        }
    }

    /** Which of the mod's shader files a program's source was made from, or null. */
    private String modFile(String source) {
        String name = nameIn(modTexts, source);
        if (name == null) name = main.shaderFileFor(source);   // made from an earlier text of the file (before settings changed)
        return name != null ? name : nameIn(modTextsAtGameLights, source);
    }

    /** The game's own shader of that name, from delver.jar, for its own number of lights; null if it has none. */
    private static String gameText(String name) {
        FileHandle file = Gdx.files.classpath("shaders/" + GlRenderer.getShaderPrefix() + name);
        if (!file.exists()) file = Gdx.files.classpath("shaders/" + name);
        if (!file.exists()) return null;
        return file.readString().replace("{{MAX_DYNAMIC_LIGHTS}}", Integer.toString(GAME_LIGHTS));
    }

    private static Field locationsField, valuesField;

    /** Gives a holder another program, keeping the values the game's shader list set on it (a magic item's colour, say). */
    @SuppressWarnings("unchecked")
    private static void rebind(ShaderInfo info, ShaderProgram program) {
        Map<String, Object> kept = new LinkedHashMap<String, Object>();
        ArrayMap<String, Integer> locations = null;
        ArrayMap<Integer, Object> values = null;
        try {
            if (locationsField == null) {
                locationsField = ShaderInfo.class.getDeclaredField("attributeLocations");
                locationsField.setAccessible(true);
                valuesField = ShaderInfo.class.getDeclaredField("attributes");
                valuesField.setAccessible(true);
            }
            locations = (ArrayMap<String, Integer>) locationsField.get(info);
            values = (ArrayMap<Integer, Object>) valuesField.get(info);
            for (int i = 0; i < locations.size; i++) {
                Object value = values.get(locations.getValueAt(i));
                if (value != null) kept.put(locations.getKeyAt(i), value);
            }
            locations.clear();
            values.clear();
        } catch (Exception unknown) {
            // A different build of the game: the values are refilled as the game draws, or not at all.
        }
        info.shader = program;
        info.init();
        for (Map.Entry<String, Object> each : kept.entrySet()) info.setAttribute(each.getKey(), each.getValue());
    }
}
