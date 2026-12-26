package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.ScreenUtils;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.dungeoneer.gfx.GlRenderer;
import com.interrupt.dungeoneer.gfx.shaders.ShaderInfo;
import com.interrupt.managers.ShaderManager;

import com.badlogic.gdx.math.Matrix3;
import com.badlogic.gdx.math.Vector3;
import com.interrupt.dungeoneer.entities.Light;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.shaders.WaterShaderInfo;
import com.interrupt.dungeoneer.screens.BaseScreen;
import com.interrupt.dungeoneer.tiles.Tile;

import java.lang.reflect.Field;

/**
 * Delver HD's code half. It needs a code mod loader (see the README); without one the mod's shaders
 * still work and this class is simply never run.
 *
 * What it does: once a frame, before the game draws, it makes sure the game is drawing into a canvas
 * whose depth a filter can read, and tells the filter in use where that depth is and how to turn it
 * into distances. Nothing in the game is replaced; if anything here fails it switches itself off and
 * the game carries on as before.
 */
public final class Main implements Runnable {
    /** The one that runs, for the windows of Mod Tools, which are made by their class alone. */
    static Main running;
    private final Startup startup = new Startup(this);

    private Field canvasField;
    private Field fxaaField;
    private boolean fxaaFitFailed;
    private boolean fxaaFitTold;
    private int failures;
    private boolean announced;

    // For checking the mod without playing: with HDDELVER_SHOT set to a folder, a picture of the
    // screen is saved there every few seconds and the game then closes.
    private final String shotFolder = System.getenv("HDDELVER_SHOT");
    // HDDELVER_DEBUG shows one of the filter's parts alone: ao, shadow or haze.
    float filterView = filterViewFor(System.getenv("HDDELVER_DEBUG"));
    // Tools for making the mod (DevTools): off unless asked for.
    private final DevTools devTools = DevTools.startIfWanted(this);
    // F8: the game as it comes, and back (VanillaSwitch).
    final VanillaSwitch vanilla = new VanillaSwitch(this);
    // The settings window in the game's own menus (SettingsMenu).
    final SettingsMenu settingsMenu = new SettingsMenu(this);

    static float filterViewFor(String name) {
        if ("ao".equals(name)) return 2f;
        if ("shadow".equals(name)) return 3f;
        if ("haze".equals(name)) return 4f;
        if ("wet".equals(name)) return 5f;
        if ("bounce".equals(name)) return 6f;
        if ("mist".equals(name)) return 7f;
        if ("dust".equals(name)) return 8f;
        if ("focus".equals(name)) return 9f;
        return 1f;
    }
    private float shotClock;
    private int shots;

    /** How many moving lights can shine at once. The game allows 4. */
    private static final short LIGHTS = 12;

    // The game's shaders are built after mods are loaded and take the number of lights from here, so
    // raising it now is enough; the three lists the renderer fills each frame have to grow with it.
    private static void allowMoreLights() {
        try {
            if (GlRenderer.MAX_DYNAMIC_LIGHTS >= LIGHTS) return;
            GlRenderer.lights = new com.interrupt.dungeoneer.gfx.DynamicLight[LIGHTS];
            GlRenderer.lightPositions = new float[LIGHTS * 3];
            GlRenderer.lightColors = new float[LIGHTS * 4];
            GlRenderer.MAX_DYNAMIC_LIGHTS = LIGHTS;
            System.out.println("[Delver HD] up to " + LIGHTS + " moving lights at once");
        } catch (Throwable problem) {
            System.out.println("[Delver HD] the limit on moving lights stays as it was: " + problem);
        }
    }

    @Override
    public void run() {
        // Delver HD in the mods folder and from the Workshop, both switched on, would both start: only the first
        // does, and it switches the mods folder's copy off for the next start (Startup).
        if (System.getProperty("hddelver.started") != null) {
            System.out.println("[Delver HD] another copy of Delver HD is already running; this one stays off");
            return;
        }
        System.setProperty("hddelver.started", "1");
        running = this;
        startup.beforeTheGame();
        allowMoreLights();
        if (testLevel != null) BaseScreen.splashScreenInfo.backgroundLevel = testLevel;
        // Mods are loaded before or just as the game's window opens; wait until there is one.
        Thread waiter = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    while (Gdx.app == null) Thread.sleep(50);
                    Gdx.app.postRunnable(new Runnable() {
                        @Override
                        public void run() {
                            everyFrame();
                        }
                    });
                } catch (InterruptedException stopped) {
                    // The game is closing.
                }
            }
        }, "Delver HD");
        waiter.setDaemon(true);
        waiter.start();
    }

    /** For the dev tools: the graphics card's time drawing the world and the filter, and the mod's own time a frame. */
    final GpuTimer worldTimer = new GpuTimer(), filterTimer = new GpuTimer();
    /** The sky's share of the light at the eye, eased (for the filter's u_skyLight). */
    private float skyAtEye;
    private long modNanos;
    private float modMillis = -1f;
    /** The same, by where it is spent: before the game runs, as the world is drawn (each time), as the filter starts. */
    final long[] partNanos = new long[3];
    final float[] partMillis = {-1f, -1f, -1f};
    int worldCalls;
    float worldCallsAverage;

    float modMilliseconds() {
        return modMillis;
    }

    /** For the dev tools: what the mod's own work allocates a frame, in bytes (the garbage the collector must clear). */
    private static java.lang.management.ThreadMXBean threads;
    private long modBytes;
    float modKbPerFrame = -1f;

    private long allocated() {
        if (devTools == null) return 0;
        try {
            if (threads == null) threads = java.lang.management.ManagementFactory.getThreadMXBean();
            return ((com.sun.management.ThreadMXBean) threads).getThreadAllocatedBytes(Thread.currentThread().getId());
        } catch (Throwable unknown) {
            return 0;
        }
    }

    private void everyFrame() {
        long began = System.nanoTime();
        long bytesBefore = allocated();
        float kb = modBytes / 1024f;
        modKbPerFrame = modKbPerFrame < 0f ? kb : modKbPerFrame * 0.95f + kb * 0.05f;
        modBytes = 0;
        // The mod's time over the last frame (here, as the world started, and as the filter started), averaged.
        float last = modNanos / 1e6f;
        modMillis = modMillis < 0f ? last : modMillis * 0.95f + last * 0.05f;
        modNanos = 0;
        for (int i = 0; i < 3; i++) {
            float part = partNanos[i] / 1e6f;
            partMillis[i] = partMillis[i] < 0f ? part : partMillis[i] * 0.95f + part * 0.05f;
            partNanos[i] = 0;
        }
        worldCallsAverage = worldCallsAverage * 0.95f + worldCalls * 0.05f;
        worldCalls = 0;
        everyFrameWork();
        modBytes += allocated() - bytesBefore;
        long spent = System.nanoTime() - began;
        modNanos += spent;
        partNanos[0] += spent;
    }

    /** Whether the mod sees each frame end (AfterFrame), and puts its drawings back there. */
    private boolean afterFrames;
    private boolean triedAfterFrames;

    /** The game's own drawings go back in place of the mod's models: before anything can save the game. */
    void putDrawingsBack(String where) {
        try {
            heldMirror.drawEnds(GameManager.renderer, solidFrame == Gdx.graphics.getFrameId());
            torchModels.drawEnds();
            itemModels.drawEnds();
            projectileModels.drawEnds();
            blasts.drawEnds();
            roundModels.drawEnds();
            fireFlames.drawEnds();
            looseFlames.drawEnds();
            grassModels.drawEnds();
            smokePuffs.drawEnds();
            pieces.drawEnds();
            monsterModels.drawEnds();
            figureLooks.drawEnds();
            Prof.mark(where + "drawEnds");
        } catch (Throwable problem) {
            System.out.println("[Delver HD] putting drawings back: " + problem);
        }
    }

    /**
     * Says once what the graphics card and its driver are, so that a fault a player reports can be told
     * from one of the card's, and leaves out what the card has no room for.
     */
    private static void announceCard() {
        try {
            java.nio.IntBuffer count = com.badlogic.gdx.utils.BufferUtils.newIntBuffer(16);
            Gdx.gl.glGetIntegerv(GL20.GL_MAX_TEXTURE_IMAGE_UNITS, count);
            int units = count.get(0);
            System.out.println("[Delver HD] graphics: " + Gdx.gl.glGetString(GL20.GL_RENDERER) + ", OpenGL " + Gdx.gl.glGetString(GL20.GL_VERSION)
                    + ", shaders " + Gdx.gl.glGetString(GL20.GL_SHADING_LANGUAGE_VERSION) + ", " + units + " textures at once");
            if (units > 0 && units <= LightSpread.UNIT) {
                LightSpread.fits = false;
                System.out.println("[Delver HD] no light passed on across the level: this card reads " + units + " textures at once, and it needs " + (LightSpread.UNIT + 1));
            }
            if (units > 0 && units <= TileFields.UNIT) {
                TileFields.fits = false;
                System.out.println("[Delver HD] no wet stone or light off water: this card reads " + units + " textures at once, and they need " + (TileFields.UNIT + 1));
            }
            if (units > 0 && units <= HalfLight.UNIT_B) {
                HalfLight.fits = false;
                System.out.println("[Delver HD] haze, mist and bounce are worked out for every pixel: this card reads " + units + " textures at once, and half size needs " + (HalfLight.UNIT_B + 1));
            }
        } catch (Throwable problem) {
            System.out.println("[Delver HD] could not ask about the graphics card: " + problem);
        }
    }

    /** For the dev tools: the time everything that moves is held at, so that two pictures differ only by a setting; NaN lets it run. */
    static float still = Float.NaN;

    private void everyFrameWork() {
        if (!Float.isNaN(still)) GlRenderer.time = still;
        Prof.frame();
        Prof.on = devTools != null;
        Prof.start();
        // Before the game runs this frame, and so before it can save: the game's own drawings go back (they
        // are already, from the end of the last frame, where the game lets the mod see its frames end).
        if (!triedAfterFrames) {
            triedAfterFrames = true;
            afterFrames = AfterFrame.wrap(this);
            System.out.println(afterFrames ? "[Delver HD] drawings go back as each frame ends" : "[Delver HD] drawings go back as the next frame starts");
            announceCard();
        }
        putDrawingsBack("");
        try {
            vanilla.everyFrame();
            // With the game's own look on (F8), what only feeds the mod's shaders is left undone.
            boolean hd = !vanilla.on();
            startup.everyFrame();
            if (liveLook.everyFrame()) forgetSheets();
            giveFilterDepth();
            tellHdr();
            Prof.mark("giveFilterDepth");
            if (hd) {
                watchWater();
                Prof.mark("watchWater");
                watchEdges();
                Prof.mark("watchEdges");
                watchWorld();
                Prof.mark("watchWorld");
                shareFixedLights();
                Prof.mark("shareFixedLights");
                shareFalls();
                Prof.mark("shareFalls");
                trackRipples();
                Prof.mark("trackRipples");
            }
            makeIceSlippery();
            Prof.mark("makeIceSlippery");
            if (GameManager.renderer != null) {
                torchModels.tick(GameManager.renderer.loadedLevel, tuned("c_solidTorches", 1f) > 0.5f, tuned("c_torchFlames", 1f) > 0f);
                Prof.mark("torchModels.tick");
                itemModels.tick(GameManager.renderer.loadedLevel, tuned("c_solidItems", 1f) > 0.5f);
                Prof.mark("itemModels.tick");
                projectileModels.tick(GameManager.renderer.loadedLevel, tuned("c_projectiles", 1f) > 0.5f);
                Prof.mark("projectileModels.tick");
                roundModels.tick(GameManager.renderer.loadedLevel, tuned("c_solidPots", 1f) > 0.5f);
                Prof.mark("roundModels.tick");
                fireFlames.tick(GameManager.renderer.loadedLevel, tuned("c_fireFlames", 1f) > 0f && tuned("c_torchFlames", 1f) > 0f);
                Prof.mark("fireFlames.tick");
                doomFlames.solidRound(tuned("c_solidPots", 1f) > 0.5f);
                doomFlames.tick(GameManager.renderer.loadedLevel, tuned("c_fireFlames", 1f) > 0f && tuned("c_torchFlames", 1f) > 0f);
                Prof.mark("doomFlames.tick");
                doomFlames.takeOverLights(GameManager.renderer.loadedLevel, tuned("c_thingLight", 1f) > 0f, tuned("c_lavaLight", 1f) > 0f);
                Prof.mark("doomFlames.takeOverLights");
                grassModels.tick(GameManager.renderer.loadedLevel, tuned("c_solidPlants", 1f) > 0.5f);
                Prof.mark("grassModels.tick");
                smokePuffs.tick(GameManager.renderer.loadedLevel, tuned("c_puffs", 1f) > 0.5f);
                haloSwitch.everyFrame(tuned("c_gameHalos", 0f) > 0.5f);
                Prof.mark("smokePuffs.tick");
                if (tuned("c_pieces", 1f) > 0.5f || tuned("c_wallChips", 1f) > 0f) surfaces.ready(GameManager.renderer.loadedLevel);
                pieces.tick(GameManager.renderer.loadedLevel, tuned("c_pieces", 1f) > 0.5f, tuned("c_burst", 1f) > 0.5f);
                Prof.mark("pieces.tick");
                readLooks();
                monsterModels.tick(GameManager.renderer.loadedLevel, tuned("c_solidMonsters", 1f) > 0.5f, Math.max(0.25f, tuned("c_monsterDepth", 1.5f)), tuned("c_cubeBurst", 1f) > 0.5f);
                Prof.mark("monsterModels.tick");
                wallChips.tick(GameManager.renderer.loadedLevel, tuned("c_wallChips", 1f));
                Prof.mark("wallChips.tick");
                if (hd) {
                    tileFields.tick(GameManager.renderer.loadedLevel, GameManager.renderer.camera == null ? null : centreOf(GameManager.renderer.camera));
                    Prof.mark("tileFields.tick");
                    lightSpread.tick(GameManager.renderer.loadedLevel, GameManager.renderer.camera == null ? null : centreOf(GameManager.renderer.camera), true);
                    Prof.mark("lightSpread.tick");
                    drip();
                }
            }
            reloadChangedShaders();
            Prof.mark("reloadChangedShaders");
            settingsMenu.everyFrame();
            Prof.mark("settingsMenu.everyFrame");
            if (testRoom != null) testRoom.everyFrame();
            else if (testLevel != null) lookAtWater();
            if (shotFolder != null) takeShots();
            Prof.mark("takeShots");
            if (devTools != null) devTools.everyFrame();
            Prof.mark("devTools.everyFrame");
            failures = 0;
        } catch (Throwable problem) {
            failures++;
            System.out.println("[Delver HD] " + problem);
            if (testRoom != null) problem.printStackTrace(System.out);   // the test room is for finding these
            if (failures >= 3) {
                System.out.println("[Delver HD] switched off after repeated failures; the shaders still work.");
                return;
            }
        }
        final Main self = this;
        Gdx.app.postRunnable(new Runnable() {
            @Override
            public void run() {
                self.everyFrame();
                Prof.mark("self.everyFrame");
            }
        });
    }

    /** The size of the game's own canvas, and whether a size of the mod's choosing was refused. */
    private int gameCanvasWidth, gameCanvasHeight;
    private boolean canvasFailed;
    private String announcedSize;

    /** A half-float picture was refused by the graphics driver: light is cut off at full, as the game does. */
    private boolean hdrFailed;
    /** Whether this frame's picture keeps light brighter than full; the shaders stop cutting it off then. */
    private boolean hdrNow;
    private static final String[] GLOW_FIELDS = {"blurFrameBuffer1", "blurFrameBuffer2", "blurFrameBuffer3", "blurFrameBufferPingPong"};
    private Field[] glowFields;

    /**
     * The canvas, in half floats if asked. If the driver refuses those but takes the same size in eight
     * bits, half floats are given up for good; a size that is refused either way is the caller's to handle.
     */
    private DepthCanvas makeCanvas(int width, int height, boolean floats) {
        if (!floats) return new DepthCanvas(width, height, false);
        try {
            return new DepthCanvas(width, height, true);
        } catch (RuntimeException refused) {
            DepthCanvas plain = new DepthCanvas(width, height, false);
            hdrFailed = true;
            System.out.println("[Delver HD] no half-float picture (" + refused.getMessage() + "); light is cut off at full as before");
            return plain;
        }
    }

    /**
     * The game blurs each frame into these four for the filter's glow. With a half-float canvas they are
     * half floats too, or the glow would see a flame no brighter than a lit wall; otherwise the game's own.
     */
    private void keepGlowFloats(GlRenderer renderer, boolean floats) throws Exception {
        if (glowFields == null) {
            Field[] found = new Field[GLOW_FIELDS.length];
            for (int i = 0; i < found.length; i++) {
                found[i] = GlRenderer.class.getDeclaredField(GLOW_FIELDS[i]);
                found[i].setAccessible(true);
            }
            glowFields = found;
        }
        for (Field field : glowFields) {
            FrameBuffer had = (FrameBuffer) field.get(renderer);
            if (had == null || (had instanceof FloatPicture) == floats) continue;
            FrameBuffer made;
            try {
                made = floats ? new FloatPicture(had.getWidth(), had.getHeight())
                        : new FrameBuffer(Pixmap.Format.RGBA8888, had.getWidth(), had.getHeight(), false, false);
            } catch (RuntimeException refused) {
                if (!floats) throw refused;
                // The canvas goes back to eight bits next frame, and these with it.
                hdrFailed = true;
                System.out.println("[Delver HD] no half-float glow (" + refused.getMessage() + "); light is cut off at full as before");
                return;
            }
            field.set(renderer, made);
            had.dispose();
            GlRenderer.clearBoundTexture();
        }
    }

    /** Tells the shaders that light the level whether the picture keeps light past full, so they stop cutting it off. */
    private void tellHdr() {
        float value = hdrNow ? 1f : 0f;
        tellHdr(GlRenderer.smoothLighting, value);
        tellHdr(GlRenderer.smoothLightingTransparent, value);
        ShaderInfo[] named = {GlRenderer.worldShaderInfo, GlRenderer.modelShaderInfo, GlRenderer.spriteShaderInfo, GlRenderer.waterShaderInfo};
        for (ShaderInfo info : named) if (info != null) tellHdr(info.shader, value);
        for (ShaderInfo info : ShaderManager.getShaderManager().loadedShaders.values()) if (info != null) tellHdr(info.shader, value);
    }

    private static void tellHdr(ShaderProgram shader, float value) {
        if (shader == null || !shader.isCompiled() || !shader.hasUniform("u_hdr")) return;
        WorldProgram.beginQuietly(shader);
        shader.setUniformf("u_hdr", value);
        shader.end();
    }

    /**
     * With the game's smoothing of edges (FXAA) on, the filter draws into a picture the game makes as big as
     * the next powers of two above the window, 4096 by 2048 for a window 2752 by 1152, and the filter is
     * stretched over all of it: 2.6 times the window's pixels, each worked out in full, then shrunk back to
     * the window. One the size of the window gives the same picture for less than half the work (measured
     * 3.2 ms down to 1.3 ms for the filter and 1.25 ms to 0.8 ms for the smoothing on an RTX 3080).
     * The game makes its own again when the window changes size; ours is put back the next frame.
     */
    private void fitFxaaBuffer(GlRenderer renderer) {
        if (fxaaFitFailed || !Options.instance.fxaaEnabled) return;
        try {
            if (fxaaField == null) {
                fxaaField = GlRenderer.class.getDeclaredField("fxaaFrameBuffer");
                fxaaField.setAccessible(true);
            }
            FrameBuffer theirs = (FrameBuffer) fxaaField.get(renderer);
            if (theirs == null) return;
            int width = Gdx.graphics.getWidth(), height = Gdx.graphics.getHeight();
            if (theirs.getWidth() == width && theirs.getHeight() == height) return;
            FrameBuffer ours = new FrameBuffer(Pixmap.Format.RGBA8888, width, height, false, false);
            fxaaField.set(renderer, ours);
            theirs.dispose();
            GlRenderer.clearBoundTexture();
            if (!fxaaFitTold) System.out.println("[Delver HD] edges are smoothed at the window's size (" + width + "x" + height + ", not "
                    + theirs.getWidth() + "x" + theirs.getHeight() + ")");
            fxaaFitTold = true;
        } catch (Throwable failed) {
            fxaaFitFailed = true;
            System.out.println("[Delver HD] the smoothing of edges keeps the game's picture size (" + failed + ")");
        }
    }

    private void giveFilterDepth() throws Exception {
        GlRenderer renderer = GameManager.renderer;
        hdrNow = false;
        if (renderer == null || Options.instance == null || !Options.instance.enablePostProcessing) return;

        if (canvasField == null) {
            canvasField = GlRenderer.class.getDeclaredField("canvasFrameBuffer");
            canvasField.setAccessible(true);
        }
        FrameBuffer canvas = (FrameBuffer) canvasField.get(renderer);
        if (canvas == null) return;

        // The game makes a new canvas when the window changes size; swap ours in each time. The game's
        // is as big as the next powers of two above the window (4096 by 2048 for a window 2752 by 1152:
        // more than twice the pixels to draw). c_canvas above 0 makes ours that many times the window.
        if (!(canvas instanceof DepthCanvas)) {
            gameCanvasWidth = canvas.getWidth();
            gameCanvasHeight = canvas.getHeight();
        }
        float scale = canvasFailed ? 0f : Math.min(tuned("c_canvas", 0f), 2f);
        int width = gameCanvasWidth, height = gameCanvasHeight;
        if (scale > 0f) {
            width = Math.max(16, Math.min(Math.round(Gdx.graphics.getWidth() * scale), 8192));
            height = Math.max(16, Math.min(Math.round(Gdx.graphics.getHeight() * scale), 8192));
        }
        // Light brighter than full is kept only for the HD filter, which tones it down to the screen's; any
        // other filter would show it cut off.
        String filter = Options.instance.postProcessFilter;
        ShaderInfo info = filter == null ? null : ShaderManager.getShaderManager().getCompiledShader(filter);
        boolean hdFilter = info != null && info.shader != null && info.shader.isCompiled() && info.shader.hasUniform("u_depth");
        boolean floats = hdFilter && !hdrFailed && tuned("c_hdr", 1f) > 0f;
        if (!(canvas instanceof DepthCanvas) || canvas.getWidth() != width || canvas.getHeight() != height
                || ((DepthCanvas) canvas).floats != floats) {
            DepthCanvas ours;
            try {
                ours = makeCanvas(width, height, floats);
            } catch (RuntimeException refused) {
                if (scale <= 0f) throw refused;
                // Not at that size: back to the game's, for good.
                canvasFailed = true;
                System.out.println("[Delver HD] no canvas of " + width + "x" + height + " (" + refused.getMessage() + "); keeping the game's size");
                if (canvas instanceof DepthCanvas) return;
                ours = makeCanvas(gameCanvasWidth, gameCanvasHeight, floats);
            }
            canvasField.set(renderer, ours);
            canvas.dispose();
            GlRenderer.clearBoundTexture();
            canvas = ours;
            String size = ours.getWidth() + "x" + ours.getHeight() + (ours.floats ? ", light past full kept" : "");
            if (!size.equals(announcedSize)) {
                announcedSize = size;
                announced = true;
                System.out.println("[Delver HD] depth is available to filters (" + size + ", the window is "
                        + Gdx.graphics.getWidth() + "x" + Gdx.graphics.getHeight() + ")");
            }
        }
        ((DepthCanvas) canvas).bindDepth();
        hdrNow = ((DepthCanvas) canvas).floats;
        keepGlowFloats(renderer, hdrNow);

        if (!hdFilter) return;
        fitFxaaBuffer(renderer);
        ShaderProgram shader = info.shader;
        // Swap in a copy that calls filterStarts as the game begins drawing with it.
        if (!(shader instanceof FilterProgram) && !filterHookFailed) {
            FilterProgram ours = new FilterProgram(shader.getVertexShaderSource(), shader.getFragmentShaderSource(), this);
            if (ours.isCompiled()) {
                info.shader = ours;
                info.init();
                shader.dispose();
                shader = ours;
            } else {
                ours.dispose();
                filterHookFailed = true;
            }
        }

        PerspectiveCamera camera = renderer.camera;
        if (camera == null) return;
        float tanY = (float) Math.tan(Math.toRadians(camera.fieldOfView * 0.5));
        float tanX = tanY * camera.viewportWidth / Math.max(camera.viewportHeight, 1f);

        FilterProgram.beginQuietly(shader);
        shader.setUniformi("u_depth", DepthCanvas.UNIT);
        if (shader.hasUniform("u_depthOn")) shader.setUniformf("u_depthOn", filterView);
        if (shader.hasUniform("u_lens")) shader.setUniformf("u_lens", camera.near, camera.far, tanX, tanY);
        if (shader.hasUniform("u_fogReach")) shader.setUniformf("u_fogReach", GlRenderer.fogEnd);
        if (shader.hasUniform("u_longLens")) shader.setUniformf("u_longLens", farOff(camera) ? tanY / 0.5774f : 0f);
        if (shader.hasUniform("u_hdr")) shader.setUniformf("u_hdr", hdrNow ? 1f : 0f);
        FilterProgram.endQuietly(shader);
    }

    // ---- Settings changed while the game runs ------------------------------------------------------

    private java.io.File shaderFolder;

    /** The folder the mod's shaders are read from, once the game has found it; null before. */
    java.io.File shaderFolder() {
        return shaderFolder;
    }

    /**
     * The settings the player chose, kept in the game's save folder (save\hd-settings.txt), written into the shader
     * files in this folder if they differ, as the game starts. A Workshop update puts the files back as shipped; this
     * puts the player's choices back. It is done before the game builds its shaders (Startup), in this copy of the mod;
     * and once the game says where it reads the shaders from, there, for when that is another copy: the shaders are then
     * rebuilt as for any change.
     */
    static void applySavedSettings(java.io.File shaderFolder) {
        try {
            java.io.File kept = new java.io.File("save", "hd-settings.txt");
            if (!kept.isFile()) return;
            java.util.Map<String, String> chosen = new java.util.LinkedHashMap<String, String>();
            for (String line : new String(java.nio.file.Files.readAllBytes(kept.toPath()), "UTF-8").split("\r?\n")) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*(c_\\w+)\\s*=\\s*([0-9.]+)\\s*$").matcher(line);
                if (m.find()) chosen.put(m.group(1), m.group(2));
            }
            if (chosen.isEmpty()) return;
            int changed = 0;
            for (java.io.File file : shaderFiles(shaderFolder)) {
                String text = new String(java.nio.file.Files.readAllBytes(file.toPath()), "UTF-8");
                String was = text;
                for (java.util.Map.Entry<String, String> each : chosen.entrySet()) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(const\\s+float\\s+" + each.getKey() + "\\s*=\\s*)([0-9.]+)(\\s*;)").matcher(text);
                    if (m.find() && !m.group(2).equals(each.getValue())
                            && Math.abs(Float.parseFloat(m.group(2)) - Float.parseFloat(each.getValue())) > 1e-6f) {
                        text = text.substring(0, m.start(2)) + each.getValue() + text.substring(m.end(2));
                    }
                }
                if (!text.equals(was)) {
                    java.nio.file.Files.write(file.toPath(), text.getBytes("UTF-8"));
                    changed++;
                }
            }
            if (changed > 0) System.out.println("[Delver HD] your settings put back into " + changed + " shader file(s)");
        } catch (Throwable problem) {
            System.out.println("[Delver HD] your saved settings couldn't be put back: " + problem);
        }
    }
    private int reloadTick;
    /** Each of the mod's shader files: when it was last changed, and its text as the game is using it. */
    private final java.util.Map<String, Long> shaderTimes = new java.util.HashMap<String, Long>();
    private final java.util.Map<String, String> shaderTexts = new java.util.HashMap<String, String>();
    /**
     * Every text each shader file has had while the game ran, so a shader can be traced to its file (VanillaSwitch).
     * Only a mark of each text is kept: the texts themselves, a new one for every slider moved, would fill the memory.
     */
    private final java.util.Map<Long, String> shaderHistory = new java.util.HashMap<Long, String>();   // mark of the text -> file name

    private static long markOf(String text) {
        return (long) text.length() << 32 | text.hashCode() & 0xffffffffL;
    }

    /** Which of the mod's shader files a program's source came from, now or earlier in this run; null if none. */
    String shaderFileFor(String source) {
        return source == null ? null : shaderHistory.get(markOf(source));
    }

    private static String shaderText(java.io.File file) {
        return new FileHandle(file).readString().replace("{{MAX_DYNAMIC_LIGHTS}}", Integer.toString(GlRenderer.MAX_DYNAMIC_LIGHTS));
    }

    /**
     * A setting is changed by rewriting its number in the mod's shader files (SettingsStore, or by hand). A few
     * times a second this looks for a file that has changed and rebuilds every shader the game made
     * from it, so a change shows at once. A shader that won't build is left as it was.
     */
    private void reloadChangedShaders() {
        // With the game's own look on (F8) the mod's shaders are set aside; changes are picked up once it's off.
        if (vanilla.on()) return;
        if (++reloadTick % 20 != 0 || com.interrupt.dungeoneer.game.Game.modManager == null) return;
        if (shaderFolder == null) {
            FileHandle ours = com.interrupt.dungeoneer.game.Game.modManager.findFile("shaders/post_filter_hd.frag");
            if (ours == null || !ours.exists()) return;
            shaderFolder = ours.file().getAbsoluteFile().getParentFile();
            for (java.io.File file : shaderFiles()) {
                shaderTimes.put(file.getName(), file.lastModified());
                shaderTexts.put(file.getName(), shaderText(file));
                shaderHistory.put(markOf(shaderTexts.get(file.getName())), file.getName());
            }
            applySavedSettings(shaderFolder);
            return;
        }
        java.util.Map<String, String> newer = new java.util.HashMap<String, String>();   // text in use -> text on disk
        java.util.Map<String, String> names = new java.util.HashMap<String, String>();   // text in use -> file name
        long now = System.currentTimeMillis();
        for (java.io.File file : shaderFiles()) {
            Long seen = shaderTimes.get(file.getName());
            long changed = file.lastModified();
            if (seen != null && seen == changed) continue;
            if (now - changed < 250) return;   // perhaps still being written; look again shortly
            shaderTimes.put(file.getName(), changed);
            String inUse = shaderTexts.get(file.getName());
            String onDisk = shaderText(file);
            shaderHistory.put(markOf(onDisk), file.getName());
            if (inUse == null) shaderTexts.put(file.getName(), onDisk);
            else if (!inUse.equals(onDisk)) {
                newer.put(inUse, onDisk);
                names.put(inUse, file.getName());
            }
        }
        if (newer.isEmpty()) return;

        long started = System.currentTimeMillis();
        java.util.Set<String> failed = new java.util.HashSet<String>();
        int rebuilt = 0;
        java.util.List<ShaderInfo> all = new java.util.ArrayList<ShaderInfo>();
        all.add(GlRenderer.worldShaderInfo);
        all.add(GlRenderer.modelShaderInfo);
        all.add(GlRenderer.spriteShaderInfo);
        all.add(GlRenderer.waterShaderInfo);
        all.add(GlRenderer.waterEdgeShaderInfo);
        all.add(GlRenderer.fogShaderInfo);
        for (ShaderInfo cached : ShaderManager.getShaderManager().loadedShaders.values()) all.add(cached);
        for (ShaderInfo info : all) {
            if (info == null || info.shader == null) continue;
            ShaderProgram old = info.shader;
            String vertex = old.getVertexShaderSource(), fragment = old.getFragmentShaderSource();
            String newVertex = newer.get(vertex), newFragment = newer.get(fragment);
            if (newVertex == null && newFragment == null) continue;
            String useVertex = newVertex != null ? newVertex : vertex, useFragment = newFragment != null ? newFragment : fragment;
            ShaderProgram made = old instanceof WorldProgram ? new WorldProgram(useVertex, useFragment, this)
                    : old instanceof SpriteProgram ? new SpriteProgram(useVertex, useFragment, this)
                    : old instanceof WaterProgram ? new WaterProgram(useVertex, useFragment, this)
                    : old instanceof FilterProgram ? new FilterProgram(useVertex, useFragment, this)
                    : new ShaderProgram(useVertex, useFragment);
            if (!made.isCompiled()) {
                System.out.println("[Delver HD] a changed shader would not build and was left as it was: " + made.getLog());
                made.dispose();
                if (newVertex != null) failed.add(vertex);
                if (newFragment != null) failed.add(fragment);
                continue;
            }
            info.shader = made;
            forget(info, "attributeLocations");
            forget(info, "attributes");
            info.init();
            if (GlRenderer.smoothLighting == old) GlRenderer.smoothLighting = made;
            if (GlRenderer.spriteShader == old) GlRenderer.spriteShader = made;
            if (GlRenderer.waterShader == old) GlRenderer.waterShader = made;
            old.dispose();
            rebuilt++;
        }
        // Shaders the game keeps outside any holder: the see-through one (main-transparent.frag) is only here.
        ShaderProgram[] loose = {GlRenderer.smoothLighting, GlRenderer.smoothLightingTransparent, GlRenderer.spriteShader, GlRenderer.waterShader};
        for (int i = 0; i < loose.length; i++) {
            ShaderProgram made = rebuiltLoose(loose[i], newer, failed);
            if (made == null) continue;
            if (i == 0) GlRenderer.smoothLighting = made;
            else if (i == 1) GlRenderer.smoothLightingTransparent = made;
            else if (i == 2) GlRenderer.spriteShader = made;
            else GlRenderer.waterShader = made;
            loose[i].dispose();
            rebuilt++;
        }
        for (java.util.Map.Entry<String, String> each : newer.entrySet()) {
            if (!failed.contains(each.getKey())) shaderTexts.put(names.get(each.getKey()), each.getValue());
        }
        if (rebuilt > 0) System.out.println("[Delver HD] settings changed: " + rebuilt + " shader(s) rebuilt ("
                + (System.currentTimeMillis() - started) + " ms)");
    }

    /** A loose shader built again from its changed files; null if none of its files changed or it would not build. */
    private static ShaderProgram rebuiltLoose(ShaderProgram old, java.util.Map<String, String> newer, java.util.Set<String> failed) {
        if (old == null) return null;
        String vertex = old.getVertexShaderSource(), fragment = old.getFragmentShaderSource();
        String newVertex = newer.get(vertex), newFragment = newer.get(fragment);
        if (newVertex == null && newFragment == null) return null;
        ShaderProgram made = new ShaderProgram(newVertex != null ? newVertex : vertex, newFragment != null ? newFragment : fragment);
        if (made.isCompiled()) return made;
        System.out.println("[Delver HD] a changed shader would not build and was left as it was: " + made.getLog());
        made.dispose();
        if (newVertex != null) failed.add(vertex);
        if (newFragment != null) failed.add(fragment);
        return null;
    }

    /** The strengths read from each of the files, and the text of it they were read from. */
    private final java.util.Map<String, String> tunedFrom = new java.util.HashMap<String, String>();
    private final java.util.Map<String, java.util.Map<String, Float>> tunedValues = new java.util.HashMap<String, java.util.Map<String, Float>>();

    /** The looks chosen for enemies, which are kept in the shader of flat pictures. */
    private void readLooks() {
        String file = "sprite.frag";
        figureLooks.backlight = tuned(file, "c_backlight", 0f);
        figureLooks.cel = tuned(file, "c_cel", 0f);
        figureLooks.pop = tuned(file, "c_pop", 0f);
        figureLooks.dots = tuned(file, "c_halftone", 0f);
        figureLooks.side = tuned(file, "c_side", 0.9f);
        figureLooks.rim = tuned(file, "c_rim", 0.7f);
        figureLooks.card = tuned(file, "c_standee", 0f) > 0f ? FigureLooks.CARD : tuned(file, "c_paper", 0f) > 0f ? FigureLooks.PAPER : FigureLooks.BARE;
    }

    /**
     * A strength the code half itself uses, kept with the others at the top of the filter's file so
     * that it can be set like the rest and a change shows at once.
     */
    private float tuned(String name, float otherwise) {
        return tuned("post_filter_hd.frag", name, otherwise);
    }

    /** The same, of a strength kept in another of the mod's shader files. */
    private float tuned(String file, String name, float otherwise) {
        // The game's own look (F8): every effect of the code half off, and the game's halos round lights shown.
        if (vanilla.on()) return "c_gameHalos".equals(name) ? 1f : 0f;
        java.util.Map<String, Float> values = strengthsIn(file);
        if (values == null) return otherwise;
        Float value = values.get(name);
        return value == null ? otherwise : value;
    }

    /** For the settings window: a strength as the shader file in use has it, F8 or not; null if it has none. */
    Float heldStrength(String file, String name) {
        java.util.Map<String, Float> values = strengthsIn(file);
        return values == null ? null : values.get(name);
    }

    /** For the settings window: the text of a shader file the mod is using now (the same object until it changes). */
    String heldShaderText(String file) {
        return shaderTexts.get(file);
    }

    /** Every strength in the text of a shader file the mod is using, read again only when the text changes; null without the file. */
    private java.util.Map<String, Float> strengthsIn(String file) {
        String text = shaderTexts.get(file);
        if (text == null) return null;
        java.util.Map<String, Float> values = tunedValues.get(file);
        if (values == null || text != tunedFrom.get(file)) {
            tunedFrom.put(file, text);
            values = new java.util.HashMap<String, Float>();
            tunedValues.put(file, values);
            java.util.regex.Matcher line = java.util.regex.Pattern.compile("const\\s+float\\s+(c_\\w+)\\s*=\\s*([0-9.]+)").matcher(text);
            while (line.find()) {
                try {
                    values.put(line.group(1), Float.valueOf(line.group(2)));
                } catch (NumberFormatException skipped) {
                    // Written as something other than a plain number; the usual value stands.
                }
            }
        }
        return values;
    }

    /**
     * What the game is about to stop a moment for, so the settings window can say so first: "change" while a
     * changed shader file waits to be built (reloadChangedShaders), "look" while a new texture pack waits to be
     * loaded (LiveLook); null if neither.
     */
    String changeComing() {
        if (shaderFolder != null && !vanilla.on()) {
            for (java.io.File file : shaderFiles()) {
                Long seen = shaderTimes.get(file.getName());
                if (seen != null && seen != file.lastModified()) return "change";
            }
        }
        return liveLook.changeComing() ? "look" : null;
    }

    private java.io.File[] shaderFiles() {
        return shaderFiles(shaderFolder);
    }

    private static java.io.File[] shaderFiles(java.io.File shaderFolder) {
        java.io.File[] found = shaderFolder.listFiles(new java.io.FilenameFilter() {
            @Override
            public boolean accept(java.io.File folder, String name) {
                return name.endsWith(".frag") || name.endsWith(".vert");
            }
        });
        return found == null ? new java.io.File[0] : found;
    }

    /** The game remembers where a shader's settings live by number; a rebuilt shader may number them anew. */
    private static void forget(ShaderInfo info, String list) {
        try {
            Field field = ShaderInfo.class.getDeclaredField(list);
            field.setAccessible(true);
            ((com.badlogic.gdx.utils.ArrayMap<?, ?>) field.get(info)).clear();
        } catch (Exception unknown) {
            // A different build of the game; the lists are refilled as the game draws.
        }
    }

    // ---- Normal and shine maps from texture mods ------------------------------------------------------

    private static final int NORMAL_UNIT = 7, SHINE_UNIT = 8, ICE_UNIT = 9, GRID_UNIT = 10, LAVA_UNIT = 13;
    /** What lies near each tile (water, lava, open sky), for the shaders: on unit 14. */
    private final TileFields tileFields = new TileFields();
    private final LightSpread lightSpread = new LightSpread();
    /** For each sheet of wall textures the game has loaded: its two maps, or an empty pair if it has none. */
    private final java.util.Map<com.badlogic.gdx.graphics.Texture, com.badlogic.gdx.graphics.Texture[]> sheetMaps =
            new java.util.IdentityHashMap<com.badlogic.gdx.graphics.Texture, com.badlogic.gdx.graphics.Texture[]>();
    private static final com.badlogic.gdx.graphics.Texture[] NO_MAPS = new com.badlogic.gdx.graphics.Texture[0];
    /** Changes the texture pack as the game runs, when another Look is picked. */
    final LiveLook liveLook = new LiveLook();

    /** The game has loaded its art again: what was kept for the old sheets of textures goes. */
    void forgetSheets() {
        for (com.badlogic.gdx.graphics.Texture[] maps : sheetMaps.values()) {
            for (com.badlogic.gdx.graphics.Texture map : maps) map.dispose();
        }
        sheetMaps.clear();
        sheetRough.clear();
        smoothSheets.clear();
        mapsAnnounced = false;
    }
    private final boolean mapsOff = "0".equals(System.getenv("HDDELVER_PBR"));
    private boolean worldHookFailed, mapsAnnounced;
    /** For each sheet with maps: how rough its textures are, from 0 (polished) to 1 (rough stone). */
    private final java.util.Map<com.badlogic.gdx.graphics.Texture, Float> sheetRough =
            new java.util.IdentityHashMap<com.badlogic.gdx.graphics.Texture, Float>();
    /** How rough the sheets drawn this frame are, for the filter's floor reflections; and which frame. */
    private float roughThisFrame;
    private long roughFrame = -1;

    /** Makes sure the game's shader for walls and floors is one that calls worldStarts. */
    private void watchWorld() {
        ShaderInfo info = GlRenderer.worldShaderInfo;
        if (worldHookFailed || info == null || info.shader == null || info.shader instanceof WorldProgram) return;
        ShaderProgram old = info.shader;
        if (!old.isCompiled() || !old.hasUniform("u_pbrOn")) return;   // another mod's shader, or the game's own
        WorldProgram ours = new WorldProgram(old.getVertexShaderSource(), old.getFragmentShaderSource(), this);
        if (!ours.isCompiled()) {
            ours.dispose();
            worldHookFailed = true;
            return;
        }
        info.shader = ours;
        if (GlRenderer.smoothLighting == old) GlRenderer.smoothLighting = ours;
        info.init();
        old.dispose();
    }

    /** Called as the game starts drawing walls and floors from a sheet: hands over that sheet's maps. */
    void worldStarts(ShaderProgram shader) {
        long began = System.nanoTime();
        if (devTools != null && Gdx.graphics.getFrameId() != solidFrame) worldTimer.begin();
        long bytesBefore = allocated();
        worldStartsWork(shader);
        modBytes += allocated() - bytesBefore;
        long spent = System.nanoTime() - began;
        modNanos += spent;
        partNanos[1] += spent;
        worldCalls++;
    }

    private void worldStartsWork(ShaderProgram shader) {
        Prof.start();
        long frame = Gdx.graphics.getFrameId();
        if (frame != solidFrame) {
            // The frame is being drawn now: in go the solid models, until the frame is done.
            solidFrame = frame;
            torchModels.drawStarts();
            Prof.mark("world:torchModels.drawStarts");
            itemModels.drawStarts(tuned("c_solidItems", 1f) > 0.5f, tuned("c_solidHeld", 1f) > 0.5f, GlRenderer.time);
            Prof.mark("world:itemModels.drawStarts");
            // Before things in flight: those hide what glows near where a bolt bursts.
            blasts.drawStarts(GameManager.renderer.loadedLevel, tuned("c_blasts", 1f) > 0.5f);
            projectileModels.drawStarts(tuned("c_projectiles", 1f) > 0.5f);
            Prof.mark("world:projectileModels.drawStarts");
            roundModels.drawStarts(tuned("c_solidPots", 1f) > 0.5f);
            Prof.mark("world:roundModels.drawStarts");
            fireFlames.drawStarts(GameManager.renderer.loadedLevel, tuned("c_fireFlames", 1f) > 0f && tuned("c_torchFlames", 1f) > 0f);
            Prof.mark("world:fireFlames.drawStarts");
            looseFlames.drawStarts(GameManager.renderer.loadedLevel, tuned("c_torchFlames", 1f) > 0f && tuned("c_solidTorches", 1f) > 0.5f,
                    tuned("c_torchFlames", 1f) > 0f && tuned("c_fireFlames", 1f) > 0f);
            Prof.mark("world:looseFlames.drawStarts");
            grassModels.drawStarts(tuned("c_solidPlants", 1f) > 0.5f, GlRenderer.time);
            Prof.mark("world:grassModels.drawStarts");
            smokePuffs.drawStarts(tuned("c_puffs", 1f) > 0.5f);
            Prof.mark("world:smokePuffs.drawStarts");
            pieces.drawStarts(tuned("c_pieces", 1f) > 0.5f);
            Prof.mark("world:pieces.drawStarts");
            monsterModels.drawStarts(tuned("c_solidMonsters", 1f) > 0.5f, tuned("c_monsterTurn", 30f), tuned("c_monsterRight", 0f) > 0.5f, tuned("c_monsterWobble", 0f), Math.max(0.1f, tuned("c_swaySpeed", 2f)), tuned("c_swaySteps", 1f) > 0.5f);
            figureLooks.drawStarts(GameManager.renderer.loadedLevel);
            Prof.mark("world:monsterModels.drawStarts");
            wallChips.drawStarts(GameManager.renderer.loadedLevel);
            Prof.mark("world:wallChips.drawStarts");
            fallSheets.drawStarts(GameManager.renderer.loadedLevel, fallDepth(), GameManager.renderer.camera.position);
            Prof.mark("world:fallSheets.drawStarts");
        }
        addLavaLights();
        Prof.mark("world:addLavaLights");
        shareSheet(shader);
        Prof.mark("world:shareSheet");
        tileFields.give(shader);
        lightSpread.give(shader);
        Prof.mark("world:tileFields");
        boolean on = false;
        if (!mapsOff && !worldHookFailed) {
            try {
                com.badlogic.gdx.graphics.Texture[] maps = mapsOfBoundSheet();
                if (maps.length == 2) {
                    Float rough = sheetRough.get(boundSheet);
                    noteRough(rough == null ? 0f : rough);
                    Prof.mark("world:noteRough");
                    maps[0].bind(NORMAL_UNIT);
                    maps[1].bind(SHINE_UNIT);
                    Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0);
                    shader.setUniformi("u_normalMap", NORMAL_UNIT);
                    shader.setUniformi("u_shineMap", SHINE_UNIT);
                    on = true;
                }
            } catch (Throwable problem) {
                worldHookFailed = true;
                System.out.println("[Delver HD] normal and shine maps are off: " + problem);
            }
        }
        shader.setUniformf("u_pbrOn", on ? 1f : 0f);
    }

    private com.badlogic.gdx.graphics.Texture[] mapsOfBoundSheet() {
        int bound = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        for (com.interrupt.dungeoneer.gfx.TextureAtlas atlas : com.interrupt.dungeoneer.gfx.TextureAtlas.cachedRepeatingAtlases.values()) {
            if (atlas == null || atlas.texture == null || atlas.texture.getTextureObjectHandle() != bound) continue;
            boundSheet = atlas.texture;
            com.badlogic.gdx.graphics.Texture[] maps = sheetMaps.get(atlas.texture);
            if (maps == null) {
                // Making a texture binds it; that is done on a unit of our own so the game's sheet stays bound.
                Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0 + NORMAL_UNIT);
                try {
                    maps = loadMaps(atlas);
                } finally {
                    Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0);
                }
                sheetMaps.put(atlas.texture, maps);
                if (maps.length == 2) sheetRough.put(atlas.texture, roughness(atlas));
                if (maps.length == 2 && !mapsAnnounced) {
                    mapsAnnounced = true;
                    System.out.println("[Delver HD] using normal and shine maps that came with a texture mod (" + atlas.filename + ")");
                }
            }
            return maps;
        }
        return NO_MAPS;
    }

    private com.badlogic.gdx.graphics.Texture boundSheet;

    /** The sheets already set to be read smoothly, and how the game had them read (its min and mag filters). */
    private final java.util.Map<com.badlogic.gdx.graphics.Texture, com.badlogic.gdx.graphics.Texture.TextureFilter[]> smoothSheets =
            new java.util.IdentityHashMap<com.badlogic.gdx.graphics.Texture, com.badlogic.gdx.graphics.Texture.TextureFilter[]>();

    /** The game's own look (F8) reads the sheets as the game does; Delver HD's reads them smoothly again. */
    void sheetsAsTheGameHas(boolean game) {
        for (java.util.Map.Entry<com.badlogic.gdx.graphics.Texture, com.badlogic.gdx.graphics.Texture.TextureFilter[]> each : smoothSheets.entrySet()) {
            if (game) each.getKey().setFilter(each.getValue()[0], each.getValue()[1]);
            else each.getKey().setFilter(com.badlogic.gdx.graphics.Texture.TextureFilter.Linear, com.badlogic.gdx.graphics.Texture.TextureFilter.Linear);
        }
    }
    private boolean sheetFailed;

    /**
     * For smoothing the pixels of textures (main.frag's c_texSmooth): tells the shader how big the sheet
     * being drawn from is and how wide one texture of it is, and lets the sheet be read smoothly. The
     * shader keeps each texture pixel crisp itself; read smoothly is only what lets it blend the line
     * between two. Sheets of 3D models and the like aren't the game's sheets of walls and are left be.
     */
    private void shareSheet(ShaderProgram shader) {
        if (sheetFailed || !shader.hasUniform("u_sheetSize")) return;
        try {
            int bound = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
            for (com.interrupt.dungeoneer.gfx.TextureAtlas atlas : com.interrupt.dungeoneer.gfx.TextureAtlas.cachedRepeatingAtlases.values()) {
                if (atlas == null || atlas.texture == null || atlas.texture.getTextureObjectHandle() != bound) continue;
                if (!smoothSheets.containsKey(atlas.texture)) {
                    smoothSheets.put(atlas.texture, new com.badlogic.gdx.graphics.Texture.TextureFilter[] {atlas.texture.getMinFilter(), atlas.texture.getMagFilter()});
                    atlas.texture.setFilter(com.badlogic.gdx.graphics.Texture.TextureFilter.Linear, com.badlogic.gdx.graphics.Texture.TextureFilter.Linear);
                }
                shader.setUniformf("u_sheetSize", atlas.texture.getWidth(), atlas.texture.getHeight(), atlas.spriteSize);
                return;
            }
            shader.setUniformf("u_sheetSize", 0f, 0f, 0f);
        } catch (Throwable problem) {
            sheetFailed = true;
            System.out.println("[Delver HD] texture pixels stay hard: " + problem);
        }
    }

    private void noteRough(float rough) {
        long frame = Gdx.graphics.getFrameId();
        if (frame != roughFrame) {
            roughFrame = frame;
            roughThisFrame = 0f;
        }
        roughThisFrame = Math.max(roughThisFrame, rough);
    }

    /** How rough the floors drawn this frame are: 0 when none has maps that say. */
    float floorRoughness() {
        return roughFrame == Gdx.graphics.getFrameId() ? roughThisFrame : 0f;
    }

    /**
     * How rough a sheet's textures are, from their shine map's smoothness (red) wherever the normal map
     * says a texture has maps: 1 for the rough stone of most packs, 0 for polished ones.
     */
    private static float roughness(com.interrupt.dungeoneer.gfx.TextureAtlas atlas) {
        String stem = atlas.filename.substring(0, atlas.filename.length() - 4);
        FileHandle normalFile = com.interrupt.dungeoneer.game.Game.modManager.findFile(stem + "_n.png");
        FileHandle shineFile = com.interrupt.dungeoneer.game.Game.modManager.findFile(stem + "_s.png");
        if (normalFile == null || shineFile == null) return 0f;
        Pixmap normal = new Pixmap(normalFile);
        Pixmap shine = new Pixmap(shineFile);
        try {
            if (normal.getWidth() != shine.getWidth() || normal.getHeight() != shine.getHeight()) return 0f;
            double smooth = 0;
            long counted = 0;
            for (int y = 0; y < normal.getHeight(); y += 2) {
                for (int x = 0; x < normal.getWidth(); x += 2) {
                    if ((normal.getPixel(x, y) & 0xff) < 128) continue;   // RGBA8888: alpha is the low byte
                    smooth += ((shine.getPixel(x, y) >>> 24) & 0xff) / 255.0;
                    counted++;
                }
            }
            if (counted == 0) return 0f;
            float mean = (float) (smooth / counted);
            // Smoothness below about a third is rough stone, dirt, wood; above three quarters, polished.
            float t = Math.min(Math.max((mean - 0.35f) / 0.4f, 0f), 1f);
            return 1f - t * t * (3f - 2f * t);
        } finally {
            normal.dispose();
            shine.dispose();
        }
    }

    /** A sheet's maps are beside it in a mod: textures.png has textures_n.png and textures_s.png. */
    private static com.badlogic.gdx.graphics.Texture[] loadMaps(com.interrupt.dungeoneer.gfx.TextureAtlas atlas) {
        if (atlas.filename == null || !atlas.filename.endsWith(".png")) return NO_MAPS;
        String stem = atlas.filename.substring(0, atlas.filename.length() - 4);
        if (!mapsBelong(atlas.filename, stem + "_n.png")) return NO_MAPS;
        com.badlogic.gdx.graphics.Texture normal = loadMap(atlas, stem + "_n.png");
        if (normal == null) return NO_MAPS;
        com.badlogic.gdx.graphics.Texture shine = loadMap(atlas, stem + "_s.png");
        if (shine == null) {
            normal.dispose();
            return NO_MAPS;
        }
        return new com.badlogic.gdx.graphics.Texture[] {normal, shine};
    }

    /**
     * Maps are for the pictures they were made from. They are used when they come from the same mod as
     * the sheet of textures does, or when the sheet is the game's own and some mod supplies maps for it
     * (MapsWork makes those). Maps for the game's textures are not put on another mod's.
     */
    private static boolean mapsBelong(String sheet, String map) {
        FileHandle sheetFile = com.interrupt.dungeoneer.game.Game.modManager.findFile(sheet);
        FileHandle mapFile = com.interrupt.dungeoneer.game.Game.modManager.findFile(map);
        if (sheetFile == null || mapFile == null || !mapFile.exists()) return false;
        String sheetHome = home(sheetFile.path(), sheet), mapHome = home(mapFile.path(), map);
        return sheetHome.equals(mapHome) || sheetHome.isEmpty() || sheetHome.equals(".");
    }

    private static String home(String path, String name) {
        path = path.replace('\\', '/');
        String home = path.endsWith(name) ? path.substring(0, path.length() - name.length()) : path;
        while (home.endsWith("/")) home = home.substring(0, home.length() - 1);
        return home;
    }

    /** Lays a map out as the game lays the sheet itself out: every cell in one row. */
    private static com.badlogic.gdx.graphics.Texture loadMap(com.interrupt.dungeoneer.gfx.TextureAtlas atlas, String filename) {
        FileHandle file = com.interrupt.dungeoneer.game.Game.modManager.findFile(filename);
        if (file == null || !file.exists()) return null;
        Pixmap map = new Pixmap(file);
        try {
            int cell = map.getWidth() / atlas.columns;
            int tall = cell * Math.max(atlas.rowScale, 1);
            int rows = map.getHeight() / tall;
            if (cell <= 0 || rows <= 0 || cell != atlas.spriteSize) return null;   // not made for this sheet
            int across = 1;
            while (across < atlas.columns * rows) across *= 2;
            Pixmap row = new Pixmap(cell * across, tall, Pixmap.Format.RGBA8888);
            row.setBlending(Pixmap.Blending.None);
            int place = 0;
            for (int y = 0; y < rows; y++) {
                for (int x = 0; x < atlas.columns; x++) {
                    row.drawPixmap(map, place * cell, 0, x * cell, y * tall, cell, tall);
                    place++;
                }
            }
            com.badlogic.gdx.graphics.Texture made = new com.badlogic.gdx.graphics.Texture(row);
            made.setWrap(com.badlogic.gdx.graphics.Texture.TextureWrap.Repeat, com.badlogic.gdx.graphics.Texture.TextureWrap.Repeat);
            row.dispose();
            return made;
        } finally {
            map.dispose();
        }
    }

    // ---- Light from lava -----------------------------------------------------------------------------

    /** Lava gathered into patches of up to three tiles by three: across, up, along, and how many tiles. */
    private final com.badlogic.gdx.utils.FloatArray lavaPatches = new com.badlogic.gdx.utils.FloatArray();
    private Level lavaLevel;
    private int lavaAge;
    private long lavaFrame = -1;
    private boolean lavaFailed, lavaAnnounced;
    private java.lang.reflect.Field gameLightsField;
    private final Vector3 lavaWork = new Vector3();
    /** How many lights of their own lava and Doom's glowing things may add, at most, past the game's. */
    private static final int LIGHT_PICKS = 16;
    /** How many moving lights the game's own leave for lava and Doom's glowing things, at least, when they need them. */
    private static final int HD_RESERVE = 4;
    private final int[] lavaPicked = new int[LIGHT_PICKS];
    private final float[] lightChoices = new float[8 * 256];
    /** Beyond this many tiles from the eye lava gives no light here. */
    private static final float LAVA_REACH = 12f;

    /**
     * Lava glows, but the game gives it no light of its own: a room beside it is only as bright as the
     * level's lamps make it. This hands the nearest patches of lava to the shaders as moving lights, in
     * the places the game's own moving lights (a carried torch, fireballs) leave free, so walls, floors,
     * monsters and items beside lava are lit by it pixel by pixel, and the light pulses with its cracks.
     * Nothing is added to the level: the lights are written into the game's list of lights at the moment
     * it hands that list to the shaders, once a frame, as walls start to be drawn.
     */
    private void addLavaLights() {
        long frame = Gdx.graphics.getFrameId();
        if (lavaFailed || frame == lavaFrame) return;
        lavaFrame = frame;
        try {
            GlRenderer renderer = GameManager.renderer;
            if (renderer == null || renderer.camera == null) return;
            Level level = renderer.loadedLevel;
            if (level != lavaLevel || ++lavaAge > 600) findLava(level);
            float[] colours = GlRenderer.lightColors, places = GlRenderer.lightPositions;
            int slots = Math.min(colours.length / 4, places.length / 3);
            if (gameLightsField == null) {
                gameLightsField = GlRenderer.class.getDeclaredField("usedLightPool");
                gameLightsField.setAccessible(true);
            }
            int game = Math.min(((com.badlogic.gdx.utils.Array<?>) gameLightsField.get(null)).size, slots);
            // What was written here last frame, past the game's own lights, goes.
            for (int i = game * 4; i < slots * 4; i++) colours[i] = 0f;
            float strength = tuned("c_lavaLight", 1f), things = tuned("c_thingLight", 1f);
            if (slots - game <= 0 && slots <= HD_RESERVE) return;

            // What could shine: lava's patches and Doom's glowing things, eight numbers each (across, up,
            // along, red, green, blue, reach in tiles, distance from the eye).
            Vector3 eye = centreOf(renderer.camera);
            float t = GlRenderer.time;
            int used = 0;
            if (strength > 0f) {
                for (int p = 0; p < lavaPatches.size && used + 8 <= lightChoices.length; p += 4) {
                    float x = lavaPatches.get(p), up = lavaPatches.get(p + 1), y = lavaPatches.get(p + 2), tiles = lavaPatches.get(p + 3);
                    float d = eye.dst(x, up, y);
                    if (d >= LAVA_REACH) continue;
                    // Pulses slowly as the cracks in the lava do (water.frag), each patch in its own time.
                    float seed = x * 3.7f + y * 5.3f;
                    float pulse = 1f + 0.12f * (float) Math.sin(t * 1.24f + seed) + 0.06f * (float) Math.sin(t * 2.71f + seed * 1.7f);
                    float bright = strength * Math.min(1.2f, 0.55f + 0.08f * tiles) * pulse;
                    lightChoices[used] = x;
                    lightChoices[used + 1] = up;
                    lightChoices[used + 2] = y;
                    lightChoices[used + 3] = 1.0f * bright;
                    lightChoices[used + 4] = 0.42f * bright;
                    lightChoices[used + 5] = 0.12f * bright;
                    lightChoices[used + 6] = 2.4f + 0.3f * tiles;
                    lightChoices[used + 7] = d;
                    used += 8;
                }
            }
            int lava = used / 8;
            if (things > 0f) {
                int before = used;
                used = doomFlames.lights(lightChoices, used, eye, LAVA_REACH, t);
                for (int c = before; c < used; c += 8) {
                    for (int k = 3; k < 6; k++) lightChoices[c + k] *= things;
                }
            }
            if (used == 0) return;

            // The game fills the slots with its own moving lights first. A level with many of them (Doom
            // Delver's flickering rooms) could leave none for these: the game's furthest give way, so that at
            // least HD_RESERVE are left, the nearest of the game's kept and the rest moved up behind them.
            boolean trimmed = false;
            int wantRoom = Math.min(HD_RESERVE, used / 8);
            if (slots - game < wantRoom) {
                int keep = slots - wantRoom;
                Integer[] order = new Integer[game];
                final float[] far = new float[game];
                for (int i = 0; i < game; i++) {
                    order[i] = i;
                    far[i] = places[i * 3] * places[i * 3] + places[i * 3 + 1] * places[i * 3 + 1] + places[i * 3 + 2] * places[i * 3 + 2];
                }
                java.util.Arrays.sort(order, (a, b) -> Float.compare(far[a], far[b]));
                float[] keptAt = new float[keep * 3], keptColour = new float[keep * 4];
                for (int k = 0; k < keep; k++) {
                    System.arraycopy(places, order[k] * 3, keptAt, k * 3, 3);
                    System.arraycopy(colours, order[k] * 4, keptColour, k * 4, 4);
                }
                System.arraycopy(keptAt, 0, places, 0, keep * 3);
                System.arraycopy(keptColour, 0, colours, 0, keep * 4);
                for (int i = keep * 4; i < slots * 4; i++) colours[i] = 0f;
                game = keep;
                trimmed = true;
            }
            int room = Math.min(slots - game, LIGHT_PICKS);
            if (room <= 0) return;

            // The nearest, and how far off the first one left out is, so that those near the end of the
            // list fade as they go instead of going out at a stroke.
            int picked = 0;
            float cutoff = LAVA_REACH;
            for (int pick = 0; pick <= room; pick++) {
                int best = -1;
                float bestDistance = LAVA_REACH;
                for (int c = 0; c < used; c += 8) {
                    boolean taken = false;
                    for (int k = 0; k < picked; k++) taken |= lavaPicked[k] == c;
                    if (taken || lightChoices[c + 7] >= bestDistance) continue;
                    bestDistance = lightChoices[c + 7];
                    best = c;
                }
                if (best < 0) break;
                if (pick == room) cutoff = bestDistance;
                else lavaPicked[picked++] = best;
            }
            for (int k = 0; k < picked; k++) {
                int c = lavaPicked[k], slot = game + k;
                float fade = Math.max(0f, Math.min((cutoff - lightChoices[c + 7]) / 3f, 1f));
                lavaWork.set(lightChoices[c], lightChoices[c + 1], lightChoices[c + 2]).mul(renderer.camera.combined);
                places[slot * 3] = lavaWork.x;
                places[slot * 3 + 1] = lavaWork.y;
                places[slot * 3 + 2] = lavaWork.z;
                colours[slot * 4] = lightChoices[c + 3] * fade;
                colours[slot * 4 + 1] = lightChoices[c + 4] * fade;
                colours[slot * 4 + 2] = lightChoices[c + 5] * fade;
                colours[slot * 4 + 3] = lightChoices[c + 6] * 0.3333f;   // as the game gives a light's range
            }
            if (picked > 0) {
                GlRenderer.usedLights = trimmed ? game + picked : Math.max(GlRenderer.usedLights, game + picked);
                if (!lavaAnnounced && lava > 0) {
                    lavaAnnounced = true;
                    System.out.println("[Delver HD] lava gives light (" + lavaPatches.size / 4 + " patches in this level)");
                }
            }
        } catch (Throwable problem) {
            lavaFailed = true;
            System.out.println("[Delver HD] lava gives no light of its own: " + problem);
        }
    }

    /** Finds a level's lava and gathers it into patches of up to three tiles by three. */
    private void findLava(Level level) {
        lavaLevel = level;
        lavaAge = 0;
        lavaPatches.clear();
        if (level == null) return;
        for (int by = 0; by < level.height; by += 3) {
            for (int bx = 0; bx < level.width; bx += 3) {
                float sumX = 0f, sumY = 0f, sumUp = 0f;
                int count = 0;
                for (int y = by; y < Math.min(by + 3, level.height); y++) {
                    for (int x = bx; x < Math.min(bx + 3, level.width); x++) {
                        Tile tile = level.getTileOrNull(x, y);
                        if (!isLava(tile)) continue;
                        sumX += x + 0.5f;
                        sumY += y + 0.5f;
                        sumUp += tile.floorHeight;
                        count++;
                    }
                }
                if (count == 0) continue;
                // A little above the surface, so the floor round it is lit as well as the walls.
                lavaPatches.add(sumX / count);
                lavaPatches.add(sumUp / count + 0.35f);
                lavaPatches.add(sumY / count);
                lavaPatches.add(count);
            }
        }
    }

    // ---- Falls -------------------------------------------------------------------------------------

    /** Every fall in the level, where it lands: across, up, along, and 1 for water or 2 for lava. */
    private final com.badlogic.gdx.utils.FloatArray falls = new com.badlogic.gdx.utils.FloatArray();
    private static final int FALLS = 8;
    private final float[] fallAt = new float[FALLS * 4];
    /**
     * For each fall in the level, the face it pours down: the middle of the face across and along, 1 if
     * the face looks along x and 0 if along z, and the height of its top (its foot is in falls).
     */
    private final com.badlogic.gdx.utils.FloatArray fallFaces = new com.badlogic.gdx.utils.FloatArray();
    private final float[] fallFace = new float[FALLS * 4];
    /** For each fall in the level, the light half-way down it: red, green, blue, and nothing. */
    private final com.badlogic.gdx.utils.FloatArray fallLights = new com.badlogic.gdx.utils.FloatArray();
    private final float[] fallLight = new float[FALLS * 3];
    private final com.badlogic.gdx.graphics.Color fallColour = new com.badlogic.gdx.graphics.Color();
    private final float[] spraySeen = new float[FALLS * 4];
    private final float[] sprayLight = new float[FALLS * 3];
    private int fallCount, fallsAge;
    /** The falls further off than those: the middle of the face across and along, its top and its foot. */
    private static final int FAR_FALLS = 24;
    private final float[] fallFar = new float[FAR_FALLS * 4];
    private final float[] fallFarOff = new float[FAR_FALLS];
    private int fallFarCount;
    /** The depth of waterfalls (c_fallDepth) the falls were found with: it says how far out their water lands. */
    private float fallsDepth = -1f;
    private Level fallsLevel;
    private boolean fallsAnnounced;

    /**
     * Where the nearest falls land, for the water shader (the pool under a fall churns) and the HD
     * filter (spray). A fall is where a pool of water or lava stands higher than a tile beside it, and
     * the game draws it spilling down the face between them.
     */
    private void shareFalls() {
        GlRenderer renderer = GameManager.renderer;
        if (renderer == null || renderer.camera == null) return;
        Level level = renderer.loadedLevel;
        float depth = fallDepth();
        if (level != fallsLevel || depth != fallsDepth || ++fallsAge > 600) {
            fallsDepth = depth;
            findFalls(level);
        }
        Vector3 eye = centreOf(renderer.camera);
        fallCount = 0;
        for (int pick = 0; pick < FALLS; pick++) {
            int best = -1;
            float bestDistance = 14f;
            for (int p = 0; p < falls.size; p += 4) {
                boolean taken = false;
                for (int k = 0; k < fallCount; k++) {
                    taken |= fallAt[k * 4] == falls.get(p) && fallAt[k * 4 + 1] == falls.get(p + 1) && fallAt[k * 4 + 2] == falls.get(p + 2);
                }
                if (taken) continue;
                float d = eye.dst(falls.get(p), falls.get(p + 1), falls.get(p + 2));
                if (d < bestDistance) {
                    bestDistance = d;
                    best = p;
                }
            }
            if (best < 0) break;
            for (int c = 0; c < 4; c++) fallAt[fallCount * 4 + c] = falls.get(best + c);
            for (int c = 0; c < 4; c++) fallFace[fallCount * 4 + c] = fallFaces.get(best + c);
            for (int c = 0; c < 3; c++) fallLight[fallCount * 3 + c] = fallLights.get(best + c);
            fallCount++;
        }
        // The next nearest, so that each of them knows its lip too: without it a fall starts again at every tile down.
        fallFarCount = 0;
        for (int p = 0; fallCount == FALLS && p < falls.size; p += 4) {
            boolean taken = false;
            for (int k = 0; k < fallCount; k++) {
                taken |= fallAt[k * 4] == falls.get(p) && fallAt[k * 4 + 1] == falls.get(p + 1) && fallAt[k * 4 + 2] == falls.get(p + 2);
            }
            if (taken) continue;
            float d = eye.dst(falls.get(p), falls.get(p + 1), falls.get(p + 2));
            int at = fallFarCount < FAR_FALLS ? fallFarCount++ : FAR_FALLS;
            if (at == FAR_FALLS && d >= fallFarOff[--at]) continue;
            for (; at > 0 && fallFarOff[at - 1] > d; at--) {
                fallFarOff[at] = fallFarOff[at - 1];
                System.arraycopy(fallFar, (at - 1) * 4, fallFar, at * 4, 4);
            }
            fallFarOff[at] = d;
            fallFar[at * 4] = fallFaces.get(p);
            fallFar[at * 4 + 1] = fallFaces.get(p + 1);
            fallFar[at * 4 + 2] = fallFaces.get(p + 3);
            fallFar[at * 4 + 3] = falls.get(p + 1);
        }
        if (fallCount > 0 && !fallsAnnounced) {
            fallsAnnounced = true;
            System.out.println("[Delver HD] falls churn the water below them (" + falls.size / 4 + " in this level)");
        }
    }

    // ---- Ripples where things move in water -------------------------------------------------------

    private static final int RIPPLES = 16;
    /** The newest ripples: across, up, along, and when each started (on rippleClock). */
    private final float[] rippleAt = new float[RIPPLES * 4];
    private final float[] rippleSize = new float[RIPPLES];
    private int rippleNext, rippleCount;
    private final long rippleStart = System.nanoTime();
    /** For each thing in water: where it last made a ripple, when, and whether it was in water. */
    private final java.util.Map<com.interrupt.dungeoneer.entities.Entity, float[]> wading =
            new java.util.IdentityHashMap<com.interrupt.dungeoneer.entities.Entity, float[]>();
    private Level ripplesLevel;
    private boolean ripplesAnnounced;

    private float rippleClock() {
        if (!Float.isNaN(still)) return still % 1000f;
        return ((System.nanoTime() - rippleStart) / 1e9f) % 1000f;
    }

    /**
     * Watches everything that can be in water (you, monsters, items, things thrown) and makes a ripple
     * where something goes in, a smaller one each time it moves a little way through the water, and a
     * faint one now and then while it stands in it. The water shader spreads each into rings.
     */
    private void trackRipples() {
        GlRenderer renderer = GameManager.renderer;
        if (renderer == null || renderer.camera == null) return;
        Level level = renderer.loadedLevel;
        if (level != ripplesLevel) {
            ripplesLevel = level;
            wading.clear();
            rippleCount = 0;
        }
        if (level == null) return;
        float now = rippleClock();
        Vector3 eye = centreOf(renderer.camera);
        com.interrupt.dungeoneer.game.Game game = GameManager.getGame();
        if (game != null && game.player != null) watchWading(level, game.player, now, eye);
        if (level.entities != null) {
            for (int i = 0; i < level.entities.size; i++) watchWading(level, level.entities.get(i), now, eye);
        }
        // Forget what has gone, now and then.
        if (wading.size() > 256) wading.clear();
    }

    private void watchWading(Level level, com.interrupt.dungeoneer.entities.Entity thing, float now, Vector3 eye) {
        if (thing == null || !thing.isActive) return;
        if (thing instanceof com.interrupt.dungeoneer.entities.Particle) return;
        Tile tile = level.getTileOrNull((int) Math.floor(thing.x), (int) Math.floor(thing.y));
        boolean in = tile != null && tile.data != null && tile.data.isWater && !isLava(tile)
                && (thing.inwater || thing.z < tile.floorHeight + 0.65f);
        float[] last = wading.get(thing);
        if (!in) {
            if (last != null) last[3] = 0f;
            return;
        }
        if (eye.dst(thing.x, tile.floorHeight, thing.y) > 14f) return;
        float surface = tile.floorHeight + 0.05f;
        if (last == null) {
            last = new float[] {thing.x, thing.y, now, 0f};
            wading.put(thing, last);
        }
        float moved = (float) Math.hypot(thing.x - last[0], thing.y - last[1]);
        float size;
        if (last[3] == 0f) size = 1f;                     // just gone in
        else if (moved > 0.22f) size = 0.55f;             // wading
        else if (now - last[2] > 1.6f || now < last[2]) size = 0.2f;   // standing in it
        else return;
        last[0] = thing.x;
        last[1] = thing.y;
        last[2] = now;
        last[3] = 1f;
        addRipple(thing.x, surface, thing.y, now, size);
    }

    private final java.util.Random dripDice = new java.util.Random();
    private final float[] dripAt = new float[3];
    private float nextDrip;
    private boolean dripsAnnounced;

    /**
     * Water under a roof is dripped on: now and then a drop falls somewhere on a pool near you and rings
     * it, as things moving in the water do. Only something to look at; nothing in the level changes.
     */
    private void drip() {
        float amount = tuned("c_drips", 1f);
        GlRenderer renderer = GameManager.renderer;
        if (amount <= 0f || renderer == null || renderer.camera == null || renderer.loadedLevel != ripplesLevel) return;
        float now = rippleClock();
        if (now < nextDrip && nextDrip - now < 30f) return;   // the clock starts again now and then
        nextDrip = now + (0.4f + dripDice.nextFloat() * 1.8f) / Math.min(amount, 4f);
        if (!tileFields.roofedWater(dripDice, centreOf(renderer.camera), 9f, dripAt)) return;
        addRipple(dripAt[0], dripAt[2] + 0.05f, dripAt[1], now, 0.14f + dripDice.nextFloat() * 0.14f);
        if (!dripsAnnounced) {
            dripsAnnounced = true;
            System.out.println("[Delver HD] drips ring the water under roofs");
        }
    }

    private void addRipple(float x, float up, float y, float now, float size) {
        int slot = rippleNext;
        rippleNext = (rippleNext + 1) % RIPPLES;
        rippleCount = Math.min(rippleCount + 1, RIPPLES);
        rippleAt[slot * 4] = x;
        rippleAt[slot * 4 + 1] = up;
        rippleAt[slot * 4 + 2] = y;
        rippleAt[slot * 4 + 3] = now;
        rippleSize[slot] = size;
        if (!ripplesAnnounced) {
            ripplesAnnounced = true;
            System.out.println("[Delver HD] things moving in water make ripples");
        }
    }

    // ---- Ice and frost --------------------------------------------------------------------------------

    /** The Cold area's sheet of textures, and its cells that are ice. */
    private static final String COLD_SHEET = "cold";
    private static final int[] ICE_CELLS = {12, 14, 15};
    private static final int ICE_SIZE = 64;
    private com.badlogic.gdx.graphics.Texture iceMap;
    private Pixmap icePixels;
    private int iceX = Integer.MIN_VALUE, iceY, iceAge;
    private Level iceLevel;
    private boolean iceAny, iceFailed, iceAnnounced;

    /**
     * A map of the tiles round the eye for the HD filter, one texel a tile: red where the floor is ice,
     * green in cold places (where frost grows on the walls). The game has no ice of its own; it is the
     * ice in the Cold area's textures. Made again as the eye moves on, and now and then.
     */
    private void shareIce(ShaderProgram shader, Vector3 eye) {
        if (iceFailed || !shader.hasUniform("u_iceOrigin")) return;
        try {
            Level level = GameManager.renderer.loadedLevel;
            int x = (int) Math.floor(eye.x) - ICE_SIZE / 2, y = (int) Math.floor(eye.z) - ICE_SIZE / 2;
            if (level != iceLevel || ++iceAge > 120 || Math.abs(x - iceX) > 12 || Math.abs(y - iceY) > 12) {
                iceLevel = level;
                iceAge = 0;
                iceX = x;
                iceY = y;
                // On the map's own unit, not over whatever the game has bound on unit 0 (see shareGrid).
                Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0 + ICE_UNIT);
                try {
                    makeIceMap(level);
                } finally {
                    Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0);
                }
            }
            if (!iceAny || iceMap == null) {
                shader.setUniformf("u_iceOrigin", 0f, 0f, 0f);
                return;
            }
            iceMap.bind(ICE_UNIT);
            Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0);
            shader.setUniformi("u_iceMap", ICE_UNIT);
            shader.setUniformf("u_iceOrigin", (float) iceX, (float) iceY, 1f);
        } catch (Throwable problem) {
            iceFailed = true;
            System.out.println("[Delver HD] no ice or frost: " + problem);
        }
    }

    /** For each tile data that ice had, its slippery copy. */
    private final java.util.Map<com.interrupt.dungeoneer.tiles.TileData, com.interrupt.dungeoneer.tiles.TileData> slippery =
            new java.util.IdentityHashMap<com.interrupt.dungeoneer.tiles.TileData, com.interrupt.dungeoneer.tiles.TileData>();
    private Level slipLevel;
    private int slipAge;
    private float slipWas = -1f;
    private boolean slipFailed, slipAnnounced;

    /**
     * Ice to slide on. The game moves the player by the friction of the floor's tile data (less grip
     * keeps you sliding and turns you more slowly), but none of its tiles is given less than full grip,
     * ice included. Each ice tile of the level (as the ice map finds them) is given its own copy of its
     * tile data, with less friction; other tiles that shared that data keep it. Only the player feels
     * friction in Delver. Tile data isn't saved with a game, so saves are untouched.
     */
    private void makeIceSlippery() {
        if (slipFailed) return;
        try {
            GlRenderer renderer = GameManager.renderer;
            Level level = renderer == null ? null : renderer.loadedLevel;
            float slide = Math.max(0f, Math.min(1f, tuned("c_slide", 0.8f)));
            float grip = 1f - 0.88f * slide;
            if (slide != slipWas) {
                slipWas = slide;
                for (com.interrupt.dungeoneer.tiles.TileData copy : slippery.values()) copy.friction = grip;
            }
            if (level == null || (level == slipLevel && ++slipAge < 120)) return;
            slipLevel = level;
            slipAge = 0;
            String usual = level.genTheme != null && level.genTheme.defaultTextureAtlas != null
                    ? level.genTheme.defaultTextureAtlas : com.interrupt.dungeoneer.gfx.TextureAtlas.cachedRepeatingAtlases.firstKey();
            int count = 0;
            for (int y = 0; y < level.height; y++) {
                for (int x = 0; x < level.width; x++) {
                    Tile tile = level.getTileOrNull(x, y);
                    if (tile == null || tile.blockMotion || tile.data == null) continue;
                    String floor = tile.floorTexAtlas != null ? tile.floorTexAtlas : usual;
                    boolean isIce = false;
                    if (COLD_SHEET.equals(floor)) for (int cell : ICE_CELLS) isIce |= tile.floorTex == cell;
                    if (!isIce || tile.data.isWater) continue;
                    if (!slippery.containsValue(tile.data)) {
                        com.interrupt.dungeoneer.tiles.TileData copy = slippery.get(tile.data);
                        if (copy == null) {
                            copy = (com.interrupt.dungeoneer.tiles.TileData) com.interrupt.dungeoneer.serializers.KryoSerializer.copyObject(tile.data);
                            copy.friction = grip;
                            slippery.put(tile.data, copy);
                        }
                        tile.data = copy;
                    }
                    count++;
                }
            }
            if (count > 0 && !slipAnnounced) {
                slipAnnounced = true;
                System.out.println("[Delver HD] ice is slippery (" + count + " tiles of it in this level, grip " + grip + ")");
            }
        } catch (Throwable problem) {
            slipFailed = true;
            System.out.println("[Delver HD] ice keeps its grip: " + problem);
        }
    }

    // ---- The level's tiles, for shadows ------------------------------------------------------------

    private static final int GRID_SIZE = 64;
    /** Parts of a tile each way in the map, so that models (columns, arches) can stand in it too. */
    private static final int GRID_SUB = 4;
    private static final int GRID_CELLS = GRID_SIZE * GRID_SUB;
    private final float[] gridFloor = new float[GRID_CELLS * GRID_CELLS], gridCeiling = new float[GRID_CELLS * GRID_CELLS];
    private final float[] modelLow = new float[GRID_CELLS * GRID_CELLS], modelHigh = new float[GRID_CELLS * GRID_CELLS];
    private final float[] tileFloor = new float[GRID_CELLS * GRID_CELLS], tileCeiling = new float[GRID_CELLS * GRID_CELLS];
    private java.lang.reflect.Field meshPlacing;
    private com.badlogic.gdx.graphics.Texture gridMap;
    private Pixmap gridPixels;
    private int gridX = Integer.MIN_VALUE, gridY, gridAge;
    private Level gridLevel;
    private boolean gridFailed, gridAnnounced;

    /**
     * The tiles round the eye for the HD filter, one texel a tile: how low its floor goes (red and green,
     * as a 16-bit number) and how high its ceiling goes (blue and alpha), or a solid wall. With it the
     * filter can follow the line from a surface to a torch across the level itself, tile by tile, and
     * find the walls, floors and ceilings in the way wherever they are, on screen or not: shadows that
     * depend only on where things are, not on where they are seen from. Made again as the eye moves on,
     * and now and then (doors open, floors move).
     */
    private void shareGrid(ShaderProgram shader, Vector3 eye) {
        if (gridFailed || !shader.hasUniform("u_gridOrigin")) return;
        try {
            Level level = GameManager.renderer.loadedLevel;
            // With the level's shadows off the water still needs its heights, to tell a fall from a small step in a
            // pool and to find where its banks turn, and nothing else of it: a quarter says so.
            boolean off = tuned("c_gridShadows", 1f) <= 0f;
            if (level == null || off && !shader.hasUniform("u_waterSpeed") && !shader.hasUniform("u_edgesOn")) {
                shader.setUniformf("u_gridOrigin", 0f, 0f, 0f);
                return;
            }
            int x = (int) Math.floor(eye.x) - GRID_SIZE / 2, y = (int) Math.floor(eye.z) - GRID_SIZE / 2;
            if (level != gridLevel || ++gridAge > 60 || Math.abs(x - gridX) > 8 || Math.abs(y - gridY) > 8) {
                gridLevel = level;
                gridAge = 0;
                gridX = x;
                gridY = y;
                // Made on the grid's own texture unit: making or filling a texture binds it where the active
                // unit is, and the water is set up with its own texture already bound on unit 0, which the
                // game counts as still there (filled on unit 0, the water flashed each time it was made).
                Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0 + GRID_UNIT);
                try {
                    makeGridMap(level);
                } finally {
                    Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0);
                }
            }
            gridMap.bind(GRID_UNIT);
            Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0);
            shader.setUniformi("u_gridMap", GRID_UNIT);
            shader.setUniformf("u_gridOrigin", (float) gridX, (float) gridY, off ? 0.25f : 1f);
        } catch (Throwable problem) {
            gridFailed = true;
            System.out.println("[Delver HD] shadows come from the screen alone: " + problem);
        }
    }

    /** A height as two bytes: 1/512 of a tile apart, from 64 tiles down to 64 up. */
    private static int gridHeight(float h) {
        return Math.max(0, Math.min(65535, Math.round((h + 64f) * 512f)));
    }

    private void makeGridMap(Level level) {
        if (gridPixels == null) {
            gridPixels = new Pixmap(GRID_CELLS, GRID_CELLS, Pixmap.Format.RGBA8888);
            gridPixels.setBlending(Pixmap.Blending.None);
        }
        int open = 0;
        for (int j = 0; j < GRID_SIZE; j++) {
            for (int i = 0; i < GRID_SIZE; i++) {
                Tile tile = level.getTileOrNull(gridX + i, gridY + j);
                float low, high;
                if (tile == null || tile.renderSolid) {
                    low = 63f;   // nothing passes: the floor above the ceiling
                    high = -63f;
                } else {
                    // How low the floor goes and how high the ceiling: light passing over a slope or under a
                    // sloped ceiling is let by where any part of it would be.
                    low = tile.getMinFloorHeight();
                    if (tile.data != null && tile.data.isWater) low -= 0.4f;
                    if (tile.data != null && tile.data.darkenFloor) low -= 30f;
                    high = tile.ceilHeight + Math.max(Math.max(tile.ceilSlopeNE, tile.ceilSlopeNW), Math.max(tile.ceilSlopeSE, tile.ceilSlopeSW));
                    open++;
                }
                for (int b = 0; b < GRID_SUB; b++) {
                    for (int a = 0; a < GRID_SUB; a++) {
                        int at = (j * GRID_SUB + b) * GRID_CELLS + i * GRID_SUB + a;
                        gridFloor[at] = low;
                        gridCeiling[at] = high;
                    }
                }
            }
        }
        int models = tuned("c_gridModels", 1f) > 0.5f ? addModels(level) : 0;
        for (int c = 0; c < GRID_CELLS * GRID_CELLS; c++) {
            int floor = gridHeight(gridFloor[c]), ceiling = gridHeight(gridCeiling[c]);
            gridPixels.drawPixel(c % GRID_CELLS, c / GRID_CELLS, (floor >> 8) << 24 | (floor & 255) << 16 | (ceiling >> 8) << 8 | (ceiling & 255));
        }
        if (gridMap == null) {
            gridMap = new com.badlogic.gdx.graphics.Texture(gridPixels);
            gridMap.setFilter(com.badlogic.gdx.graphics.Texture.TextureFilter.Nearest, com.badlogic.gdx.graphics.Texture.TextureFilter.Nearest);
            gridMap.setWrap(com.badlogic.gdx.graphics.Texture.TextureWrap.ClampToEdge, com.badlogic.gdx.graphics.Texture.TextureWrap.ClampToEdge);
        } else {
            gridMap.draw(gridPixels, 0, 0);
        }
        if (!gridAnnounced) {
            gridAnnounced = true;
            System.out.println("[Delver HD] torch shadows follow the level's tiles (" + open + " open tiles round the eye, " + models + " models)");
        }
    }

    /**
     * The level's fixed models (columns, arches, beams) put into the map: each is sampled where it stands,
     * and in each part of a tile where some of it is, what stands on the floor raises the floor to its top,
     * and what hangs from the ceiling (an arch over a way through) lowers the ceiling to its underside.
     * Thin things along a wall (trims, ledges) are left out: the map can't hold a ledge with room above it,
     * and would shade the wall above. Returns how many models were put in.
     */
    private int addModels(Level level) {
        System.arraycopy(gridFloor, 0, tileFloor, 0, gridFloor.length);
        System.arraycopy(gridCeiling, 0, tileCeiling, 0, gridCeiling.length);
        java.util.Arrays.fill(modelLow, Float.MAX_VALUE);
        java.util.Arrays.fill(modelHigh, -Float.MAX_VALUE);
        int count = 0;
        com.badlogic.gdx.utils.Array<?>[] lists = {level.static_entities, level.entities, level.non_collidable_entities};
        for (com.badlogic.gdx.utils.Array<?> list : lists) {
            if (list == null) continue;
            for (int i = 0; i < list.size; i++) {
                com.interrupt.dungeoneer.entities.Entity e = (com.interrupt.dungeoneer.entities.Entity) list.get(i);
                if (!(e instanceof com.interrupt.dungeoneer.entities.Model) || e instanceof com.interrupt.dungeoneer.entities.Door) continue;
                if (!(e.drawable instanceof com.interrupt.dungeoneer.gfx.drawables.DrawableMesh) || !e.isActive) continue;
                if (e.x < gridX - 2 || e.y < gridY - 2 || e.x > gridX + GRID_SIZE + 2 || e.y > gridY + GRID_SIZE + 2) continue;
                if (sampleModel(e, (com.interrupt.dungeoneer.gfx.drawables.DrawableMesh) e.drawable)) count++;
            }
        }
        for (int c = 0; c < GRID_CELLS * GRID_CELLS; c++) {
            float lo = modelLow[c], hi = modelHigh[c];
            if (lo > hi) continue;
            float floor = gridFloor[c], ceiling = gridCeiling[c];
            if (floor > ceiling) continue;   // already a wall
            // Right against a wall, models are what is set on it (an arch round a doorway, a trim, the pillar a
            // torch hangs on): the map is too coarse to keep the wall's face open past them, and light running
            // along the wall would be cut off. They are left to the shadows worked out from the screen.
            if (againstWall(c % GRID_CELLS, c / GRID_CELLS)) continue;
            boolean standing = lo <= floor + 0.15f, hanging = hi >= ceiling - 0.15f;
            if (standing && hanging) {
                gridFloor[c] = 63f;          // floor to ceiling: as good as a wall
                gridCeiling[c] = -63f;
            } else if (standing) {
                gridFloor[c] = Math.max(floor, hi);
            } else if (hanging) {
                gridCeiling[c] = Math.min(ceiling, lo);
            } else if (hi - lo > 0.4f) {
                // Thick, and touching neither: closer to the ceiling it hangs, else it stands.
                if (ceiling - hi < lo - floor) gridCeiling[c] = Math.min(ceiling, lo);
                else gridFloor[c] = Math.max(floor, hi);
            }
        }
        clearRoundLights(level);
        return count;
    }

    /**
     * A torch hangs on a model (a pillar, the back of a niche) and is set a little into it, which the map,
     * a quarter of a tile fine, can't show: the torch would be inside solid stone and light none of the
     * level. Round each of the level's lights its own parts of tiles are given back what the tiles alone
     * had, so its light leaves the way it does in the game, by the open side; the niche's walls still stand.
     */
    private void clearRoundLights(Level level) {
        if (levelLights.size == 0) {
            collectLights(level.entities);
            collectLights(level.non_collidable_entities);
            collectLights(level.static_entities);
        }
        float reach = 0.3f;
        for (int n = 0; n < levelLights.size; n++) {
            Light light = levelLights.get(n);
            int i0 = (int) Math.floor((light.x - reach - gridX) * GRID_SUB), i1 = (int) Math.floor((light.x + reach - gridX) * GRID_SUB);
            int j0 = (int) Math.floor((light.y - reach - gridY) * GRID_SUB), j1 = (int) Math.floor((light.y + reach - gridY) * GRID_SUB);
            for (int j = Math.max(j0, 0); j <= Math.min(j1, GRID_CELLS - 1); j++) {
                for (int i = Math.max(i0, 0); i <= Math.min(i1, GRID_CELLS - 1); i++) {
                    float cx = gridX + (i + 0.5f) / GRID_SUB - light.x, cz = gridY + (j + 0.5f) / GRID_SUB - light.y;
                    if (cx * cx + cz * cz > reach * reach) continue;
                    int c = j * GRID_CELLS + i;
                    gridFloor[c] = tileFloor[c];
                    gridCeiling[c] = tileCeiling[c];
                }
            }
        }
    }

    /** Whether a part of a tile is beside a solid wall's part (in the tiles alone). */
    private boolean againstWall(int i, int j) {
        for (int dj = -1; dj <= 1; dj++) {
            for (int di = -1; di <= 1; di++) {
                int x = i + di, y = j + dj;
                if (x < 0 || y < 0 || x >= GRID_CELLS || y >= GRID_CELLS) continue;
                int c = y * GRID_CELLS + x;
                if (tileFloor[c] > tileCeiling[c]) return true;
            }
        }
        return false;
    }

    private final Vector3 cornerA = new Vector3(), cornerB = new Vector3(), cornerC = new Vector3();

    /** Marks, in the parts of tiles a model's triangles cover, how low and how high the model reaches there. */
    private final java.util.Map<com.badlogic.gdx.graphics.Mesh, Object[]> meshCopies = new java.util.WeakHashMap<com.badlogic.gdx.graphics.Mesh, Object[]>();

    private boolean sampleModel(com.interrupt.dungeoneer.entities.Entity e, com.interrupt.dungeoneer.gfx.drawables.DrawableMesh drawable) {
        if (drawable.meshFile == null || drawable.meshFile.startsWith("hd-")) return false;
        try {
            com.badlogic.gdx.graphics.Mesh mesh = com.interrupt.dungeoneer.Art.loadObjMesh(drawable.meshFile);
            if (mesh == null) return false;
            drawable.update(e);
            if (meshPlacing == null) {
                meshPlacing = com.interrupt.dungeoneer.gfx.drawables.DrawableMesh.class.getDeclaredField("modelView");
                meshPlacing.setAccessible(true);
            }
            com.badlogic.gdx.math.Matrix4 place = (com.badlogic.gdx.math.Matrix4) meshPlacing.get(drawable);
            if (place == null) return false;
            int stride = mesh.getVertexSize() / 4;
            com.badlogic.gdx.graphics.VertexAttribute position = mesh.getVertexAttribute(com.badlogic.gdx.graphics.VertexAttributes.Usage.Position);
            if (position == null) return false;
            int offset = position.offset / 4;
            // A model's corners don't change: copied out of it once, and kept (the map is remade every second).
            Object[] copied = meshCopies.get(mesh);
            if (copied == null) {
                float[] all = new float[mesh.getNumVertices() * stride];
                mesh.getVertices(all);
                short[] order = null;
                if (mesh.getNumIndices() > 0) {
                    order = new short[mesh.getNumIndices()];
                    mesh.getIndices(order);
                }
                meshCopies.put(mesh, copied = new Object[] {all, order});
            }
            float[] vertices = (float[]) copied[0];
            short[] indices = (short[]) copied[1];
            int corners = indices != null ? indices.length : mesh.getNumVertices();
            for (int t = 0; t + 2 < corners; t += 3) {
                corner(cornerA, vertices, indices != null ? indices[t] & 0xFFFF : t, stride, offset, place);
                corner(cornerB, vertices, indices != null ? indices[t + 1] & 0xFFFF : t + 1, stride, offset, place);
                corner(cornerC, vertices, indices != null ? indices[t + 2] & 0xFFFF : t + 2, stride, offset, place);
                sampleTriangle(cornerA, cornerB, cornerC);
            }
            return true;
        } catch (Throwable cannot) {
            return false;
        }
    }

    private static void corner(Vector3 out, float[] vertices, int index, int stride, int offset, com.badlogic.gdx.math.Matrix4 place) {
        int at = index * stride + offset;
        out.set(vertices[at], vertices[at + 1], vertices[at + 2]).mul(place);
    }

    /** A triangle (in the game's 3D terms: across, height, along) sampled into the map, its face and its edges. */
    private void sampleTriangle(Vector3 a, Vector3 b, Vector3 c) {
        // Its face: at the middle of each part of a tile it covers, seen from above.
        float minX = Math.min(a.x, Math.min(b.x, c.x)), maxX = Math.max(a.x, Math.max(b.x, c.x));
        float minZ = Math.min(a.z, Math.min(b.z, c.z)), maxZ = Math.max(a.z, Math.max(b.z, c.z));
        float area = (b.x - a.x) * (c.z - a.z) - (c.x - a.x) * (b.z - a.z);
        if (Math.abs(area) > 0.0001f) {
            int i0 = (int) Math.floor((minX - gridX) * GRID_SUB), i1 = (int) Math.floor((maxX - gridX) * GRID_SUB);
            int j0 = (int) Math.floor((minZ - gridY) * GRID_SUB), j1 = (int) Math.floor((maxZ - gridY) * GRID_SUB);
            for (int j = Math.max(j0, 0); j <= Math.min(j1, GRID_CELLS - 1); j++) {
                for (int i = Math.max(i0, 0); i <= Math.min(i1, GRID_CELLS - 1); i++) {
                    float px = gridX + (i + 0.5f) / GRID_SUB, pz = gridY + (j + 0.5f) / GRID_SUB;
                    float u = ((b.x - px) * (c.z - pz) - (c.x - px) * (b.z - pz)) / area;
                    float v = ((c.x - px) * (a.z - pz) - (a.x - px) * (c.z - pz)) / area;
                    float w = 1f - u - v;
                    if (u < 0f || v < 0f || w < 0f) continue;
                    mark(i, j, u * a.y + v * b.y + w * c.y);
                }
            }
        }
        // Upright faces are left out: seen from above they are only lines, and marking every part of a tile a
        // line touches would make each model a part of a tile fatter all round, closing gaps light goes by.
        // A model's top and underside give its shape.
    }

    private void edge(Vector3 a, Vector3 b) {
        float length = (float) Math.hypot(b.x - a.x, b.z - a.z);
        int steps = Math.max(1, (int) Math.ceil(length * GRID_SUB * 2f));
        for (int k = 0; k <= steps; k++) {
            float t = (float) k / steps;
            int i = (int) Math.floor((a.x + (b.x - a.x) * t - gridX) * GRID_SUB);
            int j = (int) Math.floor((a.z + (b.z - a.z) * t - gridY) * GRID_SUB);
            if (i < 0 || j < 0 || i >= GRID_CELLS || j >= GRID_CELLS) continue;
            mark(i, j, a.y + (b.y - a.y) * t);
        }
    }

    private void mark(int i, int j, float height) {
        int at = j * GRID_CELLS + i;
        if (height < modelLow[at]) modelLow[at] = height;
        if (height > modelHigh[at]) modelHigh[at] = height;
    }

    private void makeIceMap(Level level) {
        if (icePixels == null) {
            icePixels = new Pixmap(ICE_SIZE, ICE_SIZE, Pixmap.Format.RGBA8888);
            icePixels.setBlending(Pixmap.Blending.None);
        }
        icePixels.setColor(0f, 0f, 0f, 1f);
        icePixels.fill();
        iceAny = false;
        if (level == null) return;
        String usual = level.genTheme != null && level.genTheme.defaultTextureAtlas != null
                ? level.genTheme.defaultTextureAtlas : com.interrupt.dungeoneer.gfx.TextureAtlas.cachedRepeatingAtlases.firstKey();
        int ice = 0;
        for (int j = 0; j < ICE_SIZE; j++) {
            for (int i = 0; i < ICE_SIZE; i++) {
                Tile tile = level.getTileOrNull(iceX + i, iceY + j);
                if (tile == null || tile.blockMotion) continue;
                String floor = tile.floorTexAtlas != null ? tile.floorTexAtlas : usual;
                String walls = tile.wallTexAtlas != null ? tile.wallTexAtlas : usual;
                boolean cold = COLD_SHEET.equals(floor) || COLD_SHEET.equals(walls);
                boolean isIce = false;
                if (COLD_SHEET.equals(floor)) for (int cell : ICE_CELLS) isIce |= tile.floorTex == cell;
                if (!cold && !isIce) continue;
                // Blue: the floor's height, from 2 tiles down to 4 up, for frost gathering at the foot of walls.
                int floorHeight = Math.max(0, Math.min(255, Math.round((tile.floorHeight + 2f) / 6f * 255f)));
                icePixels.drawPixel(i, j, (isIce ? 0xFF000000 : 0) | (cold ? 0x00FF0000 : 0) | floorHeight << 8 | 0xFF);
                iceAny = true;
                if (isIce) ice++;
            }
        }
        if (!iceAny) return;
        if (iceMap == null) {
            iceMap = new com.badlogic.gdx.graphics.Texture(icePixels);
            iceMap.setFilter(com.badlogic.gdx.graphics.Texture.TextureFilter.Nearest, com.badlogic.gdx.graphics.Texture.TextureFilter.Nearest);
        } else {
            iceMap.draw(icePixels, 0, 0);
        }
        if (!iceAnnounced) {
            iceAnnounced = true;
            System.out.println("[Delver HD] ice and frost in this place (" + ice + " tiles of ice near by)");
        }
    }

    /** How far waterfalls are thrown clear of their rock (c_fallDepth); 0 with falls left as the game draws them. */
    private float fallDepth() {
        return tuned("water.frag", "c_falls", 1f) > 0f ? tuned("water.frag", "c_fallDepth", 1f) : 0f;
    }

    private void findFalls(Level level) {
        fallsLevel = level;
        fallsAge = 0;
        falls.clear();
        fallFaces.clear();
        fallLights.clear();
        if (level == null) return;
        for (int y = 0; y < level.height; y++) {
            for (int x = 0; x < level.width; x++) {
                Tile tile = level.getTileOrNull(x, y);
                if (tile == null || tile.blockMotion || tile.data == null) continue;
                boolean lava = isLava(tile);
                if (!lava && !tile.data.isWater) continue;
                for (int way = 0; way < 4; way++) {
                    int dx = way == 0 ? 1 : way == 1 ? -1 : 0, dy = way == 2 ? 1 : way == 3 ? -1 : 0;
                    Tile below = level.getTileOrNull(x + dx, y + dy);
                    if (below == null || below.blockMotion || below.floorHeight > tile.floorHeight - 0.15f) continue;
                    // At the foot of the face, a little out from it: where it lands. Water that is a sheet of
                    // its own (FallSheets) is thrown further out the further it drops. With its kind (1 water,
                    // 2 lava) go, for water, marks in twentieths: one where the end of the fall its measure
                    // along the lip is least at is free, two where the other is, and four if it can be a sheet.
                    float out = 0.15f, kind = lava ? 2f : 1f;
                    if (!lava) {
                        if (fallsDepth > 0f && FallSheets.plain(tile)) {
                            out = FallSheets.throwOf(FallSheets.dropOf(tile, below), fallsDepth);
                            kind += 0.2f;
                        }
                        if (!FallSheets.joined(level, x, y, dx, dy, -1)) kind += 0.05f;
                        if (!FallSheets.joined(level, x, y, dx, dy, 1)) kind += 0.1f;
                    }
                    falls.add(x + 0.5f + dx * (0.5f + out));
                    falls.add(below.floorHeight);
                    falls.add(y + 0.5f + dy * (0.5f + out));
                    falls.add(kind);
                    fallFaces.add(x + 0.5f + dx * 0.5f);
                    fallFaces.add(y + 0.5f + dy * 0.5f);
                    fallFaces.add(dx != 0 ? 1f : 0f);
                    fallFaces.add(tile.floorHeight);
                    fallColour.set(0f, 0f, 0f, 1f);
                    level.getLightColorAt(x + 0.5f + dx * 0.55f, y + 0.5f + dy * 0.55f, (tile.floorHeight + below.floorHeight) / 2f, null, fallColour);
                    fallLights.add(fallColour.r);
                    fallLights.add(fallColour.g);
                    fallLights.add(fallColour.b);
                    fallLights.add(0f);
                }
            }
        }
    }

    // ---- How lava flows ------------------------------------------------------------------------------

    private static final int LAVA_SIZE = 64;
    private com.badlogic.gdx.graphics.Texture lavaMap;
    private Pixmap lavaPixels;
    private Level flowLevel;
    private int lavaX, lavaY, flowAge;
    private boolean lavaAny, lavaMapFailed, lavaMapAnnounced;

    /**
     * Hands the water shader a map of the lava round the eye, one pixel to a tile: which way the lava on
     * each tile flows (red and green, across and along), how hot it runs (blue: hottest where a fall lands,
     * cooling the further it spreads from there) and how far it is from the lip it flows over (alpha, a
     * sixteenth of a tile to a step; full where it flows to none). What is not lava has neither red nor green.
     * The shader reads the four tiles round a place one by one and blends them itself.
     */
    private void shareLava(ShaderProgram shader) {
        if (lavaMapFailed || !shader.hasUniform("u_lavaOrigin")) return;
        try {
            Level level = GameManager.renderer.loadedLevel;
            Vector3 eye = centreOf(GameManager.renderer.camera);
            int x = (int) Math.floor(eye.x) - LAVA_SIZE / 2, y = (int) Math.floor(eye.z) - LAVA_SIZE / 2;
            if (level != flowLevel || ++flowAge > 240 || Math.abs(x - lavaX) > 12 || Math.abs(y - lavaY) > 12) {
                flowLevel = level;
                flowAge = 0;
                lavaX = x;
                lavaY = y;
                // Made on the map's own texture unit: this runs as the water is drawn, and the water's
                // picture is bound on unit 0. Making or filling a texture binds it where the active unit is.
                Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0 + LAVA_UNIT);
                try {
                    makeLavaMap(level);
                } finally {
                    Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0);
                }
            }
            if (!lavaAny || lavaMap == null) {
                shader.setUniformf("u_lavaOrigin", 0f, 0f, 0f);
                return;
            }
            lavaMap.bind(LAVA_UNIT);
            Gdx.gl20.glActiveTexture(com.badlogic.gdx.graphics.GL20.GL_TEXTURE0);
            shader.setUniformi("u_lavaMap", LAVA_UNIT);
            shader.setUniformf("u_lavaOrigin", (float) lavaX, (float) lavaY, 1f);
        } catch (Throwable problem) {
            lavaMapFailed = true;
            System.out.println("[Delver HD] lava doesn't follow the level: " + problem);
        }
    }

    private void makeLavaMap(Level level) {
        int n = LAVA_SIZE;
        boolean[] lava = new boolean[n * n];
        float[] floor = new float[n * n];
        int[] toLip = new int[n * n], toLanding = new int[n * n];
        float[] wayX = new float[n * n], wayY = new float[n * n];
        java.util.Arrays.fill(toLip, Integer.MAX_VALUE);
        java.util.Arrays.fill(toLanding, Integer.MAX_VALUE);
        int[] queue = new int[n * n];
        int head = 0, tail = 0;
        int count = 0;
        lavaAny = false;
        if (level != null) {
            for (int j = 0; j < n; j++) {
                for (int i = 0; i < n; i++) {
                    Tile tile = level.getTileOrNull(lavaX + i, lavaY + j);
                    if (!isLava(tile)) continue;
                    lava[j * n + i] = true;
                    floor[j * n + i] = tile.floorHeight;
                    count++;
                }
            }
            // Lips: lava beside a drop. They flow over it.
            for (int j = 0; j < n; j++) {
                for (int i = 0; i < n; i++) {
                    int c = j * n + i;
                    if (!lava[c]) continue;
                    for (int way = 0; way < 4; way++) {
                        int dx = way == 0 ? 1 : way == 1 ? -1 : 0, dy = way == 2 ? 1 : way == 3 ? -1 : 0;
                        Tile below = level.getTileOrNull(lavaX + i + dx, lavaY + j + dy);
                        if (below == null || below.blockMotion || below.floorHeight > floor[c] - 0.15f) continue;
                        if (toLip[c] != 0) queue[tail++] = c;
                        toLip[c] = 0;
                        wayX[c] += dx;
                        wayY[c] += dy;
                    }
                }
            }
            // Out from the lips through the lava at the same level: how far each tile is from one.
            while (head < tail) {
                int c = queue[head++];
                int i = c % n, j = c / n;
                for (int way = 0; way < 4; way++) {
                    int a = i + (way == 0 ? 1 : way == 1 ? -1 : 0), b = j + (way == 2 ? 1 : way == 3 ? -1 : 0);
                    if (a < 0 || b < 0 || a >= n || b >= n) continue;
                    int d = b * n + a;
                    if (!lava[d] || toLip[d] != Integer.MAX_VALUE || Math.abs(floor[d] - floor[c]) > 0.1f) continue;
                    toLip[d] = toLip[c] + 1;
                    queue[tail++] = d;
                }
            }
            // Each tile flows towards its neighbours nearer a lip.
            for (int c = 0; c < n * n; c++) {
                if (!lava[c] || toLip[c] == 0 || toLip[c] == Integer.MAX_VALUE) continue;
                int i = c % n, j = c / n;
                for (int way = 0; way < 4; way++) {
                    int dx = way == 0 ? 1 : way == 1 ? -1 : 0, dy = way == 2 ? 1 : way == 3 ? -1 : 0;
                    int a = i + dx, b = j + dy;
                    if (a < 0 || b < 0 || a >= n || b >= n) continue;
                    int d = b * n + a;
                    if (lava[d] && toLip[d] < toLip[c] && Math.abs(floor[d] - floor[c]) <= 0.1f) {
                        wayX[c] += dx;
                        wayY[c] += dy;
                    }
                }
            }
            // Where falls land: lava with lava above it beside it. Out from there: how far it has spread.
            head = 0;
            tail = 0;
            for (int j = 0; j < n; j++) {
                for (int i = 0; i < n; i++) {
                    int c = j * n + i;
                    if (!lava[c]) continue;
                    for (int way = 0; way < 4; way++) {
                        int a = i + (way == 0 ? 1 : way == 1 ? -1 : 0), b = j + (way == 2 ? 1 : way == 3 ? -1 : 0);
                        if (a < 0 || b < 0 || a >= n || b >= n) continue;
                        int d = b * n + a;
                        if (lava[d] && floor[d] > floor[c] + 0.15f && toLanding[c] != 0) {
                            toLanding[c] = 0;
                            queue[tail++] = c;
                        }
                    }
                }
            }
            while (head < tail) {
                int c = queue[head++];
                int i = c % n, j = c / n;
                for (int way = 0; way < 4; way++) {
                    int a = i + (way == 0 ? 1 : way == 1 ? -1 : 0), b = j + (way == 2 ? 1 : way == 3 ? -1 : 0);
                    if (a < 0 || b < 0 || a >= n || b >= n) continue;
                    int d = b * n + a;
                    if (!lava[d] || toLanding[d] != Integer.MAX_VALUE || Math.abs(floor[d] - floor[c]) > 0.1f) continue;
                    toLanding[d] = toLanding[c] + 1;
                    queue[tail++] = d;
                }
            }
        }
        lavaAny = count > 0;
        if (!lavaAny) return;   // no lava near by: the shader is told there is no map
        if (lavaPixels == null) {
            lavaPixels = new Pixmap(n, n, Pixmap.Format.RGBA8888);
            lavaPixels.setBlending(Pixmap.Blending.None);
        }
        // What is not lava has no red or green at all, as no lava has (its way is a length of 1 or none, never
        // -1 both ways): the shader reads the four tiles round a place one by one, and by this leaves out those
        // that are not lava, so the distance to a lip runs on evenly to the lip's very edge and to the wall at the
        // top of a run.
        int[] colour = new int[n * n];
        java.util.Arrays.fill(colour, 255);
        for (int c = 0; c < n * n; c++) {
            if (!lava[c]) continue;
            float wx = wayX[c], wy = wayY[c];
            float length = (float) Math.sqrt(wx * wx + wy * wy);
            if (length > 0f) { wx /= length; wy /= length; }
            int r = Math.round((wx * 0.5f + 0.5f) * 255f), g = Math.round((wy * 0.5f + 0.5f) * 255f);
            int heat = toLanding[c] == Integer.MAX_VALUE ? 0 : Math.round((float) Math.exp(-toLanding[c] / 2.5) * 255f);
            int lip = toLip[c] == Integer.MAX_VALUE ? 255 : Math.min(toLip[c] * 16, 254);
            colour[c] = r << 24 | g << 16 | heat << 8 | lip;
        }
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) lavaPixels.drawPixel(i, j, colour[j * n + i]);
        String dump = System.getenv("HDDELVER_LAVAMAP");
        if (dump != null) {
            StringBuilder text = new StringBuilder("origin " + lavaX + " " + lavaY + "\n");
            for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
                int v = colour[j * n + i];
                if (!lava[j * n + i]) continue;
                text.append(lavaX + i).append(',').append(lavaY + j).append(" lava")
                    .append(" way ").append(((v >>> 24) & 0xFF)).append(',').append(((v >>> 16) & 0xFF))
                    .append(" heat ").append((v >>> 8) & 0xFF).append(" lip ").append(v & 0xFF).append('\n');
            }
            try { java.nio.file.Files.write(java.nio.file.Paths.get(dump), text.toString().getBytes("UTF-8")); } catch (Exception ignored) { }
        }
        if (lavaMap == null) {
            lavaMap = new com.badlogic.gdx.graphics.Texture(lavaPixels);
            lavaMap.setFilter(com.badlogic.gdx.graphics.Texture.TextureFilter.Linear, com.badlogic.gdx.graphics.Texture.TextureFilter.Linear);
            lavaMap.setWrap(com.badlogic.gdx.graphics.Texture.TextureWrap.ClampToEdge, com.badlogic.gdx.graphics.Texture.TextureWrap.ClampToEdge);
        } else {
            lavaMap.draw(lavaPixels, 0, 0);
        }
        if (lavaAny && !lavaMapAnnounced) {
            lavaMapAnnounced = true;
            System.out.println("[Delver HD] lava flows to its lips (" + count + " tiles of lava near by)");
        }
    }

    private static boolean isLava(Tile tile) {
        if (tile == null || tile.blockMotion || tile.data == null) return false;
        return tile.data.isLava || (tile.data.isWater && tile.data.hurts > 0
                && tile.data.damageType == com.interrupt.dungeoneer.entities.items.Weapon.DamageType.FIRE);
    }

    // ---- The level's fixed lights ------------------------------------------------------------------

    /** How many fixed lights the shaders are told about; the same number is written in main.frag. */
    private static final int FIXED = 8;
    /** Beyond this many tiles from the eye a fixed light is not passed on. */
    private static final float FIXED_REACH = 14f;

    private final float[] fixedAt = new float[FIXED * 3];
    private final float[] fixedColour = new float[FIXED * 4];
    /** How many of fixedAt are in use: the level's chosen lights, then Doom's lit things. */
    private int fixedCount;
    private final float[] fixedGlows = new float[8 * 64];
    private final com.badlogic.gdx.utils.Array<Light> levelLights = new com.badlogic.gdx.utils.Array<Light>();
    private final com.badlogic.gdx.utils.Array<Light> chosen = new com.badlogic.gdx.utils.Array<Light>();
    private Level lightsLevel;
    private int lightsAge;
    private boolean lightsAnnounced;
    private final boolean fixedOff = "0".equals(System.getenv("HDDELVER_FIXED"));

    /**
     * The game bakes a level's torches and lamps into the colour of each corner, which says how bright a
     * place is but not where the light comes from. This tells the shaders where the nearest ones are, so
     * relief and shine can follow them; the brightness itself stays the game's.
     */
    private void shareFixedLights() {
        GlRenderer renderer = GameManager.renderer;
        if (renderer == null || renderer.camera == null) return;
        Level level = renderer.loadedLevel;
        if (level != lightsLevel || ++lightsAge > 90) {
            lightsLevel = level;
            lightsAge = 0;
            levelLights.clear();
            flames.clear();
            if (level != null) {
                collectLights(level.entities);
                collectLights(level.non_collidable_entities);
                collectLights(level.static_entities);
            }
        }

        // The nearest few to the eye. The furthest of them fade out before they would be dropped, so
        // nothing changes at a stroke as you walk.
        Vector3 eye = centreOf(renderer.camera);
        chosen.clear();
        float cutoff = FIXED_REACH;
        if (!fixedOff) {
            for (int pick = 0; pick <= FIXED; pick++) {
                Light best = null;
                float bestDistance = FIXED_REACH;
                for (int i = 0; i < levelLights.size; i++) {
                    Light light = levelLights.get(i);
                    if (!light.isActive || !light.on || chosen.contains(light, true)) continue;
                    float distance = eye.dst(light.x, light.z, light.y);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = light;
                    }
                }
                if (best == null) break;
                if (pick == FIXED) cutoff = bestDistance;   // the first one left out
                else chosen.add(best);
            }
        }
        for (int i = 0; i < chosen.size; i++) {
            Light light = chosen.get(i);
            float fade = Math.min((cutoff - eye.dst(light.x, light.z, light.y)) / 3f, 1f);
            com.badlogic.gdx.graphics.Color colour = light.getColor();
            // The level's axes as the shaders see them: across, up, along.
            fixedAt[i * 3] = light.x;
            fixedAt[i * 3 + 1] = light.z;
            fixedAt[i * 3 + 2] = light.y;
            // A flame's light wavers in step with the glowing ring the game draws round it, which swells and
            // shrinks by the game's own noise. Only what the mod adds to the light wavers; the level's own
            // baked light under it is steady.
            if (light instanceof com.interrupt.dungeoneer.entities.Torch) {
                fade *= 1f + tuned("c_flicker", 0.18f) * 2f * haloBeat(light);
            }
            fixedColour[i * 4] = colour.r * fade;
            fixedColour[i * 4 + 1] = colour.g * fade;
            fixedColour[i * 4 + 2] = colour.b * fade;
            fixedColour[i * 4 + 3] = Math.max(light.range, 0.5f);
        }
        fixedCount = chosen.size;
        // Doom's lamps, torches and barrels that Delver HD lights itself (as moving lights, taking Doom Delver's
        // over): pictures and walls follow them too, so a monster by a lamp is lit from its side and shadowed
        // by it, as by a torch. Nearest first: one nearer than the furthest of the level's takes its place.
        if (!fixedOff) {
            int found = doomFlames.lights(fixedGlows, 0, eye, FIXED_REACH, GlRenderer.time) / 8;
            boolean[] taken = new boolean[found];
            while (true) {
                int best = -1;
                for (int k = 0; k < found; k++) {
                    if (!taken[k] && (best < 0 || fixedGlows[k * 8 + 7] < fixedGlows[best * 8 + 7])) best = k;
                }
                if (best < 0) break;
                taken[best] = true;
                int i;
                if (fixedCount < FIXED) {
                    i = fixedCount++;
                } else {
                    int furthest = -1;
                    float far = fixedGlows[best * 8 + 7];
                    for (int k = 0; k < FIXED; k++) {
                        float d = eye.dst(fixedAt[k * 3], fixedAt[k * 3 + 1], fixedAt[k * 3 + 2]);
                        if (d > far) {
                            far = d;
                            furthest = k;
                        }
                    }
                    if (furthest < 0) break;
                    i = furthest;
                }
                int g = best * 8;
                float fade = Math.min((FIXED_REACH - fixedGlows[g + 7]) / 3f, 1f);
                fixedAt[i * 3] = fixedGlows[g];
                fixedAt[i * 3 + 1] = fixedGlows[g + 1];
                fixedAt[i * 3 + 2] = fixedGlows[g + 2];
                fixedColour[i * 4] = fixedGlows[g + 3] * fade;
                fixedColour[i * 4 + 1] = fixedGlows[g + 4] * fade;
                fixedColour[i * 4 + 2] = fixedGlows[g + 5] * fade;
                fixedColour[i * 4 + 3] = Math.max(fixedGlows[g + 6], 0.5f);
            }
        }
        tellFixedLights(GlRenderer.smoothLighting);
        tellFixedLights(GlRenderer.smoothLightingTransparent);
        // Monsters, items and the like are drawn with the shader the game keeps under this name.
        ShaderInfo sprites = ShaderManager.getShaderManager().getCompiledShader("sprite");
        if (sprites != null) {
            watchSprites(sprites);
            tellFixedLights(sprites.shader);
        }
        // Enemies have copies of that and of the models' shader to themselves (see FigureLooks), once any are drawn.
        ShaderInfo flatEnemies = FigureLooks.inUse(FigureLooks.FLAT), solidEnemies = FigureLooks.inUse(FigureLooks.SOLID);
        if (flatEnemies != null) {
            watchSprites(flatEnemies);
            tellFixedLights(flatEnemies.shader);
        }
        if (solidEnemies != null) tellFixedLights(solidEnemies.shader);
        // Puffs of fog over water, which fade where they meet the room as smoke does (fog.frag).
        ShaderInfo fog = ShaderManager.getShaderManager().getCompiledShader("fog");
        if (fog != null) watchSprites(fog);
        // Torches, fires and Doom's lamps: Doom's are left still (see sprite-fullbrite.frag).
        ShaderInfo bright = ShaderManager.getShaderManager().getCompiledShader("sprite-fullbrite");
        if (bright != null) tellStillSheets(bright.shader);
        if (!lightsAnnounced && fixedCount > 0) {
            lightsAnnounced = true;
            System.out.println("[Delver HD] relief and shine follow the level's fixed lights (" + levelLights.size + " in this level)");
        }
    }

    /** The same noise, made the same way, as the game swells a light's halo with (GlRenderer.addHaloForEntity). */
    private static final com.noise.PerlinNoise HALO_NOISE = new com.noise.PerlinNoise(1, 1.0, 2.0, 1.0, 1);

    /**
     * How far a light's halo is swollen (above 0) or shrunk (below) just now, about -1 to 1: the game scales
     * the ring by 1 + 0.4 times this. 0 for a light whose halo the game leaves still.
     */
    static float haloBeat(Light light) {
        if (!light.animateHalo) return 0f;
        return (float) HALO_NOISE.getHeight(light.x + light.hashCode() * 0.1F, GlRenderer.time * 2.5F);
    }

    /**
     * The id a level gives a light that only fills: light with no source of its own, as Doom Delver's
     * stand-ins for Doom's sector brightness are. The game bakes it in as any light; here it is left out of
     * the few nearest lights that shadows, relief and shine come from, which are kept for lights that come
     * from somewhere (lamps, light panels, torches).
     */
    static final String FILL_ID = "hd-fill";

    private void collectLights(com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.entities.Entity> entities) {
        if (entities == null) return;
        for (int i = 0; i < entities.size; i++) {
            com.interrupt.dungeoneer.entities.Entity entity = entities.get(i);
            // Doom Delver's lights for lamps and lava that Delver HD lights in its own way are not followed either.
            if (entity instanceof Light && !((Light) entity).invertLight && !FILL_ID.equals(entity.id)
                    && !doomFlames.silenced((Light) entity)) levelLights.add((Light) entity);
            if (entity instanceof com.interrupt.dungeoneer.entities.Torch || entity instanceof com.interrupt.dungeoneer.entities.Fire) flames.add(entity);
        }
    }

    /** Doom Delver's sheets, which the full-bright pictures' shader leaves still: as many as it takes. */
    private final float[] stillSheets = new float[8 * 3];

    private void tellStillSheets(ShaderProgram shader) {
        if (shader == null || !shader.isCompiled() || !shader.hasUniform("u_stillCount")) return;
        int count = DoomFlames.stillSheets(stillSheets);
        WorldProgram.beginQuietly(shader);
        shader.setUniformf("u_stillCount", (float) count);
        if (count > 0) shader.setUniform3fv("u_stillSheets", stillSheets, 0, stillSheets.length);
        shader.end();
    }

    private void tellFixedLights(ShaderProgram shader) {
        if (shader == null || !shader.isCompiled() || !shader.hasUniform("u_FixedCount")) return;
        WorldProgram.beginQuietly(shader);
        shader.setUniformf("u_FixedCount", (float) fixedCount);
        if (fixedCount > 0) {
            shader.setUniform3fv("u_FixedAt", fixedAt, 0, FIXED * 3);
            shader.setUniform4fv("u_FixedColour", fixedColour, 0, FIXED * 4);
        }
        shader.end();
    }

    private boolean filterHookFailed;
    private final Vector3 prevEye = new Vector3();
    private final Matrix3 prevToView = new Matrix3();
    private boolean viewKept;

    /**
     * How far away the thing in the middle of the view is, eased so that a glance past a pillar doesn't
     * snap the focus. The depth of one pixel is read back from the canvas every few frames.
     */
    /**
     * Whether the filter can focus: it has the depth of the picture. Where the eye is focused is worked out by
     * the filter itself, from the depth in the middle of the view; reading it back here made the game wait
     * for the card to finish each frame (about 8 ms a frame, measured).
     */
    private float focusOn(PerspectiveCamera camera) {
        if ("0".equals(System.getenv("HDDELVER_FOCUS"))) return 0f;
        try {
            Object canvas = canvasField == null ? null : canvasField.get(GameManager.renderer);
            return canvas instanceof DepthCanvas ? 1f : 0f;
        } catch (Throwable unreadable) {
            return 0f;
        }
    }

    private final ColourHistory colourHistory = new ColourHistory();
    private final Vector3 colourEye = new Vector3();
    private Level colourLevel;
    private boolean colourAnnounced;

    /**
     * Smooth edges from frame to frame (c_taa): the filter's colour pass, run now, before the game draws
     * the filter, and the next frame drawn a fraction of a pixel aside. Needs the depth canvas (to find
     * where each pixel was last frame) and a driver that can place the viewport between pixels. Forgotten
     * on a new level and a jump of the eye.
     */
    private void keepColour(ShaderProgram shader) {
        if (!shader.hasUniform("u_colourOn")) return;
        boolean wanted = tuned("c_taa", 1f) > 0.5f && filterView > 0.5f && DepthCanvas.CAN_JITTER && !colourHistory.failed();
        try {
            Object canvas = canvasField == null ? null : canvasField.get(GameManager.renderer);
            if (!wanted || !(canvas instanceof DepthCanvas)) {
                if (!colourAnnounced && tuned("c_taa", 1f) > 0.5f) {
                    colourAnnounced = true;
                    System.out.println("[Delver HD] edges not smoothed from frame to frame: OpenGL 4.1 " + DepthCanvas.CAN_JITTER
                            + ", failed " + colourHistory.failed() + ", canvas " + (canvas == null ? null : canvas.getClass().getSimpleName()));
                }
                colourHistory.forget();
                return;
            }
            PerspectiveCamera camera = GameManager.renderer.camera;
            Level level = GameManager.renderer.loadedLevel;
            if (level != colourLevel || colourEye.dst2(camera.position) > 1.5f * 1.5f) colourHistory.forget();
            colourLevel = level;
            colourEye.set(camera.position);
            colourHistory.run(shader, ((DepthCanvas) canvas).getColorBufferTexture());
        } catch (Throwable problem) {
            colourHistory.forget();
            System.out.println("[Delver HD] edges aren't smoothed from frame to frame: " + problem);
        }
    }

    private final ShadeHistory shadeHistory = new ShadeHistory();
    private final HalfLight halfLight = new HalfLight();
    private final Vector3 shadeEye = new Vector3();
    private Level shadeLevel;
    private float shadeFrame;
    private boolean shadeAnnounced;

    /**
     * Shade and shadows kept from frame to frame (c_temporal): the filter's shading pass, run now, before
     * the game draws the filter. Forgotten on a new level, a jump of the eye (a teleport, a fall through
     * a trapdoor) and when it is switched back on.
     */
    private void keepShade(ShaderProgram shader) {
        if (!shader.hasUniform("u_pass") || !shader.hasUniform("u_shadeOn")) {
            if (!shadeAnnounced) {
                shadeAnnounced = true;
                System.out.println("[Delver HD] the filter can't keep shade (u_pass " + shader.hasUniform("u_pass") + ", u_shadeOn " + shader.hasUniform("u_shadeOn") + ")");
            }
            return;
        }
        boolean wanted = tuned("c_temporal", 1f) > 0.5f && filterView > 0.5f && !shadeHistory.failed();
        try {
            Object canvas = canvasField == null ? null : canvasField.get(GameManager.renderer);
            if (!wanted || !(canvas instanceof DepthCanvas)) {
                if (!shadeAnnounced) {
                    shadeAnnounced = true;
                    System.out.println("[Delver HD] shade not kept: c_temporal " + tuned("c_temporal", 1f) + ", view " + filterView
                            + ", failed " + shadeHistory.failed() + ", canvas " + (canvas == null ? null : canvas.getClass().getSimpleName()));
                }
                shader.setUniformf("u_shadeOn", 0f);
                if (shader.hasUniform("u_jitter")) shader.setUniformf("u_jitter", 0f, 0f);
                shadeHistory.forget();
                return;
            }
            PerspectiveCamera camera = GameManager.renderer.camera;
            Level level = GameManager.renderer.loadedLevel;
            if (level != shadeLevel || shadeEye.dst2(camera.position) > 1.5f * 1.5f) shadeHistory.forget();
            shadeLevel = level;
            shadeEye.set(camera.position);
            DepthCanvas ours = (DepthCanvas) canvas;
            shadeFrame = (shadeFrame + 1f) % 4096f;
            shadeHistory.run(shader, ours.getColorBufferTexture(), Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), shadeFrame);
        } catch (Throwable problem) {
            shader.setUniformf("u_shadeOn", 0f);
            System.out.println("[Delver HD] shade isn't kept from frame to frame: " + problem);
        }
    }

    /**
     * Haze, mist and the light passed on between surfaces, worked out at half size (HalfLight) before the
     * filter proper runs, when c_halfLight asks for it and the picture has its depth (DepthCanvas).
     */
    private void keepLight(ShaderProgram shader) {
        if (!shader.hasUniform("u_lightOn")) return;
        try {
            Object canvas = canvasField == null ? null : canvasField.get(GameManager.renderer);
            if (tuned("c_halfLight", 1f) < 0.5f || filterView < 0.5f || halfLight.failed() || !(canvas instanceof DepthCanvas)) {
                HalfLight.off(shader);
                return;
            }
            halfLight.run(shader, ((DepthCanvas) canvas).getColorBufferTexture(), Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        } catch (Throwable problem) {
            HalfLight.off(shader);
            System.out.println("[Delver HD] soft light isn't worked out at half size: " + problem);
        }
    }

    private static final Vector3 centre = new Vector3();
    private static Class<?> farClass;
    private static java.lang.reflect.Field farOn, farX, farHeight, farY;
    private static boolean farUnread;

    /**
     * The middle of what the camera shows: what is "near" is measured from here (which torches, flames,
     * figures and sources of heat are told to the filter, and where the maps of tiles round the view are
     * centred). For the game's own camera that is the eye. Delver 2D's camera (delver2d.TopCamera) looks
     * down from twenty to fifty tiles off, further than any of those reaches, and at times says its place
     * is the eye's and at times the player's: for that one it is the place it looks at, which it keeps in
     * fx (across), fh (height) and fy (along) while its view is on. Anything unreadable, and it is the
     * camera's place as ever. Where things are seen from is still camera.position.
     */
    static Vector3 centreOf(PerspectiveCamera camera) {
        Class<?> type = camera.getClass();
        if (type == PerspectiveCamera.class || farUnread || !"delver2d.TopCamera".equals(type.getName())) return camera.position;
        try {
            if (type != farClass) {
                farOn = type.getDeclaredField("active");
                farX = type.getDeclaredField("fx");
                farHeight = type.getDeclaredField("fh");
                farY = type.getDeclaredField("fy");
                farOn.setAccessible(true);
                farX.setAccessible(true);
                farHeight.setAccessible(true);
                farY.setAccessible(true);
                farClass = type;
                System.out.println("[Delver HD] Delver 2D's view from above: near things are counted from what it looks at");
            }
            if (!farOn.getBoolean(camera)) return camera.position;
            float x = farX.getFloat(camera), height = farHeight.getFloat(camera), y = farY.getFloat(camera);
            if (Float.isNaN(x) || Float.isNaN(height) || Float.isNaN(y) || Float.isInfinite(x) || Float.isInfinite(height) || Float.isInfinite(y)) return camera.position;
            return centre.set(x, height, y);
        } catch (Throwable unreadable) {
            farUnread = true;
            System.out.println("[Delver HD] Delver 2D's camera could not be read, near things are counted from the eye: " + unreadable);
            return camera.position;
        }
    }

    /** Whether the eye is far from what it shows (see centreOf), with a long lens: the filter's margins are sized to that. */
    static boolean farOff(PerspectiveCamera camera) {
        Vector3 middle = centreOf(camera);
        return middle != camera.position && middle.dst2(camera.position) > 8f * 8f;
    }

    private static final Vector3 trueUp = new Vector3();

    /**
     * Which way is up for the eye. Not the camera's own up: for a swing of the hand or a shake the game
     * tips the view by turning the camera's direction alone, and draws with an up squared to that. Taken
     * as it stands, the eye's across, up and away would not be square, every point seen would be placed a
     * little wrong in the level, and shade and shadow would slide over the walls for as long as the swing
     * lasts.
     */
    static Vector3 upOf(PerspectiveCamera camera) {
        return trueUp.set(camera.direction).crs(camera.up).crs(camera.direction).nor();
    }

    /** Remembers this frame's view, for streaking the next one as the view turns. */
    private void keepView(PerspectiveCamera camera) {
        prevEye.set(camera.position);
        float[] v = prevToView.val;
        v[0] = across.x; v[1] = upOf(camera).x; v[2] = camera.direction.x;
        v[3] = across.y; v[4] = upOf(camera).y; v[5] = camera.direction.y;
        v[6] = across.z; v[7] = upOf(camera).z; v[8] = camera.direction.z;
        viewKept = true;
    }
    /** Things that burn in the level, and each frame the nearest sources of heat as the eye sees them. */
    private final com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.entities.Entity> flames =
            new com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.entities.Entity>();
    private static final int HEAT = 8;
    private final float[] heatPlace = new float[HEAT * 4];   // in the level: across, up, along, and how wide
    private final float[] heatRange = new float[HEAT];
    private final float[] heatSeen = new float[HEAT * 4];
    private int heatCount, heatAge;

    /** Keeps the nearest few flames and lava tiles: where the air shimmers. */
    private void findHeat(Level level, Vector3 eye) {
        if (heatAge++ % 15 != 0) return;
        heatCount = 0;
        if (level == null || "0".equals(System.getenv("HDDELVER_SHIMMER"))) return;
        for (int i = 0; i < flames.size; i++) {
            com.interrupt.dungeoneer.entities.Entity flame = flames.get(i);
            if (!flame.isActive) continue;
            boolean torch = flame instanceof Light;
            if (torch && !((Light) flame).on) continue;
            heat(eye, flame.x, flame.z + (torch ? 0.2f : 0.1f), flame.y, torch ? 0.14f : 0.3f);
        }
        int centreX = (int) Math.floor(eye.x), centreY = (int) Math.floor(eye.z);
        for (int dy = -7; dy <= 7; dy++) {
            for (int dx = -7; dx <= 7; dx++) {
                Tile tile = level.getTileOrNull(centreX + dx, centreY + dy);
                if (isLava(tile)) heat(eye, centreX + dx + 0.5f, tile.floorHeight, centreY + dy + 0.5f, 0.55f);
            }
        }
    }

    /** Puts a source of heat among the nearest kept, dropping the furthest when there are too many. */
    private void heat(Vector3 eye, float x, float up, float y, float wide) {
        float range = eye.dst(x, up, y);
        if (range > 12f) return;
        int slot = heatCount;
        if (heatCount == HEAT) {
            slot = 0;
            for (int i = 1; i < HEAT; i++) if (heatRange[i] > heatRange[slot]) slot = i;
            if (heatRange[slot] <= range) return;
        } else {
            heatCount++;
        }
        heatRange[slot] = range;
        heatPlace[slot * 4] = x;
        heatPlace[slot * 4 + 1] = up;
        heatPlace[slot * 4 + 2] = y;
        heatPlace[slot * 4 + 3] = wide;
    }
    private final Matrix3 toWorld = new Matrix3();
    private int filterFailures;
    private final float[] torchSeen = new float[FIXED * 3];
    private final Vector3 seen = new Vector3();
    private final Vector3 across = new Vector3();
    private final boolean torchesOffInFilter = "0".equals(System.getenv("HDDELVER_TORCHFX"));

    private final boolean[] mistSeen = new boolean[169];
    private final int[] mistQueue = new int[169];
    private Level mistLevel;
    private float mistLies;

    /**
     * The height the mist lies at. Mist settles in the lowest place: this is the lowest floor within a
     * few tiles of the eye, not the floor under it, so walking down stairs takes you down into the mist
     * and the mist does not come down with you. It moves there gradually, so it never jumps as the
     * tiles in reach change.
     */
    private float mistFloor(Level level, Vector3 eye) {
        // Only floors that can be walked to from here in steps no higher than a stair count: a lower
        // room behind a wall, or the foot of a drop, is somewhere else and has its own mist.
        int centreX = (int) Math.floor(eye.x), centreY = (int) Math.floor(eye.z);
        final int reach = 6, side = reach * 2 + 1;
        java.util.Arrays.fill(mistSeen, false);
        float lowest = Float.MAX_VALUE;
        int waiting = 0, next = 0;
        Tile start = level.getTileOrNull(centreX, centreY);
        if (start != null && !start.blockMotion) {
            mistSeen[reach * side + reach] = true;
            mistQueue[waiting++] = reach * side + reach;
        }
        while (next < waiting) {
            int cell = mistQueue[next++];
            int dx = cell % side - reach, dy = cell / side - reach;
            Tile tile = level.getTileOrNull(centreX + dx, centreY + dy);
            lowest = Math.min(lowest, tile.floorHeight);
            for (int way = 0; way < 4; way++) {
                int nx = dx + (way == 0 ? 1 : way == 1 ? -1 : 0), ny = dy + (way == 2 ? 1 : way == 3 ? -1 : 0);
                if (nx * nx + ny * ny > reach * reach) continue;
                int there = (ny + reach) * side + nx + reach;
                if (mistSeen[there]) continue;
                Tile beside = level.getTileOrNull(centreX + nx, centreY + ny);
                if (beside == null || beside.blockMotion) continue;
                if (beside.data != null && beside.data.darkenFloor) continue;   // a pit
                if (Math.abs(beside.floorHeight - tile.floorHeight) > 0.55f) continue;
                mistSeen[there] = true;
                mistQueue[waiting++] = there;
            }
        }
        // In the air, or over a pit: as if standing.
        if (lowest == Float.MAX_VALUE) lowest = eye.y - 0.65f;
        // Never so far below the eye that it can't be seen at all.
        lowest = Math.max(lowest, eye.y - 1.6f);
        if (level != mistLevel) {
            mistLevel = level;
            mistLies = lowest;
        } else {
            float step = Math.min(Gdx.graphics.getDeltaTime() * 0.6f, 1f);
            mistLies += (lowest - mistLies) * step;
        }
        return mistLies;
    }

    private static final int FIGURES = 16;
    /** Beyond this many tiles from the eye a figure casts no shadow of its own. */
    private static final float FIGURE_REACH = 9f;
    private final float[] figureAt = new float[FIGURES * 4];
    private final float[] figureTall = new float[FIGURES * 3];
    private final float[] figureDistance = new float[FIGURES];
    private final float[] figureSolid = new float[FIGURES];
    /** Who each kept figure is, for the dev tools. */
    private final com.interrupt.dungeoneer.entities.Entity[] figureWho = new com.interrupt.dungeoneer.entities.Entity[FIGURES];
    private int figureCount;
    /** How near the nearest figure left out was, as ranked: those kept fade out before they reach it. */
    private float figureLeftOut;
    private final Vector3 figureWork = new Vector3();
    private float itemWide;
    private boolean figuresFailed;
    /** How many flames the filter is told of: torches' first (no more than TORCHES), then fires' (a few tongues to each), then puffs of fire. */
    private static final int FLAMES = 32, TORCHES = 16;
    private final float[] flameWorld = new float[FLAMES * 4];
    private final float[] flameSeen = new float[FLAMES * 4];
    private final float[] flameBeat = new float[FLAMES * 2];
    /** Each flame's colour: 0 a fire's, 1 blue, 2 green, 3 purple, 4 teal; and up to 0.4 more as a loose one cools. */
    private final float[] flameKind = new float[FLAMES];

    /** The tops of the nearest solid torches' sticks, as the eye sees them, for the filter's living flames. */
    private void shareFlames(ShaderProgram shader, PerspectiveCamera camera) {
        if (!shader.hasUniform("u_FlameCount")) return;
        java.util.Arrays.fill(flameKind, 0f);
        int count = torchModels.flames(flameWorld, flameBeat, flameKind, TORCHES, centreOf(camera), 14f);
        if (shader.hasUniform("u_StickCount")) shareSticks(shader, camera, count);
        count = fireFlames.flames(flameWorld, flameBeat, flameKind, count, centreOf(camera), camera.position, camera.direction, 14f, GameManager.renderer.loadedLevel);
        count = doomFlames.flames(flameWorld, flameBeat, flameKind, count, centreOf(camera), 14f, GlRenderer.time);
        count = looseFlames.flames(flameWorld, flameBeat, flameKind, count, centreOf(camera), 14f, tuned("c_looseFlames", 1f), torchModels);
        for (int i = 0; i < count; i++) {
            flameWorld[i * 4 + 3] = underCeiling(flameWorld[i * 4], flameWorld[i * 4 + 1], flameWorld[i * 4 + 2], flameWorld[i * 4 + 3]);
            figureWork.set(flameWorld[i * 4], flameWorld[i * 4 + 1], flameWorld[i * 4 + 2]).sub(camera.position);
            flameSeen[i * 4] = figureWork.dot(across);
            flameSeen[i * 4 + 1] = figureWork.dot(upOf(camera));
            flameSeen[i * 4 + 2] = figureWork.dot(camera.direction);
            flameSeen[i * 4 + 3] = flameWorld[i * 4 + 3];
        }
        if (count > 0) {
            shader.setUniform4fv("u_FlameAt", flameSeen, 0, FLAMES * 4);
            // Arrays are known to the shader by their first element's name (u_FlameBeat[0]): no hasUniform for them.
            shader.setUniform2fv("u_FlameBeat", flameBeat, 0, FLAMES * 2);
            shader.setUniform1fv("u_FlameKind", flameKind, 0, FLAMES);
        }
        shader.setUniformf("u_FlameCount", (float) count);
    }

    private final float[] stickFoot = new float[TORCHES * 4], stickUpper = new float[TORCHES * 4], stickLower = new float[TORCHES * 4];

    /** The sticks under the torches' flames (the first so many of them), for water that mirrors one off the screen. */
    private void shareSticks(ShaderProgram shader, PerspectiveCamera camera, int count) {
        shader.setUniformf("u_StickCount", (float) count);
        if (count == 0) return;
        torchModels.sticks(count, stickFoot, stickUpper, stickLower);
        for (int i = 0; i < count; i++) {
            figureWork.set(stickFoot[i * 4], stickFoot[i * 4 + 1], stickFoot[i * 4 + 2]).sub(camera.position);
            stickFoot[i * 4] = figureWork.dot(across);
            stickFoot[i * 4 + 1] = figureWork.dot(upOf(camera));
            stickFoot[i * 4 + 2] = figureWork.dot(camera.direction);
        }
        shader.setUniform4fv("u_StickFoot", stickFoot, 0, TORCHES * 4);
        shader.setUniform4fv("u_StickUpper", stickUpper, 0, TORCHES * 4);
        shader.setUniform4fv("u_StickLower", stickLower, 0, TORCHES * 4);
    }

    /** A flame's size, made less where the ceiling over its foot would cut its top off flat. */
    static float underCeiling(float x, float height, float y, float size) {
        float room = roomAbove(x, height, y);
        // It flickers up to nearly half as tall again. One whose foot is in the ceiling is left as it is.
        return room > 0f ? Math.min(size, Math.max(room / 1.3f, 0.12f)) : size;
    }

    /** How far the ceiling is above a place: less than 0 in it, and without end under the sky or where there is none. */
    static float roomAbove(float x, float height, float y) {
        com.interrupt.dungeoneer.game.Level level = GameManager.renderer.loadedLevel;
        com.interrupt.dungeoneer.tiles.Tile tile = level == null ? null : level.getTileOrNull((int) Math.floor(x), (int) Math.floor(y));
        if (tile == null || tile.blockMotion || tile.skyCeiling()) return Float.POSITIVE_INFINITY;
        return tile.getCeilHeight(x, y) - height;
    }

    private final TorchModels torchModels = new TorchModels();
    private final ProjectileModels projectileModels = new ProjectileModels();
    private final RoundModels roundModels = new RoundModels();
    private final FireFlames fireFlames = new FireFlames();
    private final LooseFlames looseFlames = new LooseFlames();
    private final DoomFlames doomFlames = new DoomFlames();
    {
        roundModels.useDoomNames(doomFlames);
    }
    private final GrassModels grassModels = new GrassModels();
    private final SmokePuffs smokePuffs = new SmokePuffs();
    /** What blows strike, for the chips and bits that fly off it. */
    private final Surfaces surfaces = new Surfaces();
    private final Pieces pieces = new Pieces(surfaces);
    private final FigureLooks figureLooks = new FigureLooks();
    private final MonsterModels monsterModels = new MonsterModels(figureLooks);
    final WallChips wallChips = new WallChips(surfaces);
    /** Waterfalls as sheets of water that fall clear of their rock. */
    final FallSheets fallSheets = new FallSheets();

    {
        pieces.leaveTo = monster -> monsterModels.bursts(monster);
    }

    /** For the dev tools: every solid figure bursts into its blocks (in the test room, where nothing dies). */
    void burstFigures() {
        if (GameManager.renderer != null) monsterModels.burstAll(GameManager.renderer.loadedLevel);
    }

    /** For the dev tools: how many broken-off bits are solid just now. */
    String piecesReport() {
        return pieces.report();
    }
    private final HaloSwitch haloSwitch = new HaloSwitch();
    private final float[] puffWorld = new float[SmokePuffs.PUFFS * 4];
    private final float[] puffSeen = new float[SmokePuffs.PUFFS * 4];
    private final float[] puffColour = new float[SmokePuffs.PUFFS * 4];
    private final float[] puffInfo = new float[SmokePuffs.PUFFS * 2];

    /** The puffs of dust and smoke hidden this frame, as the eye sees them, for the filter to draw. */
    private void sharePuffs(ShaderProgram shader, PerspectiveCamera camera) {
        if (!shader.hasUniform("u_PuffCount")) return;
        int count = tuned("c_puffs", 1f) > 0.5f ? smokePuffs.puffs(puffWorld, puffColour, puffInfo) : 0;
        for (int i = 0; i < count; i++) {
            figureWork.set(puffWorld[i * 4], puffWorld[i * 4 + 1], puffWorld[i * 4 + 2]).sub(camera.position);
            puffSeen[i * 4] = figureWork.dot(across);
            puffSeen[i * 4 + 1] = figureWork.dot(upOf(camera));
            puffSeen[i * 4 + 2] = figureWork.dot(camera.direction);
            puffSeen[i * 4 + 3] = puffWorld[i * 4 + 3];
        }
        if (count > 0) {
            shader.setUniform4fv("u_PuffAt", puffSeen, 0, SmokePuffs.PUFFS * 4);
            shader.setUniform4fv("u_PuffColour", puffColour, 0, SmokePuffs.PUFFS * 4);
            shader.setUniform2fv("u_PuffInfo", puffInfo, 0, SmokePuffs.PUFFS * 2);
        }
        shader.setUniformf("u_PuffCount", (float) count);
    }
    private final Blasts blasts = new Blasts();
    private final float[] blastAt = new float[Blasts.BLASTS * 4];
    private final float[] blastLook = new float[Blasts.BLASTS * 3];

    /** The explosions going off, as the eye sees them, for the filter to draw and the water to mirror. */
    private void shareBlasts(ShaderProgram shader, PerspectiveCamera camera) {
        if (!shader.hasUniform("u_BlastCount")) return;
        int count = tuned("c_blasts", 1f) > 0.5f ? blasts.blasts(blastAt, blastLook) : 0;
        for (int i = 0; i < count; i++) {
            figureWork.set(blastAt[i * 4], blastAt[i * 4 + 1], blastAt[i * 4 + 2]).sub(camera.position);
            blastAt[i * 4] = figureWork.dot(across);
            blastAt[i * 4 + 1] = figureWork.dot(upOf(camera));
            blastAt[i * 4 + 2] = figureWork.dot(camera.direction);
        }
        if (count > 0) {
            shader.setUniform4fv("u_BlastAt", blastAt, 0, Blasts.BLASTS * 4);
            shader.setUniform3fv("u_BlastLook", blastLook, 0, Blasts.BLASTS * 3);
        }
        shader.setUniformf("u_BlastCount", (float) count);
    }

    private final float[] boltWorld = new float[ProjectileModels.BOLTS * 4];
    private final float[] boltWay = new float[ProjectileModels.BOLTS * 3];
    private final float[] boltColour = new float[ProjectileModels.BOLTS * 3];
    private final float[] boltSeen = new float[ProjectileModels.BOLTS * 4];
    private final float[] boltWaySeen = new float[ProjectileModels.BOLTS * 3];

    /** The nearest glowing bolts, as the eye sees them, for the filter to draw in place of their pictures. */
    private void shareBolts(ShaderProgram shader, PerspectiveCamera camera) {
        if (!shader.hasUniform("u_BoltCount")) return;
        int count = tuned("c_projectiles", 1f) > 0.5f ? projectileModels.bolts(boltWorld, boltWay, boltColour, centreOf(camera), 18f) : 0;
        for (int i = 0; i < count; i++) {
            figureWork.set(boltWorld[i * 4], boltWorld[i * 4 + 1], boltWorld[i * 4 + 2]).sub(camera.position);
            boltSeen[i * 4] = figureWork.dot(across);
            boltSeen[i * 4 + 1] = figureWork.dot(upOf(camera));
            boltSeen[i * 4 + 2] = figureWork.dot(camera.direction);
            boltSeen[i * 4 + 3] = boltWorld[i * 4 + 3];
            figureWork.set(boltWay[i * 3], boltWay[i * 3 + 1], boltWay[i * 3 + 2]);
            boltWaySeen[i * 3] = figureWork.dot(across);
            boltWaySeen[i * 3 + 1] = figureWork.dot(upOf(camera));
            boltWaySeen[i * 3 + 2] = figureWork.dot(camera.direction);
        }
        if (count > 0) {
            shader.setUniform4fv("u_BoltAt", boltSeen, 0, ProjectileModels.BOLTS * 4);
            shader.setUniform3fv("u_BoltWay", boltWaySeen, 0, ProjectileModels.BOLTS * 3);
            shader.setUniform3fv("u_BoltColour", boltColour, 0, ProjectileModels.BOLTS * 3);
        }
        shader.setUniformf("u_BoltCount", (float) count);
        boolean on = tuned("c_projectiles", 1f) > 0.5f;
        boolean takesSparks = shader.hasUniform("u_SparkCount");   // the water doesn't mirror them
        int sparks = on && takesSparks ? projectileModels.sparks(sparkWorld, sparkWay, sparkColour) : 0;
        for (int i = 0; i < sparks; i++) {
            figureWork.set(sparkWorld[i * 4], sparkWorld[i * 4 + 1], sparkWorld[i * 4 + 2]).sub(camera.position);
            sparkSeen[i * 4] = figureWork.dot(across);
            sparkSeen[i * 4 + 1] = figureWork.dot(upOf(camera));
            sparkSeen[i * 4 + 2] = figureWork.dot(camera.direction);
            sparkSeen[i * 4 + 3] = sparkWorld[i * 4 + 3];
            figureWork.set(sparkWay[i * 3], sparkWay[i * 3 + 1], sparkWay[i * 3 + 2]);
            sparkWaySeen[i * 3] = figureWork.dot(across);
            sparkWaySeen[i * 3 + 1] = figureWork.dot(upOf(camera));
            sparkWaySeen[i * 3 + 2] = figureWork.dot(camera.direction);
        }
        if (sparks > 0) {
            shader.setUniform4fv("u_SparkAt", sparkSeen, 0, ProjectileModels.SPARKS * 4);
            shader.setUniform3fv("u_SparkWay", sparkWaySeen, 0, ProjectileModels.SPARKS * 3);
            shader.setUniform3fv("u_SparkColour", sparkColour, 0, ProjectileModels.SPARKS * 3);
        }
        if (takesSparks) shader.setUniformf("u_SparkCount", (float) sparks);
        if (!shader.hasUniform("u_BurstCount")) return;
        int bursts = on ? projectileModels.bursts(burstWorld, burstColour) : 0;
        for (int i = 0; i < bursts; i++) {
            figureWork.set(burstWorld[i * 4], burstWorld[i * 4 + 1], burstWorld[i * 4 + 2]).sub(camera.position);
            burstSeen[i * 4] = figureWork.dot(across);
            burstSeen[i * 4 + 1] = figureWork.dot(upOf(camera));
            burstSeen[i * 4 + 2] = figureWork.dot(camera.direction);
            burstSeen[i * 4 + 3] = burstWorld[i * 4 + 3];
        }
        if (bursts > 0) {
            shader.setUniform4fv("u_BurstAt", burstSeen, 0, ProjectileModels.BURSTS * 4);
            shader.setUniform3fv("u_BurstColour", burstColour, 0, ProjectileModels.BURSTS * 3);
        }
        shader.setUniformf("u_BurstCount", (float) bursts);
        if (!shader.hasUniform("u_BeamCount")) return;
        int beams = on ? projectileModels.beams(beamWorld, beamTail, beamColour, beamFromHand, centreOf(camera), 24f) : 0;
        // Where the tip of a wand in the hand is, as the eye sees it: the game draws what is held with a view
        // of its own (60 degrees high, the screen's shape), the tip a little right of the middle and above it
        // (0.43 of the screen's half-height across per unit of its shape, 0.24 of it up). Found from pictures.
        float tanUp = (float) Math.tan(Math.toRadians(camera.fieldOfView * 0.5f));
        float handAway = 0.7f;
        for (int i = 0; i < beams; i++) {
            figureWork.set(beamWorld[i * 4], beamWorld[i * 4 + 1], beamWorld[i * 4 + 2]).sub(camera.position);
            beamSeen[i * 4] = figureWork.dot(across);
            beamSeen[i * 4 + 1] = figureWork.dot(upOf(camera));
            beamSeen[i * 4 + 2] = figureWork.dot(camera.direction);
            beamSeen[i * 4 + 3] = beamWorld[i * 4 + 3];
            figureWork.set(beamTail[i * 4], beamTail[i * 4 + 1], beamTail[i * 4 + 2]).sub(camera.position);
            beamTailSeen[i * 4] = figureWork.dot(across);
            beamTailSeen[i * 4 + 1] = figureWork.dot(upOf(camera));
            beamTailSeen[i * 4 + 2] = figureWork.dot(camera.direction);
            beamTailSeen[i * 4 + 3] = beamTail[i * 4 + 3];
            if (beamFromHand[i] > 0.5f) {
                // The game casts it a little above the eye: while its head is still close that puts it high
                // over the middle of the screen (straight up from the wand, the frame it is cast). Close to,
                // its head is drawn on the line of sight; from a few tiles off, where it really is.
                float near = Math.max(0f, Math.min(1f, (beamSeen[i * 4 + 2] - 0.5f) / 2.5f));
                beamSeen[i * 4] *= near;
                beamSeen[i * 4 + 1] *= near;
                beamTailSeen[i * 4] = 0.43f * tanUp * handAway;
                beamTailSeen[i * 4 + 1] = 0.24f * tanUp * handAway;
                beamTailSeen[i * 4 + 2] = handAway;
            }
        }
        if (beams > 0) {
            shader.setUniform4fv("u_BeamAt", beamSeen, 0, ProjectileModels.BEAMS * 4);
            shader.setUniform4fv("u_BeamTail", beamTailSeen, 0, ProjectileModels.BEAMS * 4);
            shader.setUniform4fv("u_BeamColour", beamColour, 0, ProjectileModels.BEAMS * 4);
        }
        shader.setUniformf("u_BeamCount", (float) beams);
    }
    private final float[] beamWorld = new float[ProjectileModels.BEAMS * 4];
    private final float[] beamTail = new float[ProjectileModels.BEAMS * 4];
    private final float[] beamColour = new float[ProjectileModels.BEAMS * 4];
    private final float[] beamSeen = new float[ProjectileModels.BEAMS * 4];
    private final float[] beamTailSeen = new float[ProjectileModels.BEAMS * 4];
    private final float[] beamFromHand = new float[ProjectileModels.BEAMS];
    private final float[] sparkWorld = new float[ProjectileModels.SPARKS * 4];
    private final float[] sparkWay = new float[ProjectileModels.SPARKS * 3];
    private final float[] sparkColour = new float[ProjectileModels.SPARKS * 3];
    private final float[] sparkSeen = new float[ProjectileModels.SPARKS * 4];
    private final float[] sparkWaySeen = new float[ProjectileModels.SPARKS * 3];
    private final float[] burstWorld = new float[ProjectileModels.BURSTS * 4];
    private final float[] burstColour = new float[ProjectileModels.BURSTS * 3];
    private final float[] burstSeen = new float[ProjectileModels.BURSTS * 4];
    private final ItemModels itemModels = new ItemModels();

    /** For the dev tools: held guns made again with a new length and way back. */
    void reshapeGuns(float length, float back) {
        itemModels.reshapeGuns(length, back);
    }

    /** For the dev tools: what the hand holds and whether it can be a solid model. */
    String handReport() {
        return itemModels.describeHand(tuned("c_solidHeld", 1f) > 0.5f);
    }
    private long solidFrame = -1;

    /**
     * Monsters, plants, items: the game draws each as a flat picture turned to face the eye, so a shadow
     * worked out from the picture on screen is its outline seen from the eye, stretched and ragged, and
     * comes and goes as the picture passes behind something or off the screen. The filter is told
     * instead where each of the nearest stands and how big it is (as the eye sees it: the middle of its
     * foot, across, up, away, and how wide; and how tall, and how solid), and casts a soft shadow from
     * that shape, which stays put however the eye moves.
     */
    private void shareFigures(ShaderProgram shader, PerspectiveCamera camera, Level level) {
        if (figuresFailed || !shader.hasUniform("u_FigureCount")) return;
        int count = 0;
        try {
            if (level != null) {
                java.util.Arrays.fill(figureDistance, Float.MAX_VALUE);
                figureLeftOut = FIGURE_REACH;
                count = gatherFigures(level.entities, camera, count);
                count = gatherFigures(level.non_collidable_entities, camera, count);
                count = gatherFigures(level.static_entities, camera, count);
                // Which are kept changes as you walk: rather than a shadow coming or going at a stroke, the
                // furthest kept fade out over the last tile and a half before they would be left out.
                for (int k = 0; k < count; k++) {
                    float fade = Math.max(0f, Math.min((figureLeftOut - figureDistance[k]) / 1.5f, 1f));
                    figureTall[k * 3 + 1] = figureSolid[k] * fade;
                    figureTall[k * 3 + 2] = fade;
                }
            }
            if (count > 0) {
                shader.setUniform4fv("u_FigureAt", figureAt, 0, FIGURES * 4);
                shader.setUniform3fv("u_FigureTall", figureTall, 0, FIGURES * 3);
            }
        } catch (Throwable problem) {
            figuresFailed = true;
            count = 0;
            System.out.println("[Delver HD] figures cast no shadows of their own: " + problem);
        }
        shader.setUniformf("u_FigureCount", (float) count);
        figureCount = count;
    }

    private static final int KIND_SKIPPED = 1, KIND_GLOWING = 2;
    /** What each class of thing is, by its name, worked out once a class (asking a class its name makes a new string each time). */
    private final java.util.Map<Class<?>, Integer> kinds = new java.util.HashMap<Class<?>, Integer>();

    private int kindOf(Class<?> type) {
        Integer known = kinds.get(type);
        if (known != null) return known;
        String name = type.getSimpleName();
        int kind = (name.contains("Particle") || name.contains("Projectile") ? KIND_SKIPPED : 0)
                | (name.contains("Torch") || name.contains("Fire") ? KIND_GLOWING : 0);
        kinds.put(type, kind);
        return kind;
    }

    /** Adds the figures among these to the nearest few; returns how many are kept now. */
    private int gatherFigures(com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.entities.Entity> list, PerspectiveCamera camera, int count) {
        if (list == null) return count;
        // Which are nearest is by the place looked at; where each is seen is from the eye itself.
        Vector3 eye = camera.position, near = centreOf(camera), up = upOf(camera), away = camera.direction;
        for (int i = 0; i < list.size; i++) {
            com.interrupt.dungeoneer.entities.Entity entity = list.get(i);
            if (entity == null || !entity.isActive || entity.hidden) continue;
            // Most of a level is far off. The distance along the ground is never more than the one measured
            // below, so what is too far along the ground is passed over before the rest is looked at.
            float aroundX = entity.x - near.x, aroundY = entity.y - near.z;
            if (aroundX * aroundX + aroundY * aroundY > FIGURE_REACH * FIGURE_REACH) continue;
            // Flat pictures, and the solid models this mod draws in place of some (items lying about, torches):
            // shadows worked out from those on screen are as ragged as their little blocks, and a thin line
            // when one turns edge on.
            com.badlogic.gdx.math.collision.BoundingBox ownModel = null;
            if (entity.drawable instanceof com.interrupt.dungeoneer.gfx.drawables.DrawableMesh) {
                com.interrupt.dungeoneer.gfx.drawables.DrawableMesh mesh = (com.interrupt.dungeoneer.gfx.drawables.DrawableMesh) entity.drawable;
                if (mesh.meshFile == null || mesh.bbox == null
                        || !(mesh.meshFile.startsWith("hd-item/") || mesh.meshFile.startsWith("hd-torch/"))) continue;
                ownModel = mesh.bbox;
            } else if (!(entity.drawable instanceof com.interrupt.dungeoneer.gfx.drawables.DrawableSprite)) continue;
            if (entity instanceof com.interrupt.dungeoneer.entities.Player) continue;
            int kind = kindOf(entity.getClass());
            if ((kind & KIND_SKIPPED) != 0) continue;
            // Torches and fires are flat pictures too, but they give the light: they cast no shadow, and are
            // only listed so the filter knows not to take their pictures for corners.
            boolean glowing = (kind & KIND_GLOWING) != 0 || entity.drawable.fullbrite;
            float scale = entity.drawable.scale * entity.scale;
            if (scale <= 0.05f) continue;
            float middle = entity.z + entity.yOffset;
            float foot = middle - 0.5f * scale;
            if (ownModel != null && !glowing) {
                // An item's model, which turns as it lies: as tall as it is, and as wide as it turns.
                float reach = Math.max(Math.max(Math.abs(ownModel.min.x), Math.abs(ownModel.max.x)),
                        Math.max(Math.abs(ownModel.min.z), Math.abs(ownModel.max.z)));
                foot = entity.z - 0.5f + ownModel.min.y;
                scale = Math.max(ownModel.max.y - ownModel.min.y, 0.05f);
                middle = foot + scale * 0.5f;
                itemWide = Math.max(reach, 0.06f);
            } else {
                itemWide = -1f;
            }
            // Ranked by how far off it is; a plant or other thing with no body, which casts only a faint
            // shadow, as though further, so that a monster or a pot is not left out for the grass round it.
            float distance = near.dst(entity.x, middle, entity.y) * (glowing || entity.isSolid || itemWide > 0f ? 1f : 1.5f);
            if (distance > FIGURE_REACH) continue;
            // Keep the nearest: take an empty place, or the furthest kept if this is nearer.
            int slot = count < FIGURES ? count : -1;
            if (slot < 0) {
                float furthest = distance;
                for (int k = 0; k < FIGURES; k++) {
                    if (figureDistance[k] > furthest) {
                        furthest = figureDistance[k];
                        slot = k;
                    }
                }
                // Whichever is left out, this or the one it takes the place of.
                figureLeftOut = Math.min(figureLeftOut, furthest);
                if (slot < 0) continue;
            } else {
                count++;
            }
            figureWork.set(entity.x, foot, entity.y).sub(eye);
            figureAt[slot * 4] = figureWork.dot(across);
            figureAt[slot * 4 + 1] = figureWork.dot(up);
            figureAt[slot * 4 + 2] = figureWork.dot(away);
            // A solid thing (a monster) as wide as it is in the game; a plant or other picture with no
            // body of its own as a thinner, fainter one.
            boolean solid = entity.isSolid;
            float wide = itemWide > 0f ? itemWide : solid ? Math.max(entity.collision.x, 0.15f) * 1.1f : 0.22f * scale;
            // A torch's or a fire's picture is thin and hangs by a wall: only it, not round it, is a picture.
            // Told apart by a width below 0.
            figureAt[slot * 4 + 3] = glowing ? -0.12f : Math.min(wide, 0.6f);
            figureTall[slot * 3] = itemWide > 0f ? scale : scale * (solid ? 0.85f : 0.6f);
            figureWho[slot] = entity;
            figureSolid[slot] = glowing ? 0f : solid || itemWide > 0f ? 1f : 0.8f;
            figureDistance[slot] = distance;
        }
        return count;
    }

    /**
     * Called as the game starts drawing the finished frame through the HD filter: says where the
     * level's nearest fixed lights are as the eye sees them (across, up, away), for haze and shadows.
     */
    void filterStarts(ShaderProgram shader) {
        long began = System.nanoTime();
        if (devTools != null) {
            worldTimer.end();
            filterTimer.begin();
        }
        long bytesBefore = allocated();
        filterStartsWork(shader);
        modBytes += allocated() - bytesBefore;
        long spent = System.nanoTime() - began;
        modNanos += spent;
        partNanos[2] += spent;
    }

    /** Called as the game finishes drawing with the filter. */
    void filterEnds() {
        if (devTools != null) filterTimer.end();
    }

    private void filterStartsWork(ShaderProgram shader) {
        Prof.start();
        int count = 0;
        if (filterFailures < 3 && !torchesOffInFilter) {
            try {
                GlRenderer renderer = GameManager.renderer;
                PerspectiveCamera camera = renderer.camera;
                Vector3 up = upOf(camera), away = camera.direction;
                across.set(away).crs(up).nor();
                shareIce(shader, centreOf(camera));
                Prof.mark("filter:shareIce");
                shareGrid(shader, centreOf(camera));
                Prof.mark("filter:shareGrid");
                tileFields.give(shader);
                lightSpread.give(shader);
                count = fixedCount;
                for (int i = 0; i < count; i++) {
                    seen.set(fixedAt[i * 3], fixedAt[i * 3 + 1], fixedAt[i * 3 + 2]).sub(camera.position);
                    torchSeen[i * 3] = seen.dot(across);
                    torchSeen[i * 3 + 1] = seen.dot(up);
                    torchSeen[i * 3 + 2] = seen.dot(away);
                }
                if (count > 0) {
                    shader.setUniform3fv("u_TorchAt", torchSeen, 0, FIXED * 3);
                    shader.setUniform4fv("u_TorchColour", fixedColour, 0, FIXED * 4);
                }
                shareFigures(shader, camera, renderer.loadedLevel);
                Prof.mark("filter:shareFigures");
                shareFlames(shader, camera);
                Prof.mark("filter:shareFlames");
                shareBolts(shader, camera);
                Prof.mark("filter:shareBolts");
                sharePuffs(shader, camera);
                shareBlasts(shader, camera);
                Prof.mark("filter:sharePuffs");
                filterFailures = 0;
            } catch (Throwable problem) {
                count = 0;
                filterFailures++;
                System.out.println("[Delver HD] haze and shadows: " + problem);
            }
        }
        shader.setUniformf("u_TorchCount", (float) count);
        Prof.mark("filter:torchCount");
        // How high the eye is above the floor under it, and the level's fog colour, for the mist.
        float eyeHeight = 0f;
        try {
            GlRenderer renderer = GameManager.renderer;
            Level level = renderer.loadedLevel;
            if (level != null && !"0".equals(System.getenv("HDDELVER_MIST"))) {
                // The floor is the one under what is looked at: an eye far overhead is not over the floor it sees.
                eyeHeight = Math.max(0.05f, renderer.camera.position.y - mistFloor(level, centreOf(renderer.camera)));
            }
            shader.setUniformf("u_fogTone", GlRenderer.fogColor.r, GlRenderer.fogColor.g, GlRenderer.fogColor.b);
        } catch (Throwable problem) {
            eyeHeight = 0f;
        }
        shader.setUniformf("u_eyeHeight", eyeHeight);
        // How much of the light where the eye is comes from the open sky, on the game's own measure of light
        // for its eye adaptation, and eased in as the game eases that: the filter's lift in brightness was made
        // for torchlit halls, and under a sky lit as day it washed the land out.
        float skyNow = 0f;
        try {
            GlRenderer renderer = GameManager.renderer;
            Level level = renderer.loadedLevel;
            if (level != null && level.skyLightColor != null) {
                Vector3 eye = renderer.camera.position;
                com.badlogic.gdx.graphics.Color sky = level.skyLightColor;
                skyNow = LightSpread.skyShare(level, eye.x, eye.z, eye.y) * (sky.r + sky.g + sky.b) / 2.75f;
            }
        } catch (Throwable problem) {
            skyNow = 0f;
        }
        skyAtEye += (skyNow - skyAtEye) * Math.min(1f, 1.66f * Gdx.graphics.getDeltaTime());
        shader.setUniformf("u_skyLight", skyAtEye);
        Prof.mark("filter:mist");
        // Which way is up in the level, as the eye sees it: floors are the surfaces that face it.
        try {
            PerspectiveCamera camera = GameManager.renderer.camera;
            across.set(camera.direction).crs(upOf(camera)).nor();
            // For things with fixed places in the level: where the eye is, and the eye's own across, up and away.
            float[] w = toWorld.val;
            w[0] = across.x; w[1] = across.y; w[2] = across.z;
            w[3] = upOf(camera).x; w[4] = upOf(camera).y; w[5] = upOf(camera).z;
            w[6] = camera.direction.x; w[7] = camera.direction.y; w[8] = camera.direction.z;
            shader.setUniformMatrix("u_toWorld", toWorld);
            Prof.mark("filter:toWorld");
            shader.setUniformf("u_focus", focusOn(camera));
            Prof.mark("filter:focus");
            if (!viewKept) keepView(camera);
            shader.setUniformf("u_prevEye", prevEye.x, prevEye.y, prevEye.z);
            shader.setUniformMatrix("u_prevToView", prevToView);
            keepView(camera);
            Prof.mark("filter:keepView");
            findHeat(GameManager.renderer.loadedLevel, centreOf(camera));
            Prof.mark("filter:findHeat");
            for (int i = 0; i < heatCount; i++) {
                seen.set(heatPlace[i * 4], heatPlace[i * 4 + 1], heatPlace[i * 4 + 2]).sub(camera.position);
                heatSeen[i * 4] = seen.dot(across);
                heatSeen[i * 4 + 1] = seen.dot(upOf(camera));
                heatSeen[i * 4 + 2] = seen.dot(camera.direction);
                heatSeen[i * 4 + 3] = heatPlace[i * 4 + 3];
            }
            if (heatCount > 0) shader.setUniform4fv("u_HeatAt", heatSeen, 0, HEAT * 4);
            shader.setUniformf("u_HeatCount", (float) heatCount);
            int sprays = 0;
            // Where water lands it throws up drops and mist; where lava lands, gobs of itself, that glow (told
            // apart by the fourth number: 2 and more for lava). Lava drawn the game's own way throws none. The
            // fourth number also says which way the fall faces, so the spray is thrown out from it and not back
            // through it: 0.1 more for east, 0.3 west, 0.5 south, 0.7 north.
            boolean spatter = tuned("water.frag", "c_lava", 1f) > 0f;
            for (int i = 0; i < fallCount; i++) {
                boolean lava = fallAt[i * 4 + 3] > 1.5f;
                if (lava && !spatter) continue;
                seen.set(fallAt[i * 4], fallAt[i * 4 + 1] + 0.05f, fallAt[i * 4 + 2]).sub(camera.position);
                spraySeen[sprays * 4] = seen.dot(across);
                spraySeen[sprays * 4 + 1] = seen.dot(upOf(camera));
                spraySeen[sprays * 4 + 2] = seen.dot(camera.direction);
                float outX = fallAt[i * 4] - fallFace[i * 4], outY = fallAt[i * 4 + 2] - fallFace[i * 4 + 1];
                int way = Math.abs(outX) > Math.abs(outY) ? (outX > 0f ? 0 : 1) : (outY > 0f ? 2 : 3);
                spraySeen[sprays * 4 + 3] = (lava ? 2f : 0f) + 0.1f + 0.2f * way;
                for (int c = 0; c < 3; c++) sprayLight[sprays * 3 + c] = fallLight[i * 3 + c];
                sprays++;
            }
            if (shader.hasUniform("u_SprayCount")) {
                if (sprays > 0) shader.setUniform4fv("u_SprayAt", spraySeen, 0, FALLS * 4);
                if (sprays > 0 && shader.hasUniform("u_SprayLight[0]")) shader.setUniform3fv("u_SprayLight", sprayLight, 0, FALLS * 3);
                shader.setUniformf("u_SprayCount", (float) sprays);
            }
            shader.setUniformf("u_eyeAt", camera.position.x, camera.position.y, camera.position.z);
            shader.setUniformf("u_clock", "0".equals(System.getenv("HDDELVER_DUST")) ? 0f : GlRenderer.time % 3600f + 1f);
            if ("0".equals(System.getenv("HDDELVER_WET"))) shader.setUniformf("u_up", 0f, 0f, 0f);
            else shader.setUniformf("u_up", across.y, upOf(camera).y, camera.direction.y);
            if (shader.hasUniform("u_roughFloors")) shader.setUniformf("u_roughFloors", floorRoughness());
            if (shader.hasUniform("u_grime")) shader.setUniformf("u_grime", doomFlames.isDoom() ? 1f : 0f);
        } catch (Throwable problem) {
            shader.setUniformf("u_up", 0f, 0f, 0f);
        }
        // The window's size, for drawing a smaller picture up to it (c_canvas below 1).
        if (shader.hasUniform("u_window")) shader.setUniformf("u_window", Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        keepColour(shader);
        Prof.mark("filter:keepColour");
        keepShade(shader);
        Prof.mark("filter:keepShade");
        keepLight(shader);
        Prof.mark("filter:halfLight");
        // The world is drawn, and the filter has been told what it needs of the solid models: the game's own
        // drawings go back now. Menus are drawn after this, and leaving the game from one (to the title, say)
        // saves it there and then, in the middle of the frame; with the models still in, they were saved.
        putDrawingsBack("filter:");
    }

    // ---- Water -------------------------------------------------------------------------------------

    private SceneCopy scene;
    private long sceneFrame = -1;
    private int waterFailures;
    private boolean waterAnnounced;
    private final Matrix3 toView = new Matrix3();
    private final Vector3 right = new Vector3();

    /** Makes sure the game's water shader is one that calls waterStarts; the game remakes it now and then. */
    private void watchWater() {
        WaterShaderInfo info = GlRenderer.waterShaderInfo;
        if (waterFailures >= 3 || info == null || info.shader == null || info.shader instanceof WaterProgram) return;
        ShaderProgram old = info.shader;
        if (!old.isCompiled() || !old.hasUniform("u_scene")) return;   // another mod's water, or the game's own
        WaterProgram ours = new WaterProgram(old.getVertexShaderSource(), old.getFragmentShaderSource(), this);
        if (!ours.isCompiled()) {
            ours.dispose();
            waterFailures = 3;
            return;
        }
        info.shader = ours;
        if (GlRenderer.waterShader == old) GlRenderer.waterShader = ours;
        info.init();
        old.dispose();
    }

    // ---- The edges of water --------------------------------------------------------------------------

    private int edgeFailures;
    private boolean blendWas, edgesAnnounced;

    /** Makes sure the game's water-edge shader is one that calls edgesStart; only when it is Delver HD's. */
    private void watchEdges() {
        ShaderInfo info = GlRenderer.waterEdgeShaderInfo;
        if (edgeFailures >= 3 || info == null || info.shader == null || info.shader instanceof EdgeProgram) return;
        ShaderProgram old = info.shader;
        if (!old.isCompiled() || !old.hasUniform("u_sheetSize")) return;   // the game's own, or another mod's
        EdgeProgram ours = new EdgeProgram(old.getVertexShaderSource(), old.getFragmentShaderSource(), this);
        if (!ours.isCompiled()) {
            ours.dispose();
            edgeFailures = 3;
            return;
        }
        info.shader = ours;
        info.init();
        old.dispose();
    }

    /**
     * Called as the game starts drawing the edges of water: says which sheet they come from, so the
     * shader can find its place in the edge's texture, and lets the foam it draws fade softly.
     */
    void edgesStart(ShaderProgram shader) {
        try {
            shareSheet(shader);
            shareGrid(shader, centreOf(GameManager.renderer.camera));
            blendWas = Gdx.gl.glIsEnabled(GL20.GL_BLEND);
            Gdx.gl.glEnable(GL20.GL_BLEND);
            Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
            if (shader.hasUniform("u_edgesOn")) shader.setUniformf("u_edgesOn", 1f);
            if (!edgesAnnounced) {
                edgesAnnounced = true;
                System.out.println("[Delver HD] water edges are soft");
            }
        } catch (Throwable problem) {
            edgeFailures++;
            System.out.println("[Delver HD] water edges: " + problem);
        }
    }

    void edgesEnd() {
        if (!blendWas) Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    private boolean copyLacksWater, solidsFailed, solidsAnnounced;
    private final HeldMirror heldMirror = new HeldMirror();

    /** Called just before the game starts drawing water: the room is copied, with the solid things in it. */
    void waterComes() {
        if (waterFailures >= 3 || Gdx.graphics.getFrameId() == sceneFrame) return;
        try {
            if (!sceneReady()) return;
            copyLacksWater = true;
            if (tuned("water.frag", "c_mirror", 0.9f) <= 0f) return;
            if (!solidsFailed) solidsIntoCopy();
            heldMirror.draw(GameManager.renderer, GameManager.renderer.loadedLevel, scene.width, scene.height);
            scene.soften(org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING));
        } catch (Throwable problem) {
            waterFailures++;
            System.out.println("[Delver HD] water: " + problem);
        }
    }

    /** How far from the eye, in tiles, a solid thing can be and still be put into the copy of the room. */
    private static final float SOLIDS_REACH = 14f;

    /**
     * The game draws torches, pots and other things that aren't part of the level after the water, so the copy
     * of the room has none of them and a torch was mirrored as a flame with nothing under it. Those that are
     * solid are drawn into the copy here as the game will draw them into the picture. Plants are left out:
     * there are too many of them to draw twice.
     */
    private void solidsIntoCopy() {
        GlRenderer renderer = GameManager.renderer;
        Level level = renderer.loadedLevel;
        if (level == null || GlRenderer.modelShaderInfo == null) return;
        int canvas = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING);
        int sheet = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        boolean culled = Gdx.gl.glIsEnabled(GL20.GL_CULL_FACE);
        int drawn = 0;
        scene.drawInto();
        try {
            Gdx.gl.glEnable(GL20.GL_CULL_FACE);
            drawn += solidsIntoCopy(renderer, level.entities);
            drawn += solidsIntoCopy(renderer, level.non_collidable_entities);
            drawn += solidsIntoCopy(renderer, level.static_entities);
        } catch (Throwable problem) {
            solidsFailed = true;
            System.out.println("[Delver HD] torches and other solid things aren't mirrored in water: " + problem);
        } finally {
            if (!culled) Gdx.gl.glDisable(GL20.GL_CULL_FACE);
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, canvas);
            // The water's own sheet goes back where it was; the game, which keeps count of what it has bound, is
            // told to forget, so that it binds afresh next time.
            org.lwjgl.opengl.GL11.glBindTexture(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, sheet);
            GlRenderer.clearBoundTexture();
        }
        if (drawn > 0 && !solidsAnnounced) {
            solidsAnnounced = true;
            System.out.println("[Delver HD] water mirrors torches and other solid things");
        }
    }

    private int solidsIntoCopy(GlRenderer renderer, com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.entities.Entity> list) {
        if (list == null) return 0;
        Vector3 eye = centreOf(renderer.camera);
        int drawn = 0;
        for (int i = 0; i < list.size; i++) {
            com.interrupt.dungeoneer.entities.Entity thing = list.get(i);
            if (thing == null || !thing.isActive || thing.hidden || thing.outOfDrawDistance) continue;
            if (!(thing.drawable instanceof com.interrupt.dungeoneer.gfx.drawables.DrawableMesh)
                    || thing instanceof com.interrupt.dungeoneer.entities.Foliage) continue;
            float dx = thing.x - eye.x, dy = thing.y - eye.z;
            if (dx * dx + dy * dy > SOLIDS_REACH * SOLIDS_REACH) continue;
            com.interrupt.dungeoneer.gfx.drawables.DrawableMesh mesh = (com.interrupt.dungeoneer.gfx.drawables.DrawableMesh) thing.drawable;
            // What is part of the level has been drawn with it.
            if (mesh.isStaticMesh || mesh.artType == com.interrupt.dungeoneer.entities.Entity.ArtType.hidden) continue;
            mesh.update(thing);
            if (!mesh.isInFrustrum(renderer.camera)) continue;
            renderer.renderMesh(mesh, GlRenderer.modelShaderInfo);
            drawn++;
        }
        return drawn;
    }

    /** Called as the game starts drawing water: copy the scene once a frame and tell the shader about it. */
    void waterStarts(ShaderProgram shader) {
        if (shader.hasUniform("u_RippleCount")) {
            shader.setUniformf("u_RippleCount", (float) rippleCount);
            shader.setUniformf("u_rippleClock", rippleClock());
            if (rippleCount > 0) {
                shader.setUniform4fv("u_RippleAt", rippleAt, 0, RIPPLES * 4);
                shader.setUniform1fv("u_RippleSize", rippleSize, 0, RIPPLES);
            }
        }
        if (shader.hasUniform("u_FallCount")) {
            shader.setUniformf("u_FallCount", (float) fallCount);
            if (shader.hasUniform("u_FallFarCount")) {
                shader.setUniformf("u_FallFarCount", (float) fallFarCount);
                if (fallFarCount > 0) shader.setUniform4fv("u_FallFar", fallFar, 0, FAR_FALLS * 4);
            }
            if (fallCount > 0) shader.setUniform4fv("u_FallAt", fallAt, 0, FALLS * 4);
            if (fallCount > 0 && shader.hasUniform("u_FallFace[0]")) shader.setUniform4fv("u_FallFace", fallFace, 0, FALLS * 4);
            if (fallCount > 0 && shader.hasUniform("u_FallLight[0]")) shader.setUniform3fv("u_FallLight", fallLight, 0, FALLS * 3);
        }
        // While waterfalls are sheets of their own, the faces behind them are drawn as the wet rock.
        if (shader.hasUniform("u_fallSheets")) shader.setUniformf("u_fallSheets", fallSheets.drawn ? 1f : 0f);
        shareSheet(shader);
        shareGlints(shader);
        shareLava(shader);
        // Lava's crust has thickness: where the eye is tells how far down past a plate's edge it sees. Given
        // whether or not the room is copied for the water.
        if (shader.hasUniform("u_eyeGiven") && shader.hasUniform("u_eyeAt") && GameManager.renderer != null && GameManager.renderer.camera != null) {
            shader.setUniformf("u_eyeAt", GameManager.renderer.camera.position);
            shader.setUniformf("u_eyeGiven", 1f);
        }
        boolean on = false;
        if (waterFailures < 3) {
            try {
                on = shareScene(shader);
                waterFailures = 0;
            } catch (Throwable problem) {
                waterFailures++;
                System.out.println("[Delver HD] water: " + problem);
                if (waterFailures >= 3) System.out.println("[Delver HD] water goes back to its plain look.");
            }
        }
        if (!on) shader.setUniformf("u_sceneOn", 0f);
    }

    private static final int GLINTS = 8;
    private final float[] glintAt = new float[GLINTS * 4];
    private final float[] glintColour = new float[GLINTS * 3];
    private boolean glintsFailed;

    /**
     * The lights that move (a carried torch, a fireball), where they are in the level, for the water to
     * show a glint of each on its surface. The game hands them to shaders only in a form bent by the
     * view, which tells how far a light is but not which way.
     */
    private void shareGlints(ShaderProgram shader) {
        if (glintsFailed || !shader.hasUniform("u_GlintCount")) return;
        try {
            if (gameLightsField == null) {
                gameLightsField = GlRenderer.class.getDeclaredField("usedLightPool");
                gameLightsField.setAccessible(true);
            }
            com.badlogic.gdx.utils.Array<?> lights = (com.badlogic.gdx.utils.Array<?>) gameLightsField.get(null);
            int count = 0;
            for (int i = 0; i < lights.size && count < GLINTS; i++) {
                Object each = lights.get(i);
                if (!(each instanceof com.interrupt.dungeoneer.gfx.DynamicLight)) continue;
                com.interrupt.dungeoneer.gfx.DynamicLight light = (com.interrupt.dungeoneer.gfx.DynamicLight) each;
                if (light.range <= 0f) continue;
                Vector3 at = light.getRenderPosition();   // across, up, along
                glintAt[count * 4] = at.x;
                glintAt[count * 4 + 1] = at.y;
                glintAt[count * 4 + 2] = at.z;
                glintAt[count * 4 + 3] = light.range;
                glintColour[count * 3] = light.color.x;
                glintColour[count * 3 + 1] = light.color.y;
                glintColour[count * 3 + 2] = light.color.z;
                count++;
            }
            // In the test room, HDDELVER_TORCH holds a torch beside the eye, as if carried.
            if (testRoom != null && "1".equals(System.getenv("HDDELVER_TORCH")) && count < GLINTS) {
                Vector3 eye = GameManager.renderer.camera.position;
                glintAt[count * 4] = eye.x + 0.3f;
                glintAt[count * 4 + 1] = eye.y - 0.1f;
                glintAt[count * 4 + 2] = eye.z;
                glintAt[count * 4 + 3] = 3f;
                glintColour[count * 3] = 1f;
                glintColour[count * 3 + 1] = 0.8f;
                glintColour[count * 3 + 2] = 0.5f;
                count++;
            }
            shader.setUniformf("u_GlintCount", (float) count);
            if (count > 0) {
                shader.setUniform4fv("u_GlintAt", glintAt, 0, GLINTS * 4);
                shader.setUniform3fv("u_GlintColour", glintColour, 0, GLINTS * 3);
            }
        } catch (Throwable problem) {
            glintsFailed = true;
            System.out.println("[Delver HD] no glints of moving lights on water: " + problem);
        }
    }

    /** Makes sure this frame's copy of the room has been taken and is bound; false if it can't be. */
    private boolean sceneReady() throws Exception {
        GlRenderer renderer = GameManager.renderer;
        if (renderer == null || canvasField == null) return false;
        Object canvas = canvasField.get(renderer);
        if (!(canvas instanceof DepthCanvas)) return false;
        DepthCanvas ours = (DepthCanvas) canvas;
        // Only while the game is drawing into the canvas, which it does when post processing is on.
        int drawingInto = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING);
        if (drawingInto != ours.getFramebufferHandle()) return false;

        if (scene == null || scene.width != ours.getWidth() || scene.height != ours.getHeight()) {
            if (scene != null) scene.dispose();
            scene = null;
            scene = new SceneCopy(ours.getWidth(), ours.getHeight());
        }
        long frame = Gdx.graphics.getFrameId();
        if (frame != sceneFrame) {
            sceneFrame = frame;
            copyLacksWater = false;
            scene.takeFrom(ours.getFramebufferHandle());
        }
        scene.bind();
        return true;
    }

    // ---- Smoke and dust that fade where they meet the room -------------------------------------------

    private boolean spriteHookFailed;
    private int softFailures;

    private void watchSprites(ShaderInfo info) {
        if (spriteHookFailed || info.shader == null || info.shader instanceof SpriteProgram) return;
        ShaderProgram old = info.shader;
        if (!old.isCompiled() || !old.hasUniform("u_softOn")) return;   // another mod's shader, or the game's own
        SpriteProgram ours = new SpriteProgram(old.getVertexShaderSource(), old.getFragmentShaderSource(), this);
        if (!ours.isCompiled()) {
            ours.dispose();
            spriteHookFailed = true;
            return;
        }
        info.shader = ours;
        info.init();
        old.dispose();
    }

    /** Called as the game starts drawing monsters, items, smoke and the like. */
    void spritesStart(ShaderProgram shader) {
        lightSpread.give(shader);
        ShaderInfo enemies = FigureLooks.inUse(FigureLooks.FLAT);
        if (shader.hasUniform("u_figure")) shader.setUniformf("u_figure", enemies != null && enemies.shader == shader ? 1f : 0f);
        if (shader.hasUniform("u_softReach")) shader.setUniformf("u_softReach", 3f * tuned("sprite.frag", "c_soft", 0.15f));
        boolean on = false;
        if (softFailures < 3 && !"0".equals(System.getenv("HDDELVER_SOFT"))) {
            try {
                if (sceneReady()) {
                    // Copied before the water was drawn: the water is there now, and smoke standing in it was cut
                    // off at its surface in a straight line.
                    if (copyLacksWater) {
                        copyLacksWater = false;
                        scene.takeDepthFrom(((DepthCanvas) canvasField.get(GameManager.renderer)).getFramebufferHandle());
                    }
                    PerspectiveCamera camera = GameManager.renderer.camera;
                    shader.setUniformi("u_sceneDepth", SceneCopy.DEPTH_UNIT);
                    shader.setUniformf("u_canvas", (float) scene.width, (float) scene.height);
                    shader.setUniformf("u_lens", camera.near, camera.far, 0f, 0f);
                    on = true;
                }
                softFailures = 0;
            } catch (Throwable problem) {
                softFailures++;
                System.out.println("[Delver HD] soft smoke and dust: " + problem);
            }
        }
        shader.setUniformf("u_softOn", on ? 1f : 0f);
    }

    private long fireFrame = -1;
    private ShaderProgram fireShader;

    /**
     * The flames, bolts, bursts and beams the filter will draw over this frame, for the water to mirror: they
     * aren't in its copy of the room. Once a frame is enough; a shader keeps what it was given.
     */
    private void shareFire(ShaderProgram shader, PerspectiveCamera camera) {
        if (!shader.hasUniform("u_FlameCount")) return;
        long frame = Gdx.graphics.getFrameId();
        if (frame == fireFrame && shader == fireShader) return;
        fireFrame = frame;
        fireShader = shader;
        across.set(camera.direction).crs(upOf(camera)).nor();
        shareFlames(shader, camera);
        if (tuned("c_torchFlames", 1f) <= 0f) shader.setUniformf("u_FlameCount", 0f);
        shareBolts(shader, camera);
        shareBlasts(shader, camera);
        shader.setUniformf("u_clock", GlRenderer.time % 3600f + 1f);
    }

    private boolean shareScene(ShaderProgram shader) throws Exception {
        if (!sceneReady()) return false;
        GlRenderer renderer = GameManager.renderer;

        PerspectiveCamera camera = renderer.camera;
        shareFire(shader, camera);
        float tanY = (float) Math.tan(Math.toRadians(camera.fieldOfView * 0.5));
        float tanX = tanY * camera.viewportWidth / Math.max(camera.viewportHeight, 1f);
        // Turns a direction in the level into one seen from the eye: across, up, away.
        Vector3 up = upOf(camera), away = camera.direction;
        right.set(away).crs(up).nor();
        float[] m = toView.val;
        m[0] = right.x; m[1] = up.x; m[2] = away.x;
        m[3] = right.y; m[4] = up.y; m[5] = away.y;
        m[6] = right.z; m[7] = up.z; m[8] = away.z;

        shader.setUniformi("u_scene", SceneCopy.COLOUR_UNIT);
        shader.setUniformi("u_sceneDepth", SceneCopy.DEPTH_UNIT);
        if (shader.hasUniform("u_sceneSoft")) shader.setUniformi("u_sceneSoft", SceneCopy.SOFT_UNIT);
        heldMirror.give(shader, camera.position.y);
        shader.setUniformf("u_sceneOn", waterDebug);
        shader.setUniformf("u_canvas", (float) scene.width, (float) scene.height);
        shader.setUniformf("u_lens", camera.near, camera.far, tanX, tanY);
        shader.setUniformMatrix("u_toView", toView);
        if (shader.hasUniform("u_eyeAt")) shader.setUniformf("u_eyeAt", camera.position);
        // For reflections that leave the screen: the level's floors and ceilings, and its tiles' colours.
        shareGrid(shader, centreOf(camera));
        lightSpread.give(shader);
        if (!waterAnnounced) {
            waterAnnounced = true;
            System.out.println("[Delver HD] water can see the scene");
        }
        return true;
    }

    // ---- For checking the mod without playing ---------------------------------------------------------

    // HDDELVER_LEVEL names a level to show behind the menus in place of the usual one; the view is then
    // put beside the largest stretch of water in it.
    private final String testLevel = System.getenv("HDDELVER_LEVEL");
    // HDDELVER_ROOM puts the mod's own test room behind the menus; see TestRoom.
    final TestRoom testRoom = System.getenv("HDDELVER_ROOM") != null ? new TestRoom(System.getenv("HDDELVER_VIEW")) : null;
    private final float waterDebug = parse(System.getenv("HDDELVER_WATER"), 1f);
    private boolean viewPlaced;

    private static float parse(String text, float otherwise) {
        try {
            return text == null ? otherwise : Float.parseFloat(text);
        } catch (NumberFormatException notANumber) {
            return otherwise;
        }
    }

    private void lookAtWater() throws Exception {
        com.badlogic.gdx.Screen screen = com.interrupt.dungeoneer.GameApplication.instance.getScreen();
        if (!(screen instanceof BaseScreen)) return;
        Field levelField = BaseScreen.class.getDeclaredField("level");
        levelField.setAccessible(true);
        Level level = (Level) levelField.get(null);
        if (level == null || level.tiles == null) return;

        // The water tile with the most water round it.
        int bestX = -1, bestY = -1, bestCount = 0;
        for (int y = 0; y < level.height; y++) {
            for (int x = 0; x < level.width; x++) {
                if (!isWater(level, x, y)) continue;
                int count = 0;
                for (int dy = -3; dy <= 3; dy++) {
                    for (int dx = -3; dx <= 3; dx++) if (isWater(level, x + dx, y + dy)) count++;
                }
                if (count > bestCount) {
                    bestCount = count;
                    bestX = x;
                    bestY = y;
                }
            }
        }
        if (bestX < 0) {
            // The game's ready-made rooms are dry (it digs pools when it builds a dungeon), so dig one:
            // the most open spot, and the open tiles of the same height round it.
            if (viewPlaced) return;
            viewPlaced = true;
            int openX = -1, openY = -1, openCount = 0;
            for (int y = 0; y < level.height; y++) {
                for (int x = 0; x < level.width; x++) {
                    int count = poolTiles(level, x, y, false);
                    if (count > openCount) {
                        openCount = count;
                        openX = x;
                        openY = y;
                    }
                }
            }
            if (openX < 0) {
                System.out.println("[Delver HD] nowhere for a pool in " + testLevel);
                return;
            }
            poolTiles(level, openX, openY, true);
            level.isDirty = true;
            level.rendererDirty = true;
            GameManager.renderer.setLevelToRender(level);
            System.out.println("[Delver HD] dug a pool of " + openCount + " tiles at " + openX + "," + openY);
            viewPlaced = false;
            return;
        }
        Tile tile = level.getTile(bestX, bestY);
        float side = parse(System.getenv("HDDELVER_SIDE"), 3f);
        float rise = parse(System.getenv("HDDELVER_RISE"), 1.1f);
        float turn = parse(System.getenv("HDDELVER_TURN"), 0.6f);
        float surface = tile.floorHeight + 0.5f;
        Vector3 from = new Vector3(bestX + 0.5f + (float) Math.cos(turn) * side, surface + rise,
                bestY + 0.5f + (float) Math.sin(turn) * side);
        Vector3 to = new Vector3(bestX + 0.5f, surface, bestY + 0.5f);
        // With HDDELVER_LOOK=light the view faces the level's first fixed light from the pool's side.
        if ("light".equals(System.getenv("HDDELVER_LOOK")) && levelLights.size > 0) {
            Light light = levelLights.get(0);
            Vector3 lamp = new Vector3(light.x, light.z, light.y);
            Vector3 back = new Vector3(to).sub(lamp);
            back.y = 0f;
            back.nor().scl(side);
            from = new Vector3(lamp).add(back).add(0f, rise - 0.6f, 0f);
            to = lamp;
        }
        // The view behind the menus is steered by a camera placed in the level; take it out and steer.
        removeCameras(level.entities);
        removeCameras(level.non_collidable_entities);
        removeCameras(level.static_entities);
        PerspectiveCamera camera = GameManager.renderer.camera;
        camera.position.set(from);
        camera.up.set(0f, 1f, 0f);
        camera.lookAt(to);
        camera.update();
        if (!viewPlaced) {
            System.out.println("[Delver HD] looking at water at " + bestX + "," + bestY + " (" + bestCount
                    + " tiles near), floor " + tile.floorHeight + " ceiling " + tile.ceilHeight);
        }
        viewPlaced = true;
    }

    /** Counts, and with dig set turns to water, the open tiles within two of a spot that share its floor height. */
    private static int poolTiles(Level level, int x, int y, boolean dig) {
        Tile centre = level.getTileOrNull(x, y);
        if (centre == null || centre.blockMotion) return 0;
        int count = 0;
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                Tile tile = level.getTileOrNull(x + dx, y + dy);
                if (tile == null || tile.blockMotion || Math.abs(tile.floorHeight - centre.floorHeight) > 0.01f) continue;
                count++;
                if (dig && Math.abs(dx) + Math.abs(dy) < 4) {
                    tile.floorTex = 3;
                    tile.floorTexAtlas = null;
                    tile.floorHeight -= 0.12f;
                    tile.init(Level.Source.LEVEL_LOAD);
                }
            }
        }
        return count;
    }

    private static boolean isWater(Level level, int x, int y) {
        Tile tile = level.getTileOrNull(x, y);
        return tile != null && !tile.blockMotion && tile.data != null && tile.data.isWater;
    }

    private static void removeCameras(com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.entities.Entity> entities) {
        if (entities == null) return;
        for (int i = entities.size - 1; i >= 0; i--) {
            if (entities.get(i) instanceof com.interrupt.dungeoneer.entities.Camera) entities.removeIndex(i);
        }
    }

    /** For the dev tools: the figures and lights the filter was last given, in the level's terms. */
    String devFigures() {
        StringBuilder out = new StringBuilder("{\"figures\":[");
        for (int k = 0; k < figureCount; k++) {
            com.interrupt.dungeoneer.entities.Entity e = figureWho[k];
            if (k > 0) out.append(',');
            out.append("{\"class\":").append(DevTools.quote(e != null ? e.getClass().getSimpleName() : null))
                    .append(",\"x\":").append(DevTools.num(e != null ? e.x : 0f)).append(",\"y\":").append(DevTools.num(e != null ? e.y : 0f))
                    .append(",\"z\":").append(DevTools.num(e != null ? e.z : 0f))
                    .append(",\"wide\":").append(DevTools.num(figureAt[k * 4 + 3])).append(",\"tall\":").append(DevTools.num(figureTall[k * 3]))
                    .append(",\"shade\":").append(DevTools.num(figureTall[k * 3 + 1])).append(",\"listed\":").append(DevTools.num(figureTall[k * 3 + 2]))
                    .append(",\"ranked\":").append(DevTools.num(figureDistance[k])).append('}');
        }
        out.append("],\"leftOutAt\":").append(DevTools.num(figureLeftOut)).append(",\"torches\":[");
        for (int i = 0; i < fixedCount; i++) {
            if (i > 0) out.append(',');
            out.append("{\"x\":").append(DevTools.num(fixedAt[i * 3])).append(",\"y\":").append(DevTools.num(fixedAt[i * 3 + 2]))
                    .append(",\"h\":").append(DevTools.num(fixedAt[i * 3 + 1])).append(",\"range\":").append(DevTools.num(fixedColour[i * 4 + 3]))
                    .append(",\"strength\":").append(DevTools.num((fixedColour[i * 4] + fixedColour[i * 4 + 1] + fixedColour[i * 4 + 2]) / 3f)).append('}');
        }
        return out.append("]}").toString();
    }

    private void takeShots() {
        shotClock += Gdx.graphics.getDeltaTime();
        boolean touring = testRoom != null && testRoom.cycles();
        if (shotClock < (touring && shots > 0 ? 1.5f : 4f)) return;
        shotClock = 0f;
        shots++;
        System.out.println("[Delver HD] " + Gdx.graphics.getFramesPerSecond() + " frames a second");
        if (shots == 1 && System.getenv("HDDELVER_MENU") != null) {
            com.interrupt.dungeoneer.GameApplication.SetScreen(new com.interrupt.dungeoneer.screens.MainMenuScreen());
        }
        // This runs before the frame is drawn, so the finished picture is the one on screen.
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_FRONT);
        Pixmap picture = ScreenUtils.getFrameBufferPixmap(0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_BACK);
        Pixmap upright = new Pixmap(picture.getWidth(), picture.getHeight(), Pixmap.Format.RGB888);
        for (int y = 0; y < picture.getHeight(); y++) {
            upright.drawPixmap(picture, 0, y, 0, picture.getHeight() - 1 - y, picture.getWidth(), 1);
        }
        String name = touring ? TestRoom.nameOfPicture(shots) : "shot-" + shots;
        PixmapIO.writePNG(new FileHandle(shotFolder + "/" + name + ".png"), upright);
        picture.dispose();
        upright.dispose();
        if (testRoom != null) testRoom.pictureTaken(shots);
        if (shots >= (testRoom != null ? testRoom.picturesWanted() : 5)) Gdx.app.exit();
    }
}
