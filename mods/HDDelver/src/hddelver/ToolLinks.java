package hddelver;

import harminoff.modtools.ToolWindow;

/**
 * Opens our tools' windows from Delver HD's own window. Apart from everything else, as it names the windows, and they
 * are made of Mod Tools' classes: only used once Startup.tools() has said those are there.
 */
final class ToolLinks {
    static final String PACKS = "packs", MAPS = "maps", LOOKS = "looks", MODS = "mods";

    private ToolLinks() {
    }

    static void open(String which) {
        ToolWindow window = which.equals(PACKS) ? new PacksWindow() : which.equals(MAPS) ? new MapsWindow()
                : which.equals(LOOKS) ? new LooksWindow() : new ModsWindow();
        window.open();
    }
}
