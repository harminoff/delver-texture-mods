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
 * Shade and shadow kept from frame to frame. Before the game draws the HD filter, the filter is run once
 * more in a mode of its own (u_pass 1) that works out only the shade where surfaces meet and the torch
 * shadows, blends them with what it worked out last frame for the same place in the level, and writes
 * them, with how far away each pixel is, into one of two pictures; the next frame reads that one and
 * writes the other. The filter proper then reads the shade from it instead of working it out again.
 */
final class ShadeHistory {
    /** Texture units: where last frame's shade is read in the shading pass, and this frame's in the filter. */
    static final int HISTORY_UNIT = 11, SHADE_UNIT = 12;

    private static final int GL_RGBA16F = 0x881A;

    private final int[] frameBuffers = new int[2];
    private final int[] textures = new int[2];
    private int width, height, current;
    private boolean made, kept;
    private boolean failed;
    private Mesh quad;
    private final Matrix4 flat = new Matrix4();
    private final IntBuffer ints = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asIntBuffer();

    boolean failed() {
        return failed;
    }

    /** Forget what was kept: the next frame starts afresh (a new level, a jump, a change of size). */
    void forget() {
        kept = false;
    }

    /**
     * Runs the shading pass with the filter's shader, which the game has just begun drawing with; leaves
     * the result bound at SHADE_UNIT and the shader set to read it. Everything the game had set (frame
     * buffer, viewport, blending, depth and stencil tests) is put back as it was.
     */
    void run(ShaderProgram shader, Texture picture, int w, int h, float frame) {
        // At half the screen's size each way: a quarter of the work. The filter proper fills it out again,
        // following the depth so shade doesn't spill over edges, and the samples turning a little each
        // frame put back the detail.
        int canvasW = picture.getWidth(), canvasH = picture.getHeight();
        w = Math.max(1, w / 2);
        h = Math.max(1, h / 2);
        if (failed) return;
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

            gl.glActiveTexture(GL20.GL_TEXTURE0 + HISTORY_UNIT);
            gl.glBindTexture(GL20.GL_TEXTURE_2D, textures[read]);
            gl.glActiveTexture(GL20.GL_TEXTURE0 + SHADE_UNIT);
            gl.glBindTexture(GL20.GL_TEXTURE_2D, 0);
            // The picture the filter reads (u_texture) is the one the game is about to draw with anyway.
            picture.bind(0);

            shader.setUniformMatrix("u_projTrans", flat);
            shader.setUniformf("u_resolution", canvasW, canvasH);
            shader.setUniformf("u_pass", 1f);
            shader.setUniformi("u_history", HISTORY_UNIT);
            shader.setUniformf("u_historyOn", kept ? 1f : 0f);
            float turn = (frame * 0.618034f) % 1f, shift = (frame * 0.754878f) % 1f;
            shader.setUniformf("u_jitter", turn - 0.5f, shift - 0.5f);
            quad.render(shader, GL20.GL_TRIANGLE_FAN);

            gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, wasBound);
            gl.glViewport(vx, vy, vw, vh);
            if (blend) gl.glEnable(GL20.GL_BLEND);
            if (depth) gl.glEnable(GL20.GL_DEPTH_TEST);
            if (stencil) gl.glEnable(GL20.GL_STENCIL_TEST);
            if (scissor) gl.glEnable(GL20.GL_SCISSOR_TEST);
            if (cull) gl.glEnable(GL20.GL_CULL_FACE);

            gl.glActiveTexture(GL20.GL_TEXTURE0 + SHADE_UNIT);
            gl.glBindTexture(GL20.GL_TEXTURE_2D, textures[write]);
            gl.glActiveTexture(GL20.GL_TEXTURE0);
            shader.setUniformf("u_pass", 0f);
            shader.setUniformi("u_shade", SHADE_UNIT);
            shader.setUniformf("u_shadeSize", w, h);
            shader.setUniformf("u_shadeOn", 1f);
            current = write;
            kept = true;
        } catch (Throwable problem) {
            failed = true;
            shader.setUniformf("u_pass", 0f);
            shader.setUniformf("u_shadeOn", 0f);
            System.out.println("[HD Delver] shade isn't kept from frame to frame: " + problem);
        }
    }

    private void make(int w, int h) {
        dispose();
        GL20 gl = Gdx.gl20;
        gl.glActiveTexture(GL20.GL_TEXTURE0 + HISTORY_UNIT);
        for (int i = 0; i < 2; i++) {
            textures[i] = gl.glGenTexture();
            gl.glBindTexture(GL20.GL_TEXTURE_2D, textures[i]);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MIN_FILTER, GL20.GL_LINEAR);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MAG_FILTER, GL20.GL_LINEAR);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_WRAP_S, GL20.GL_CLAMP_TO_EDGE);
            gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_WRAP_T, GL20.GL_CLAMP_TO_EDGE);
            // Half floats where the driver has them (all but the oldest): eight bits stall when blended a
            // little at a time, leaving faint ghosts that never clear.
            gl.glTexImage2D(GL20.GL_TEXTURE_2D, 0, GL_RGBA16F, w, h, 0, GL20.GL_RGBA, GL20.GL_FLOAT, null);
            frameBuffers[i] = gl.glGenFramebuffer();
            gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, frameBuffers[i]);
            gl.glFramebufferTexture2D(GL20.GL_FRAMEBUFFER, GL20.GL_COLOR_ATTACHMENT0, GL20.GL_TEXTURE_2D, textures[i], 0);
            if (gl.glCheckFramebufferStatus(GL20.GL_FRAMEBUFFER) != GL20.GL_FRAMEBUFFER_COMPLETE) {
                gl.glTexImage2D(GL20.GL_TEXTURE_2D, 0, GL20.GL_RGBA, w, h, 0, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, null);
                if (gl.glCheckFramebufferStatus(GL20.GL_FRAMEBUFFER) != GL20.GL_FRAMEBUFFER_COMPLETE) {
                    throw new IllegalStateException("the graphics driver refused a picture to keep shade in");
                }
            }
        }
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
        System.out.println("[HD Delver] shade is kept from frame to frame (" + w + "x" + h + ")");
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
