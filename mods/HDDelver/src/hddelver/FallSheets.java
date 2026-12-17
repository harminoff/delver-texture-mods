package hddelver;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ShortArray;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.gfx.shaders.ShaderInfo;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.managers.ShaderManager;

import java.util.Arrays;

/**
 * A waterfall's water as a sheet of its own. The game draws a fall on the flat face under a raised pool, so
 * however it is painted its outline is that face's: a box. Here the water is a real sheet that leaves the
 * lip level with the pool, bends over and falls clear of the rock, landing a little way out, as water thrown
 * over an edge does. Seen from the side it is a curve with the rock behind it; its ends, where the fall does
 * not go on next door, draw in and fray (the shader, hd-fall.frag, does that and draws the water). The game's
 * face stays behind it as the wet rock (water.frag draws it so while the sheets are here).
 *
 * All the sheets of a level are one model, made when the level is come to and looked at again now and then.
 * It is handed to the renderer with the frame's models and is never part of the level, so nothing of it is
 * saved. Only plain water has sheets: lava clings to its rock, and slime and blood keep their flat faces in
 * their own colours.
 */
final class FallSheets {
    /** The shader the sheets are drawn with: hd-fall.vert and hd-fall.frag, named in data/shaders.dat. */
    static final String SHADER = "hd-fall";
    /** How far above a pool's floor its surface lies, as water.vert lifts it. */
    private static final float LIFT = 0.05f;
    /** Rows down a sheet. They lie closer together near the lip, where it bends most. */
    private static final int ROWS = 10;
    /** Strips in the fan of water that goes round an outer corner, and how much of the lip's measure it takes up. */
    private static final int STRIPS = 5;
    private static final float ROUND = 0.2f;
    /** Numbers to a corner of the model: place 3, way out 3, light 4, four pairs, and how it lies round a corner 4. */
    private static final int FLOATS = 22;
    /** Most falls with a sheet (a model's corners are counted in 16 bits, and a fall with two fans has 154). */
    private static final int MOST = 210;

    /** A model whose corners are already where they are in the level: placed as it is, not moved or turned. */
    public static final class SheetMesh extends DrawableMesh {
        private static java.lang.reflect.Field placing;
        /** Its mesh: kept here too, as the game drops a model it takes as changed and loads it from a file. */
        Mesh own;

        public SheetMesh() {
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

    private SheetMesh sheet;
    private float[] built;
    private Level level;
    private float madeFor = -1f;
    private int age;
    private boolean failed, announced;
    /** Whether the sheets went to the renderer this frame: the water shader then draws their faces as rock. */
    boolean drawn;
    private final Vector3 eyeAt = new Vector3();
    private final Color light = new Color();
    private static java.lang.reflect.Field toRender;

    /** Whether a tile's water spills down to the tile beside it: the game then draws a fall between them. */
    static boolean spills(Level level, int x, int y, int dx, int dy) {
        Tile tile = level.getTileOrNull(x, y);
        if (tile == null || tile.blockMotion || tile.data == null || !tile.data.isWater) return false;
        Tile below = level.getTileOrNull(x + dx, y + dy);
        return below != null && !below.blockMotion && below.floorHeight <= tile.floorHeight - 0.15f;
    }

    /** Plain water: not lava, and not slime or blood, which hurt or are marked green or red on the map. */
    static boolean plain(Tile tile) {
        if (tile == null || tile.data == null || !tile.data.isWater || tile.data.isLava || tile.data.hurts > 0) return false;
        Color map = tile.data.mapColor;
        return map == null || (map.b >= map.r && map.b >= map.g);
    }

    /**
     * Whether a fall goes on into the tile next door at one end (side -1: the end where its measure along the
     * lip is least; 1: where it is most), from the same height and of the same kind, so the two are one fall.
     */
    static boolean joined(Level level, int x, int y, int dx, int dy, int side) {
        int nx = x + (dx != 0 ? 0 : side), ny = y + (dx != 0 ? side : 0);
        if (!spills(level, nx, ny, dx, dy)) return false;
        Tile tile = level.getTileOrNull(x, y), next = level.getTileOrNull(nx, ny);
        return tile != null && next != null && plain(tile) == plain(next) && Math.abs(next.floorHeight - tile.floorHeight) < 0.05f;
    }

    /**
     * How far out from the rock a sheet has come when it has dropped this far. Thrown over the lip and then
     * falling free, it follows the same curve whatever the height of the fall: further out by the square root
     * of the drop. depth is the setting (c_fallDepth).
     */
    static float throwOf(float drop, float depth) {
        return Math.max(0.03f, Math.min(0.2425f * depth * (float) Math.sqrt(Math.max(drop, 0f)), 0.45f));
    }

    /** How far a fall drops: from the surface of the pool it leaves to that of the pool it lands in, or the floor. */
    static float dropOf(Tile tile, Tile below) {
        boolean pool = below.data != null && below.data.isWater;
        return (tile.floorHeight + LIFT + 0.01f) - (below.floorHeight + (pool ? LIFT : 0f));
    }

    /** Called as a frame starts to be drawn: hands the sheets to the renderer. depth 0 leaves them out. */
    @SuppressWarnings("unchecked")
    void drawStarts(Level now, float depth, Vector3 eye) {
        drawn = false;
        if (failed) return;
        try {
            if (now == null || depth <= 0f) {
                if (sheet != null) clear();
                return;
            }
            if (now != level || depth != madeFor || ++age > 600) make(now, depth);
            if (sheet == null) return;
            ShaderInfo shader = ShaderManager.getShaderManager().getCompiledShader(SHADER);
            // Without its own shader (the game stands a plain magenta one in for one that won't build) no sheets.
            if (shader == null || shader.shader == null || !shader.shader.isCompiled() || !shader.shader.hasUniform("u_eyeAt")) return;
            shader.setAttribute("u_eyeAt", eyeAt.set(eye));
            if (toRender == null) {
                toRender = com.interrupt.dungeoneer.gfx.GlRenderer.class.getDeclaredField("meshesToRender");
                toRender.setAccessible(true);
            }
            Array<DrawableMesh> list = (Array<DrawableMesh>) toRender.get(GameManager.renderer);
            sheet.update();
            list.add(sheet);
            drawn = true;
            if (!announced) {
                announced = true;
                System.out.println("[Delver HD] waterfalls fall clear of the rock");
            }
        } catch (Throwable problem) {
            failed = true;
            drawn = false;
            clear();
            System.out.println("[Delver HD] waterfalls stay on their faces: " + problem);
        }
    }

    /** Whether the same pool spills over the side next to this one too, so that its water goes round the corner. */
    private static boolean turns(Level level, int x, int y, int dx, int dy, int side) {
        return spills(level, x, y, dx != 0 ? 0 : side, dx != 0 ? side : 0);
    }

    /** The further of the drops on the two sides of a corner: what goes below the nearer ground is hidden by it. */
    private static float turnDrop(Level level, int x, int y, int side, float drop) {
        return Math.max(drop, dropOf(level.getTileOrNull(x, y), level.getTileOrNull(x, y + side)));
    }

    /** One corner of the model. In the game's own order a place is across the floor, up, along the floor. */
    private void corner(Level now, FloatArray to, float px, float py, float up, float outX, float outY, float across, float fallen,
                        float low, float high, float drop, float reach, float down, float otherWay, float other, float round, float alongX, float alongY) {
        light.set(0f, 0f, 0f, 1f);
        now.getLightColorAt(px, py, up, null, light);
        to.addAll(px, up, py);
        to.addAll(outX, 0f, outY);
        to.addAll(light.r, light.g, light.b, 1f);
        to.addAll(across, fallen);
        to.addAll(low, high);
        to.addAll(drop, reach);
        to.addAll(down, otherWay);
        to.addAll(other, round, alongX, alongY);
    }

    /** The triangles of a sheet this many strips wide, both ways round: it can be seen from behind at a free end. */
    private static void weave(ShortArray order, int first, int strips) {
        int wide = strips + 1;
        for (int row = 0; row < ROWS; row++) {
            for (int strip = 0; strip < strips; strip++) {
                int a = first + row * wide + strip, b = a + 1, c = a + wide, d = c + 1;
                order.add(a); order.add(b); order.add(c);
                order.add(b); order.add(d); order.add(c);
                order.add(a); order.add(c); order.add(b);
                order.add(b); order.add(c); order.add(d);
            }
        }
    }

    /**
     * The water round an outer corner, from the side that looks along x to the one that looks along y. Each side
     * measures along its own lip, so each place here has a measure from both, and the shader goes over from the
     * one side's water to the other's.
     */
    private void fan(Level now, FloatArray corners, ShortArray order, float atX, float atY, int dx, int side, float top, float drop, float depth) {
        int first = corners.size / FLOATS;
        float reach = throwOf(drop, depth);
        for (int row = 0; row <= ROWS; row++) {
            float down = row / (float) ROWS;
            for (int strip = 0; strip <= STRIPS; strip++) {
                float round = strip / (float) STRIPS;
                float cos = strip == STRIPS ? 0f : (float) Math.cos(round * Math.PI / 2), sin = strip == 0 ? 0f : (float) Math.sin(round * Math.PI / 2);
                float outX = dx * cos, outY = side * sin, out = reach * down;
                // The way the first side's measure grows, turned round the corner with the water.
                float alongX = -dx * sin * side, alongY = cos;
                corner(now, corners, atX + outX * out, atY + outY * out, top - drop * down * down, outX, outY, atY + side * round * ROUND,
                        drop * down * down, 9f, 9f, drop, reach, down, -dx * side, atX + dx * (1f - round) * ROUND, round, alongX, alongY);
            }
        }
        weave(order, first, STRIPS);
    }

    private void make(Level now, float depth) {
        level = now;
        madeFor = depth;
        age = 0;
        FloatArray corners = new FloatArray();
        ShortArray order = new ShortArray();
        float firstX = 0f, firstY = 0f, firstUp = 0f;
        int count = 0;
        for (int y = 0; y < now.height && count < MOST; y++) {
            for (int x = 0; x < now.width && count < MOST; x++) {
                Tile tile = now.getTileOrNull(x, y);
                if (!plain(tile) || tile.blockMotion) continue;
                for (int way = 0; way < 4 && count < MOST; way++) {
                    int dx = way == 0 ? 1 : way == 1 ? -1 : 0, dy = way == 2 ? 1 : way == 3 ? -1 : 0;
                    if (!spills(now, x, y, dx, dy)) continue;
                    Tile below = now.getTileOrNull(x + dx, y + dy);
                    float drop = dropOf(tile, below), top = tile.floorHeight + LIFT + 0.01f;
                    float reach = throwOf(drop, depth);
                    boolean lowTurns = turns(now, x, y, dx, dy, -1), highTurns = turns(now, x, y, dx, dy, 1);
                    boolean lowFree = !lowTurns && !joined(now, x, y, dx, dy, -1), highFree = !highTurns && !joined(now, x, y, dx, dy, 1);
                    float lipX = x + 0.5f + dx * 0.5f, lipY = y + 0.5f + dy * 0.5f;
                    if (count == 0) {
                        firstX = lipX;
                        firstY = lipY;
                        firstUp = top - drop / 2f;
                    }
                    int first = corners.size / FLOATS;
                    for (int row = 0; row <= ROWS; row++) {
                        float down = row / (float) ROWS;
                        float fallen = drop * down * down, out = reach * down, up = top - fallen;
                        for (int end = 0; end < 2; end++) {
                            float aside = end - 0.5f;
                            float px = lipX + dx * out + (dx != 0 ? 0f : aside), py = lipY + dy * out + (dx != 0 ? aside : 0f);
                            corner(now, corners, px, py, up, dx, dy, dx != 0 ? py : px, fallen, lowFree ? end : 9f, highFree ? 1f - end : 9f,
                                    drop, reach, down, 0f, 0f, 0f, dx != 0 ? 0f : 1f, dx != 0 ? 1f : 0f);
                        }
                    }
                    weave(order, first, 1);
                    // Where the pool spills over both sides of an outer corner the water goes round it too. Each
                    // corner is come to once, from the side that looks along x.
                    if (dx != 0) {
                        if (lowTurns) fan(now, corners, order, lipX, lipY - 0.5f, dx, -1, top, turnDrop(now, x, y, -1, drop), depth);
                        if (highTurns) fan(now, corners, order, lipX, lipY + 0.5f, dx, 1, top, turnDrop(now, x, y, 1, drop), depth);
                    }
                    count++;
                }
            }
        }
        float[] made = corners.toArray();
        if (sheet != null && Arrays.equals(made, built)) return;   // as it was
        clear();
        level = now;
        madeFor = depth;
        if (count == 0) return;
        Mesh mesh = new Mesh(true, made.length / FLOATS, order.size,
                VertexAttribute.Position(), VertexAttribute.Normal(),
                new VertexAttribute(VertexAttributes.Usage.Generic, 4, "a_light"),
                VertexAttribute.TexCoords(0), VertexAttribute.TexCoords(1), VertexAttribute.TexCoords(2), VertexAttribute.TexCoords(3),
                new VertexAttribute(VertexAttributes.Usage.Generic, 4, "a_round"));
        mesh.setVertices(made);
        mesh.setIndices(order.toArray());
        built = made;
        sheet = new SheetMesh();
        sheet.meshFile = "hd-fall";
        sheet.textureFile = "meshes.png";
        sheet.shader = SHADER;
        sheet.own = mesh;
        sheet.loadedMesh = mesh;
        sheet.x = firstX;
        sheet.y = firstY;
        sheet.z = firstUp;
    }

    void clear() {
        if (sheet != null) {
            try {
                sheet.own.dispose();
            } catch (Throwable gone) {
                // Freed already.
            }
        }
        sheet = null;
        built = null;
        level = null;
        madeFor = -1f;
        drawn = false;
    }
}
