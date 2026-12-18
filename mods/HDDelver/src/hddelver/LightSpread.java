package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Vector3;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.tiles.Tile;

/**
 * Light passed on between surfaces across the level: the light that lit stone throws back, spread a few
 * tiles through open tiles, so it reaches round a corner and down a passage but never through a wall.
 * The game bakes only the light that comes straight from each lamp; this is what bounces. Made from the
 * game's own light at each tile (less the level's ambient and the sky's light, which are everywhere alike), and lava's glow,
 * which the game gives no light of its own. One texel a tile round the eye, read smoothly between tile
 * middles, in half the light's strength so that twice full fits. Made again as the eye moves on, and every
 * few seconds; a map made while the eye stays put fades in over the last, since the game's light it is
 * made from flickers with every torch, and switched at once it would flash in water's reflections.
 *
 * Its fourth channel says how open each tile is: how far one can see from it along the eight ways, up to a
 * few tiles, less under a low ceiling. The world's shaders darken closed-in places by it (corridors,
 * alcoves, the corners of small rooms), from the map, so it holds whatever is on screen.
 *
 * Its lower half, a second square below the first, holds what each tile looks like from afar, for
 * reflections that leave the screen: a wall tile the colour of the walls the open tiles beside it give
 * their sides (the mean of that texture), in their light; an open tile its ceiling's in its own light, both in half their strength; alpha
 * is 1 where there is something to see and 0 under open sky. Water and wet floors follow a reflected line
 * through the level's map until it meets a wall or ceiling, and draw it in this colour.
 */
final class LightSpread {
    static final int UNIT = 15;
    static final int SIZE = 64;
    /** How much of what reaches a tile it passes on to the next, each step. */
    private static final float CARRY = 0.8f;
    /** How many tiles it spreads, at most. */
    private static final int STEPS = 8;
    /** How far, in tiles, a place is looked along each way to see how open it is. */
    private static final int REACH = 4;
    private static final int[] WAYS = {1, 0, -1, 0, 0, 1, 0, -1, 1, 1, 1, -1, -1, 1, -1, -1};
    /** Lava's own glow, as light at its tile. */
    private static final float LAVA_R = 1.0f, LAVA_G = 0.38f, LAVA_B = 0.08f;
    /** Seconds between makings of the map while the eye stays put. */
    private static final float EVERY = 2.5f;
    /** Seconds a new map takes to fade in over the last, near enough (an easing, quick at first). */
    private static final float FADE = 0.35f;
    /** False on a graphics card that cannot read this many textures at once; set as the game starts. */
    static boolean fits = true;

    private Texture map;
    private Pixmap pixels;
    private Pixmap shownPixels;
    private int cornerX = Integer.MIN_VALUE, cornerY;
    private float since;
    private Level made;
    private boolean any, failed, announced, easing;
    /** The map just made, and the one the shaders see, fading towards it: four bytes a texel, 0 to 255. */
    private final float[] target = new float[SIZE * SIZE * 2 * 4];
    private final float[] shown = new float[SIZE * SIZE * 2 * 4];

    private final boolean[] open = new boolean[SIZE * SIZE];
    private final float[] openness = new float[SIZE * SIZE];
    private final float[] roof = new float[SIZE * SIZE];
    private final float[] source = new float[SIZE * SIZE * 3];
    private final float[] now = new float[SIZE * SIZE * 3];
    private final float[] next = new float[SIZE * SIZE * 3];
    /** Each open tile's full light, ambient and all. */
    private final float[] full = new float[SIZE * SIZE * 3];
    /** The mean colour of each texture of a sheet, three floats a texture, by sheet; null for a sheet that won't load. */
    private final java.util.Map<TextureAtlas, float[]> sheetColours = new java.util.IdentityHashMap<TextureAtlas, float[]>();
    private final float[] stone = new float[3];
    private final Color work = new Color();

    /** Called once a frame, between frames: makes the map again when it is due. */
    void tick(Level level, Vector3 eye, boolean wanted) {
        if (!wanted) {
            any = false;
            made = null;
            return;
        }
        if (failed || !fits || level == null || eye == null) return;
        try {
            int x = (int) Math.floor(eye.x) - SIZE / 2, y = (int) Math.floor(eye.z) - SIZE / 2;
            // Seconds, not frames, so a quick graphics card doesn't make it more often.
            since += Math.min(Gdx.graphics.getDeltaTime(), 0.25f);
            boolean moved = Math.abs(x - cornerX) > 10 || Math.abs(y - cornerY) > 10;
            boolean due = level != made || moved || since >= EVERY;
            if (!due && !easing) return;
            // Made on the map's own texture unit: making or filling a texture binds it where the active
            // unit is, and the game keeps count of what it has bound on unit 0.
            Gdx.gl20.glActiveTexture(GL20.GL_TEXTURE0 + UNIT);
            try {
                if (due) {
                    // A new place, or the map moved under the eye: shown at once, as nothing old lines up.
                    boolean fresh = level != made || moved;
                    made = level;
                    since = 0f;
                    cornerX = x;
                    cornerY = y;
                    make(level);
                    take(fresh);
                } else {
                    ease();
                }
            } finally {
                Gdx.gl20.glActiveTexture(GL20.GL_TEXTURE0);
            }
        } catch (Throwable problem) {
            failed = true;
            any = false;
            System.out.println("[Delver HD] no light passed on across the level: " + problem);
        }
    }

    /** Hands a shader the map, if it asks for one (u_spreadOrigin's z is 1 when there is something in it). */
    void give(ShaderProgram shader) {
        if (shader == null || !shader.hasUniform("u_spreadOrigin")) return;
        if (failed || !any || map == null) {
            shader.setUniformf("u_spreadOrigin", 0f, 0f, 0f);
            return;
        }
        map.bind(UNIT);
        Gdx.gl20.glActiveTexture(GL20.GL_TEXTURE0);
        shader.setUniformi("u_spreadMap", UNIT);
        shader.setUniformf("u_spreadOrigin", (float) cornerX, (float) cornerY, 1f);
    }

    /**
     * How much of the level's sky light the game puts in its light at a point (Level.getLightColorAt), as a
     * share of skyLightColor: an eighth for each of the nine spots round it that is open to the sky and no
     * higher than the point, or all of it at the lowest detail when the point itself is under the sky.
     */
    static float skyShare(Level level, float x, float y, float z) {
        if (level == null || level.skyLightColor == null) return 0f;
        Tile here = level.getTileOrNull((int) x, (int) y);
        if (here == null) return 0f;
        int detail = com.interrupt.dungeoneer.game.Options.instance != null
                ? com.interrupt.dungeoneer.game.Options.instance.graphicsDetailLevel : 2;
        if (detail < 2) return here.skyCeiling() ? 1f : 0f;
        if (!here.skyCeiling() && detail < 3) return 0f;
        float share = 0f;
        for (int xx = -1; xx <= 1; xx++) {
            for (int yy = -1; yy <= 1; yy++) {
                float wx = x + xx * 0.75f, wy = y + yy * 0.75f;
                Tile t = level.getTileOrNull((int) wx, (int) wy);
                if (t != null && t.skyCeiling() && t.getFloorHeight(wx, wy) - 0.25f <= z) share += 0.125f;
            }
        }
        return share;
    }

    private void make(Level level) {
        long began = System.nanoTime();
        int n = SIZE;
        if (pixels == null) {
            pixels = new Pixmap(n, n * 2, Pixmap.Format.RGBA8888);
            pixels.setBlending(Pixmap.Blending.None);
        }
        Color ambient = Level.ambientColor;
        int lit = 0;
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                Tile tile = level.getTileOrNull(cornerX + i, cornerY + j);
                open[c] = tile != null && !tile.blockMotion;
                float r = 0f, g = 0f, b = 0f;
                roof[c] = 1f;
                if (open[c]) {
                    // A low ceiling closes a place in: a tile under a beam is darker than one under a full
                    // height roof. The sky is no ceiling.
                    if (!tile.skyCeiling()) {
                        float high = tile.ceilHeight - tile.floorHeight;
                        roof[c] = 0.5f + 0.5f * Math.max(0f, Math.min(1f, (high - 0.4f) / 0.6f));
                    }
                    level.getLightColorAt(cornerX + i + 0.5f, cornerY + j + 0.5f, tile.floorHeight + 0.5f, null, work);
                    full[c * 3] = work.r;
                    full[c * 3 + 1] = work.g;
                    full[c * 3 + 2] = work.b;
                    // The sky's light, like the ambient, falls alike on all the open land round about: spread
                    // on as if each tile were a lamp, it lit everything under the sky a fifth again.
                    float sky = skyShare(level, cornerX + i + 0.5f, cornerY + j + 0.5f, tile.floorHeight + 0.5f);
                    Color skyLight = level.skyLightColor;
                    r = Math.max(work.r - ambient.r - sky * skyLight.r, 0f);
                    g = Math.max(work.g - ambient.g - sky * skyLight.g, 0f);
                    b = Math.max(work.b - ambient.b - sky * skyLight.b, 0f);
                    if (tile.data != null && TileFields.lava(tile)) {
                        r += LAVA_R;
                        g += LAVA_G;
                        b += LAVA_B;
                    }
                    if (r + g + b > 0.02f) lit++;
                }
                source[c * 3] = r;
                source[c * 3 + 1] = g;
                source[c * 3 + 2] = b;
            }
        }
        any = true;
        findOpenness(n);

        // Each step, every open tile takes its own light and a share of what its open neighbours have.
        // Over a wide evenly lit floor that comes to five times the light, so it is taken back to one at
        // the end: what a tile gets is the light round about it, nearer counting more.
        System.arraycopy(source, 0, now, 0, now.length);
        for (int step = 0; step < (lit > 0 ? STEPS : 0); step++) {
            for (int j = 0; j < n; j++) {
                for (int i = 0; i < n; i++) {
                    int c = j * n + i;
                    if (!open[c]) {
                        next[c * 3] = next[c * 3 + 1] = next[c * 3 + 2] = 0f;
                        continue;
                    }
                    float r = 0f, g = 0f, b = 0f;
                    for (int way = 0; way < 4; way++) {
                        int a = i + (way == 0 ? 1 : way == 1 ? -1 : 0), d = j + (way == 2 ? 1 : way == 3 ? -1 : 0);
                        if (a < 0 || d < 0 || a >= n || d >= n) continue;
                        int o = d * n + a;
                        if (!open[o]) continue;
                        r += now[o * 3];
                        g += now[o * 3 + 1];
                        b += now[o * 3 + 2];
                    }
                    next[c * 3] = source[c * 3] + CARRY * 0.25f * r;
                    next[c * 3 + 1] = source[c * 3 + 1] + CARRY * 0.25f * g;
                    next[c * 3 + 2] = source[c * 3 + 2] + CARRY * 0.25f * b;
                }
            }
            System.arraycopy(next, 0, now, 0, now.length);
        }

        // A wall's face lies on the edge of a solid tile: read smoothly, part of what it reads is that
        // tile's. Each solid tile takes the mean of the open tiles round it.
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                float r, g, b, seen;
                if (open[c]) {
                    r = now[c * 3];
                    g = now[c * 3 + 1];
                    b = now[c * 3 + 2];
                    seen = openness[c];
                } else {
                    r = g = b = seen = 0f;
                    int count = 0;
                    for (int dj = -1; dj <= 1; dj++) {
                        for (int di = -1; di <= 1; di++) {
                            int a = i + di, d = j + dj;
                            if (a < 0 || d < 0 || a >= n || d >= n || !open[d * n + a]) continue;
                            int o = d * n + a;
                            r += now[o * 3];
                            g += now[o * 3 + 1];
                            b += now[o * 3 + 2];
                            seen += openness[o];
                            count++;
                        }
                    }
                    if (count > 0) {
                        r /= count;
                        g /= count;
                        b /= count;
                        seen /= count;
                    } else {
                        seen = 1f; // deep in rock: nothing to shade
                    }
                }
                float back = (1f - CARRY) * 0.5f;
                pixels.drawPixel(i, j, channel(r * back) << 24 | channel(g * back) << 16 | channel(b * back) << 8 | channel(seen));
            }
        }
        paintLooks(level, n);
        if (!announced) {
            announced = true;
            System.out.println("[Delver HD] light is passed on across the level (" + lit + " lit tiles near by, made in "
                    + (System.nanoTime() - began) / 100000 / 10f + " ms)");
        }
    }

    /** Takes the map just made as the one to fade to; fresh shows it at once. */
    private void take(boolean fresh) {
        java.nio.ByteBuffer drawn = pixels.getPixels();
        for (int i = 0; i < target.length; i++) target[i] = drawn.get(i) & 0xff;
        if (fresh || shownPixels == null) {
            System.arraycopy(target, 0, shown, 0, shown.length);
            easing = false;
            show();
        } else {
            easing = true;
            ease();
        }
    }

    /** Moves the map the shaders see a step towards the one just made, for the time this frame took. */
    private void ease() {
        float k = 1f - (float) Math.exp(-Math.min(Gdx.graphics.getDeltaTime(), 0.25f) / FADE);
        float most = 0f;
        for (int i = 0; i < shown.length; i++) {
            float gap = target[i] - shown[i];
            shown[i] += gap * k;
            most = Math.max(most, Math.abs(gap));
        }
        if (most < 1f) {
            System.arraycopy(target, 0, shown, 0, shown.length);
            easing = false;
        }
        show();
    }

    /** Hands the map the shaders see to the graphics card. */
    private void show() {
        if (shownPixels == null) {
            shownPixels = new Pixmap(SIZE, SIZE * 2, Pixmap.Format.RGBA8888);
            shownPixels.setBlending(Pixmap.Blending.None);
        }
        java.nio.ByteBuffer out = shownPixels.getPixels();
        for (int i = 0; i < shown.length; i++) out.put(i, (byte) (int) (shown[i] + 0.5f));
        if (map == null) {
            map = new Texture(shownPixels);
            map.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            map.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge);
        } else {
            map.draw(shownPixels, 0, 0);
        }
    }

    /** The lower half: what each tile looks like from afar (see the class note). */
    private void paintLooks(Level level, int n) {
        String plain = level.genTheme != null && level.genTheme.defaultTextureAtlas != null
                ? level.genTheme.defaultTextureAtlas : TextureAtlas.cachedRepeatingAtlases.firstKey();
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                float r = 0f, g = 0f, b = 0f, seen = 0f;
                if (open[c]) {
                    Tile tile = level.getTileOrNull(cornerX + i, cornerY + j);
                    if (!tile.skyCeiling() && colourOf(tile.ceilTexAtlas != null ? tile.ceilTexAtlas : plain, tile.ceilTex)) {
                        r = stone[0] * full[c * 3];
                        g = stone[1] * full[c * 3 + 1];
                        b = stone[2] * full[c * 3 + 2];
                        seen = 1f;
                    }
                } else {
                    // A wall (or no tile at all, which is solid) is drawn in the wall texture of the open
                    // tiles beside it, as the game draws it, and in their light.
                    int count = 0;
                    for (int way = 0; way < 4; way++) {
                        int a = i + WAYS[way * 2], d = j + WAYS[way * 2 + 1];
                        if (a < 0 || d < 0 || a >= n || d >= n || !open[d * n + a]) continue;
                        Tile beside = level.getTileOrNull(cornerX + a, cornerY + d);
                        if (!colourOf(beside.wallTexAtlas != null ? beside.wallTexAtlas : plain, beside.wallTex)) continue;
                        int o = d * n + a;
                        r += stone[0] * full[o * 3];
                        g += stone[1] * full[o * 3 + 1];
                        b += stone[2] * full[o * 3 + 2];
                        count++;
                    }
                    if (count > 0) {
                        r /= count;
                        g /= count;
                        b /= count;
                        seen = 1f;
                    }
                }
                pixels.drawPixel(i, n + j, channel(r * 0.5f) << 24 | channel(g * 0.5f) << 16 | channel(b * 0.5f) << 8 | channel(seen));
            }
        }
    }

    /** Puts the mean colour of one texture of a sheet in stone; false if the sheet can't be read. */
    private boolean colourOf(String sheetName, int tex) {
        // A sheet that isn't there is drawn with the first, as the game does.
        TextureAtlas sheet = sheetName == null ? null : TextureAtlas.cachedRepeatingAtlases.get(sheetName);
        if (sheet == null) sheet = TextureAtlas.cachedRepeatingAtlases.size > 0 ? TextureAtlas.cachedRepeatingAtlases.firstValue() : null;
        if (sheet == null) return false;
        float[] colours;
        if (sheetColours.containsKey(sheet)) {
            colours = sheetColours.get(sheet);
        } else {
            colours = meanColours(sheet);
            sheetColours.put(sheet, colours);
        }
        if (colours == null) return false;
        int k = (tex & 0xff) * 3;
        if (k + 2 >= colours.length) k = 0;
        stone[0] = colours[k];
        stone[1] = colours[k + 1];
        stone[2] = colours[k + 2];
        return true;
    }

    /** The mean colour of every texture on a sheet of walls, laid out as the game lays it out. */
    private static float[] meanColours(TextureAtlas sheet) {
        Pixmap picture = null;
        try {
            picture = Art.loadPixmap(sheet.filename);
            int columns = Math.max(sheet.columns, 1);
            int wide = picture.getWidth() / columns;
            int high = wide * Math.max(sheet.rowScale, 1);
            if (wide < 1 || high < 1) return null;
            int rows = Math.max(picture.getHeight() / high, 1);
            float[] colours = new float[columns * rows * 3];
            int step = Math.max(1, wide / 16);
            for (int row = 0; row < rows; row++) {
                for (int column = 0; column < columns; column++) {
                    double r = 0, g = 0, b = 0;
                    int count = 0;
                    for (int y = row * high; y < (row + 1) * high && y < picture.getHeight(); y += step) {
                        for (int x = column * wide; x < (column + 1) * wide; x += step) {
                            int p = picture.getPixel(x, y);
                            if ((p & 0xff) < 128) continue;   // RGBA8888: alpha is the low byte
                            r += (p >>> 24) / 255.0;
                            g += ((p >>> 16) & 0xff) / 255.0;
                            b += ((p >>> 8) & 0xff) / 255.0;
                            count++;
                        }
                    }
                    int k = (row * columns + column) * 3;
                    if (count > 0) {
                        colours[k] = (float) (r / count);
                        colours[k + 1] = (float) (g / count);
                        colours[k + 2] = (float) (b / count);
                    }
                }
            }
            return colours;
        } catch (Throwable problem) {
            System.out.println("[Delver HD] no colours for faraway reflections from " + sheet.filename + ": " + problem);
            return null;
        } finally {
            if (picture != null) picture.dispose();
        }
    }

    /**
     * How open each open tile is, 0 to 1: how far one sees from it along the eight ways, up to REACH tiles
     * (a diagonal step needs both tiles beside it open, so it can't slip between two corner-touching walls),
     * times its roof. Past the edge of the square counts as open.
     */
    private void findOpenness(int n) {
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                if (!open[c]) {
                    openness[c] = 0f;
                    continue;
                }
                int seen = 0;
                for (int way = 0; way < 8; way++) {
                    int dx = WAYS[way * 2], dy = WAYS[way * 2 + 1];
                    int a = i, d = j, k = 0;
                    while (k < REACH) {
                        int na = a + dx, nd = d + dy;
                        if (!openAt(na, nd, n)) break;
                        if (dx != 0 && dy != 0 && !(openAt(a + dx, d, n) && openAt(a, d + dy, n))) break;
                        a = na;
                        d = nd;
                        k++;
                    }
                    seen += k;
                }
                openness[c] = seen / (8f * REACH) * roof[c];
            }
        }
    }

    private boolean openAt(int a, int d, int n) {
        return a < 0 || d < 0 || a >= n || d >= n || open[d * n + a];
    }

    private static int channel(float v) {
        return Math.max(0, Math.min(255, Math.round(v * 255f)));
    }
}
