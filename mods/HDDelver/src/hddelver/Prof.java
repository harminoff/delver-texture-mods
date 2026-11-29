package hddelver;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Where the mod's own time goes, for the dev tools: start() at the top of a stretch of work, mark(name) after
 * each step, and each step's time is added to its name; averaged per frame. Only when the dev tools are on.
 */
final class Prof {
    static boolean on;
    private static long last, lastBytes;
    private static com.sun.management.ThreadMXBean threads;

    private static long bytes() {
        try {
            if (threads == null) threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            return threads.getThreadAllocatedBytes(Thread.currentThread().getId());
        } catch (Throwable unknown) {
            return 0;
        }
    }
    private static final Map<String, double[]> steps = new LinkedHashMap<String, double[]>();

    static void start() {
        if (!on) return;
        last = System.nanoTime();
        lastBytes = bytes();
    }

    static void mark(String name) {
        if (!on) return;
        long now = System.nanoTime();
        long nowBytes = bytes();
        double[] step = steps.get(name);
        if (step == null) steps.put(name, step = new double[4]);
        step[0] += (now - last) / 1e6;
        step[2] += (nowBytes - lastBytes) / 1024.0;
        last = now;
        lastBytes = bytes();   // what this call itself allocated isn't counted
    }

    /** Called once a frame: folds this frame's times into the averages. */
    static void frame() {
        if (!on) return;
        for (double[] step : steps.values()) {
            step[1] = step[1] * 0.95 + step[0] * 0.05;
            step[3] = step[3] * 0.95 + step[2] * 0.05;
            step[0] = 0;
            step[2] = 0;
        }
    }

    /** The steps taking more than a tenth of a millisecond a frame, slowest first, as JSON. */
    static String report() {
        StringBuilder out = new StringBuilder("{");
        java.util.List<Map.Entry<String, double[]>> all = new java.util.ArrayList<Map.Entry<String, double[]>>(steps.entrySet());
        java.util.Collections.sort(all, (a, b) -> Double.compare(b.getValue()[1], a.getValue()[1]));
        for (Map.Entry<String, double[]> each : all) {
            if (each.getValue()[1] < 0.1 && each.getValue()[3] < 2) continue;
            if (out.length() > 1) out.append(',');
            out.append('"').append(each.getKey()).append("\":[").append(String.format(java.util.Locale.ROOT, "%.2f,%.0f", each.getValue()[1], each.getValue()[3])).append(']');
        }
        return out.append('}').toString();
    }
}
