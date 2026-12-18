package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * The filter's soft light at half the screen's size each way. Before the game draws the HD filter, the filter
 * is run twice more in modes of its own: u_pass 3 works out the haze round torches (and how far away each
 * pixel is), u_pass 4 the light passed on between surfaces and the mist, each into a picture of its own a
 * quarter of the screen's pixels. The filter proper then reads them back, following the depth so nothing
 * spills over an edge, instead of working them out for every pixel. All three are soft, so the smaller
 * pictures hardly show; in the open land of Delver: Expeditions they were over a millisecond of the
 * graphics card's time each frame. c_halfLight 0 goes back to every pixel.
 */
final class HalfLight {
    /** Texture units the filter reads the two pictures from. */
    static final int UNIT_A = 19, UNIT_B = 20;
    /** False when the graphics card can't read that many textures at once. */
    static boolean fits = true;

    private static final int GL_RGBA16F = 0x881A;

    private final int[] frameBuffers = new int[2];
    private final int[] textures = new int[2];
    private int width, height;
    private boolean made, failed;
    private Mesh quad;
    private final Matrix4 flat = new Matrix4();
    private final IntBuffer ints = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asIntBuffer();

    boolean failed() {
        return failed;
    }

    /**
     * Runs both passes with the filter's shader, which the game has just begun drawing with, and leaves the
     * shader set to read them. Everything the game had set (frame buffer, viewport, blending, depth and
     * stencil tests) is put back as it was.
     */
    void run(ShaderProgram shader, Texture picture, int w, int h) {
        int canvasW = picture.getWidth(), canvasH = picture.getHeight();
        w = Math.max(1, w / 2);
        h = Math.max(1, h / 2);
        if (failed || !fits) {
            off(shader);
            return;
        }
        try {
            if (!made || w != width || h != height) make(w, h);
            GL20 gl = Gdx.gl20;

            ints.clear();
            gl.glGetIntegerv(GL20.GL_FRAMEBUFFER_BINDING, ints);
            int wasBound = ints.get(0);
            ints.clear();
            gl.glGetIntegerv(GL20.GL_VIEWPORT, ints);
            int vx = ints.get(0), vy = ints.get(1), vw = ints.get(2), vh = ints.get(3);
            boolean blend = gl.glIsEnabled(GL20.GL_BLEND), depth = gl.glIsEnabled(GL20.GL_DEPTH_TEST);
            boolean stencil = gl.glIsEnabled(GL20.GL_STENCIL_TEST), scissor = gl.glIsEnabled(GL20.GL_SCISSOR_TEST);
            boolean cull = gl.glIsEnabled(GL20.GL_CULL_FACE);

            gl.glViewport(0, 0, w, h);
            gl.glDisable(GL20.GL_BLEND);
            gl.glDisable(GL20.GL_DEPTH_TEST);
            gl.glDisable(GL20.GL_STENCIL_TEST);
            gl.glDisable(GL20.GL_SCISSOR_TEST);
            gl.glDisable(GL20.GL_CULL_FACE);
            // Neither picture may be read while it is drawn into.
            for (int unit : new int[] {UNIT_A, UNIT_B}) {
                gl.glActiveTexture(GL20.GL_TEXTURE0 + unit);
                gl.glBindTexture(GL20.GL_TEXTURE_2D, 0);
            }
            // The picture the filter reads (u_texture) is the one the game is about to draw with anyway.
            picture.bind(0);

            shader.setUniformMatrix("u_projTrans", flat);
            shader.setUniformf("u_resolution", canvasW, canvasH);
            shader.setUniformf("u_lightOn", 0f);
            for (int i = 0; i < 2; i++) {
                gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, frameBuffers[i]);
                shader.setUniformf("u_pass", 3f + i);
                quad.render(shader, GL20.GL_TRIANGLE_FAN);
            }

            gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, wasBound);
            gl.glViewport(vx, vy, vw, vh);
            if (blend) gl.glEnable(GL20.GL_BLEND);
            if (depth) gl.glEnable(GL20.GL_DEPTH_TEST);
            if (stencil) gl.glEnable(GL20.GL_STENCIL_TEST);
            if (scissor) gl.glEnable(GL20.GL_SCISSOR_TEST);
            if (cull) gl.glEnable(GL20.GL_CULL_FACE);

            gl.glActiveTexture(GL20.GL_TEXTURE0 + UNIT_A);
            gl.glBindTexture(GL20.GL_TEXTURE_2D, textures[0]);
            gl.glActiveTexture(GL20.GL_TEXTURE0 + UNIT_B);
            gl.glBindTexture(GL20.GL_TEXTURE_2D, textures[1]);
            gl.glActiveTexture(GL20.GL_TEXTURE0);
            shader.setUniformf("u_pass", 0f);
            shader.setUniformi("u_lightA", UNIT_A);
            shader.setUniformi("u_lightB", UNIT_B);
            shader.setUniformf("u_lightSize", w, h);
            shader.setUniformf("u_lightOn", 1f);
        } catch (Throwable problem) {
            failed = true;
            off(shader);
            System.out.println("[Delver HD] soft light isn't worked out at half size: " + problem);
        }
    }

    /** The filter works the soft light out for every pixel. */
    static void off(ShaderProgram shader) {
        if (shader.hasUniform("u_lightOn")) shader.setUniformf("u_lightOn", 0f);
        if (shader.hasUniform("u_pass")) shader.setUniformf("u_pass", 0f);
    }

    private void make(int w, int h) {
        dispose();
        GL20 gl = Gdx.gl20;
        gl.glActiveTexture(GL20.GL_TEXTURE0 + UNIT_A);
        for (int i = 0; i < 2; i++) {
            textures[i] = gl.glGenTexture();
            gl.glBindTexture(GL20.GL_TEXTURE_2D, textures[i]);
            // Read four pixels at a time by the filter itself, each at its middle: no blending between them.
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MIN_FILTER, GL20.GL_NEAREST);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MAG_FILTER, GL20.GL_NEAREST);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_WRAP_S, GL20.GL_CLAMP_TO_EDGE);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_WRAP_T, GL20.GL_CLAMP_TO_EDGE);
            // Half floats: the distance in the first goes well past one, and the haze is kept as fine as the
            // filter has it.
            gl.glTexImage2D(GL20.GL_TEXTURE_2D, 0, GL_RGBA16F, w, h, 0, GL20.GL_RGBA, GL20.GL_FLOAT, null);
            frameBuffers[i] = gl.glGenFramebuffer();
            gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, frameBuffers[i]);
            gl.glFramebufferTexture2D(GL20.GL_FRAMEBUFFER, GL20.GL_COLOR_ATTACHMENT0, GL20.GL_TEXTURE_2D, textures[i], 0);
            if (gl.glCheckFramebufferStatus(GL20.GL_FRAMEBUFFER) != GL20.GL_FRAMEBUFFER_COMPLETE) {
                gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, 0);
                throw new IllegalStateException("the graphics driver refused a half-float picture");
            }
        }
        gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, 0);
        gl.glBindTexture(GL20.GL_TEXTURE_2D, 0);
        gl.glActiveTexture(GL20.GL_TEXTURE0);
        if (quad == null) {
            quad = new Mesh(true, 4, 0, VertexAttribute.Position(), VertexAttribute.ColorPacked(), VertexAttribute.TexCoords(0));
            float white = com.badlogic.gdx.graphics.Color.WHITE.toFloatBits();
            quad.setVertices(new float[] {
                    -1f, -1f, 0f, white, 0f, 0f,
                    1f, -1f, 0f, white, 1f, 0f,
                    1f, 1f, 0f, white, 1f, 1f,
                    -1f, 1f, 0f, white, 0f, 1f});
        }
        width = w;
        height = h;
        made = true;
        System.out.println("[Delver HD] haze, mist and bounce are worked out at half size (" + w + "x" + h + ")");
    }

    void dispose() {
        GL20 gl = Gdx.gl20;
        for (int i = 0; i < 2; i++) {
            if (frameBuffers[i] != 0) gl.glDeleteFramebuffer(frameBuffers[i]);
            if (textures[i] != 0) gl.glDeleteTexture(textures[i]);
            frameBuffers[i] = 0;
            textures[i] = 0;
        }
        made = false;
    }
}
