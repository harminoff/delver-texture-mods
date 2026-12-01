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
        glow(fire, 1.0f, 3.4f, 1, "TRED");
        glow(blue, 1.0f, 3.4f, 1, "TBLU");
        glow(green, 1.0f, 3.4f, 1, "TGRN");
        glow(fire, 0.8f, 2.8f, 1, "SMRT");
        glow(blue, 0.8f, 2.8f, 1, "SMBT");
        glow(green, 0.8f, 2.8f, 1, "SMGT");
        glow(fire, 0.4f, 1.6f, 1, "CAND", "POL3");
        glow(fire, 0.7f, 2.6f, 1, "CBRA", "FSKU");
        glow(fire, 1.1f, 3.8f, 1, "FCAN");
        glow(new float[] {1f, 0.92f, 0.75f}, 0.9f, 3.6f, 0, "COLU");
        glow(new float[] {0.82f, 0.9f, 1f}, 0.95f, 3.8f, 0, "TLMP", "TLP2");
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
            if (flamesOn && !spotsFor(entity.spriteAtlas, entity.tex).isEmpty()) burning.add(entity);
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
            if (picture != null) find(picture, kind, brightest(name), found);
        } finally {
            sheet.dispose();
        }
        return found;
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

    /** A flame for each run of columns that has the flame's colour in it. */
    private static void find(Voxels.Picture picture, int kind, float least, List<Spot> into) {
        int n = picture.size;
        boolean[] lit = new boolean[n * n];
        boolean[] column = new boolean[n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int p = picture.rgba[y * n + x];
                if ((p & 255) < 128) continue;   // RGBA8888: alpha in the low byte
                float r = (p >>> 24) / 255f, g = (p >> 16 & 255) / 255f, b = (p >> 8 & 255) / 255f;
                boolean flame = kind == 1 ? b > 0.5f && b > r + 0.15f
                        : kind == 2 ? g > 0.45f && g > r + 0.1f && g > b + 0.1f
                        : r > 0.55f && r >= g && g > b + 0.05f && r - b > 0.3f;
                flame = flame && 0.299f * r + 0.587f * g + 0.114f * b >= least;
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
        if (bandTop < 0) return;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (y < bandTop || y > bandEnd) lit[y * n + x] = false;
                else if (lit[y * n + x]) column[x] = true;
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
