package delverhd;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Locale;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** A Delver folder and the code mod loader in it. Nothing here shows a window. */
final class Game {
    static final String LOADER_MAIN = "delvermods.loader.Boot";
    private static final String LOADER_CLASS = "delvermods/loader/Loader.class";

    final File folder;

    Game(File folder) {
        this.folder = folder;
    }

    private File jar() {
        return new File(folder, "delver.jar");
    }

    private File backup() {
        return new File(folder, "delver.jar.original");
    }

    /**
     * Makes sure the game starts with a code mod loader: Harminoff's Mod Loader, started by delver.l4j.ini, or else the
     * older one inside delver.jar. With the first in, delver.jar is left alone. Says how it stands.
     */
    String ensureLoader() throws IOException {
        if (!jar().isFile()) return "Delver is not in " + folder + "; no loader was put in.";
        String missing = "";
        File agent = agentIn();
        if (agent != null && agent.isFile()) return "Harminoff's Mod Loader is in (" + agent.getName() + "); delver.jar was left as it is.";
        if (agent != null) {
            missing = "delver.l4j.ini in Delver's folder starts " + agent.getName() + ", which is not there, so Delver may not start at all. "
                    + "Run the Install.cmd of Harminoff's Mod Loader again, or delete delver.l4j.ini.\n";
        }
        if (loaderCurrent()) return missing + "The code mod loader is in delver.jar.";
        if (loaderInstalled() && !backup().isFile()) return missing + "A code mod loader is in delver.jar; without " + backup().getName() + " it stays as it is.";
        installLoader();
        return missing + "The code mod loader was put into delver.jar; the game's own is kept as " + backup().getName() + ".";
    }

    /**
     * The jar of a Java agent that delver.exe (a Launch4j launcher) is told to start by delver.l4j.ini beside it: an
     * option a line. Harminoff's Mod Loader is there as -javaagent:<its jar>, known by the loader's class in that jar
     * rather than by its name. Gives the first with the loader in it, else the first that is missing, else null.
     */
    private File agentIn() {
        File ini = new File(folder, "delver.l4j.ini");
        if (!ini.isFile()) return null;
        File missing = null;
        try {
            for (String line : new String(Files.readAllBytes(ini.toPath()), "UTF-8").replace("\uFEFF", "").split("\\r?\\n")) {
                String option = line.trim().replace("\"", "");
                if (!option.startsWith("-javaagent:")) continue;
                String path = option.substring("-javaagent:".length()).replace("%EXEDIR%", folder.getPath());
                int more = path.toLowerCase(Locale.ROOT).indexOf(".jar=");
                if (more >= 0) path = path.substring(0, more + 4);
                File jar = new File(path);
                if (!jar.isAbsolute()) jar = new File(folder, path);
                if (jar.isFile()) {
                    try (JarFile open = new JarFile(jar)) {
                        if (open.getEntry(LOADER_CLASS) != null) return jar;
                    } catch (IOException notJar) {
                        // Not the loader, then.
                    }
                } else if (missing == null && path.indexOf('%') < 0) {
                    missing = jar;
                }
            }
        } catch (IOException unreadable) {
            // As if it were not there: the loader then goes into delver.jar, and having both does no harm.
        }
        return missing;
    }

    private static String mainClassOf(File jar) throws IOException {
        JarFile opened = new JarFile(jar);
        try {
            Manifest manifest = opened.getManifest();
            return manifest == null ? null : manifest.getMainAttributes().getValue(Attributes.Name.MAIN_CLASS);
        } finally {
            opened.close();
        }
    }

    private boolean loaderInstalled() {
        try {
            return LOADER_MAIN.equals(mainClassOf(jar()));
        } catch (IOException unreadable) {
            return false;
        }
    }

    /** Whether the loader in the game's jar is, byte for byte, the one this jar carries. */
    private boolean loaderCurrent() {
        if (!loaderInstalled() || !backup().isFile()) return false;
        try {
            JarFile opened = new JarFile(jar());
            try {
                for (String path : Payload.under("loader/")) {
                    ZipEntry entry = opened.getEntry(path.substring("loader/".length()));
                    if (entry == null) return false;
                    ByteArrayOutputStream there = new ByteArrayOutputStream();
                    InputStream in = opened.getInputStream(entry);
                    try {
                        Payload.copy(in, there);
                    } finally {
                        in.close();
                    }
                    if (!Arrays.equals(there.toByteArray(), Payload.bytes(path))) return false;
                }
                return true;
            } finally {
                opened.close();
            }
        } catch (IOException unreadable) {
            return false;
        }
    }

    /**
     * Adds the loader's classes to delver.jar and makes one of them the game's starting point. The
     * untouched jar is kept beside it. No class of the game is changed or copied anywhere else.
     */
    private void installLoader() throws IOException {
        File jar = jar(), backup = backup();
        // An unpatched jar is the game's own, perhaps newer than an old backup after an update.
        if (!loaderInstalled()) Files.copy(jar.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (!backup.isFile()) throw new IOException("the loader is installed but its backup, " + backup.getName() + ", is gone");
        String gameMain = mainClassOf(backup);
        if (gameMain == null || LOADER_MAIN.equals(gameMain)) {
            throw new IOException(backup.getName() + " is not the game's own jar; use Steam's 'verify integrity of game files' and try again");
        }

        File work = new File(folder, "delver.jar.new");
        ZipInputStream in = new ZipInputStream(new FileInputStream(backup));
        ZipOutputStream out = new ZipOutputStream(new FileOutputStream(work));
        try {
            Manifest manifest = null;
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                String name = entry.getName();
                if (name.equalsIgnoreCase("META-INF/MANIFEST.MF")) {
                    manifest = new Manifest(in);
                    continue;
                }
                if (name.startsWith("delvermods/loader/")) continue;
                out.putNextEntry(new ZipEntry(name));
                Payload.copy(in, out);
                out.closeEntry();
            }
            if (manifest == null) manifest = new Manifest();
            manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
            manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, LOADER_MAIN);
            out.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            manifest.write(out);
            out.closeEntry();
            for (String path : Payload.under("loader/")) {
                out.putNextEntry(new ZipEntry(path.substring("loader/".length())));
                out.write(Payload.bytes(path));
                out.closeEntry();
            }
        } finally {
            in.close();
            out.close();
        }
        replace(work, jar);
    }

    private static void replace(File work, File jar) throws IOException {
        try {
            Files.move(work.toPath(), jar.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException held) {
            Files.deleteIfExists(work.toPath());
            throw new IOException("could not replace " + jar.getName() + " because another program has it open");
        }
    }
}
