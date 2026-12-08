package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Decoration;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.GlRenderer;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.tiles.Tile;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;

/**
 * What the player holds, as the water by them mirrors it. The game draws it last of all, over everything, so the
 * water's copy of the room has none of it, and the side of it that the water shows is the one the eye can't see.
 * So it is drawn once more before the water is, upside down below the surface, into a picture of its own that the
 * water shader lays over the rest of what it mirrors.
 *
 * The game poses the hand only after the water is drawn. The pose used is the one of the frame before, kept as it
 * lies before the eye, so that it turns with the view and is never seen to lag behind it.
 */
final class HeldMirror {
    /** The texture units the picture and its depth are left bound to; see SceneCopy for the others. */
    static final int UNIT = 17, DEPTH_UNIT = 18;
    /** The field of view the game draws the hands with, whatever the player's own. */
    private static final float HAND_VIEW = 60f;
    /** With the eye this far above the water, in tiles, what is held is mirrored straight below, off the screen. */
    private static final float HIGHEST = 1.3f;

    /** One hand's: what was drawn in it last frame, and how it lay before the eye. */
    private static final class Hand {
        Item item;
        DrawableMesh mesh;
        final Matrix4 pose = new Matrix4();
    }

    private final Hand main = new Hand(), off = new Hand();
    private final FlatPicture mainFlat = new FlatPicture(), offFlat = new FlatPicture();
    private static java.lang.reflect.Field placing;

    private int width, height, frame, colour, depth;
    private boolean failed, announced;
    /** Whether there is something in the picture this frame. */
    private boolean on;
    /** The height of the water it is mirrored in: its tile's, and that of the surface as drawn, lifted and rolling. */
    private float tileHeight, surface;

    private final Matrix4 toLevel = new Matrix4(), wider = new Matrix4(), flip = new Matrix4(), through = new Matrix4();
    private final Matrix4 kept = new Matrix4(), lights = new Matrix4(), work = new Matrix4();
    private final Vector3 at = new Vector3(), across = new Vector3(), up = new Vector3();
    private final Quaternion facing = new Quaternion();
    private float[] keptLights;
    private final java.nio.IntBuffer sixteen = com.badlogic.gdx.utils.BufferUtils.newIntBuffer(16);
    private final java.nio.FloatBuffer clear = com.badlogic.gdx.utils.BufferUtils.newFloatBuffer(16);

    /** Called once a frame has been drawn, with the mod's models still in: how the hands were posed is kept. */
    void drawEnds(GlRenderer renderer, boolean drawn) {
        if (failed) return;
        try {
            Player player = Game.instance != null ? Game.instance.player : null;
            if (!drawn || player == null || renderer == null || renderer.camera == null || renderer.cutsceneCamera != null && renderer.cutsceneCamera.isActive) {
                main.item = off.item = null;
                return;
            }
            Item held = player.GetHeldItem();
            keep(main, mainFlat, held, player, renderer.camera, false);
            keep(off, offFlat, player.isHoldingTwoHanded() ? null : player.GetHeldOffhandItem(), player, renderer.camera, true);
        } catch (Throwable problem) {
            fail(problem);
        }
    }

    private void keep(Hand hand, FlatPicture flat, Item item, Player player, PerspectiveCamera camera, boolean left) throws Exception {
        hand.item = null;
        if (item == null) return;
        if (item.drawable instanceof DrawableMesh) {
            hand.mesh = (DrawableMesh) item.drawable;
            Matrix4 place = (Matrix4) placing().get(hand.mesh);
            if (place == null) return;
            hand.pose.set(camera.view).mul(place);
        } else {
            if (player.invisible) return;
            TextureAtlas atlas = item.getTextureAtlas();
            if (atlas == null || atlas.filename == null) return;
            // As the game has just posed the picture: it leaves the item a little over it, carried along.
            int frames = 0;
            float turnX = 0f, turnY = 0f, turnZ = 0f;
            com.interrupt.dungeoneer.gfx.animation.lerp3d.LerpedAnimation moving = player.handAnimation;
            if (!left && moving != null) {
                turnX = moving.curRotation.x;
                turnY = moving.curRotation.y;
                turnZ = moving.curRotation.z;
                frames = moving.getTexOffset();
            } else if (left && item instanceof Weapon) {
                moving = Game.animationManager.getAnimation(((Weapon) item).attackAnimation);
                if (moving != null) {
                    Vector3 turned = moving.frames.get(0).rotation;
                    turnX = turned.x;
                    turnY = turned.y;
                    turnZ = turned.z;
                    frames = moving.curTexOffset;
                }
            }
            if (!flat.show(item.getHeldInventoryTextureRegion(frames), atlas.filename, left)) return;
            flat.fullbrite = item.fullbrite;
            flat.color = item.color;
            flat.x = item.x - player.xa;
            flat.y = item.y - player.ya;
            flat.z = item.z - player.za - 0.35f;
            across.set(camera.up).crs(camera.direction).nor();
            up.set(camera.direction).crs(across).nor();
            Vector3 away = camera.direction;
            facing.setFromAxes(across.x, up.x, away.x, across.y, up.y, away.y, across.z, up.z, away.z);
            float turn = left ? (item instanceof Weapon ? -100f : -150f) : (item instanceof Decoration ? 150f : 100f);
            float size = item.scale * atlas.scale * 0.5f;
            work.setToTranslation(flat.x, flat.z, flat.y).rotate(facing).rotate(Vector3.Y, turn)
                    .rotate(Vector3.X, turnX).rotate(Vector3.Y, turnY).rotate(Vector3.Z, turnZ).scale(size, size, size);
            hand.mesh = flat;
            hand.pose.set(camera.view).mul(work);
        }
        hand.item = item;
    }

    private static java.lang.reflect.Field placing() throws Exception {
        if (placing == null) {
            placing = DrawableMesh.class.getDeclaredField("modelView");
            placing.setAccessible(true);
        }
        return placing;
    }

    /** Draws what is held as the water by the player mirrors it. The canvas stays the one being drawn into. */
    void draw(GlRenderer renderer, Level level, int canvasWidth, int canvasHeight) {
        on = false;
        if (failed || level == null || (main.item == null && off.item == null)) return;
        try {
            Player player = Game.instance != null ? Game.instance.player : null;
            if (player == null) return;
            if (main.item != player.GetHeldItem()) main.item = null;
            if (off.item != player.GetHeldOffhandItem()) off.item = null;
            // The mod's model goes in anew each frame, and may not have.
            if (main.item != null && main.mesh != mainFlat && main.item.drawable != main.mesh) main.item = null;
            if (off.item != null && off.mesh != offFlat && off.item.drawable != off.mesh) off.item = null;
            if (main.item == null && off.item == null || !findWater(level, renderer.camera)) return;
            drawHands(renderer, canvasWidth, canvasHeight);
            on = true;
            if (!announced) {
                announced = true;
                System.out.println("[Delver HD] water mirrors what you hold");
            }
        } catch (Throwable problem) {
            fail(problem);
        }
    }

    private void fail(Throwable problem) {
        failed = true;
        on = false;
        System.out.println("[Delver HD] what you hold isn't mirrored in water: " + problem);
    }

    /** The water to mirror it in: what the player stands in, or the nearest beside them. */
    private boolean findWater(Level level, PerspectiveCamera camera) {
        Vector3 eye = camera.position;
        int x = (int) Math.floor(eye.x), y = (int) Math.floor(eye.z);
        float nearest = Float.MAX_VALUE;
        for (int j = -1; j <= 1; j++) {
            for (int i = -1; i <= 1; i++) {
                Tile tile = level.getTileOrNull(x + i, y + j);
                if (tile == null || tile.blockMotion || tile.data == null || !tile.data.isWater || tile.data.isLava) continue;
                float above = eye.y - tile.floorHeight;
                if (above <= 0f || above > HIGHEST) continue;
                float dx = Math.max(Math.max(x + i - eye.x, eye.x - (x + i + 1)), 0f);
                float dy = Math.max(Math.max(y + j - eye.z, eye.z - (y + j + 1)), 0f);
                // A little for how far below it is, too: the higher of two beside each other.
                float far = dx * dx + dy * dy + above * 0.01f;
                if (far < nearest) {
                    nearest = far;
                    tileHeight = tile.floorHeight;
                }
            }
        }
        return nearest < Float.MAX_VALUE;
    }

    private void drawHands(GlRenderer renderer, int canvasWidth, int canvasHeight) throws Exception {
        PerspectiveCamera camera = renderer.camera;
        int canvas = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING), sheet = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        ready(Math.max(1, canvasWidth / 2), Math.max(1, canvasHeight / 2), canvas, sheet);

        // From the hand's place before the eye into the level. The hands are drawn with a narrower view than the level
        // is: made that much wider in the level's view, what is held is where it is seen to be, and its image under it.
        float wide = (float) (Math.tan(Math.toRadians(camera.fieldOfView * 0.5)) / Math.tan(Math.toRadians(HAND_VIEW * 0.5)));
        toLevel.set(camera.view).inv().mul(wider.setToScaling(wide, wide, 1f));
        (main.item != null ? main : off).pose.getTranslation(at).mul(toLevel);
        surface = tileHeight + waveAt(at.x, at.z, GlRenderer.time * 62f);
        // Mirrored in the surface, and seen as the level is.
        flip.idt().val[Matrix4.M11] = -1f;
        flip.val[Matrix4.M13] = 2f * surface;
        through.set(camera.combined).mul(flip).mul(toLevel);
        float[] m = through.val, l = toLevel.val;
        // Upside down in the picture: mirrored twice over, its faces and their light are the right way round again.
        // And nothing is nearer than the surface: what dips below it isn't mirrored in it.
        for (int c = 0; c < 4; c++) {
            m[c * 4 + 1] = -m[c * 4 + 1];
            m[c * 4 + 2] = l[c * 4 + 1] - (c == 3 ? surface : 0f) - m[c * 4 + 3];
        }

        int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        boolean culled = Gdx.gl.glIsEnabled(GL20.GL_CULL_FACE), blended = Gdx.gl.glIsEnabled(GL20.GL_BLEND);
        boolean deep = Gdx.gl.glIsEnabled(GL20.GL_DEPTH_TEST), cut = Gdx.gl.glIsEnabled(GL20.GL_SCISSOR_TEST);
        boolean writes = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        sixteen.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, sixteen);
        int vx = sixteen.get(0), vy = sixteen.get(1), vw = sixteen.get(2), vh = sixteen.get(3);
        clear.clear();
        GL11.glGetFloat(GL11.GL_COLOR_CLEAR_VALUE, clear);

        kept.set(camera.combined);
        lightsThrough(camera);
        try {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, frame);
            Gdx.gl.glViewport(0, 0, width, height);
            if (cut) Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
            if (blended) Gdx.gl.glDisable(GL20.GL_BLEND);
            Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
            Gdx.gl.glDepthMask(true);
            Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
            Gdx.gl.glClearColor(0f, 0f, 0f, 0f);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);
            camera.combined.set(through);
            drawHand(renderer, main, mainFlat);
            drawHand(renderer, off, offFlat);
        } finally {
            camera.combined.set(kept);
            float[] places = GlRenderer.lightPositions;
            if (keptLights != null && places != null) System.arraycopy(keptLights, 0, places, 0, places.length);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, canvas);
            Gdx.gl.glViewport(vx, vy, vw, vh);
            Gdx.gl.glClearColor(clear.get(0), clear.get(1), clear.get(2), clear.get(3));
            Gdx.gl.glDepthFunc(depthFunc);
            Gdx.gl.glDepthMask(writes);
            if (!deep) Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
            if (cut) Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
            if (blended) Gdx.gl.glEnable(GL20.GL_BLEND);
            if (culled) Gdx.gl.glEnable(GL20.GL_CULL_FACE);
            else Gdx.gl.glDisable(GL20.GL_CULL_FACE);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, sheet);
            GlRenderer.clearBoundTexture();
        }
    }

    /** How far above its tile's height the surface is drawn at a place: what water.vert adds at the tile's corners, between. */
    private static float waveAt(float x, float z, float time) {
        float i = (float) Math.floor(x), j = (float) Math.floor(z), u = x - i, v = z - j;
        return (wave(i, j, time) * (1f - u) + wave(i + 1f, j, time) * u) * (1f - v)
                + (wave(i, j + 1f, time) * (1f - u) + wave(i + 1f, j + 1f, time) * u) * v;
    }

    private static float wave(float x, float z, float time) {
        return 0.05f + 0.1f * (float) (8.0 * 0.055 * 0.5 * Math.cos(2.0 * x + 2.0 * z + 0.05 * time)
                - 8.0 * 0.015 * 0.8 * Math.cos(0.8 * x - 3.2 * z + 0.1 * time));
    }

    private void drawHand(GlRenderer renderer, Hand hand, FlatPicture flat) throws Exception {
        if (hand.item == null) return;
        if (hand.mesh == flat) Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        else Gdx.gl.glEnable(GL20.GL_CULL_FACE);
        Matrix4 place = (Matrix4) placing().get(hand.mesh);
        if (place == null) placing().set(hand.mesh, place = new Matrix4());
        work.set(place);
        place.set(hand.pose);
        try {
            renderer.renderMesh(hand.mesh, GlRenderer.modelShaderInfo);
        } finally {
            place.set(work);
        }
    }

    /**
     * The shader is given where the moving lights are as the view bends them, and works back from that with the view
     * a thing is drawn with: for this one they are bent afresh, all of them, the mod's own too.
     */
    private void lightsThrough(PerspectiveCamera camera) {
        float[] places = GlRenderer.lightPositions;
        if (places == null) return;
        if (keptLights == null || keptLights.length != places.length) keptLights = new float[places.length];
        System.arraycopy(places, 0, keptLights, 0, places.length);
        lights.set(through).mul(camera.view);
        noDivide(lights);
        work.set(camera.combined);
        noDivide(work);
        lights.mul(work.inv());
        for (int i = 0; i + 2 < places.length; i += 3) {
            at.set(places[i], places[i + 1], places[i + 2]).mul(lights);
            places[i] = at.x;
            places[i + 1] = at.y;
            places[i + 2] = at.z;
        }
    }

    private static void noDivide(Matrix4 m) {
        m.val[Matrix4.M30] = m.val[Matrix4.M31] = m.val[Matrix4.M32] = 0f;
        m.val[Matrix4.M33] = 1f;
    }

    /** Tells the water shader whether there is a picture this frame, of which water's, and how far the eye is above that. */
    void give(com.badlogic.gdx.graphics.glutils.ShaderProgram shader, float eye) {
        if (!shader.hasUniform("u_heldMirror")) return;
        shader.setUniformi("u_heldMirror", UNIT);
        shader.setUniformi("u_heldDepth", DEPTH_UNIT);
        shader.setUniformf("u_heldOn", on ? 1f : 0f, tileHeight, eye - surface);
        if (!on) return;
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + UNIT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, colour);
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + DEPTH_UNIT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, depth);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
    }

    private void ready(int wide, int high, int canvas, int sheet) {
        if (frame != 0 && wide == width && high == height) return;
        dispose();
        width = wide;
        height = high;
        colour = texture(GL11.GL_LINEAR);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        depth = texture(GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH24_STENCIL8, width, height, 0,
                GL30.GL_DEPTH_STENCIL, GL30.GL_UNSIGNED_INT_24_8, (ByteBuffer) null);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sheet);
        frame = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, frame);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colour, 0);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL11.GL_TEXTURE_2D, depth, 0);
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, canvas);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            dispose();
            throw new IllegalStateException("the graphics driver refused a picture for it (status " + status + ")");
        }
    }

    private static int texture(int filter) {
        int made = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, made);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        return made;
    }

    void dispose() {
        if (frame != 0) GL30.glDeleteFramebuffers(frame);
        if (colour != 0) GL11.glDeleteTextures(colour);
        if (depth != 0) GL11.glDeleteTextures(depth);
        frame = colour = depth = 0;
    }

    /** A thing held flat: its picture, one square, the way round the game draws it in that hand. */
    private static final class FlatPicture extends DrawableMesh {
        private final float[] corners = new float[4 * 6];
        private Mesh square;
        private float u, v, u2, v2;
        private boolean left;

        FlatPicture() {
            super("hd-held-flat", "");
            couldLoad = false;
        }

        boolean show(TextureRegion region, String sheet, boolean inLeft) {
            if (region == null) return false;
            textureFile = sheet;
            if (square != null && left == inLeft && u == region.getU() && v == region.getV() && u2 == region.getU2() && v2 == region.getV2()) {
                loadedMesh = square;
                return true;
            }
            left = inLeft;
            u = region.getU();
            v = region.getV();
            u2 = region.getU2();
            v2 = region.getV2();
            if (square == null) {
                square = new Mesh(false, 4, 6, new VertexAttribute(VertexAttributes.Usage.Position, 3, "a_position"),
                        new VertexAttribute(VertexAttributes.Usage.ColorPacked, 4, "a_color"),
                        new VertexAttribute(VertexAttributes.Usage.TextureCoordinates, 2, "a_texCoord0"));
                square.setIndices(new short[] {0, 1, 2, 2, 3, 0});
            }
            float white = com.badlogic.gdx.graphics.Color.WHITE.toFloatBits(), side = left ? -0.5f : 0.5f;
            corner(0, -side, -0.5f, white, u, v2);
            corner(1, side, -0.5f, white, u2, v2);
            corner(2, side, 0.5f, white, u2, v);
            corner(3, -side, 0.5f, white, u, v);
            square.setVertices(corners);
            loadedMesh = square;
            return true;
        }

        private void corner(int which, float x, float y, float colour, float across, float down) {
            int i = which * 6;
            corners[i] = x;
            corners[i + 1] = y;
            corners[i + 2] = 0f;
            corners[i + 3] = colour;
            corners[i + 4] = across;
            corners[i + 5] = down;
        }

        @Override
        public void update(Entity e) {
            // Posed by drawEnds, from how the game has drawn it.
        }
    }
}
