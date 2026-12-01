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
    private Level namesLevel;
    private boolean failed, announced;

    /** Called once a frame with the game's own drawings in place: finds Doom's burning things about. */
    void tick(Level level, boolean on) {
        burning.clear();
        if (failed || level == null || !on) return;
        try {
            if (level != namesLevel) {
                namesLevel = level;
                readNames();
            }
            if (names.isEmpty()) return;
            take(level.entities);
            take(level.non_collidable_entities);
            take(level.static_entities);
            if (!announced && burning.size > 0) {
                announced = true;
                System.out.println("[Delver HD] Doom's torches and candles burn with living flames");
            }
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] Doom's flames stay painted: " + problem);
        }
    }

    private void readNames() {
        names.clear();
        FileHandle list = Game.modManager != null ? Game.modManager.findFile("data/doomdelver-art.txt") : null;
        if (list == null || !list.exists()) return;
        int nth = 0;
        for (String line : list.readString("UTF-8").split("\\r?\\n")) {
            String[] word = line.trim().split("\\s+");
            if (word.length < 3 || !word[0].equals("B")) continue;
            // "B DECOR NAME crc" or "B MON:WHO NAME crc": the picture's name is the word before the crc.
            String name = word[word.length - 2];
            names.put("doomdelver_sprites_" + (nth / 128 + 1) + "/" + (nth % 128), name.toUpperCase(Locale.ROOT));
            nth++;
        }
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (entity == null || !entity.isActive || entity.hidden || entity.spriteAtlas == null) continue;
            if (!entity.spriteAtlas.startsWith("doomdelver_sprites_")) continue;
            if (!spotsFor(entity.spriteAtlas, entity.tex).isEmpty()) burning.add(entity);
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
