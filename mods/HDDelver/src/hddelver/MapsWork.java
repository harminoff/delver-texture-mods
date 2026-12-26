package hddelver;

import java.io.File;
import java.util.List;

/**
 * Makes texture maps, in a process of its own: a Job of Mod Tools (MapsWindow), or one Delver HD starts itself
 * (DoomMaps). Run in Delver's folder. It says how far it is in the lines Mod Tools reads ("@progress 0.4 words"),
 * printed here by hand so that nothing of Mod Tools' is needed.
 *
 *   MapsWork own          maps for Delver's own textures, into mods\HD-Maps
 *   MapsWork doom         maps for Doom Delver's imported textures, beside them in mods\DoomDelver-MyMaps
 *   MapsWork own doom     both
 */
public final class MapsWork {
    private MapsWork() {
    }

    public static void main(String[] args) throws Exception {
        final int parts = args.length;
        StringBuilder done = new StringBuilder();
        for (int i = 0; i < parts; i++) {
            final int part = i;
            MapMaker.Progress progress = (at, doing) -> say("@progress " + String.format(java.util.Locale.ROOT, "%.3f", (part + at) / parts) + " " + doing);
            List<String> made;
            if (args[i].equals("own")) {
                made = MapMaker.forGame(new File("."), progress);
                done.append("Maps are made for Delver's own textures. ");
            } else {
                made = MapMaker.forDoom(new File("mods", MapMaker.DOOM_MAPS), progress);
                done.append("Maps are made for your imported Doom textures. ");
            }
            for (String line : made) say(line);
        }
        say("@done " + done.toString().trim());
    }

    private static void say(String line) {
        System.out.println(line);
        System.out.flush();
    }
}
