package hddelver;

import harminoff.modtools.Job;
import harminoff.modtools.ToolWindow;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Maps for textures that come with none: Delver's own, and the Doom textures Doom Delver has imported (MapsWork, as a
 * Job). A Mod Tools window (tools\modtools.json).
 */
public final class MapsWindow extends ToolWindow {
    private static final String JOB = "Make texture maps";
    private Job job = Job.find(JOB);

    public MapsWindow() {
        super("Maps for textures");
        if (job != null && job.state() == Job.State.DONE) job = null;   // said when it was done
    }

    @Override
    protected void build() {
        about("Maps say how a texture is shaped and how it shines. Delver HD lights walls, floors and ceilings by them.");
        boolean running = job != null && job.isRunning();

        heading("Delver's own textures");
        File own = new File(LookChoice.MAPS, "about.txt");
        text(own.isFile() ? "Made " + day(own) + ". They show with Delver's own textures as the Look."
                : "None yet. Without them Delver HD works out a gentler relief as it draws.");
        button(own.isFile() ? "Make them again" : "Make them", () -> make("own")).enabled(!running)
                .hint(running ? "Maps are being made." : "Works them out from Delver's own pictures. It takes less than a minute, and changes none of the game's files.");
        if (own.isFile()) {
            button("Delete them", () -> ask("Delete the maps made for Delver's own textures?", "Delete", this::delete)).enabled(!running)
                    .hint("They can be made again at any time.");
        }

        File doom = new File("mods", MapMaker.DOOM_MAPS);
        if (new File(doom, MapMaker.DOOM_ART).isFile()) {
            heading("Your imported Doom textures");
            File stamp = new File(doom, MapMaker.DOOM_MAPS_STAMP);
            text((stamp.isFile() ? "Made " + day(stamp) + ". " : "None yet. ") + "Delver HD makes them by itself a few seconds after an import.");
            button(stamp.isFile() ? "Make them again" : "Make them now", () -> make("doom")).enabled(!running)
                    .hint("For the textures in mods/" + MapMaker.DOOM_MAPS + ", if something about them looks wrong.");
        }
        if (job != null) {
            gap();
            job(job);
        }
    }

    private static String day(File file) {
        return new SimpleDateFormat("d MMMM yyyy", java.util.Locale.ENGLISH).format(new Date(file.lastModified()));
    }

    private void make(final String which) {
        job = new Job(JOB, MapsWork.class).args(which).memory(1024).then(ended -> {
            if (ended.state() != Job.State.DONE) return;
            if (which.equals("own")) useThem();
            else Main.running.forgetSheets();
        }).start();
        rebuild();
    }

    /** They are for Delver's own pictures, so they are on only while no pack is the Look. */
    private void useThem() {
        boolean own = LookChoice.current(LookChoice.packs()) == null;
        try {
            LookChoice.set(LookChoice.MAPS, own);
        } catch (Exception problem) {
            System.out.println("[Delver HD] the maps could not be switched " + (own ? "on" : "off") + ": " + problem);
        }
        if (own) Main.running.liveLook.again("Delver's own textures, with maps");
    }

    private void delete() {
        try {
            PackWork.delete(new File(LookChoice.MAPS));
            job = null;
            say("The maps are deleted.");
        } catch (Exception problem) {
            say("They could not all be deleted. Try again after starting Delver again.");
            System.out.println("[Delver HD] " + LookChoice.MAPS + " could not be deleted: " + problem);
        }
        if (LookChoice.current(LookChoice.packs()) == null) Main.running.liveLook.again("Delver's own textures");
        rebuild();
    }
}
