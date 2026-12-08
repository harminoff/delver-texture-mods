package hddelver;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;

/**
 * A copy of the picture so far, and of its depth, taken part-way through a frame: after the walls and
 * floors are drawn and before the water is. The water shader reads it to show what lies under the
 * surface and what is mirrored in it; it could not read the picture it is drawing into. Solid things the game
 * draws after the water (torches, pots) are drawn into the copy as well, so that they are mirrored.
 */
final class SceneCopy {
    /** Texture units the copy is left bound to; the game uses 0 to 3 and the depth for filters is on 4. */
    static final int COLOUR_UNIT = 5;
    static final int DEPTH_UNIT = 6;
    /** Past those the mod's own maps are on; any card that can make the copy has many more. */
    static final int SOFT_UNIT = 16;

    final int width;
    final int height;
    private int frame;
    private int colour;
    private int depth;
    /**
     * The copy made half as big eight times over, down to a 256th, each pixel the mean of the four it was: so blurred
     * that only broad patches of colour are left. The last is the one that is read.
     */
    private final int[] softFrames = new int[8], softColours = new int[8];

    SceneCopy(int width, int height) {
        this.width = width;
        this.height = height;
        int boundBefore = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);

        GL13.glActiveTexture(GL13.GL_TEXTURE0 + COLOUR_UNIT);
        colour = texture(GL11.GL_LINEAR);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + DEPTH_UNIT);
        depth = texture(GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH24_STENCIL8, width, height, 0,
                GL30.GL_DEPTH_STENCIL, GL30.GL_UNSIGNED_INT_24_8, (ByteBuffer) null);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);

        frame = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, frame);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colour, 0);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL11.GL_TEXTURE_2D, depth, 0);
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, boundBefore);
        if (status == GL30.GL_FRAMEBUFFER_COMPLETE) status = makeSoft(boundBefore);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            dispose();
            throw new IllegalStateException("the graphics driver refused a copy of the scene (status " + status + ")");
        }
    }

    private int makeSoft(int boundBefore) {
        int status = GL30.GL_FRAMEBUFFER_COMPLETE;
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + SOFT_UNIT);
        for (int i = 0; i < softFrames.length; i++) {
            softColours[i] = texture(GL11.GL_LINEAR);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, softSize(width, i), softSize(height, i), 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            softFrames[i] = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, softFrames[i]);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, softColours[i], 0);
            if (status == GL30.GL_FRAMEBUFFER_COMPLETE) status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        }
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, boundBefore);
        return status;
    }

    private static int softSize(int whole, int step) {
        return Math.max(1, whole >> step + 1);
    }

    /** Makes the blurred copy from the whole one, once everything is in that. The canvas stays the one being drawn into. */
    void soften(int canvasFrame) {
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        if (scissor) GL11.glDisable(GL11.GL_SCISSOR_TEST);
        int from = frame, wide = width, high = height;
        for (int i = 0; i < softFrames.length; i++) {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, from);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, softFrames[i]);
            GL30.glBlitFramebuffer(0, 0, wide, high, 0, 0, softSize(width, i), softSize(height, i), GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
            from = softFrames[i];
            wide = softSize(width, i);
            high = softSize(height, i);
        }
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, canvasFrame);
        if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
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

    /** Copies colour and depth from the canvas being drawn into, which stays the one being drawn into. */
    void takeFrom(int canvasFrame) {
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        if (scissor) GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, canvasFrame);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, frame);
        GL30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height,
                GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, canvasFrame);
        if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
    }

    /** Copies the depth alone again, once the water is drawn: smoke fades where it meets that, too. */
    void takeDepthFrom(int canvasFrame) {
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        if (scissor) GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, canvasFrame);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, frame);
        GL30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, canvasFrame);
        if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
    }

    /** What is drawn from now on goes into the copy, until the canvas is drawn into again. */
    void drawInto() {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, frame);
    }

    void bind() {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + COLOUR_UNIT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, colour);
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + DEPTH_UNIT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, depth);
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + SOFT_UNIT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, softColours[softColours.length - 1]);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
    }

    void dispose() {
        if (frame != 0) GL30.glDeleteFramebuffers(frame);
        if (colour != 0) GL11.glDeleteTextures(colour);
        if (depth != 0) GL11.glDeleteTextures(depth);
        frame = colour = depth = 0;
        for (int i = 0; i < softFrames.length; i++) {
            if (softFrames[i] != 0) GL30.glDeleteFramebuffers(softFrames[i]);
            if (softColours[i] != 0) GL11.glDeleteTextures(softColours[i]);
            softFrames[i] = softColours[i] = 0;
        }
    }
}
