package hddelver;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.ModManager;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.managers.HUDManager;

import java.lang.reflect.Field;

/**
 * Changes the texture pack as the game runs. The DelverHD app picks a Look by switching converted packs
 * (and the maps made for the game's own textures) on and off in the game's list of mods, which the game
 * reads only as it starts. A few times a second this looks for a change to that list; when a pack's switch
 * differs from what the game has, it tells the game and has it load its art again, as its own debug
 * screen can. Other mods are left as they are: only art is safe to change under a running game.
 */
final class LiveLook {
    /** The folder of maps the DelverHD app makes for the game's own textures. */
    private static final String MAPS = "mods/HD-Maps";
    /** What the converter leaves in every pack it makes. */
    private static final String REPORT = "/mcpack2delver-report.txt";

    private long seen = -1;
    private int tick;
    private boolean failed, owed;
    private String showing;

    /** True on the frame the game's art was loaded again: what was made from the old art is gone. */
    boolean everyFrame() {
        if (failed) return false;
        try {
            if (owed) return show();
            if (++tick % 20 != 0 || Game.modManager == null) return false;
            FileHandle list = Game.getFile(Options.getOptionsDir() + "modslist.dat");
            if (!list.exists()) return false;
            long changed = list.lastModified();
            if (changed == seen) return false;
            if (System.currentTimeMillis() - changed < 250) return false;   // perhaps still being written
            seen = changed;
            if (!take(list)) return false;
            owed = true;
            return show();
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] the look won't change as the game runs: " + problem);
            return false;
        }
    }

    /**
     * Whether new art is about to be loaded, which stops the game a moment: the list of mods has changed and is
     * still to be looked at, or a change is waiting to be shown, with a level there to show it in.
     */
    boolean changeComing() {
        if (failed || Game.instance == null || GameManager.renderer == null || Game.GetLevel() == null || Game.modManager == null) return false;
        if (owed) return true;
        if (seen == -1) return false;
        FileHandle list = Game.getFile(Options.getOptionsDir() + "modslist.dat");
        return list.exists() && list.lastModified() != seen;
    }

    /** Takes the list's switches for packs and maps where they differ from the game's. True if any did. */
    private boolean take(FileHandle list) throws Exception {
        JsonValue file = new JsonReader().parse(list);
        JsonValue switches = file == null ? null : file.get("modsEnabled");
        if (switches == null) return false;
        ModManager mods = Game.modManager;
        boolean any = false;
        String pack = null;
        for (JsonValue each = switches.child; each != null; each = each.next) {
            String key = each.name;
            if (key == null || !each.isBoolean()) continue;
            boolean isPack = Game.getInternal(key + REPORT).exists();
            if (!isPack && !key.equals(MAPS)) continue;
            boolean on = each.asBoolean();
            if (on && isPack) pack = key;
            if (mods.checkIfModIsEnabled(key) == on) continue;
            mods.setEnabled(key, on);
            any = true;
        }
        if (!any) return false;
        // The game only ever adds to the files that mods ask it to leave out: start that again.
        try {
            Field excludes = ModManager.class.getDeclaredField("excludeFiles");
            excludes.setAccessible(true);
            ((Array<?>) excludes.get(mods)).clear();
        } catch (Throwable keep) {
            // Then a pack switched off goes on hiding what it hid, until the game restarts.
        }
        mods.refresh();
        showing = pack == null ? "Delver's own textures" : pack.substring(Math.max(pack.lastIndexOf('/'), pack.lastIndexOf('\\')) + 1);
        return true;
    }

    /** Loads the art again once there is a level to show it in; a level that loads meanwhile does the same. */
    private boolean show() {
        if (Game.instance == null || GameManager.renderer == null || Game.GetLevel() == null) return false;
        owed = false;
        long before = System.currentTimeMillis();
        // Loading the art again also lays the hotbar and backpack out afresh and leaves buttons with the
        // old pictures on the screen: the bars in use stay, and the game sets its HUD up as for a new level.
        HUDManager bars = Game.hudManager;
        Art.refresh();
        if (bars != null) Game.hudManager = bars;
        if (Game.hud != null && Game.ui != null && Game.instance.player != null) {
            GameManager.renderer.initHud();
            Game.characterScreen = null;   // made again, with the new pictures, as the menu is next set
            Game.inventoryScreen = null;
            Game.instance.refreshMenu();
        }
        System.out.println("[Delver HD] the look changed to " + showing + " (" + (System.currentTimeMillis() - before) + " ms)");
        return true;
    }
}
