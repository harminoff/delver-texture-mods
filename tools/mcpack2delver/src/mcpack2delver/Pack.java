package mcpack2delver;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/**
 * A Minecraft Java Edition resource pack, read in place: a zip (or a game jar) or an unpacked folder.
 * Only block and item textures are looked at, and the models that draw them. Nothing is ever extracted to disk.
 */
final class Pack implements Closeable {
    /** Where textures live. Minecraft 1.13 renamed the folders "blocks" and "items" to "block" and "item". */
    private static final String TEXTURES = "assets/minecraft/textures/";
    /** A texture bigger than this on a side is not a block texture this tool can use. */
    private static final int MAX_SIDE = 8192;

    final String label;
    private final ZipFile zip;
    private final File dir;
    /** What comes before "assets/" inside the pack: many zips wrap everything in one folder. */
    private final String prefix;
    private final Map<String, BufferedImage> cache = new HashMap<String, BufferedImage>();
    /** For each texture found, the model Minecraft draws it with: "block/ladder", by the name of the file read. */
    private final Map<String, String> models = new HashMap<String, String>();
    private final Map<String, String> misfits = new HashMap<String, String>();

    Pack(File source) throws IOException {
        label = source.getName();
        if (source.isDirectory()) {
            zip = null;
            File root = source;
            if (!new File(root, "assets").isDirectory()) {
                File[] subs = source.listFiles();
                if (subs != null) {
                    for (File sub : subs) {
                        if (new File(sub, "assets").isDirectory()) {
                            root = sub;
                            break;
                        }
                    }
                }
            }
            dir = root;
            prefix = "";
        } else {
            dir = null;
            zip = new ZipFile(source);
            String found = null;
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements() && found == null;) {
                String name = e.nextElement().getName().replace('\\', '/');
                int at = name.indexOf("assets/minecraft/textures/");
                if (at == 0 || (at > 0 && name.charAt(at - 1) == '/')) {
                    found = name.substring(0, at);
                }
            }
            prefix = found == null ? "" : found;
        }
    }

    /** True when the pack has a Java Edition texture folder at all. */
    boolean looksLikeJavaPack() {
        if (dir != null) {
            return new File(dir, "assets/minecraft/textures").isDirectory();
        }
        for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements();) {
            if (e.nextElement().getName().replace('\\', '/').startsWith(prefix + "assets/minecraft/textures/")) {
                return true;
            }
        }
        return false;
    }

    /** True for a Bedrock Edition pack, which this tool does not read. */
    boolean looksLikeBedrockPack() {
        if (dir != null) {
            return new File(dir, "manifest.json").isFile() && new File(dir, "textures").isDirectory();
        }
        return zip.getEntry("manifest.json") != null || label.toLowerCase().endsWith(".mcpack");
    }

    /**
     * A texture, or null when the pack has none. {@code name} is a block's file name, or "item/" and an
     * item's. {@code oldName} is the file name packs used before Minecraft 1.13, or null.
     */
    BufferedImage texture(String name, String oldName) {
        if (cache.containsKey(name)) {
            return cache.get(name);
        }
        boolean item = name.startsWith("item/");
        String file = item ? name.substring(5) : name, kind = item ? "item" : "block", used = file;
        String folder = TEXTURES + kind;
        BufferedImage image = read(folder + "/" + file + ".png");
        if (image == null && oldName != null) {
            image = read(folder + "s/" + oldName + ".png");
            used = oldName;
        }
        if (image == null) {
            image = read(folder + "s/" + file + ".png");
            used = file;
        }
        cache.put(name, image);
        if (image != null) {
            models.put(name, kind + "/" + used);
        }
        return image;
    }

    /**
     * Why a texture this pack has is no picture of its block or item, or null when it is one: see Model.
     * {@code name} is as given to {@link #texture}, which must have been asked for it first.
     */
    String misfit(String name) {
        if (!misfits.containsKey(name)) {
            String model = models.get(name);
            misfits.put(name, model == null ? null : Model.misfit(this, model, cache.get(name)));
        }
        return misfits.get(name);
    }

    private BufferedImage read(String path) {
        try {
            byte[] bytes = bytes(path);
            if (bytes == null) {
                return null;
            }
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null || image.getWidth() > MAX_SIDE || image.getWidth() < 1) {
                return null;
            }
            return image;
        } catch (IOException | RuntimeException e) {
            return null; // a damaged picture counts as a missing one
        }
    }

    /** A file of the pack by its path from the pack's top, or null when there is none or it can't be read. */
    byte[] bytes(String path) {
        try {
            if (dir != null) {
                File file = new File(dir, path);
                return file.isFile() ? Files.readAllBytes(file.toPath()) : null;
            }
            ZipEntry entry = zip.getEntry(prefix + path);
            if (entry != null && !entry.isDirectory() && entry.getSize() < 64L * 1024 * 1024) {
                return readAll(zip.getInputStream(entry));
            }
            return null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static byte[] readAll(InputStream in) throws IOException {
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) > 0;) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    @Override
    public void close() throws IOException {
        if (zip != null) {
            zip.close();
        }
    }
}
