package hddelver;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The living flames the HD filter draws on torches and fires, for Doom's own torches, candles, candelabras
 * and burning barrels as Doom Delver brings them in: flat pictures of Doom's art, with a flame painted on.
 *
 * Doom Delver lists what each of its pictures is in data/doomdelver-art.txt ("B DECOR TREDA0 crc" for a
 * picture in its sprites sheets, numbered in order, 128 to a sheet). A picture of something that burns is
 * looked at once: its flame is where its pixels are the flame's colour (orange and yellow, or blue or green
 * for Doom's blue and green torches), a flame for each run of such columns (a candelabra has three). Each
 * is then drawn where the picture shows it, turned to the eye as the picture is, in its own colour. The
 * picture itself is left as it is. Without Doom Delver there is no such list, and nothing happens here.
 */
final class DoomFlames {
    /** Doom's things that burn, by the first four letters of their picture: 0 fire, 1 blue, 2 green. */
    private static final Map<String, Integer> BURNS = new HashMap<String, Integer>();

    static {
        for (String name : new String[] {"TRED", "SMRT", "CAND", "CBRA", "FCAN", "POL3"}) BURNS.put(name, 0);
        BURNS.put("TBLU", 1);
        BURNS.put("SMBT", 1);
        BURNS.put("TGRN", 2);
        BURNS.put("SMGT", 2);
        // Doom's floor lamp: a light, but its glowing top reads as a flame; only its brightest pixels count.
        BURNS.put("COLU", 0);
    }

    /**
     * The light Doom's glowing things give, by the first four letters of their picture: red, green, blue,
     * how bright, how far it reaches in tiles, and how it moves (0 steady, 1 a flame's flicker, 2 a slow
     * pulse). Doom draws these at full brightness and lights nothing round them; here each lights the
     * floor, walls and things about it in its own colour, as Delver's torches do.
     */
    private static final Map<String, float[]> GLOWS = new HashMap<String, float[]>();

    static {
        float[] fire = {1f, 0.5f, 0.18f}, blue = {0.3f, 0.5f, 1f}, green = {0.35f, 1f, 0.3f};
        // About as strong as the lights Doom Delver gives these things (0.6 of their colour in its moody
        // lighting), which these take over: Delver HD's adds flicker, colour and relief, not more light.
        glow(fire, 0.7f, 3.4f, 1, "TRED");
        glow(blue, 0.7f, 3.4f, 1, "TBLU");
        glow(green, 0.7f, 3.4f, 1, "TGRN");
        glow(fire, 0.55f, 2.8f, 1, "SMRT");
        glow(blue, 0.55f, 2.8f, 1, "SMBT");
        glow(green, 0.55f, 2.8f, 1, "SMGT");
        glow(fire, 0.3f, 1.6f, 1, "CAND", "POL3");
        glow(fire, 0.45f, 2.6f, 1, "CBRA", "FSKU");
        glow(fire, 0.8f, 3.8f, 1, "FCAN");
        glow(new float[] {1f, 0.92f, 0.75f}, 0.55f, 3.6f, 0, "COLU");
        glow(new float[] {0.82f, 0.9f, 1f}, 0.6f, 3.8f, 0, "TLMP", "TLP2");
        // The barrel of slime: its top glows green.
        glow(new float[] {0.3f, 1f, 0.22f}, 0.7f, 2.6f, 2, "BAR1");
        glow(green, 0.5f, 2.2f, 2, "CEYE");
    }

    /** The sheets Doom Delver keeps each kind of picture in, by the letter its lines start with. */
    private static final Map<String, String> SHEETS = new HashMap<String, String>();

    static {
        SHEETS.put("S", "things");
        SHEETS.put("B", "sprites");
        SHEETS.put("H", "huge");
        SHEETS.put("A", "hanging");
    }

        private static void glow(float[] colour, float bright, float reach, int beat, String... names) {
        for (String name : names) GLOWS.put(name, new float[] {colour[0], colour[1], colour[2], bright, reach, beat});
    }

    /** How bright a pixel must be to count as flame: most flames have dark red tips, a lamp's glow is near white. */
    private static float brightest(String name) {
        return name.startsWith("COLU") ? 0.8f : 0.35f;
    }

    /** One flame of a picture: where it is in the picture's own pixels and how tall, and its colour. */
    private static final class Spot {
        float across, base, tall;   // in pixels: from the middle across, the flame's foot, its height
        int kind;
    }

    private final Map<String, String> names = new HashMap<String, String>();   // "atlas/tex" to Doom's picture name
    private final Map<String, List<Spot>> spots = new HashMap<String, List<Spot>>();
    private final Array<Entity> burning = new Array<Entity>();
    private final Array<Entity> glowing = new Array<Entity>();
    /** For each picture that glows: how far its top stands above the picture's middle, in its pixels. */
    private final Map<String, Float> tops = new HashMap<String, Float>();
    private boolean flamesOn;
    /** How many of Doom's pictures were about in the level at the last look: some means it is one of Doom's. */
    private int doomThings;
    private Level namesLevel;
    private boolean failed, announced;

    /** Called once a frame with the game's own drawings in place: finds Doom's burning things about. */
    void tick(Level level, boolean on) {
        burning.clear();
        glowing.clear();
        doomThings = 0;
        flamesOn = on;
        if (failed || level == null) return;
        try {
            if (level != namesLevel) {
                namesLevel = level;
                readNames();
            }
            if (names.isEmpty()) return;
            take(level.entities);
            take(level.non_collidable_entities);
            take(level.static_entities);
            if (!announced && (burning.size > 0 || glowing.size > 0)) {
                announced = true;
                System.out.println("[Delver HD] Doom's torches, lamps and barrels give light (" + glowing.size + " here)");
            }
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] Doom's flames stay painted: " + problem);
        }
    }

    /** Whether the level is one of Doom's, as Doom Delver brings them in: Doom's pictures are about in it. */
    boolean isDoom() {
        return doomThings > 0;
    }

    private void readNames() {
        names.clear();
        FileHandle list = Game.modManager != null ? Game.modManager.findFile("data/doomdelver-art.txt") : null;
        if (list == null || !list.exists()) return;
        // Each kind of picture is numbered on its own, 128 to a sheet: S things (pickups, keys, barrels), B
        // sprites, H huge ones and A hanging ones.
        Map<String, Integer> nth = new HashMap<String, Integer>();
        for (String line : list.readString("UTF-8").split("\\r?\\n")) {
            String[] word = line.trim().split("\\s+");
            if (word.length < 3) continue;
            String sheet = SHEETS.get(word[0]);
            if (sheet == null) continue;
            // "S NAME crc", "B DECOR NAME crc" or "B MON:WHO NAME crc": the picture's name is the word before the crc.
            String name = word[word.length - 2];
            int n = nth.containsKey(word[0]) ? nth.get(word[0]) : 0;
            names.put("doomdelver_" + sheet + "_" + (n / 128 + 1) + "/" + (n % 128), name.toUpperCase(Locale.ROOT));
            nth.put(word[0], n + 1);
        }
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (entity == null || !entity.isActive || entity.hidden || entity.spriteAtlas == null) continue;
            if (!entity.spriteAtlas.startsWith("doomdelver_")) continue;
            doomThings++;
            // A lamp made solid glows by itself (RoundModels): no flame on it.
            boolean solidLamp = solidRound && isLamp(entity.spriteAtlas, entity.tex);
            if (flamesOn && !solidLamp && !spotsFor(entity.spriteAtlas, entity.tex).isEmpty()) burning.add(entity);
            if (glowFor(entity) != null) glowing.add(entity);
        }
    }

    /** The flames in a picture, found once; none for a picture of something that doesn't burn. */
    private List<Spot> spotsFor(String atlasName, int tex) {
        String key = atlasName + "/" + tex;
        List<Spot> found = spots.get(key);
        if (found != null) return found;
        found = new ArrayList<Spot>();
        spots.put(key, found);
        String name = names.get(key);
        Integer kind = name != null && name.length() >= 4 ? BURNS.get(name.substring(0, 4)) : null;
        if (kind == null) return found;
        TextureAtlas atlas = TextureAtlas.getCachedRegion(atlasName);
        if (atlas == null || atlas.filename == null) return found;
        Pixmap sheet = Art.loadPixmap(atlas.filename);
        try {
            Voxels.Picture picture = Voxels.read(sheet, atlas.columns, tex);
            if (picture != null) {
                if (solidRound && ROUND.contains(name.substring(0, 4)) && !isLamp(name)) roundFlame(picture, kind, brightest(name), found);
                else find(picture, kind, brightest(name), found);
            }
        } finally {
            sheet.dispose();
        }
        return found;
    }

    /** Doom's upright things that are round, by the first four letters of their picture: spun round by RoundModels. */
    private static final java.util.Set<String> ROUND = new java.util.HashSet<String>(java.util.Arrays.asList(
            "COLU", "TLMP", "TLP2", "TRED", "TBLU", "TGRN", "SMRT", "SMBT", "SMGT", "CAND", "FCAN", "ELEC",
            "COL1", "COL2", "COL3", "COL4", "COL5", "COL6"));

    /**
     * Doom Delver's sheets as the game has them loaded, three numbers each into out as the game tells its
     * sprite shaders a sheet (one over its width, one over its height, its pictures across), for the
     * full-bright pictures' shader to leave still: Doom's lamps are full-bright, and their gold and wax
     * would sway as fire there. A sheet of the game's or another mod's the same in all three would be taken
     * for it, so one like that is left out (its flames keep swaying). Returns how many there are.
     */
    static int stillSheets(float[] out) {
        com.badlogic.gdx.utils.ArrayMap<String, TextureAtlas> all = TextureAtlas.cachedAtlases;
        int count = 0;
        for (int i = 0; i < all.size && count * 3 + 3 <= out.length; i++) {
            TextureAtlas sheet = all.getValueAt(i);
            if (sheet == null || sheet.texture == null || sheet.name == null || !sheet.name.startsWith("doomdelver_")) continue;
            float w = 1f / sheet.texture.getWidth(), h = 1f / sheet.texture.getHeight();
            boolean alike = false;
            for (int k = 0; k < all.size && !alike; k++) {
                TextureAtlas other = all.getValueAt(k);
                alike = other != null && other.texture != null && other.name != null && !other.name.startsWith("doomdelver_")
                        && other.columns == sheet.columns && other.texture.getWidth() == sheet.texture.getWidth()
                        && other.texture.getHeight() == sheet.texture.getHeight();
            }
            if (alike) continue;
            out[count * 3] = w;
            out[count * 3 + 1] = h;
            out[count * 3 + 2] = sheet.columns;
            count++;
        }
        return count;
    }

    /** Whether a picture in Doom Delver's sheets is one of Doom's round things. */
    boolean isRound(String atlasName, int tex) {
        String name = names.get(atlasName + "/" + tex);
        return name != null && name.length() >= 4 && ROUND.contains(name.substring(0, 4));
    }

    private float[] glowFor(Entity entity) {
        String name = names.get(entity.spriteAtlas + "/" + entity.tex);
        return name != null && name.length() >= 4 ? GLOWS.get(name.substring(0, 4)) : null;
    }

    /** How far the top of what a picture shows stands above the picture's middle, in its pixels; found once. */
    private float topOf(String atlasName, int tex, int n) {
        String key = atlasName + "/" + tex;
        Float top = tops.get(key);
        if (top != null) return top;
        float found = n * 0.25f;
        TextureAtlas atlas = TextureAtlas.getCachedRegion(atlasName);
        if (atlas != null && atlas.filename != null) {
            Pixmap sheet = Art.loadPixmap(atlas.filename);
            try {
                Voxels.Picture picture = Voxels.read(sheet, atlas.columns, tex);
                if (picture != null) {
                    int m = picture.size;
                    outer:
                    for (int y = 0; y < m; y++) {
                        for (int x = 0; x < m; x++) {
                            if ((picture.rgba[y * m + x] & 255) < 128) continue;
                            found = (m * 0.5f - y) * n / (float) m;
                            break outer;
                        }
                    }
                }
            } finally {
                sheet.dispose();
            }
        }
        tops.put(key, found);
        return found;
    }

    /**
     * The lights of Doom's glowing things within reach of the eye, eight numbers each into out from the
     * given place on: across, up, along (as the game places a light), red, green, blue, the light's reach in
     * tiles, and how far it is from the eye. Returns how many places in out are used now.
     */
    int lights(float[] out, int used, Vector3 eye, float reach, float time) {
        for (int i = 0; i < glowing.size && used + 8 <= out.length; i++) {
            Entity entity = glowing.get(i);
            float[] glow = glowFor(entity);
            TextureAtlas atlas = TextureAtlas.getCachedRegion(entity.spriteAtlas);
            if (glow == null || atlas == null) continue;
            int n = (int) Math.max(1, atlas.texture != null ? atlas.texture.getWidth() / Math.max(atlas.columns, 1) : 64);
            float pixel = atlas.scale * Math.max(entity.scale, 0.01f) / n;
            float middle = entity.z - 0.5f + (0.5f - atlas.y_offset);
            // Just under the top of what is drawn: a torch's flame, a lamp's light, the slime in a barrel.
            float up = middle + topOf(entity.spriteAtlas, entity.tex, n) * pixel - 0.08f;
            float away = eye.dst(entity.x, up, entity.y);
            if (away > reach) continue;
            float seed = entity.x * 12.9f + entity.y * 78.2f, beat = 1f;
            if (glow[5] == 1f) {
                beat = 1f + 0.16f * (float) Math.sin(time * 9.1f + seed) + 0.08f * (float) Math.sin(time * 23.3f + seed * 1.7f);
            } else if (glow[5] == 2f) {
                beat = 1f + 0.12f * (float) Math.sin(time * 1.6f + seed);
            }
            float bright = glow[3] * beat;
            out[used] = entity.x;
            out[used + 1] = up;
            out[used + 2] = entity.y;
            out[used + 3] = glow[0] * bright;
            out[used + 4] = glow[1] * bright;
            out[used + 5] = glow[2] * bright;
            out[used + 6] = glow[4];
            out[used + 7] = away;
            used += 8;
        }
        return used;
    }

    // ---- Taking over Doom Delver's own lights ---------------------------------------------------------

    /**
     * Doom Delver lights Doom's lamps, torches and candelabras itself (a Light tagged "hd-lamp" on each), and
     * its lava ("hd-lava"), so that it is whole without Delver HD. Where Delver HD lights the same thing in its
     * own way (above, and lava in Main), both together would light it twice: Delver HD takes those lights over.
     * They are left out of the level's baked light (made again, and the walls with it), and out of the lights
     * relief and shine follow (Main.collectLights). The lights themselves are not touched, so nothing of this
     * is saved, and without Delver HD they light as before.
     */
    static final String LAMP_ID = "hd-lamp", LAVA_ID = "hd-lava";
    private final java.util.Set<com.interrupt.dungeoneer.entities.Light> silenced =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<com.interrupt.dungeoneer.entities.Light, Boolean>());
    private Level silencedLevel;
    private String silencedFor = "";

    /** Whether Delver HD has taken this light over (it is left out of what relief and shine follow). */
    boolean silenced(com.interrupt.dungeoneer.entities.Light light) {
        return silenced.contains(light);
    }

    /**
     * Called once a frame after tick: takes over Doom Delver's lamp lights for the things Delver HD lights
     * (when things is on), and its lava lights (when lava is), baking the level's light again when that
     * changes. Nothing happens in a level with no such lights.
     */
    void takeOverLights(Level level, boolean things, boolean lava) {
        if (failed || level == null) return;
        String wanted = things + "/" + lava;
        if (level == silencedLevel && wanted.equals(silencedFor)) return;
        boolean first = level != silencedLevel;
        silencedLevel = level;
        silencedFor = wanted;
        java.util.Set<com.interrupt.dungeoneer.entities.Light> now =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<com.interrupt.dungeoneer.entities.Light, Boolean>());
        List<Array<Entity>> lists = new ArrayList<Array<Entity>>();
        lists.add(level.entities);
        lists.add(level.non_collidable_entities);
        lists.add(level.static_entities);
        for (Array<Entity> list : lists) {
            if (list == null) continue;
            for (int i = 0; i < list.size; i++) {
                Entity e = list.get(i);
                if (!(e instanceof com.interrupt.dungeoneer.entities.Light) || !e.isActive) continue;
                if (lava && LAVA_ID.equals(e.id)) now.add((com.interrupt.dungeoneer.entities.Light) e);
                else if (things && LAMP_ID.equals(e.id) && lights(e.x, e.y)) now.add((com.interrupt.dungeoneer.entities.Light) e);
            }
        }
        // A new level with none to take over: its light is the game's own, as baked; nothing to do.
        if (first && now.isEmpty() && silenced.isEmpty()) return;
        silenced.clear();
        silenced.addAll(now);
        try {
            for (com.interrupt.dungeoneer.entities.Light l : silenced) l.isActive = false;
            level.updateLights(Level.Source.LEVEL_START);
        } finally {
            for (com.interrupt.dungeoneer.entities.Light l : silenced) l.isActive = true;
        }
        com.interrupt.dungeoneer.gfx.GlRenderer renderer = com.interrupt.dungeoneer.GameManager.renderer;
        if (renderer != null) renderer.refreshChunksNear(level.width * 0.5f, level.height * 0.5f, Math.max(level.width, level.height));
        System.out.println("[Delver HD] took over " + silenced.size() + " of Doom Delver's lamp and lava lights");
    }

    /** Whether one of Doom's things Delver HD gives light to stands at a place (where Doom Delver put its light). */
    private boolean lights(float x, float y) {
        for (int i = 0; i < glowing.size; i++) {
            Entity thing = glowing.get(i);
            if (Math.abs(thing.x - x) < 0.6f && Math.abs(thing.y - y) < 0.6f) return true;
        }
        return false;
    }

    /** Doom's lamps: lit by electricity, their light is part of them, with no flame to burn above it. */
    private static boolean isLamp(String name) {
        return name.startsWith("COLU") || name.startsWith("TLMP") || name.startsWith("TLP2");
    }

    /** Whether Doom's round things are being made solid (RoundModels): its lamps then glow themselves. */
    private boolean solidRound;

    void solidRound(boolean on) {
        solidRound = on;
    }

    /**
     * For one of Doom's round things, the pixels of its picture that burn or glow (as the flames are found),
     * or null: and whether it is a lamp, whose glowing pixels are part of it, or a fire, whose flames are not.
     */
    boolean[] burningPixels(Voxels.Picture picture, String atlasName, int tex) {
        String name = names.get(atlasName + "/" + tex);
        Integer kind = name != null && name.length() >= 4 ? BURNS.get(name.substring(0, 4)) : null;
        if (kind == null) return null;
        // A lamp's light is near white: only how bright it is counts.
        if (isLamp(name)) return litBand(picture, -1, brightest(name));
        // A fire's flame, all of it: everything from the picture's top down to where the flame's colour ends.
        int end = fireEnd(picture, kind, brightest(name));
        if (end < 0) return null;
        int n = picture.size;
        boolean[] all = new boolean[n * n];
        for (int i = 0; i < (end + 1) * n; i++) all[i] = picture.solid[i];
        return all;
    }

    /**
     * The last row of a fire's flame: down from its bright band while rows still hold the flame's colour,
     * dark edges and all (Doom paints a flame's outside a dark red, blue or green), with a row's gap at most.
     * -1 if there is no flame.
     */
    private static int fireEnd(Voxels.Picture picture, int kind, float least) {
        boolean[] band = litBand(picture, kind, least);
        if (band == null) return -1;
        int n = picture.size, top = -1;
        for (int i = 0; i < band.length && top < 0; i++) if (band[i]) top = i / n;
        int end = top, empty = 0;
        for (int y = top; y < n; y++) {
            boolean any = false;
            for (int x = 0; x < n && !any; x++) {
                int p = picture.rgba[y * n + x];
                if ((p & 255) < 128) continue;
                float r = (p >>> 24) / 255f, g = (p >> 16 & 255) / 255f, b = (p >> 8 & 255) / 255f;
                any = kind == 1 ? b > 0.25f && b > r * 2f && b > g * 2f
                        : kind == 2 ? g > 0.25f && g > r * 1.3f && g > b * 1.5f
                        : (r > 0.25f && r > g * 2f && r > b * 2f)
                          || (r > 0.6f && g > 0.4f && b < g * 0.75f && 0.299f * r + 0.587f * g + 0.114f * b > 0.55f);
            }
            if (any) {
                end = y;
                empty = 0;
            } else if (++empty >= 2) {
                break;
            }
        }
        return end;
    }

    boolean isLamp(String atlasName, int tex) {
        String name = names.get(atlasName + "/" + tex);
        return name != null && isLamp(name);
    }

    /** The flame's pixels: of the flame's colour and bright enough, in the topmost band of them only; null if none. */
    private static boolean[] litBand(Voxels.Picture picture, int kind, float least) {
        int n = picture.size;
        boolean[] lit = new boolean[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int p = picture.rgba[y * n + x];
                if ((p & 255) < 128) continue;   // RGBA8888: alpha in the low byte
                float r = (p >>> 24) / 255f, g = (p >> 16 & 255) / 255f, b = (p >> 8 & 255) / 255f;
                boolean flame = kind < 0 ? true : kind == 1 ? b > 0.5f && b > r + 0.15f
                        : kind == 2 ? g > 0.45f && g > r + 0.1f && g > b + 0.1f
                        : r > 0.55f && r >= g && g > b + 0.05f && r - b > 0.3f;
                // How bright: a blue or green flame by its own colour (pure blue is dark to the eye's sum).
                float bright = kind == 1 ? b : kind == 2 ? g : 0.299f * r + 0.587f * g + 0.114f * b;
                flame = flame && bright >= least;
                if (flame) lit[y * n + x] = true;
            }
        }
        // Only the topmost band of them: a flame burns at the top, and below it there is often a gap (the
        // candelabra's black candles) and then gold or brass as bright and warm as the flame. The band runs
        // down from the first row with any until two rows in a row have none.
        int bandTop = -1, bandEnd = -1, empty = 0;
        for (int y = 0; y < n; y++) {
            boolean any = false;
            for (int x = 0; x < n && !any; x++) any = lit[y * n + x];
            if (any) {
                if (bandTop < 0) bandTop = y;
                bandEnd = y;
                empty = 0;
            } else if (bandTop >= 0 && ++empty >= 2) {
                break;
            }
        }
        if (bandTop < 0) return null;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (y < bandTop || y > bandEnd) lit[y * n + x] = false;
            }
        }
        return lit;
    }

    /**
     * The flame of one of Doom's fires made round (RoundModels leaves the flame out of the shape): one flame,
     * standing where the shape now ends, on its middle, as tall as the flame was.
     */
    private static void roundFlame(Voxels.Picture picture, int kind, float least, List<Spot> into) {
        int end = fireEnd(picture, kind, least);
        boolean[] band = litBand(picture, kind, least);
        if (end < 0 || band == null) return;
        int n = picture.size, top = n;
        for (int i = 0; i < band.length; i++) if (band[i]) top = Math.min(top, i / n);
        float sum = 0f;
        int count = 0;
        for (int y = end + 1; y < Math.min(n, end + 4); y++) {
            for (int x = 0; x < n; x++) {
                if (!picture.solid[y * n + x]) continue;
                sum += x;
                count++;
            }
        }
        if (count == 0) return;
        Spot spot = new Spot();
        spot.across = sum / count + 0.5f - n * 0.5f;
        spot.base = end + 1;
        spot.tall = end + 1 - top;
        spot.kind = kind;
        into.add(spot);
    }

    /** A flame for each run of columns that has the flame's colour in it. */
    private static void find(Voxels.Picture picture, int kind, float least, List<Spot> into) {
        int n = picture.size;
        boolean[] lit = litBand(picture, kind, least);
        if (lit == null) return;
        boolean[] column = new boolean[n];
        int bandTop = n, bandEnd = -1;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (!lit[y * n + x]) continue;
                column[x] = true;
                bandTop = Math.min(bandTop, y);
                bandEnd = Math.max(bandEnd, y);
            }
        }
        for (int x = 0; x < n; ) {
            if (!column[x]) {
                x++;
                continue;
            }
            int first = x;
            // A gap of up to three columns doesn't part flames (a lamp's glow has dark lines in it); a
            // candelabra's candles stand further apart than that.
            while (x < n && (column[x] || (x + 1 < n && column[x + 1]) || (x + 2 < n && column[x + 2]) || (x + 3 < n && column[x + 3]))) x++;
            int last = x - 1, top = n, bottom = -1, count = 0;
            float sumX = 0f;
            for (int cx = first; cx <= last; cx++) {
                for (int y = 0; y < n; y++) {
                    if (!lit[y * n + cx]) continue;
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                    sumX += cx;
                    count++;
                }
            }
            if (count < 1) continue;
            Spot spot = new Spot();
            spot.across = sumX / count + 0.5f - n * 0.5f;
            spot.base = bottom + 1;
            spot.tall = bottom + 1 - top;
            spot.kind = kind;
            into.add(spot);
        }
        // One flame: on the middle of what it burns on (a lamp's light is brightest to one side), the middle
        // of what is drawn across the flame's rows.
        if (into.size() == 1) {
            float sum = 0f;
            int count = 0;
            for (int y = bandTop; y <= bandEnd; y++) {
                for (int x = 0; x < n; x++) {
                    if ((picture.rgba[y * n + x] & 255) < 128) continue;
                    sum += x;
                    count++;
                }
            }
            if (count > 0) into.get(0).across = sum / count + 0.5f - n * 0.5f;
        }
    }

    /**
     * Adds the flames near the eye after the others, as FireFlames.flames does: their feet and sizes in
     * out, their flicker in beat, their colour in kinds. Returns how many there are now.
     */
    int flames(float[] out, float[] beat, float[] kinds, int count, Vector3 eye, float reach, float time) {
        int most = out.length / 4;
        for (int i = 0; i < burning.size && count < most; i++) {
            Entity entity = burning.get(i);
            if (eye.dst(entity.x, eye.y, entity.y) > reach) continue;
            TextureAtlas atlas = TextureAtlas.getCachedRegion(entity.spriteAtlas);
            if (atlas == null) continue;
            List<Spot> list = spotsFor(entity.spriteAtlas, entity.tex);
            int n = (int) Math.max(1, atlas.texture != null ? atlas.texture.getWidth() / Math.max(atlas.columns, 1) : 64);
            // The picture as the game draws it: a square atlas.scale x entity.scale across, its middle half a
            // tile less atlas.y_offset above the thing's foot, turned to face the eye.
            float unit = atlas.scale * Math.max(entity.scale, 0.01f), pixel = unit / n;
            float middle = entity.z - 0.5f + (0.5f - atlas.y_offset);
            float awayX = entity.x - eye.x, awayY = entity.y - eye.z, away = (float) Math.sqrt(awayX * awayX + awayY * awayY);
            float sideX = away > 1e-4f ? -awayY / away : 1f, sideY = away > 1e-4f ? awayX / away : 0f;
            float seed = entity.x * 12.9f + entity.y * 78.2f;
            for (int k = 0; k < list.size() && count < most; k++) {
                Spot spot = list.get(k);
                float foot = middle + (n * 0.5f - spot.base) * pixel;
                // A candle's painted flame is a few pixels: the living one is drawn a good deal taller, as the
                // painted one stands for a flame too small to draw.
                float size = Math.min(Math.max(spot.tall * pixel * 1.6f, 0.09f), 0.6f);
                out[count * 4] = entity.x + sideX * spot.across * pixel;
                out[count * 4 + 1] = foot;
                out[count * 4 + 2] = entity.y + sideY * spot.across * pixel;
                out[count * 4 + 3] = size;
                beat[count * 2] = 0.6f * (float) Math.sin(time * 6.3f + seed + k * 2.1f) + 0.3f * (float) Math.sin(time * 11.7f + seed * 1.3f + k);
                beat[count * 2 + 1] = (seed + k * 17.3f) % 100f;
                kinds[count] = spot.kind;
                count++;
            }
        }
        return count;
    }
}
