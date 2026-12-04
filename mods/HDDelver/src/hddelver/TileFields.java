package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Vector3;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;

/**
 * What lies near each tile round the eye, as one small picture the shaders read (one texel a tile, read
 * smoothly between tile middles):
 *
 *   red    how near water is, walking through open tiles: 1 on water, a quarter less each tile from it
 *   green  how high that water's surface is (16 tiles of height from 8 down to 8 up)
 *   blue   how near lava is, the same way
 *   alpha  1 where the tile is open to the sky
 *
 * Solid tiles take the most of what is round them, so that a wall's face reads what the open tile in
 * front of it has. Stone beside water is drawn wet from it, and the water throws its rippling light on
 * the walls and ceiling over it. Made again as the eye moves on, and now and then (floors move).
 */
final class TileFields {
    static final int UNIT = 14;
    static final int SIZE = 64;
    /** How many tiles from water or lava the nearness runs out. */
    private static final int REACH = 4;
    /** False on a graphics card that cannot read this many textures at once; set as the game starts. */
    static boolean fits = true;

    private Texture map;
    private Pixmap pixels;
    private int cornerX = Integer.MIN_VALUE, cornerY, age;
    private Level made;
    private boolean any, failed, announced;

    private final boolean[] open = new boolean[SIZE * SIZE];
    private final int[] toWater = new int[SIZE * SIZE], toLava = new int[SIZE * SIZE];
    private final float[] surface = new float[SIZE * SIZE];
    private final int[] queue = new int[SIZE * SIZE];
    private final int[] out = new int[SIZE * SIZE];
    /** The water tiles of the map that have a roof over them, for drips. */
    private final int[] roofed = new int[SIZE * SIZE];
    private int roofedCount;

    /** Called once a frame, between frames: makes the map again when it is due. */
    void tick(Level level, Vector3 eye) {
        if (failed || !fits || level == null || eye == null) return;
        try {
            int x = (int) Math.floor(eye.x) - SIZE / 2, y = (int) Math.floor(eye.z) - SIZE / 2;
            if (level == made && ++age <= 150 && Math.abs(x - cornerX) <= 10 && Math.abs(y - cornerY) <= 10) return;
            made = level;
            age = 0;
            cornerX = x;
            cornerY = y;
            // Made on the map's own texture unit: making or filling a texture binds it where the active
            // unit is, and the game keeps count of what it has bound on unit 0.
            Gdx.gl20.glActiveTexture(GL20.GL_TEXTURE0 + UNIT);
            try {
                make(level);
            } finally {
                Gdx.gl20.glActiveTexture(GL20.GL_TEXTURE0);
            }
        } catch (Throwable problem) {
            failed = true;
            any = false;
            System.out.println("[Delver HD] no wet stone or light off water: " + problem);
        }
    }

    /** Hands a shader the map, if it asks for one (u_fieldOrigin's z is 1 when there is something in it). */
    void give(ShaderProgram shader) {
        if (shader == null || !shader.hasUniform("u_fieldOrigin")) return;
        if (failed || !any || map == null) {
            shader.setUniformf("u_fieldOrigin", 0f, 0f, 0f);
            return;
        }
        map.bind(UNIT);
        Gdx.gl20.glActiveTexture(GL20.GL_TEXTURE0);
        shader.setUniformi("u_fieldMap", UNIT);
        shader.setUniformf("u_fieldOrigin", (float) cornerX, (float) cornerY, 1f);
    }

    /**
     * A place on roofed water within reach of the eye, picked by the dice: across, along and the height
     * of the water there. False when there is none.
     */
    boolean roofedWater(java.util.Random dice, Vector3 eye, float reach, float[] at) {
        if (failed || !any || roofedCount == 0) return false;
        for (int attempt = 0; attempt < 6; attempt++) {
            int c = roofed[dice.nextInt(roofedCount)];
            float x = cornerX + c % SIZE + dice.nextFloat(), y = cornerY + c / SIZE + dice.nextFloat();
            if (Math.abs(x - eye.x) > reach || Math.abs(y - eye.z) > reach) continue;
            at[0] = x;
            at[1] = y;
            at[2] = surface[c];
            return true;
        }
        return false;
    }

    private static boolean lava(Tile tile) {
        return tile.data.isLava || (tile.data.isWater && tile.data.hurts > 0
                && tile.data.damageType == com.interrupt.dungeoneer.entities.items.Weapon.DamageType.FIRE);
    }

    private void make(Level level) {
        int n = SIZE;
        if (pixels == null) {
            pixels = new Pixmap(n, n, Pixmap.Format.RGBA8888);
            pixels.setBlending(Pixmap.Blending.None);
        }
        java.util.Arrays.fill(toWater, Integer.MAX_VALUE);
        java.util.Arrays.fill(toLava, Integer.MAX_VALUE);
        int waters = 0, lavas = 0, skies = 0;
        roofedCount = 0;
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                Tile tile = level.getTileOrNull(cornerX + i, cornerY + j);
                open[c] = tile != null && !tile.blockMotion;
                surface[c] = 0f;
                out[c] = 0;
                if (!open[c]) continue;
                if (tile.skyCeiling()) {
                    out[c] |= 0xFF;
                    skies++;
                }
                if (tile.data == null) continue;
                if (lava(tile)) {
                    toLava[c] = 0;
                    lavas++;
                } else if (tile.data.isWater) {
                    toWater[c] = 0;
                    surface[c] = tile.floorHeight;
                    waters++;
                    if (!tile.skyCeiling() && tile.ceilHeight - tile.floorHeight > 0.6f) roofed[roofedCount++] = c;
                }
            }
        }
        any = waters > 0 || lavas > 0 || skies > 0;
        if (!any) return;
        spread(toWater, true);
        spread(toLava, false);
        for (int c = 0; c < n * n; c++) {
            if (!open[c]) continue;
            out[c] |= near(toWater[c]) << 24 | height(surface[c]) << 16 | near(toLava[c]) << 8;
        }
        // A wall's face lies on the edge of a solid tile: read smoothly, half of what it reads is that
        // tile's. Each solid tile takes the most of what the open tiles round it have.
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                if (open[c]) continue;
                int water = 0, high = 0, hot = 0, sky = 0;
                for (int dj = -1; dj <= 1; dj++) {
                    for (int di = -1; di <= 1; di++) {
                        int a = i + di, b = j + dj;
                        if (a < 0 || b < 0 || a >= n || b >= n || !open[b * n + a]) continue;
                        int o = out[b * n + a];
                        if ((o >>> 24) > water) {
                            water = o >>> 24;
                            high = (o >> 16) & 255;
                        }
                        hot = Math.max(hot, (o >> 8) & 255);
                        sky = Math.max(sky, o & 255);
                    }
                }
                out[c] = water << 24 | high << 16 | hot << 8 | sky;
            }
        }
        for (int c = 0; c < n * n; c++) pixels.drawPixel(c % n, c / n, out[c]);
        if (map == null) {
            map = new Texture(pixels);
            map.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            map.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge);
        } else {
            map.draw(pixels, 0, 0);
        }
        if (!announced && waters > 0) {
            announced = true;
            System.out.println("[Delver HD] stone by water is wet, and water lights the walls over it (" + waters + " tiles of water near by)");
        }
    }

    /** Steps from each tile to the nearest source, through open tiles; water's height goes with them. */
    private void spread(int[] steps, boolean carryHeight) {
        int n = SIZE, head = 0, tail = 0;
        for (int c = 0; c < n * n; c++) if (steps[c] == 0) queue[tail++] = c;
        while (head < tail) {
            int c = queue[head++];
            if (steps[c] >= REACH) continue;
            int i = c % n, j = c / n;
            for (int way = 0; way < 4; way++) {
                int a = i + (way == 0 ? 1 : way == 1 ? -1 : 0), b = j + (way == 2 ? 1 : way == 3 ? -1 : 0);
                if (a < 0 || b < 0 || a >= n || b >= n) continue;
                int next = b * n + a;
                if (!open[next] || steps[next] <= steps[c] + 1) continue;
                steps[next] = steps[c] + 1;
                if (carryHeight) surface[next] = surface[c];
                queue[tail++] = next;
            }
        }
    }

    private static int near(int steps) {
        return steps >= REACH ? 0 : 255 * (REACH - steps) / REACH;
    }

    private static int height(float h) {
        return Math.max(0, Math.min(255, Math.round((h + 8f) / 16f * 255f)));
    }
}
