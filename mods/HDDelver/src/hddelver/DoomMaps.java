package hddelver;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;

/**
 * Keeps the texture maps of Doom Delver's imported maps up to date: when an import has added textures that have none
 * yet, or the rules they are made by have changed, they are made in a process of their own while the game goes on.
 * Looks as the game starts and every few seconds after, and only at when files changed. Nothing here touches the game;
 * ready() says when there are new maps to show.
 */
final class DoomMaps {
    private static final long EVERY = 5000, SETTLED = 5000;
    private volatile boolean ready;
    private long lookedAt = -1;
    private int failures;

    void start() {
        Thread watch = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    while (failures < 3) {
                        look();
                        Thread.sleep(EVERY);
                    }
                } catch (InterruptedException stopped) {
                    // The game is closing.
                } catch (Throwable problem) {
                    System.out.println("[Delver HD] maps for Doom's textures are no longer looked after: " + problem);
                }
            }
        }, "Delver HD Doom maps");
        watch.setDaemon(true);
        watch.setPriority(Thread.MIN_PRIORITY);
        watch.start();
    }

    /** Whether new maps were made since this was last asked. */
    boolean ready() {
        if (!ready) return false;
        ready = false;
        return true;
    }

    private void look() throws InterruptedException {
        File mod = new File("mods", MapMaker.DOOM_MAPS);
        // An import writes this list last, and touches it whenever it adds a texture.
        long changed = new File(mod, MapMaker.DOOM_ART).lastModified() + new File(mod, "data/walltextures.dat").lastModified();
        if (changed == 0 || changed == lookedAt) return;
        long now = System.currentTimeMillis();
        if (now - new File(mod, MapMaker.DOOM_ART).lastModified() < SETTLED) return;   // perhaps still being written
        if (MapMaker.doomStale(mod)) {
            if (!make()) {
                failures++;
                return;
            }
            ready = true;
        }
        lookedAt = changed;
    }

    private static boolean make() throws InterruptedException {
        System.out.println("[Delver HD] making maps for Doom Delver's imported textures");
        long before = System.currentTimeMillis();
        String last = "";
        int code;
        try {
            File bin = new File(System.getProperty("java.home"), "bin");
            File java = new File(bin, "javaw.exe");
            if (!java.isFile()) java = new File(bin, "java");
            File classes = new File(DoomMaps.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            final Process work = new ProcessBuilder(java.getPath(), "-Xmx768m", "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8",
                    "-cp", classes.getPath(), "hddelver.MapsWork", "doom").redirectErrorStream(true).start();
            Thread stop = new Thread(work::destroy);
            Runtime.getRuntime().addShutdownHook(stop);
            work.getOutputStream().close();
            BufferedReader said = new BufferedReader(new InputStreamReader(work.getInputStream(), "UTF-8"));
            for (String line = said.readLine(); line != null; line = said.readLine()) if (!line.startsWith("@progress")) last = line;
            code = work.waitFor();
            try {
                Runtime.getRuntime().removeShutdownHook(stop);
            } catch (IllegalStateException closing) {
                return false;
            }
        } catch (InterruptedException stopped) {
            throw stopped;
        } catch (Exception problem) {
            code = -1;
            last = String.valueOf(problem);
        }
        System.out.println(code == 0 ? "[Delver HD] maps made for Doom Delver's imported textures (" + (System.currentTimeMillis() - before) + " ms)"
                : "[Delver HD] no maps for Doom Delver's imported textures: " + last);
        return code == 0;
    }
}
