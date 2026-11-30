package delverhd;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * What the app carries inside its own jar: the Delver HD mod and the compiled code mod loader. The
 * build writes payload/index.txt, one path a line, because a running jar can't list its own folders.
 */
final class Payload {
    private Payload() {
    }

    /** Paths under payload/ that begin with a prefix such as "HDDelver/". */
    static List<String> under(String prefix) throws IOException {
        List<String> found = new ArrayList<String>();
        InputStream in = Payload.class.getResourceAsStream("/payload/index.txt");
        if (in == null) throw new IOException("this copy of the app was built without its files (payload/index.txt)");
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        try {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                line = line.trim();
                if (line.startsWith(prefix)) found.add(line);
            }
        } finally {
            reader.close();
        }
        return found;
    }

    static byte[] bytes(String path) throws IOException {
        InputStream in = Payload.class.getResourceAsStream("/payload/" + path);
        if (in == null) throw new IOException("missing from the app: " + path);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(in, out);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    static String text(String path) throws IOException {
        return new String(bytes(path), "UTF-8");
    }

    /** Writes everything under a prefix into a folder, the prefix itself left off. */
    static void extract(String prefix, File folder) throws IOException {
        for (String path : under(prefix)) {
            File target = new File(folder, path.substring(prefix.length()));
            File parent = target.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("could not make " + parent);
            OutputStream out = new FileOutputStream(target);
            try {
                out.write(bytes(path));
            } finally {
                out.close();
            }
        }
    }

    /** Everything a stream has to give, which is then closed. */
    static byte[] bytesOf(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(in, out);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) out.write(buffer, 0, read);
    }
}
