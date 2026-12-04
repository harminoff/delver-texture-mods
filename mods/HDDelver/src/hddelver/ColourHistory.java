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
 * The picture kept from frame to frame, for smooth edges (the mod's own temporal anti-aliasing). Each frame
 * the game draws the world a fraction of a pixel aside from the last (DepthCanvas moves it). Before the HD
 * filter is drawn, the filter is run once more in a mode of its own (u_pass 2) that blends the picture just
 * drawn with the one kept from last frame, where the same place was seen then, into one of two pictures;
 * that is copied back over the game's picture, so the filter and everything after it see the smoothed one,
 * and kept for the next frame, which writes the other.
 */
final class ColourHistory {
    /**
     * The texture unit last frame's picture is read from in the colour pass. Every unit is taken; this one
     * is ShadeHistory's, which only binds it for its own pass, run after this one.
     */
    static final int UNIT = ShadeHistory.HISTORY_UNIT;

    private static final int GL_RGBA16F = 0x881A;
    /** A step through a Halton sequence (bases 2 and 3) for each frame: points spread evenly over a pixel. */
    private static final float[] STEPS = new float[16];

    static {
        for (int i = 0; i < 8; i++) {
            STEPS[i * 2] = halton(i + 1, 2) - 0.5f;
            STEPS[i * 2 + 1] = halton(i + 1, 3) - 0.5f;
        }
    }

    private static float halton(int index, int base) {
        float result = 0f, part = 1f;
        while (index > 0) {
            part /= base;
            result += part * (index % base);
            index /= base;
        }
        return result;
    }

    private final int[] frameBuffers = new int[2];
    private final int[] textures = new int[2];
    private int width, height, current, step;
    private boolean made, kept, failed;
    private Mesh quad;
    private final Matrix4 flat = new Matrix4();
    private final IntBuffer ints = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asIntBuffer();

    boolean failed() {
        return failed;
    }

    /** Forget what was kept, and stop moving the picture: the next frame starts afresh. */
    void forget() {
        kept = false;
        DepthCanvas.jitterX = DepthCanvas.jitterY = 0f;
    }

    /**
     * Runs the colour pass with the filter's shader, which the game has just begun drawing with, and copies
     * the result over the picture. Everything the game had set is put back as it was. Then says where the
     * next frame is to be drawn.
     */
    void run(ShaderProgram shader, Texture picture) {
        if (failed) return;
        int w = picture.getWidth(), h = picture.getHeight();
        try {
            if (!made || w != width || h != height) make(w, h);
            GL20 gl = Gdx.gl20;
            int read = current, write = 1 - current;

            ints.clear();
            gl.glGetIntegerv(GL20.GL_FRAMEBUFFER_BINDING, ints);
            int wasBound = ints.get(0);
            ints.clear();
            gl.glGetIntegerv(GL20.GL_VIEWPORT, ints);
            int vx = ints.get(0), vy = ints.get(1), vw = ints.get(2), vh = ints.get(3);
            boolean blend = gl.glIsEnabled(GL20.GL_BLEND), depth = gl.glIsEnabled(GL20.GL_DEPTH_TEST);
            boolean stencil = gl.glIsEnabled(GL20.GL_STENCIL_TEST), scissor = gl.glIsEnabled(GL20.GL_SCISSOR_TEST);
            boolean cull = gl.glIsEnabled(GL20.GL_CULL_FACE);

            gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, frameBuffers[write]);
            gl.glViewport(0, 0, w, h);
            gl.glDisable(GL20.GL_BLEND);
            gl.glDisable(GL20.GL_DEPTH_TEST);
            gl.glDisable(GL20.GL_STENCIL_TEST);
            gl.glDisable(GL20.GL_SCISSOR_TEST);
            gl.glDisable(GL20.GL_CULL_FACE);

            gl.glActiveTexture(GL20.GL_TEXTURE0 + UNIT);
            gl.glBindTexture(GL20.GL_TEXTURE_2D, textures[read]);
            picture.bind(0);

            shader.setUniformMatrix("u_projTrans", flat);
            shader.setUniformf("u_resolution", w, h);
            shader.setUniformf("u_pass", 2f);
            shader.setUniformi("u_colourHistory", UNIT);
            shader.setUniformf("u_colourOn", kept ? 1f : 0f);
            quad.render(shader, GL20.GL_TRIANGLE_FAN);

            // The blended picture over the game's: copied from the frame buffer just drawn into, to the
            // picture's texture, bound on unit 0.
            picture.bind(0);
            gl.glCopyTexSubImage2D(GL20.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);

            gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, wasBound);
            gl.glViewport(vx, vy, vw, vh);
            if (blend) gl.glEnable(GL20.GL_BLEND);
            if (depth) gl.glEnable(GL20.GL_DEPTH_TEST);
            if (stencil) gl.glEnable(GL20.GL_STENCIL_TEST);
            if (scissor) gl.glEnable(GL20.GL_SCISSOR_TEST);
            if (cull) gl.glEnable(GL20.GL_CULL_FACE);
            gl.glActiveTexture(GL20.GL_TEXTURE0 + UNIT);
            gl.glBindTexture(GL20.GL_TEXTURE_2D, 0);
            gl.glActiveTexture(GL20.GL_TEXTURE0);
            shader.setUniformf("u_pass", 0f);
            current = write;
            kept = true;

            // Where the next frame is drawn: a fraction of a pixel aside, a different fraction each frame.
            step = (step + 1) % 8;
            DepthCanvas.jitterX = STEPS[step * 2];
            DepthCanvas.jitterY = STEPS[step * 2 + 1];
        } catch (Throwable problem) {
            failed = true;
            DepthCanvas.jitterX = DepthCanvas.jitterY = 0f;
            shader.setUniformf("u_pass", 0f);
            System.out.println("[Delver HD] edges aren't smoothed from frame to frame: " + problem);
        }
    }

    private void make(int w, int h) {
        dispose();
        GL20 gl = Gdx.gl20;
        gl.glActiveTexture(GL20.GL_TEXTURE0 + UNIT);
        for (int i = 0; i < 2; i++) {
            textures[i] = gl.glGenTexture();
            gl.glBindTexture(GL20.GL_TEXTURE_2D, textures[i]);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MIN_FILTER, GL20.GL_LINEAR);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MAG_FILTER, GL20.GL_LINEAR);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_WRAP_S, GL20.GL_CLAMP_TO_EDGE);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_WRAP_T, GL20.GL_CLAMP_TO_EDGE);
            // Half floats: eight bits would cut off light past full and stall when blended a little at a time.
            gl.glTexImage2D(GL20.GL_TEXTURE_2D, 0, GL_RGBA16F, w, h, 0, GL20.GL_RGBA, GL20.GL_FLOAT, null);
            frameBuffers[i] = gl.glGenFramebuffer();
            gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, frameBuffers[i]);
            gl.glFramebufferTexture2D(GL20.GL_FRAMEBUFFER, GL20.GL_COLOR_ATTACHMENT0, GL20.GL_TEXTURE_2D, textures[i], 0);
            if (gl.glCheckFramebufferStatus(GL20.GL_FRAMEBUFFER) != GL20.GL_FRAMEBUFFER_COMPLETE) {
                gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, 0);
                gl.glActiveTexture(GL20.GL_TEXTURE0);
                throw new IllegalStateException("the graphics driver refused a picture to keep");
            }
        }
        gl.glBindTexture(GL20.GL_TEXTURE_2D, 0);
        gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, 0);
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
        kept = false;
        System.out.println("[Delver HD] edges are smoothed from frame to frame (" + w + "x" + h + ")");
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
