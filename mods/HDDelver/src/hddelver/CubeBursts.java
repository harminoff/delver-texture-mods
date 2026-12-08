package hddelver;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.tiles.Tile;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * A solid monster, as it dies, bursting into the blocks it is made of: each block (a pixel of a 16-pixel
 * picture) flies out from where it was, tumbling, falls, bounces and comes to rest on the floor, then
 * shrinks away. The blocks are the mod's own: they are handed to the renderer with the frame's models and
 * are never part of the level, so nothing of them is saved.
 */
final class CubeBursts {
    /** How long the blocks lie on the floor before they shrink away, and how long that takes, in seconds. */
    private static final float STAY = 3.5f, FADE = 0.8f;
    /** Pull down, in tiles a second a second. */
    private static final float GRAVITY = 9f;
    /** Most blocks in one burst (a big picture is cut into bigger blocks to stay under it). */
    private static final int MOST = 400;
    /** Most blocks about at once: past it the oldest bursts shrink away early. */
    private static final int MOST_ABOUT = 2500;

    /** What a burst starts from: the picture, where it stood and how it was turned. */
    static final class Start {
        Voxels.Picture picture;
        String texture;
        /** The middle of the picture's cell in the level (x, y along the floor, height) and the size of a pixel. */
        float x, y, height, pixel;
        /** The picture's across direction on the floor (its right), and the monster's speed in tiles a second. */
        float rightX, rightY, speedX, speedY;
        /** How thick the figure was at each pixel, in pixels (0 where see-through). */
        float[] thick;
    }

    static final class Block {
        float x, y, h, vx, vy, vh, size, spinX, spinY, spinZ, u, v;
        final Quaternion turn = new Quaternion();
        boolean resting;
    }

    private static final class Burst {
        final List<Block> blocks = new ArrayList<Block>();
        BurstMesh mesh;
        float age, stay, x, y, height;
        float[] vertices;
        /** All its blocks lie still and are written as they lie, so there is nothing to write again. */
        boolean still;
    }

    /** A model whose blocks are already where they are in the level: placed as it is, not moved or turned. */
    public static final class BurstMesh extends DrawableMesh {
        private static java.lang.reflect.Field placing;
        /** Its blocks: kept here too, as the game drops a model it takes as changed and loads it from a file. */
        Mesh own;

        public BurstMesh() {
            super();
        }

        @Override
        public void update() {
            isDirty = false;
            loadedMesh = own;
            super.update();
            loadedMesh = own;
            try {
                if (placing == null) {
                    placing = DrawableMesh.class.getDeclaredField("modelView");
                    placing.setAccessible(true);
                }
                Matrix4 place = (Matrix4) placing.get(this);
                if (place != null) place.idt();
            } catch (Exception cannot) {
                // Left as the game places a model.
            }
        }
    }

    private final List<Burst> bursts = new ArrayList<Burst>();
    private final Random dice = new Random();
    private Level level;
    private boolean failed;
    private static java.lang.reflect.Field toRender;

    /** Bursts a figure. */
    void burst(Level now, Start start) {
        if (failed || start.picture == null) return;
        try {
            if (now != level) clear();
            level = now;
            Voxels.Picture picture = start.picture;
            int size = picture.size, group = Math.max(1, size / 16);
            int solidCount = 0;
            for (boolean s : picture.solid) if (s) solidCount++;
            while (solidCount / (group * group) > MOST) group++;
            Burst burst = new Burst();
            burst.x = start.x;
            burst.y = start.y;
            burst.height = start.height;
            float block = start.pixel * group;
            for (int gy = 0; gy < size; gy += group) {
                for (int gx = 0; gx < size; gx += group) {
                    // A block where most of its pixels are solid; it takes the colour of its middle one.
                    int filled = 0, mx = -1, my = -1;
                    float deep = 0f;
                    for (int y = gy; y < Math.min(gy + group, size); y++) {
                        for (int x = gx; x < Math.min(gx + group, size); x++) {
                            if (!picture.solid[y * size + x]) continue;
                            filled++;
                            deep = Math.max(deep, start.thick[y * size + x]);
                            if (mx < 0 || (x == gx + group / 2 && y == gy + group / 2)) {
                                mx = x;
                                my = y;
                            }
                        }
                    }
                    if (filled * 2 < group * group) continue;
                    // As deep as the figure was there: one block, or a few one behind another.
                    int layers = Math.max(1, Math.min(3, Math.round(deep / group)));
                    float across = (gx + group * 0.5f - size * 0.5f) * start.pixel;
                    float up = (size * 0.5f - gy - group * 0.5f) * start.pixel;
                    for (int k = 0; k < layers; k++) {
                        float back = (k - (layers - 1) * 0.5f) * block;
                        Block b = new Block();
                        // The way out of the picture, towards the eye, is the right turned a quarter round.
                        b.x = start.x + start.rightX * across - start.rightY * back;
                        b.y = start.y + start.rightY * across + start.rightX * back;
                        b.h = start.height + up;
                        float outward = 1.2f + dice.nextFloat() * 1.6f;
                        float length = (float) Math.sqrt(across * across + up * up) + 0.05f;
                        float spread = across / length * outward;
                        b.vx = start.rightX * spread + (dice.nextFloat() - 0.5f) * 1.6f + start.speedX;
                        b.vy = start.rightY * spread + (dice.nextFloat() - 0.5f) * 1.6f + start.speedY;
                        b.vh = 1.2f + up / length * outward * 0.6f + dice.nextFloat() * 1.8f;
                        b.size = block * (0.85f + dice.nextFloat() * 0.15f);
                        b.spinX = (dice.nextFloat() - 0.5f) * 900f;
                        b.spinY = (dice.nextFloat() - 0.5f) * 900f;
                        b.spinZ = (dice.nextFloat() - 0.5f) * 900f;
                        b.turn.setEulerAngles(dice.nextFloat() * 360f, dice.nextFloat() * 360f, 0f);
                        b.u = (mx + 0.5f) / size;
                        b.v = (my + 0.5f) / (size * 2f);
                        burst.blocks.add(b);
                    }
                }
            }
            if (burst.blocks.isEmpty()) return;
            burst.stay = STAY + 1.5f;
            make(burst, start.texture);
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] solid monsters do not burst: " + problem);
        }
    }

    /**
     * Blocks already thrown (see WallChips), each with its place, speed and colour; x, y and height are where
     * their light is taken from, and stay is how long they last, in seconds, before they shrink away.
     */
    void add(Level now, List<Block> thrown, String texture, float x, float y, float height, float stay) {
        if (failed || thrown.isEmpty()) return;
        if (now != level) clear();
        level = now;
        Burst burst = new Burst();
        burst.blocks.addAll(thrown);
        burst.x = x;
        burst.y = y;
        burst.height = height;
        burst.stay = stay;
        make(burst, texture);
    }

    /** How many blocks are about. */
    int count() {
        int count = 0;
        for (Burst burst : bursts) count += burst.blocks.size();
        return count;
    }

    private void make(Burst burst, String texture) {
        int count = burst.blocks.size();
        Mesh mesh = new Mesh(false, count * 24, count * 36, VertexAttribute.Position(), VertexAttribute.Normal(), VertexAttribute.TexCoords(0));
        short[] indices = new short[count * 36];
        for (int i = 0; i < count * 6; i++) {
            int first = i * 4;
            indices[i * 6] = (short) first;
            indices[i * 6 + 1] = (short) (first + 1);
            indices[i * 6 + 2] = (short) (first + 2);
            indices[i * 6 + 3] = (short) first;
            indices[i * 6 + 4] = (short) (first + 2);
            indices[i * 6 + 5] = (short) (first + 3);
        }
        mesh.setIndices(indices);
        burst.vertices = new float[count * 24 * 8];
        burst.mesh = new BurstMesh();
        burst.mesh.meshFile = "hd-burst";
        burst.mesh.textureFile = texture;
        burst.mesh.own = mesh;
        burst.mesh.loadedMesh = mesh;
        bursts.add(burst);
        int about = 0;
        for (int i = bursts.size() - 1; i >= 0; i--) {
            Burst older = bursts.get(i);
            if (older.age >= older.stay) continue;
            about += older.blocks.size();
            if (about > MOST_ABOUT && older != burst) older.age = older.stay;
        }
    }

    /** Called as a frame starts to be drawn: moves the blocks on, and hands them to the renderer. */
    @SuppressWarnings("unchecked")
    void drawStarts(Level now, float passed) {
        if (failed || bursts.isEmpty()) return;
        if (now != level) {
            clear();
            return;
        }
        try {
            if (toRender == null) {
                toRender = com.interrupt.dungeoneer.gfx.GlRenderer.class.getDeclaredField("meshesToRender");
                toRender.setAccessible(true);
            }
            Array<DrawableMesh> list = (Array<DrawableMesh>) toRender.get(GameManager.renderer);
            for (Iterator<Burst> each = bursts.iterator(); each.hasNext(); ) {
                Burst burst = each.next();
                burst.age += passed;
                boolean allDown = true;
                for (Block b : burst.blocks) {
                    move(b, passed);
                    allDown &= b.resting;
                }
                float shrink = burst.age < burst.stay ? 1f : 1f - (burst.age - burst.stay) / FADE;
                if (shrink <= 0f) {
                    burst.mesh.own.dispose();
                    each.remove();
                    continue;
                }
                if (!burst.still || shrink < 1f) fill(burst, shrink);
                burst.still = allDown;
                burst.mesh.x = burst.x;
                burst.mesh.y = burst.y;
                burst.mesh.z = burst.height;
                burst.mesh.update();
                list.add(burst.mesh);
            }
        } catch (Throwable problem) {
            failed = true;
            clear();
            System.out.println("[Delver HD] solid monsters do not burst: " + problem);
        }
    }

    private void move(Block b, float passed) {
        if (b.resting) return;
        b.vh -= GRAVITY * passed;
        float nx = b.x + b.vx * passed, ny = b.y + b.vy * passed;
        // Walls turn a block back.
        if (wall(nx, b.y) || ledge(b, nx, b.y)) {
            b.vx = -b.vx * 0.4f;
            nx = b.x;
        }
        if (wall(b.x, ny) || ledge(b, b.x, ny)) {
            b.vy = -b.vy * 0.4f;
            ny = b.y;
        }
        b.x = nx;
        b.y = ny;
        b.h += b.vh * passed;
        Tile over = level.getTileOrNull((int) Math.floor(b.x), (int) Math.floor(b.y));
        if (over != null && b.vh > 0f && !over.skyCeiling() && b.h > over.getCeilHeight(b.x, b.y) - b.size * 0.5f) {
            b.h = over.getCeilHeight(b.x, b.y) - b.size * 0.5f;
            b.vh = -b.vh * 0.3f;
        }
        float floor = floorAt(b.x, b.y, b.h) + b.size * 0.5f;
        if (b.h <= floor) {
            b.h = floor;
            if (Math.abs(b.vh) < 0.8f) {
                // Settled: it lies square on the floor, turned only round its upright.
                b.vh = 0f;
                b.vx = 0f;
                b.vy = 0f;
                b.resting = true;
                b.turn.setEulerAngles(b.turn.getYaw(), 0f, 0f);
            } else {
                b.vh = -b.vh * 0.35f;
                b.vx *= 0.55f;
                b.vy *= 0.55f;
                b.spinX *= 0.5f;
                b.spinY *= 0.5f;
                b.spinZ *= 0.5f;
            }
            return;
        }
        work.setEulerAngles(b.spinY * passed, b.spinX * passed, b.spinZ * passed);
        b.turn.mulLeft(work);
    }

    private final Quaternion work = new Quaternion();

    private boolean wall(float x, float y) {
        Tile tile = level.getTileOrNull((int) Math.floor(x), (int) Math.floor(y));
        return tile == null || tile.blockMotion;
    }

    /** Whether the tile a block would move into stands higher than the block, or hangs lower. */
    private boolean ledge(Block b, float x, float y) {
        int tx = (int) Math.floor(x), ty = (int) Math.floor(y);
        if (tx == (int) Math.floor(b.x) && ty == (int) Math.floor(b.y)) return false;
        Tile tile = level.getTileOrNull(tx, ty);
        return tile != null && (tile.getFloorHeight(x, y) > b.h || !tile.skyCeiling() && tile.getCeilHeight(x, y) < b.h);
    }

    private float floorAt(float x, float y, float otherwise) {
        Tile tile = level.getTileOrNull((int) Math.floor(x), (int) Math.floor(y));
        return tile != null ? tile.getFloorHeight(x, y) : otherwise;
    }

    private final Vector3 corner = new Vector3(), normal = new Vector3();
    private static final float[][] FACES = {
        // normal, then four corners (each -1 or 1 on x, y, z), wound as the game's models are
        {0, 0, 1, -1, -1, 1, 1, -1, 1, 1, 1, 1, -1, 1, 1},
        {0, 0, -1, 1, -1, -1, -1, -1, -1, -1, 1, -1, 1, 1, -1},
        {-1, 0, 0, -1, -1, -1, -1, -1, 1, -1, 1, 1, -1, 1, -1},
        {1, 0, 0, 1, -1, 1, 1, -1, -1, 1, 1, -1, 1, 1, 1},
        {0, 1, 0, -1, 1, 1, 1, 1, 1, 1, 1, -1, -1, 1, -1},
        {0, -1, 0, -1, -1, -1, 1, -1, -1, 1, -1, 1, -1, -1, 1},
    };

    /** Writes every block's faces where it is now, in the renderer's terms (x, height, y). */
    private void fill(Burst burst, float shrink) {
        float[] v = burst.vertices;
        int at = 0;
        for (Block b : burst.blocks) {
            float half = b.size * 0.5f * shrink;
            for (int f = 0; f < 6; f++) {
                float[] face = FACES[f];
                normal.set(face[0], face[1], face[2]);
                b.turn.transform(normal);
                // Sides take the darker copy of the picture, as the solid figure's outline does.
                float t = f < 2 ? b.v : b.v + 0.5f;
                for (int k = 0; k < 4; k++) {
                    corner.set(face[3 + k * 3] * half, face[4 + k * 3] * half, face[5 + k * 3] * half);
                    b.turn.transform(corner);
                    v[at++] = b.x + corner.x;
                    v[at++] = b.h + corner.y;
                    v[at++] = b.y + corner.z;
                    v[at++] = normal.x;
                    v[at++] = normal.y;
                    v[at++] = normal.z;
                    v[at++] = b.u;
                    v[at++] = t;
                }
            }
        }
        burst.mesh.own.setVertices(v);
    }

    void clear() {
        for (Burst burst : bursts) {
            try {
                burst.mesh.own.dispose();
            } catch (Throwable gone) {
                // Freed already.
            }
        }
        bursts.clear();
    }
}
