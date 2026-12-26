package hddelver;

import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Options;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * What Delver HD puts right for itself as the game starts, which the DelverHD app did before the game: the player's
 * settings back in the shader files, the lightest preset the first time on a Steam Deck, the HD filter chosen the
 * first time, one copy of Delver HD and one texture pack on, and maps for Doom Delver's imported textures. Each is by
 * itself: one that fails is said in the log, and the rest and the game go on.
 */
final class Startup {
    /** Remembered once the HD filter has been chosen: a player who then turns it off keeps it off. */
    private static final String FILTER = "filter.chosen";
    private static final String DECK_PRESET = "Handheld";
    /** Whether the Mod Tools of Harminoff's Mod Loader are there, which the windows of our tools need. */
    private static boolean tools;

    private final Main main;
    private final DoomMaps doomMaps = new DoomMaps();
    private boolean looked, filterDone;

    Startup(Main main) {
        this.main = main;
    }

    static boolean tools() {
        return tools;
    }

    /** The folder of the copy of Delver HD whose code this is, or null if it can't be told. */
    static File ownFolder() {
        try {
            File java = new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            File mod = java.getParentFile();
            return mod != null && new File(mod, "shaders").isDirectory() ? mod : null;
        } catch (Throwable unknown) {
            return null;
        }
    }

    /** A line for the console and for modloader-log.txt, which the loader keeps: without a console nobody would see it. */
    static void say(String line) {
        try {
            Class.forName("delvermods.loader.Loader").getMethod("log", String.class, Throwable.class).invoke(null, "Delver HD: " + line, null);
        } catch (Throwable another) {
            System.out.println("[Delver HD] " + line);
        }
    }

    // ---- Before the game builds its shaders ----------------------------------------------------------------

    void beforeTheGame() {
        try {
            File mod = ownFolder();
            if (mod == null) return;
            keepOldSettings(mod);
            handheld(mod);
            Main.applySavedSettings(new File(mod, "shaders"));
        } catch (Throwable problem) {
            say("the settings could not be looked after before the game: " + problem);
        }
    }

    /** Settings kept the old way, in the mod's own folder, move to the game's save folder. */
    private static void keepOldSettings(File mod) throws Exception {
        if (SettingsStore.KEPT.isFile()) return;
        for (File folder : new File[] {new File(OtherMods.HD), mod}) {
            File old = new File(folder, SettingsStore.KEPT.getName());
            if (!old.isFile()) continue;
            SettingsStore.KEPT.getAbsoluteFile().getParentFile().mkdirs();
            Files.copy(old.toPath(), SettingsStore.KEPT.toPath());
            return;
        }
    }

    /** On a Steam Deck where no settings have ever been chosen, the look starts as the lightest there is. */
    private void handheld(File mod) {
        if (!"1".equals(System.getenv("SteamDeck")) || SettingsStore.KEPT.isFile()
                || SettingsStore.remembered("setup", null) != null) return;
        SettingsTable table = SettingsTable.read(new File(mod, SettingsTable.FILE));
        if (table == null) return;
        SettingsStore store = new SettingsStore(main, table, mod);
        java.util.Map<String, Double> values = store.setup(DECK_PRESET);
        if (values == null) return;
        String problem = store.apply(values);
        if (problem == null) SettingsStore.remember("setup", DECK_PRESET);
        say(problem == null ? "a Steam Deck, and no settings chosen yet: it starts with the " + DECK_PRESET + " preset"
                : "the " + DECK_PRESET + " preset could not be chosen: " + problem);
    }

    // ---- Once the game runs --------------------------------------------------------------------------------

    void everyFrame() {
        if (Game.modManager == null) return;
        if (!looked) {
            looked = true;
            lookForTools();
            try {
                oneCopy();
            } catch (Throwable problem) {
                say("a second copy of Delver HD could not be switched off: " + problem);
            }
            try {
                onePack();
            } catch (Throwable problem) {
                say("the texture packs could not be looked at: " + problem);
            }
            doomMaps.start();
        }
        if (!filterDone) {
            try {
                chooseFilter();
            } catch (Throwable problem) {
                filterDone = true;
                say("the HD filter could not be chosen: " + problem);
            }
        }
        if (doomMaps.ready()) main.forgetSheets();
    }

    private static void lookForTools() {
        try {
            Class.forName("harminoff.modtools.ModTools", false, Main.class.getClassLoader());
            tools = true;
        } catch (Throwable none) {
            say("Harminoff's Mod Loader (on Delver's Steam Workshop) is not there or not switched on, so converting texture packs "
                    + "and the other tools are left out. All else of Delver HD runs");
        }
    }

    /**
     * With two copies on, the code of the first the game loads runs with the shaders of the last. The last is kept (a
     * Workshop copy comes after the mods folder's) and the others are switched off, from the next start.
     */
    private static void oneCopy() throws Exception {
        List<String> on = new ArrayList<String>();
        for (String key : Game.modManager.modsFound) if (key != null && !key.equals(".") && OtherMods.isHd(new File(key))) on.add(key);
        for (int i = 0; i < on.size() - 1; i++) {
            OtherMods.set(on.get(i), false);
            say("two copies of Delver HD are on: " + on.get(i) + " is switched off from the next start, and " + new File(on.get(on.size() - 1)).getName() + " stays");
        }
    }

    /** Only one texture pack can show: with several on, the one converted last stays, as the Look says. */
    private static void onePack() {
        List<LookChoice.Pack> packs = LookChoice.packs();
        java.util.Map<String, Boolean> switches = LookChoice.switches();
        int on = 0;
        for (LookChoice.Pack pack : packs) if (!Boolean.FALSE.equals(switches.get(pack.key))) on++;
        if (on > 1) LookChoice.choose(LookChoice.current(packs));
    }

    /** The first time the mod runs, its filter is chosen in the game's options: without it much of the look is missing. */
    private void chooseFilter() {
        if (SettingsStore.remembered(FILTER, null) != null) {
            filterDone = true;
            return;
        }
        if (GameManager.renderer == null || Options.instance == null || GameApplication.instance == null
                || GameApplication.instance.getScreen() == null || SettingsMenu.hdFilterName() == null) return;   // not ready yet
        filterDone = true;
        if (!main.settingsMenu.hdFilterChosen() && !SettingsMenu.chooseHdFilter()) return;
        SettingsStore.remember(FILTER, "yes");
    }
}
