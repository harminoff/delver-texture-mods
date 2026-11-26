package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;

/**
 * The picture the game draws a frame into, with one difference from the game's own: its depth is kept
 * in a texture, so a filter can read how far away each pixel is. The same texture holds the stencil
 * the game needs for its own passes.
 */
final class DepthCanvas extends FrameBuffer {
    /** The texture unit the depth is left bound to; the game's filters use 0 to 3. */
    static final int UNIT = 4;

    private static final int GL_DEPTH24_STENCIL8 = 0x88F0;
    private static final int GL_DEPTH_STENCIL = 0x84F9;
    private static final int GL_UNSIGNED_INT_24_8 = 0x84FA;

    private int depthTexture;

    DepthCanvas(int width, int height) {
        super(Pixmap.Format.RGBA8888, width, height, false, false);
        GL20 gl = Gdx.gl20;
        // Everything is done on our own texture unit, so what the game has bound stays bound.
        gl.glActiveTexture(GL20.GL_TEXTURE0 + UNIT);
        depthTexture = gl.glGenTexture();
        gl.glBindTexture(GL20.GL_TEXTURE_2D, depthTexture);
        gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MIN_FILTER, GL20.GL_NEAREST);
        gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MAG_FILTER, GL20.GL_NEAREST);
        gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_WRAP_S, GL20.GL_CLAMP_TO_EDGE);
        gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_WRAP_T, GL20.GL_CLAMP_TO_EDGE);
        gl.glTexImage2D(GL20.GL_TEXTURE_2D, 0, GL_DEPTH24_STENCIL8, width, height, 0,
                GL_DEPTH_STENCIL, GL_UNSIGNED_INT_24_8, null);

        gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, getFramebufferHandle());
        gl.glFramebufferTexture2D(GL20.GL_FRAMEBUFFER, GL20.GL_DEPTH_ATTACHMENT, GL20.GL_TEXTURE_2D, depthTexture, 0);
        gl.glFramebufferTexture2D(GL20.GL_FRAMEBUFFER, GL20.GL_STENCIL_ATTACHMENT, GL20.GL_TEXTURE_2D, depthTexture, 0);
        int status = gl.glCheckFramebufferStatus(GL20.GL_FRAMEBUFFER);
        gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, defaultFramebufferHandle);
        gl.glActiveTexture(GL20.GL_TEXTURE0);

        if (status != GL20.GL_FRAMEBUFFER_COMPLETE) {
            dispose();
            throw new IllegalStateException("the graphics driver refused a depth texture (status " + status + ")");
        }
    }

    /** Leaves the depth bound where a filter's u_depth looks for it. */
    void bindDepth() {
        GL20 gl = Gdx.gl20;
        gl.glActiveTexture(GL20.GL_TEXTURE0 + UNIT);
        gl.glBindTexture(GL20.GL_TEXTURE_2D, depthTexture);
        gl.glActiveTexture(GL20.GL_TEXTURE0);
    }

    @Override
    public void dispose() {
        if (depthTexture != 0) {
            Gdx.gl20.glDeleteTexture(depthTexture);
            depthTexture = 0;
        }
        super.dispose();
    }
}
