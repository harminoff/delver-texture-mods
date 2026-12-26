package hddelver;

import harminoff.modtools.ToolWindow;

import java.util.List;

/**
 * The player's other mods: each on or off, and how it gets along with Delver HD and the rest (OtherMods). A Mod Tools
 * window (tools\modtools.json).
 */
public final class ModsWindow extends ToolWindow {
    private List<OtherMods.Mod> mods;
    /** Set by the thread that looks through the mods' folders, once it has. */
    private volatile List<OtherMods.Mod> judged;
    /** Which look through them is the newest: an older one that ends after it is not used. */
    private volatile int looks;

    public ModsWindow() {
        super("Other mods");
        look();
    }

    private void look() {
        final List<OtherMods.Mod> fresh = OtherMods.all();
        // What was said before stays until it has been worked out again.
        if (mods != null) for (OtherMods.Mod each : fresh) for (OtherMods.Mod was : mods) if (was.key.equals(each.key)) {
            each.along = was.along;
            each.clash = was.clash;
        }
        mods = fresh;
        final List<OtherMods.Mod> mine = OtherMods.all();
        final int mineIs = ++looks;
        Thread judge = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    OtherMods.judge(mine);
                    if (mineIs == looks) judged = mine;
                } catch (Throwable problem) {
                    System.out.println("[Delver HD] could not tell how the mods get along: " + problem);
                }
            }
        }, "Delver HD mods");
        judge.setDaemon(true);
        judge.start();
    }

    @Override
    protected void everyFrame(float delta) {
        if (judged == null) return;
        mods = judged;
        judged = null;
        rebuild();
    }

    @Override
    protected void build() {
        about("Your mods besides Delver HD. Texture packs are chosen as the Look, so they are not here. Point at one to see how it gets along.");
        if (OtherMods.changed()) text("What you changed counts from the next time Delver starts.").good();
        int shown = 0;
        for (final OtherMods.Mod mod : mods) {
            if (mod.look) continue;
            shown++;
            tickBox(mod.name, mod.on, on -> {
                try {
                    OtherMods.set(mod.key, on);
                } catch (Exception problem) {
                    say(mod.name + " could not be switched: " + problem.getMessage() + ".");
                }
                look();
                rebuild();
            }).hint(mod.along == null ? "Looking through its files..." : mod.along);
            if (mod.clash && mod.on) text(mod.along).bad();
        }
        if (shown == 0) text("You have no other mods.").dim();
    }
}
