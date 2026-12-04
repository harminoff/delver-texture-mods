package hddelver;

import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.GLFrameBuffer;

/**
 * A picture to draw into whose colour is kept in half floats, so light brighter than full is kept as it
 * is instead of being cut off at the top. Used for the game's blurred copies of the frame, which the HD
 * filter's glow is made from: in eight bits a torch's flame and a sunlit wall count the same.
 */
final class FloatPicture extends FrameBuffer {
    static final int GL_RGBA16F = 0x881A;

    FloatPicture(int width, int height) {
        super(colour(width, height, true));
    }

    /** What a picture is made of: its colour alone, in half floats or the game's eight bits. */
    static GLFrameBuffer.FrameBufferBuilder colour(int width, int height, boolean floats) {
        GLFrameBuffer.FrameBufferBuilder builder = new GLFrameBuffer.FrameBufferBuilder(width, height);
        if (floats) builder.addColorTextureAttachment(GL_RGBA16F, GL20.GL_RGBA, GL20.GL_FLOAT);
        else builder.addBasicColorTextureAttachment(Pixmap.Format.RGBA8888);
        return builder;
    }
}
