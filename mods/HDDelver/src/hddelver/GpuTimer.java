package hddelver;

import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GLContext;

/**
 * How long the graphics card takes over a part of each frame, for the dev tools: the world drawn, and the HD
 * filter. A timer query is begun and ended round the part; its answer comes a frame or two later, so a few
 * are kept going round, and each read only once the card says it is ready (never waiting on it). Averaged
 * over the last second or so. Off (and costing nothing) unless the dev tools are on.
 */
final class GpuTimer {
    private static final int KEPT = 4;
    private final int[] queries = new int[KEPT];
    private final boolean[] waiting = new boolean[KEPT];
    private int next;
    private boolean open;
    private float average = -1f;
    private static Boolean supported;

    static boolean supported() {
        if (supported == null) {
            try {
                supported = GLContext.getCapabilities().OpenGL33 || GLContext.getCapabilities().GL_ARB_timer_query;
            } catch (Throwable unknown) {
                supported = false;
            }
        }
        return supported;
    }

    void begin() {
        if (open || !supported()) return;
        collect();
        if (waiting[next]) return;   // the card hasn't answered this one yet: skip a frame
        if (queries[next] == 0) queries[next] = GL15.glGenQueries();
        GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, queries[next]);
        open = true;
    }

    void end() {
        if (!open) return;
        GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
        waiting[next] = true;
        next = (next + 1) % KEPT;
        open = false;
    }

    private void collect() {
        for (int i = 0; i < KEPT; i++) {
            if (!waiting[i]) continue;
            if (GL15.glGetQueryObjecti(queries[i], GL15.GL_QUERY_RESULT_AVAILABLE) == 0) continue;
            long nanos = GL33.glGetQueryObjecti64(queries[i], GL15.GL_QUERY_RESULT);
            waiting[i] = false;
            float ms = nanos / 1e6f;
            average = average < 0f ? ms : average * 0.95f + ms * 0.05f;
        }
    }

    /** Milliseconds, averaged; -1 before the first answer. */
    float milliseconds() {
        return average;
    }
}
