package hddelver;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ShortArray;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Torch;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.tiles.Tile;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Torches as small solid things instead of flat pictures. The game draws a torch as its picture turned to
 * face the eye, lit by nothing, so beside lit stone it looks like paper. Here each torch is given a model
 * built from that same picture (the pack's, or Delver's own): every solid pixel becomes a little block,
 * and two such layers cross at the stick, as a Minecraft torch's stick is a square post. Its stick is lit
 * as walls are, its top is charred and glowing, and an iron band holds it. A torch by a wall leans out
 * from it with its foot against it. When the HD filter draws a living flame at the tip (TorchFlames in
 * the filter), the picture's few flame pixels are left out of the model; otherwise they are kept and
 * glow. The torch is otherwise the game's: its light, sound, sparks, halo and flicker are kept.
 *
 * Not every torch is a stick. One whose fire stands on something wide (the temple's bowls) and one whose light is
 * shut in (the sewer's lantern: nothing in its picture burns above its top) are made round instead, as pots are,
 * and stand upright. A bowl gets a sheet of fire over glowing coals; a lantern keeps its picture's glow, and has
 * no flame to stand on its lid. A flame is the colour of the picture's (the cold torch's is teal).
 *
 * Nothing of it is ever saved with a game: the game saves each thing's drawing with it, so the models are
 * only put in while a frame is being drawn (drawStarts) and the game's own put back before the game next
 * runs (drawEnds), which is when it saves. Torches saved by an earlier build, which put the model in for
 * good, are given their own drawing back when found.
 */
final class TorchModels {
    /** How far a torch by a wall leans out from it, in degrees. */
    private static final float LEAN = 22f;
    private static final float IRON_R = 0.24f, IRON_G = 0.23f, IRON_B = 0.24f;

    /** A torch's two pictures made solid: the model for each, and the texture both use. */
    private static final class Made {
        Mesh first, second;
        String textureName;
        float footHeight;   // how high the stick's foot is above the bottom of the picture, in tiles
        float stickTop;     // how high the top of the stick (under the flame) is above its foot, in tiles
        float flameSize;    // how big the picture's flame is, in tiles; 0 for a lantern, which has none of its own
        float flameWide;    // for a bowl, half how wide its sheet of fire is, in tiles; 0 for a stick's tongue of flame
        float flameKind;    // its flame's colour, as the filter counts them
        boolean round;      // a bowl or a lantern: spun round, and upright
        /** Its upper and its lower half from afar: the colour of each, and half how wide it is, in tiles. */
        final float[] upper = new float[4], lower = new float[4];

        String meshName(boolean second_) {
            return textureName + (second_ && second != null ? "-second" : "-first");
        }
    }

    /** Where each torch's model stands and leans, for its flame. */
    private static final class Placed {
        Made model;
        DrawableMesh mesh;
        com.interrupt.dungeoneer.gfx.drawables.Drawable drawableWas;
        boolean fullbriteWas, in;
        float awayX, awayY;
        boolean leaning;
    }

    private final Map<String, Made> made = new HashMap<String, Made>();
    private final Map<Torch, Placed> torches = new java.util.HashMap<Torch, Placed>();
    private Level level;
    private int age;
    private boolean failed, announced, flamesWere = true;

    /**
     * Called once a frame; with on false, torches go back to the game's pictures. flames says whether the
     * filter draws living flames, so the models leave theirs out.
     */
    /** The store of textures and models the models were made in (see Voxels.storeGeneration). */
    private int storeSeen = -1;

    void tick(Level now, boolean on, boolean flames) {
        if (failed || now == null) return;
        try {
            if (!on || flames != flamesWere) {
                torches.clear();
                made.clear();
                flamesWere = flames;
                age = 0;
                if (!on) return;
            }
            // A new level, or the game has emptied its store of textures and models (as a level loads): begin again.
            int store = Voxels.storeGeneration();
            if (now != level || store != storeSeen) {
                storeSeen = store;
                // A new level: the game clears its cached textures between levels, so begin again.
                level = now;
                made.clear();
                torches.clear();
                age = 0;
            }
            if (age-- <= 0) {
                age = 60;
                take(now.entities);
                take(now.non_collidable_entities);
                take(now.static_entities);
            }
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] torches stay flat: " + problem);
        }
    }

    /** Called as a frame starts to be drawn: puts the models in, each showing the picture the game has it on. */
    void drawStarts() {
        if (failed) return;
        // The game may have emptied its store of models since tick (a level loading in this frame): what was
        // made is freed, so nothing goes in until tick has begun again.
        if (Voxels.storeGeneration() != storeSeen) return;
        for (Map.Entry<Torch, Placed> each : torches.entrySet()) {
            Torch torch = each.getKey();
            Placed placed = each.getValue();
            if (!torch.isActive || placed.in) continue;
            Made model = placed.model;
            boolean second = torch.tex == torch.texAnimEnd && model.second != null;
            placed.mesh.loadedMesh = second ? model.second : model.first;
            placed.mesh.meshFile = model.meshName(second);
            placed.drawableWas = torch.drawable;
            placed.fullbriteWas = torch.fullbrite;
            torch.drawable = placed.mesh;
            torch.fullbrite = false;   // the tip glows by itself; the stick is lit as walls are
            placed.mesh.update(torch);
            placed.in = true;
        }
    }

    /** Called before the game runs again (and so before it can save): puts its own drawings back. */
    void drawEnds() {
        for (Map.Entry<Torch, Placed> each : torches.entrySet()) {
            Torch torch = each.getKey();
            Placed placed = each.getValue();
            if (!placed.in) continue;
            torch.drawable = placed.drawableWas;
            torch.fullbrite = placed.fullbriteWas;
            placed.in = false;
        }
    }

    /**
     * The nearest torches' flames, for the filter: where the top of each stick is (across, up, along in
     * the level) and how big its flame is, into out four to a torch. Returns how many.
     */
    int flames(float[] out, float[] beat, float[] kinds, int most, Vector3 eye, float reach) {
        int count = 0;
        if (chosen.length < most) {
            chosen = new Torch[most];
        }
        float[] distances = new float[most];
        for (Map.Entry<Torch, Placed> each : torches.entrySet()) {
            Torch torch = each.getKey();
            Placed placed = each.getValue();
            if (!torch.isActive || placed.model.flameSize <= 0f) continue;
            tip(torch, placed);
            float x = tip.x, height = tip.y, y = tip.z;
            float distance = eye.dst(x, height, y);
            if (distance > reach) continue;
            int slot = count < most ? count++ : -1;
            if (slot < 0) {
                float furthest = distance;
                for (int k = 0; k < most; k++) {
                    if (distances[k] > furthest) {
                        furthest = distances[k];
                        slot = k;
                    }
                }
                if (slot < 0) continue;
            }
            distances[slot] = distance;
            chosen[slot] = torch;
            out[slot * 4] = x;
            out[slot * 4 + 1] = height;
            out[slot * 4 + 2] = y;
            out[slot * 4 + 3] = placed.model.flameSize;
            // How the game's halo round this torch is swelling, and a time of its own for its swaying.
            beat[slot * 2] = Main.haloBeat(torch);
            beat[slot * 2 + 1] = (torch.x * 12.9f + torch.y * 78.2f) % 100f;
            kinds[slot] = placed.model.flameKind;
            if (placed.model.flameWide > 0f) {
                beat[slot * 2] = placed.model.flameWide / placed.model.flameSize;
                kinds[slot] += 8f;
            }
        }
        return count;
    }

    /** The torches flames() last gave the flames of, in the same order. */
    private Torch[] chosen = new Torch[0];
    private final com.badlogic.gdx.graphics.Color light = new com.badlogic.gdx.graphics.Color();

    /**
     * What stands under each flame flames() last gave, for the water to mirror when the torch itself is off the
     * screen: where its foot is in the level (across, up, along; the fourth left alone), and the colour of its upper
     * and its lower half in the light there, with half its width. Four to a torch.
     */
    void sticks(int count, float[] feet, float[] upper, float[] lower) {
        for (int i = 0; i < count && i < chosen.length; i++) {
            Torch torch = chosen[i];
            Placed placed = torches.get(torch);
            if (placed == null) continue;
            feet[i * 4] = torch.x + placed.mesh.drawOffset.x;
            feet[i * 4 + 1] = torch.z + torch.yOffset - 0.5f + placed.mesh.drawOffset.z;
            feet[i * 4 + 2] = torch.y + placed.mesh.drawOffset.y;
            light.set(0f, 0f, 0f, 1f);
            if (level != null) level.getLightColorAt(torch.x, torch.y, torch.z, null, light);
            for (int part = 0; part < 2; part++) {
                float[] from = part == 0 ? placed.model.upper : placed.model.lower, to = part == 0 ? upper : lower;
                to[i * 4] = from[0] * light.r;
                to[i * 4 + 1] = from[1] * light.g;
                to[i * 4 + 2] = from[2] * light.b;
                to[i * 4 + 3] = from[3];
            }
        }
    }

    private final Vector3 tip = new Vector3();

    /** Where the top of a torch's stick is (across, up, along), into tip. */
    private void tip(Torch torch, Placed placed) {
        DrawableMesh mesh = placed.mesh;
        float lean = placed.leaning ? (float) Math.toRadians(LEAN) : 0f;
        float up = (float) Math.cos(lean) * placed.model.stickTop, out = (float) Math.sin(lean) * placed.model.stickTop;
        tip.set(torch.x + mesh.drawOffset.x + placed.awayX * out, torch.z + torch.yOffset - 0.5f + mesh.drawOffset.z + up,
                torch.y + mesh.drawOffset.y + placed.awayY * out);
    }

    /**
     * The solid torch a puff of fire at x, y, z was sent up from, if any: the top of its stick (across, up,
     * along), the size of its flame, where the game has the torch (across, along), and its flame's colour, into out.
     */
    boolean tipNear(float x, float y, float z, float[] out) {
        float nearest = 0.2f * 0.2f;
        boolean found = false;
        for (Map.Entry<Torch, Placed> each : torches.entrySet()) {
            Torch torch = each.getKey();
            float dx = x - torch.x, dy = y - torch.y, dz = z - torch.z;
            if (!torch.isActive || dx * dx + dy * dy > nearest || dz < -0.2f || dz > 1.2f) continue;
            nearest = dx * dx + dy * dy;
            tip(torch, each.getValue());
            out[0] = tip.x;
            out[1] = tip.y;
            out[2] = tip.z;
            out[3] = each.getValue().model.flameSize;
            out[4] = torch.x;
            out[5] = torch.y;
            out[6] = each.getValue().model.flameKind;
            found = true;
        }
        return found;
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (!(entity instanceof Torch) || torches.containsKey(entity)) continue;
            Torch torch = (Torch) entity;
            // Saved by an earlier build with its model in for good: given its own picture back.
            if (torch.drawable instanceof DrawableMesh && ((DrawableMesh) torch.drawable).meshFile != null
                    && ((DrawableMesh) torch.drawable).meshFile.startsWith("hd-torch/")) {
                torch.drawable = null;
                torch.fullbrite = true;
                torch.updateDrawable();
            }
            if (torch.drawable != null && !(torch.drawable instanceof com.interrupt.dungeoneer.gfx.drawables.DrawableSprite)) continue;
            String atlasName = torch.spriteAtlas != null ? torch.spriteAtlas : "sprite";
            Made model = modelFor(atlasName, torch.texAnimStart, torch.texAnimEnd);
            if (model == null) continue;

            DrawableMesh mesh = new DrawableMesh(model.meshName(torch.tex == torch.texAnimEnd), model.textureName);
            mesh.loadedMesh = model.first;
            mesh.bbox = model.first.calculateBoundingBox();
            mesh.drawOffset.z = model.footHeight;
            Placed placed = new Placed();
            placed.model = model;
            placed.mesh = mesh;
            if (!model.round) lean(torch, mesh, placed);
            torches.put(torch, placed);
            if (!announced) {
                announced = true;
                System.out.println("[Delver HD] torches are solid");
            }
        }
    }

    /**
     * A torch within reach of a wall leans out from it, with its foot moved in against it, as a torch in
     * a bracket does. One in the open stands upright.
     */
    private void lean(Torch torch, DrawableMesh mesh, Placed placed) {
        float awayX = 0f, awayY = 0f, gap = 1f;
        for (int way = 0; way < 4; way++) {
            int dx = way == 0 ? 1 : way == 1 ? -1 : 0, dy = way == 2 ? 1 : way == 3 ? -1 : 0;
            Tile tile = level.getTileOrNull((int) Math.floor(torch.x + dx * 0.45f), (int) Math.floor(torch.y + dy * 0.45f));
            if (tile != null && !tile.blockMotion) continue;   // nothing there (past the map's edge) is rock too
            // How far the torch stands from that wall's face.
            float face = dx > 0 ? (float) Math.floor(torch.x) + 1f - torch.x : dx < 0 ? torch.x - (float) Math.floor(torch.x)
                    : dy > 0 ? (float) Math.floor(torch.y) + 1f - torch.y : torch.y - (float) Math.floor(torch.y);
            if (face < gap) {
                gap = face;
                awayX = -dx;
                awayY = -dy;
            }
        }
        if (awayX == 0f && awayY == 0f) return;
        // The model's own depth runs along dir; it is tipped about its own across, so its top goes out.
        mesh.dir.set(awayX, 0f, awayY);
        mesh.rotX = -LEAN;
        // The foot goes in to the wall: a little short of it, so the stick seems to come out of it.
        float inward = Math.max(gap - 0.04f, 0f);
        mesh.drawOffset.x = -awayX * inward;
        mesh.drawOffset.y = -awayY * inward;
        placed.awayX = awayX;
        placed.awayY = awayY;
        placed.leaning = true;
    }

    private Made modelFor(String atlasName, int start, int end) {
        String key = atlasName + "/" + start + "/" + end + (flamesWere ? "/lit" : "");
        if (made.containsKey(key)) return made.get(key);
        Made model = null;
        TextureAtlas atlas = TextureAtlas.getCachedRegion(atlasName);
        if (atlas != null && atlas.filename != null && !atlas.filename.isEmpty()) {
            Pixmap sheet = Art.loadPixmap(atlas.filename);
            try {
                model = build(sheet, atlas, start, end, key);
            } finally {
                sheet.dispose();
            }
        }
        made.put(key, model);
        return model;
    }

    /** What a pixel may be the flame of: 1 bright and warm, 2 bright and cold (teal, green, blue, purple), 0 neither. */
    private static int burns(float r, float g, float b) {
        float bright = Math.max(r, Math.max(g, b));
        if (bright <= 0.72f) return 0;
        if (r >= b && (r + g) * 0.5f > 0.5f && r > 0.6f * g) return 1;
        return bright - Math.min(r, Math.min(g, b)) > 0.3f ? 2 : 0;
    }

    /**
     * Which of a picture's bright pixels are flame, from what each may be: all those above the top of what
     * holds it, and those joined to them of the same sort. Bright gold on a bowl or a handle is neither. With no
     * flame above its top it is a lantern: what is bright in it is its light, shut in. Returns the top.
     */
    private static int flameOf(boolean[] solid, int[] burns, int size, boolean[] flame) {
        int top = size;
        for (int at = 0; at < size * size && top == size; at++) if (solid[at] && burns[at] == 0) top = at / size;
        boolean any = false;
        int sort = 0;
        for (int at = 0; at < Math.min(top, size) * size; at++) {
            if (!solid[at]) continue;
            flame[at] = any = true;
            sort = burns[at];   // the lowest's: sparks loose above may be of any colour
        }
        if (!any) {
            for (int at = 0; at < size * size; at++) flame[at] = solid[at] && burns[at] != 0;
            return top;
        }
        for (boolean more = true; more; ) {
            more = false;
            for (int at = top * size; at < size * size; at++) {
                if (flame[at] || !solid[at] || burns[at] != sort) continue;
                int x = at % size;
                for (int dy = -1; dy <= 1 && !flame[at]; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int by = at / size + dy;
                        if (x + dx >= 0 && x + dx < size && by >= 0 && by < size && flame[by * size + x + dx]) flame[at] = more = true;
                    }
                }
            }
        }
        return top;
    }

    /** Whether a row of a picture has any flame in it. */
    private static boolean anyFlame(boolean[] flame, int size, int row) {
        for (int x = 0; x < size; x++) if (flame[row * size + x]) return true;
        return false;
    }

    /** The colour of some rows of a torch's picture, its flame left out, and half how wide they are in tiles, into out. */
    private static void fromAfar(boolean[] solid, boolean[] flame, float[] colours, int size, int top, int end, float scale, float[] out) {
        int count = 0;
        for (int at = top * size; at < end * size; at++) {
            if (!solid[at] || flame[at]) continue;
            for (int c = 0; c < 3; c++) out[c] += colours[at * 3 + c];
            count++;
        }
        if (count == 0) return;
        for (int c = 0; c < 3; c++) out[c] /= count;
        out[3] = 0.5f * count / (end - top) / size * scale;
    }

    /** Both pictures side by side in a texture of their own, with one pixel of iron, and a model of each. */
    private Made build(Pixmap sheet, TextureAtlas atlas, int start, int end, String key) {
        int size = sheet.getWidth() / atlas.columns;
        if (size <= 0) return null;
        int[] cells = start == end ? new int[] {start} : new int[] {start, end};
        int width = size * cells.length + 1;   // the last column is the iron band's colour
        Pixmap own = new Pixmap(width, size, Pixmap.Format.RGBA8888);
        own.setBlending(Pixmap.Blending.None);
        boolean[][] solid = new boolean[cells.length][size * size];
        boolean[][] flame = new boolean[cells.length][size * size];
        float[][] colours = new float[cells.length][size * size * 3];
        int[] burns = new int[size * size];
        int firstTop = size;
        for (int c = 0; c < cells.length; c++) {
            int cx = (cells[c] % atlas.columns) * size, cy = (cells[c] / atlas.columns) * size;
            if (cy + size > sheet.getHeight()) return null;
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    int rgba = sheet.getPixel(cx + x, cy + y);
                    float r = ((rgba >>> 24) & 255) / 255f, g = ((rgba >>> 16) & 255) / 255f, b = ((rgba >>> 8) & 255) / 255f;
                    int at = y * size + x;
                    solid[c][at] = (rgba & 255) > 127;
                    burns[at] = burns(r, g, b);
                    colours[c][at * 3] = r;
                    colours[c][at * 3 + 1] = g;
                    colours[c][at * 3 + 2] = b;
                }
            }
            int top = flameOf(solid[c], burns, size, flame[c]);
            if (c == 0) firstTop = top;
        }

        // Where the stick is (the middle of the solid, not flame, pixels of the lower half), its foot, and
        // its top: the highest of its pixels that isn't flame.
        int columnSum = 0, columnCount = 0, foot = -1, stickTop = size;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int at = y * size + x;
                if (!solid[0][at]) continue;
                if (flame[0][at]) continue;
                if (y >= size / 2) {
                    columnSum += x;
                    columnCount++;
                }
                foot = Math.max(foot, y);
                stickTop = Math.min(stickTop, y);
            }
        }
        if (foot < 0 || columnCount == 0) return null;
        float middle = (float) columnSum / columnCount + 0.5f;
        // The top of the flame: up from the stick for as long as there is flame in each row. Sparks flying
        // loose above it, as in the dungeon torch's picture, are no part of it.
        int flameTop = stickTop;
        while (flameTop > 0 && anyFlame(flame[0], size, flameTop - 1)) flameTop--;
        // A lantern has no flame above its top; a bowl is wide at its brim, and a stick is not.
        boolean lantern = !anyFlame(flame[0], size, Math.max(firstTop - 1, 0));
        int brim = 0;
        for (int y = stickTop; y < Math.min(size, stickTop + 3); y++) {
            int across = 0;
            for (int x = 0; x < size; x++) if (solid[0][y * size + x] && !flame[0][y * size + x]) across++;
            brim = Math.max(brim, across);
        }
        boolean bowl = !lantern && brim * 4 >= size;
        boolean round = lantern || (bowl && flamesWere);
        // The flame's colour: the middle of its pixels'.
        float flameR = 0f, flameG = 0f, flameB = 0f;
        for (int at = 0; at < size * size; at++) {
            if (!flame[0][at]) continue;
            flameR += colours[0][at * 3];
            flameG += colours[0][at * 3 + 1];
            flameB += colours[0][at * 3 + 2];
        }
        float kind = lantern ? 0f : FireFlames.kindOf(flameR, flameG, flameB);
        boolean wood = !lantern && !bowl && kind == 0f;   // a stick that chars; others are metal

        for (int c = 0; c < cells.length; c++) {
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    int at = y * size + x;
                    if (!solid[c][at]) {
                        own.drawPixel(c * size + x, y, 0);
                        continue;
                    }
                    float r = colours[c][at * 3], g = colours[c][at * 3 + 1], b = colours[c][at * 3 + 2];
                    float alpha = 1f;
                    if (flame[c][at]) {
                        // It glows by itself: the world's shader is told by the see-through part of a
                        // texture, with the colour taken as already multiplied by it.
                        alpha = 0.3f;
                        if (lantern) {
                            // The light behind a lantern's glass: painted dull, as it glows no more than its picture.
                            float lift = 1f / Math.max(r, Math.max(g, b));
                            r = Math.min(1f, r * lift);
                            g = Math.min(1f, g * lift * 1.1f);
                            b *= 0.8f;
                        }
                    } else if (!wood) {
                        // Bowls, lanterns and metal torches stay as they are painted.
                    } else if (y <= stickTop + Math.max(1, size / 16)) {
                        // The burning top of the stick: charred, with embers glowing in it.
                        float ember = ((x * 7 + y * 13) % 3 == 0) ? 1f : 0.55f;
                        r = 0.95f * ember;
                        g = 0.38f * ember;
                        b = 0.08f * ember;
                        alpha = 0.45f;
                    } else if (y <= stickTop + Math.max(2, size / 8)) {
                        r *= 0.45f;   // scorched just under it
                        g *= 0.4f;
                        b *= 0.38f;
                    }
                    float keep = alpha < 1f ? alpha : 1f;
                    own.drawPixel(c * size + x, y, ((int) (r * keep * 255) << 24) | ((int) (g * keep * 255) << 16)
                            | ((int) (b * keep * 255) << 8) | (int) (alpha * 255));
                }
            }
        }
        // The last column: the iron band's colour, or a bowl's glowing coals.
        int last = bowl ? ((int) (0.95f * 0.45f * 255) << 24) | ((int) (0.38f * 0.45f * 255) << 16) | ((int) (0.08f * 0.45f * 255) << 8) | (int) (0.45f * 255)
                : ((int) (IRON_R * 255) << 24) | ((int) (IRON_G * 255) << 16) | ((int) (IRON_B * 255) << 8) | 255;
        for (int y = 0; y < size; y++) own.drawPixel(width - 1, y, last);

        Texture texture = new Texture(own);
        texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        own.dispose();
        String textureName = "hd-torch/" + key;
        Art.cachedTextures.put(textureName, texture);

        Made model = new Made();
        model.textureName = textureName;
        model.footHeight = (size - 1 - foot) / (float) size * atlas.scale;
        model.stickTop = (foot - stickTop + 1) / (float) size * atlas.scale;
        // The flame drawn by the filter: a little bigger than the picture's, which is a few pixels.
        float pictureFlame = flameTop < stickTop ? (stickTop - flameTop) / (float) size * atlas.scale : 0.12f;
        model.flameSize = lantern ? 0f : Math.min(Math.max(0.2f, pictureFlame * 2.0f), 0.5f);
        model.flameKind = kind;
        model.round = round || bowl;
        fromAfar(solid[0], flame[0], colours[0], size, stickTop, (stickTop + foot + 1) / 2, atlas.scale, model.upper);
        fromAfar(solid[0], flame[0], colours[0], size, (stickTop + foot + 1) / 2, foot + 1, atlas.scale, model.lower);
        if (bowl) {
            model.flameSize = 0.6f;
            model.flameWide = 0.42f * brim / size * atlas.scale;
        }
        boolean dropFlame = flamesWere && !lantern;
        for (int c = 0; c < cells.length; c++) {
            Mesh mesh = round ? spun(solid[c], flame[c], dropFlame, size, c, width, foot, atlas.scale, bowl) : null;
            if (mesh == null) mesh = mesh(solid[c], flame[c], dropFlame, size, c, width, middle, foot, stickTop, atlas.scale, wood);
            if (c == 0) model.first = mesh;
            else model.second = mesh;
        }
        // Into the game's own store of models, under the names the torches ask for, so it finds them.
        remember(model.meshName(false), model.first);
        if (model.second != null) remember(model.meshName(true), model.second);
        return model;
    }

    @SuppressWarnings("unchecked")
    private static void remember(String name, Mesh mesh) {
        try {
            java.lang.reflect.Field meshes = Art.class.getDeclaredField("cachedMeshes");
            java.lang.reflect.Field bounds = Art.class.getDeclaredField("cachedMeshBounds");
            meshes.setAccessible(true);
            bounds.setAccessible(true);
            ((Map<String, Mesh>) meshes.get(null)).put(name, mesh);
            ((Map<String, com.badlogic.gdx.math.collision.BoundingBox>) bounds.get(null)).put(name, mesh.calculateBoundingBox());
        } catch (Exception notThere) {
            // The torches set their model themselves each frame anyway.
        }
    }

    /**
     * One picture spun round (a bowl or a lantern), its foot at the origin. With coals, the top of it glows as
     * they do: the colour of the texture's last column.
     */
    private static Mesh spun(boolean[] solid, boolean[] flame, boolean dropFlame, int size, int frame, int width, int foot, float scale, boolean coals) {
        Voxels.Picture picture = new Voxels.Picture();
        picture.size = size;
        picture.solid = new boolean[size * size];
        for (int at = 0; at < size * size; at++) picture.solid[at] = solid[at] && !(dropFlame && flame[at]);
        Mesh mesh = RoundModels.lathe(picture, scale, foot + 1);
        if (mesh == null) return null;
        float[] v = new float[mesh.getNumVertices() * 8];
        mesh.getVertices(v);
        for (int i = 0; i < v.length; i += 8) {
            boolean top = coals && v[i + 4] > 0.999f && v[i + 3] == 0f && v[i + 5] == 0f;
            v[i + 6] = top ? (width - 0.5f) / width : (frame * size + v[i + 6] * size) / width;
        }
        mesh.setVertices(v);
        return mesh;
    }

    /**
     * One picture made solid, as two crossed layers each two pixels deep: one across, one along, with (for wood) an
     * iron band round the stick a third of the way up. Its foot is at the origin, up is up, and a pixel is
     * one part in the picture's size of a tile.
     */
    private static Mesh mesh(boolean[] solid, boolean[] flame, boolean dropFlame, int size, int frame, int width,
                             float middle, int foot, int stickTop, float scale, boolean band_) {
        FloatArray vertices = new FloatArray();
        ShortArray indices = new ShortArray();
        float pixel = scale / size, half = pixel;   // each layer is two pixels deep
        for (int layer = 0; layer < 2; layer++) {
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    if (!kept(solid, flame, dropFlame, size, x, y)) continue;
                    float a0 = (x - middle) * pixel, a1 = a0 + pixel;
                    float y0 = (foot - y) * pixel, y1 = y0 + pixel;
                    // Where in the texture this pixel's colour is: its middle, so nothing bleeds.
                    float u = (frame * size + x + 0.5f) / width, v = (y + 0.5f) / size;
                    boolean left = !kept(solid, flame, dropFlame, size, x - 1, y), right = !kept(solid, flame, dropFlame, size, x + 1, y);
                    boolean above = !kept(solid, flame, dropFlame, size, x, y - 1), below = !kept(solid, flame, dropFlame, size, x, y + 1);
                    // Faces as (across, up, depth) boxes; the second layer swaps across and depth.
                    box(vertices, indices, layer, a0, a1, y0, y1, -half, half, u, v, left, right, above, below);
                }
            }
        }
        // The iron band: a pixel proud of the stick all round, a pixel and a half tall.
        float bandAt = (foot - stickTop + 1) * pixel * 0.42f, band = pixel * 2f, round = pixel * 2.5f;
        float iron = (width - 0.5f) / width;
        if (band_) box(vertices, indices, 0, -round, round, bandAt, bandAt + band, -round, round, iron, 0.5f, true, true, true, true);
        Mesh mesh = new Mesh(true, vertices.size / 8, indices.size,
                VertexAttribute.Position(), VertexAttribute.Normal(), VertexAttribute.TexCoords(0));
        mesh.setVertices(vertices.toArray());
        mesh.setIndices(indices.toArray());
        return mesh;
    }

    private static boolean kept(boolean[] solid, boolean[] flame, boolean dropFlame, int size, int x, int y) {
        if (x < 0 || y < 0 || x >= size || y >= size) return false;
        int at = y * size + x;
        return solid[at] && !(dropFlame && flame[at]);
    }

    static void box(FloatArray v, ShortArray i, int layer, float a0, float a1, float y0, float y1, float d0, float d1,
                            float u, float t, boolean left, boolean right, boolean above, boolean below) {
        // Front and back always; sides, top and bottom only where the picture ends.
        quad(v, i, layer, new float[] {a0, y0, d1, a1, y0, d1, a1, y1, d1, a0, y1, d1}, 0, 0, 1, u, t);
        quad(v, i, layer, new float[] {a1, y0, d0, a0, y0, d0, a0, y1, d0, a1, y1, d0}, 0, 0, -1, u, t);
        if (left) quad(v, i, layer, new float[] {a0, y0, d0, a0, y0, d1, a0, y1, d1, a0, y1, d0}, -1, 0, 0, u, t);
        if (right) quad(v, i, layer, new float[] {a1, y0, d1, a1, y0, d0, a1, y1, d0, a1, y1, d1}, 1, 0, 0, u, t);
        if (above) quad(v, i, layer, new float[] {a0, y1, d1, a1, y1, d1, a1, y1, d0, a0, y1, d0}, 0, 1, 0, u, t);
        if (below) quad(v, i, layer, new float[] {a0, y0, d0, a1, y0, d0, a1, y0, d1, a0, y0, d1}, 0, -1, 0, u, t);
    }

    static void quad(FloatArray v, ShortArray i, int layer, float[] corners, float nx, float ny, float nz, float u, float t) {
        int first = v.size / 8;
        for (int k = 0; k < 4; k++) {
            float a = corners[k * 3], y = corners[k * 3 + 1], d = corners[k * 3 + 2];
            if (layer == 0) v.addAll(a, y, d, nx, ny, nz, u, t);
            else v.addAll(d, y, -a, nz, ny, -nx, u, t);   // turned a quarter round the upright
        }
        i.addAll((short) first, (short) (first + 1), (short) (first + 2), (short) first, (short) (first + 2), (short) (first + 3));
    }
}
