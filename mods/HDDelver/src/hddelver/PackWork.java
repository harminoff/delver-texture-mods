package hddelver;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

/**
 * Converts a Minecraft pack into a texture mod for Delver, in a process of its own (a Job of Mod Tools: PacksWindow).
 * Run in Delver's folder. The mod is made in a folder the game doesn't look in and moved into mods once it is whole,
 * so one stopped half way leaves nothing behind that could be taken for a pack.
 *
 *   PackWork <the converter's own arguments: the pack, a second one, --name, --size>
 */
public final class PackWork {
    /** Where a pack is made before it is moved into mods. */
    static final File WORK = new File("hd-converting");

    private PackWork() {
    }

    public static void main(String[] args) throws Exception {
        try {
            delete(WORK);
            List<String> arguments = new ArrayList<String>(Arrays.asList(args));
            Collections.addAll(arguments, "--game", ".", "--out", WORK.getPath());
            mcpack2delver.Main.progress = (part, doing) -> say("@progress " + String.format(java.util.Locale.ROOT, "%.3f", part * 0.98) + " " + doing);
            if (mcpack2delver.Main.run(arguments.toArray(new String[0])) != 0) throw new IOException("the converter stopped");
            File[] made = WORK.listFiles();
            if (made == null || made.length != 1) throw new IOException("the converter made nothing");
            say("@progress 0.99 Putting it with your mods");
            File target = new File("mods", made[0].getName());
            boolean again = target.exists();
            if (again && !new File(target, LookChoice.REPORT).isFile()) {
                throw new IOException("there is a mod called " + target.getName() + " already, and it is not a converted pack. Give this one another name");
            }
            File old = new File(WORK, "old");
            if (again) move(target, old);
            else target.getAbsoluteFile().getParentFile().mkdirs();
            try {
                move(made[0], target);
            } catch (IOException failed) {
                if (again) move(old, target);
                throw failed;
            }
            say("@done " + target.getName() + " is converted" + (again ? " again" : "") + ".");
        } catch (IOException problem) {
            String why = String.valueOf(problem.getMessage()).trim();
            say("@failed Not converted: " + why + (why.endsWith(".") ? "" : "."));
        } finally {
            try {
                delete(WORK);
            } catch (IOException left) {
                say("Could not clear " + WORK + ": " + left);
            }
        }
    }

    private static void say(String line) {
        System.out.println(line);
        System.out.flush();
    }

    private static void move(File from, File to) throws IOException {
        try {
            Files.move(from.toPath(), to.toPath());
        } catch (IOException held) {
            throw new IOException("the folder " + to.getName() + " could not be put in place, as something has its files open. Try again in a moment");
        }
    }

    /** A folder and all in it: what is inside before the folder. A link in it is taken away, never what it leads to. */
    static void delete(File folder) throws IOException {
        if (!Files.exists(folder.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        List<Path> all = new ArrayList<Path>();
        try (Stream<Path> walk = Files.walk(folder.toPath())) {
            walk.forEach(all::add);
        }
        Collections.reverse(all);
        for (Path each : all) Files.deleteIfExists(each);
    }
}
