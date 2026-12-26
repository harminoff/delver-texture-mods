import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl.LwjglApplication;
import com.badlogic.gdx.backends.lwjgl.LwjglApplicationConfiguration;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Compiles a mod's shaders the way Delver does, with the game's own libGDX and this machine's graphics
 * driver, and reports any that fail. A shader that fails in the game is silently swapped for plain
 * magenta, so this is the way to find out before playing.
 *
 * Each pair below is one the game links: a file comes from the mod if it has it, else from delver.jar.
 * Arguments: the mod's folder, then delver.jar, then any further "vertex,fragment" pairs.
 */
public class ShaderCheck extends ApplicationAdapter {
    private static final String[][] PAIRS = {
        { "main.vert", "main.frag" },
        { "main.vert", "main-transparent.frag" },
        { "main-dynamic.vert", "main.frag" },
        { "sprite.vert", "sprite.frag" },
        { "water.vert", "water.frag" },
        { "water-edges.vert", "water-edges.frag" },
        { "fog.vert", "fog.frag" },
        { "blur.vert", "blur.frag" },
    };

    private final String[] args;

    private ShaderCheck(String[] args) {
        this.args = args;
    }

    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("Usage: ShaderCheck <mod folder> <delver.jar> [vertex,fragment ...]");
            System.exit(2);
        }
        LwjglApplicationConfiguration config = new LwjglApplicationConfiguration();
        config.width = 160;
        config.height = 90;
        config.title = "Checking shaders";
        LwjglApplicationConfiguration.disableAudio = true;
        new LwjglApplication(new ShaderCheck(args), config);
    }

    @Override
    public void create() {
        int failed = 0;
        try {
            File mod = new File(args[0]);
            ZipFile game = new ZipFile(args[1]);
            ShaderProgram.pedantic = false;
            System.out.println("Graphics: " + Gdx.gl.glGetString(GL20.GL_RENDERER) + ", OpenGL " + Gdx.gl.glGetString(GL20.GL_VERSION)
                    + ", shaders " + Gdx.gl.glGetString(GL20.GL_SHADING_LANGUAGE_VERSION));
            int count = PAIRS.length + args.length - 2;
            for (int i = 0; i < count; i++) {
                String[] pair = i < PAIRS.length ? PAIRS[i] : args[i - PAIRS.length + 2].split(",");
                String[] from = new String[2];
                String vertex = read(mod, game, pair[0], from, 0), fragment = read(mod, game, pair[1], from, 1);
                ShaderProgram program = new ShaderProgram(vertex, fragment);
                boolean ok = program.isCompiled();
                System.out.println((ok ? "ok    " : "FAILED ") + pair[0] + " (" + from[0] + ") + " + pair[1] + " (" + from[1] + ")");
                String log = program.getLog().trim();
                if (!ok || !log.isEmpty()) {
                    System.out.println("    " + log.replace("\n", "\n    "));
                }
                if (!ok) {
                    failed++;
                }
                program.dispose();
            }
            game.close();
        } catch (Exception e) {
            e.printStackTrace();
            failed++;
        }
        System.out.println(failed == 0 ? "All shader pairs compile and link." : failed + " shader pair(s) failed.");
        System.out.flush();
        Runtime.getRuntime().halt(failed == 0 ? 0 : 1);
    }

    private static String read(File mod, ZipFile game, String name, String[] from, int slot) throws Exception {
        File file = new File(mod, "shaders/" + name);
        byte[] bytes;
        if (file.isFile()) {
            bytes = Files.readAllBytes(file.toPath());
            from[slot] = "mod";
        } else {
            ZipEntry entry = game.getEntry("shaders/" + name);
            if (entry == null) {
                throw new Exception("no shaders/" + name + " in the mod or in delver.jar");
            }
            InputStream in = game.getInputStream(entry);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0;) {
                out.write(buffer, 0, n);
            }
            in.close();
            bytes = out.toByteArray();
            from[slot] = "game";
        }
        // The game fills this in before compiling; 4 is its GlRenderer.MAX_DYNAMIC_LIGHTS.
        return new String(bytes, StandardCharsets.UTF_8).replace("{{MAX_DYNAMIC_LIGHTS}}", "4");
    }
}
