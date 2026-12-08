package hddelver;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.math.Intersector;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.Ray;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.collision.CollisionTriangle;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.helpers.TileEdges;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * What something struck, and its colours there: the level's walls, floors and ceilings, models standing in it,
 * and things drawn as pictures. For the chips shots knock off (WallChips) and the bits the game throws up when
 * a sword or an arrow strikes (Pieces), which are to be in the colours of what was struck. One of the find
 * calls finds it; pick then gives pixels of made's picture.
 */
final class Surfaces {
    /** A picture colours are taken from. */
    static final class Made {
        Voxels.Picture picture;
        String texture;
        /** The picture's size in pixels, and how many tiles it covers. */
        int wide, high;
        float across = 1f, down = 1f;
    }

    /** What was struck: the place, the way it faces, across and up on it, and how its picture lies on it. */
    final Vector3 at = new Vector3(), normal = new Vector3(), side = new Vector3(), up = new Vector3();
    Made made;
    /** 0: a wall along x; 1: a wall along y; 2: a floor or ceiling; 3: a model; 4: a thing drawn as a picture. */
    private int lies;
    private boolean flipped;
    private float shift, u, v;

    private final Map<String, Made> cuts = new HashMap<String, Made>();
    /** Sheets of textures, kept as pictures while the level lasts: reading one from disk would hold up a shot. */
    private final Map<String, Pixmap> sheets = new HashMap<String, Pixmap>();
    private final Vector3 place = new Vector3();
    private Level level;
    private int storeSeen = -1;

    /** Begins again for a new level. Called once a frame too, so that the level's usual sheet is read as it starts, not at the first blow. */
    void ready(Level now) {
        int store = Voxels.storeGeneration();
        if (now == null || now == level && store == storeSeen) return;
        for (Pixmap sheet : sheets.values()) if (sheet != null) sheet.dispose();
        sheets.clear();
        cuts.clear();
        level = now;
        storeSeen = store;
        TextureAtlas usual = sheetNamed(null);
        if (usual != null && usual.filename != null) sheet(usual.filename);
    }

    /**
     * A pixel of made's picture near a place on what was struck (so far across and up from where it was), or -1
     * if it is see-through there. Of a few it takes the brightest: the stone, not the gap beside it.
     */
    int pick(Random dice, float across, float above) {
        int pixel = -1, bright = -1;
        for (int k = 0; k < 4; k++) {
            int there;
            if (lies == 4) {
                there = solid(dice.nextInt(made.wide), dice.nextInt(made.high));
                for (int more = 0; there < 0 && more < 40; more++) there = solid(dice.nextInt(made.wide), dice.nextInt(made.high));
            } else {
                float sideways = across + (k == 0 ? 0f : (dice.nextFloat() - 0.5f) * 0.2f);
                float upwards = above + (k == 0 ? 0f : (dice.nextFloat() - 0.5f) * 0.2f);
                there = pixel(place.set(at).mulAdd(side, sideways).mulAdd(up, upwards), sideways, upwards);
            }
            if (there < 0) continue;
            int rgba = made.picture.rgba[there], light = (rgba >>> 24) + (rgba >> 16 & 255) + (rgba >> 8 & 255);
            if (light <= bright) continue;
            bright = light;
            pixel = there;
        }
        return pixel;
    }

    /** The pixel of the picture at a place on the surface, across and up from where it was struck; -1 if see-through. */
    private int pixel(Vector3 place, float across, float up) {
        float s, t;
        if (lies == 3) {
            int x = Math.max(0, Math.min(made.wide - 1, (int) (u + across * 16f)));
            int y = Math.max(0, Math.min(made.high - 1, (int) (v - up * 16f)));
            return solid(x, y);
        }
        if (lies == 2) {
            s = place.x / made.across;
            t = place.z / made.down;
        } else {
            s = (lies == 0 ? place.x : place.z) / made.across;
            if (flipped) s = -s;
            t = made.down == 1f ? 0.5f - place.y : (made.down - 0.5f - place.y) / made.down;
            t += shift / made.down;
        }
        return solid((int) ((s - Math.floor(s)) * made.wide), (int) ((t - Math.floor(t)) * made.high));
    }

    private int solid(int x, int y) {
        int at = Math.min(y, made.high - 1) * made.picture.size + Math.min(x, made.wide - 1);
        return made.picture.solid[at] ? at : -1;
    }

    /** For the dev tools: the picture what was found is drawn from, and the place. */
    String describe() {
        return made == null ? "nothing" : made.texture + " lying " + lies + " at " + at;
    }

    private final Ray ray = new Ray(new Vector3(), new Vector3());
    private final Vector3 cross = new Vector3(), edge = new Vector3();

    /** The nearest of the level's faces within reach, and in at where it is struck; null if none. */
    private CollisionTriangle nearest(Vector3 from, Vector3 way, float reach) {
        ray.origin.set(from);
        ray.direction.set(way);
        // Not the game's search along a ray: it knows a face only by the tiles its corners are in, and looks in one
        // tile for a ray straight up or down, so it misses half of every floor and ceiling.
        Array<CollisionTriangle> near = GameManager.renderer.GetCollisionTrianglesAt(from.x, from.z, reach + 1f);
        CollisionTriangle best = null;
        float closest = reach * reach;
        for (int i = 0; near != null && i < near.size; i++) {
            CollisionTriangle t = near.get(i);
            if (!Intersector.intersectRayTriangle(ray, t.v1, t.v2, t.v3, cross)) continue;
            float far = cross.dst2(from);
            if (far > closest) continue;
            closest = far;
            best = t;
            at.set(cross);
        }
        return best;
    }

    /** Finds what is struck from a place going a way (of length one); false if nothing that chips (nothing in reach, or water). */
    boolean find(Level now, Vector3 from, Vector3 way, float reach) {
        ready(now);
        CollisionTriangle best = nearest(from, way, reach);
        if (best == null || best.collisionType == CollisionTriangle.TriangleCollisionType.WATER) return false;
        normal.set(best.v2).sub(best.v1).crs(edge.set(best.v3).sub(best.v1));
        if (normal.isZero()) return false;
        normal.nor();
        if (normal.dot(way) > 0f) normal.scl(-1f);
        made = null;
        flipped = false;
        shift = 0f;

        int x = (int) Math.floor(at.x + normal.x * 0.02f), y = (int) Math.floor(at.z + normal.z * 0.02f);
        Tile open = now.getTile(x, y);
        if (Math.abs(normal.y) > 0.25f) {
            lies = 2;
            if (normal.y > 0f && Math.abs(open.getFloorHeight(at.x, at.z) - at.y) < 0.05f) {
                made = of(open.floorTexAtlas, open.floorTex);
            } else if (normal.y < 0f && !open.skyCeiling() && Math.abs(open.getCeilHeight(at.x, at.z) - at.y) < 0.05f) {
                made = of(open.ceilTexAtlas, open.ceilTex);
            }
        } else {
            int bx = (int) Math.floor(at.x - normal.x * 0.02f), by = (int) Math.floor(at.z - normal.z * 0.02f);
            if (bx != x || by != y) {
                // A wall is drawn in the texture of the tile behind it, by the side of it that shows (Tesselator).
                Tile behind = now.getTile(bx, by);
                boolean solid = behind.IsSolid();
                boolean below = !solid && at.y < behind.getFloorHeight(at.x, at.z) + 0.01f;
                boolean above = !solid && at.y > behind.getCeilHeight(at.x, at.z) - 0.01f;
                if (solid || below || above) {
                    TileEdges edgeShown = by > y ? TileEdges.North
                            : by < y ? TileEdges.South
                            : bx < x ? TileEdges.West : TileEdges.East;
                    lies = by != y ? 0 : 1;
                    flipped = by > y || bx < x;
                    if (below) {
                        made = of(behind.getWallBottomTexAtlas(edgeShown), behind.getWallBottomTex(edgeShown));
                        shift = behind.getBottomWallYOffset(edgeShown);
                    } else {
                        made = of(behind.getWallTexAtlas(edgeShown), behind.getWallTex(edgeShown));
                        shift = behind.getWallYOffset(edgeShown);
                    }
                }
            } else if (open.tileSpaceType != Tile.TileSpaceType.EMPTY && Math.abs(Math.abs(normal.x) - Math.abs(normal.z)) < 0.05f) {
                // A wall across a tile's corner, in the tile's own texture.
                lies = 0;
                made = of(open.wallTexAtlas, open.wallTex);
            }
        }
        if (made == null) {
            // Not the level's own walls, so a model standing in it: its colours where it was struck.
            lies = 3;
            made = ofModel(now);
        }
        if (made == null) {
            lies = Math.abs(normal.y) > 0.25f ? 2 : Math.abs(normal.z) > Math.abs(normal.x) ? 0 : 1;
            made = of(open.wallTexAtlas, open.wallTex);
        }
        if (made == null) return false;
        layOut();
        return true;
    }

    /** Which ways are across and up on the surface. */
    private void layOut() {
        if (Math.abs(normal.y) > 0.7f) side.set(1f, 0f, 0f);
        else side.set(-normal.z, 0f, normal.x).nor();
        up.set(normal).crs(side).nor();
        if (up.y < 0f) up.scl(-1f);
    }

    /** A sheet of wall textures by name; the level's usual one for null, and the first for one that isn't there, as the game has it. */
    private TextureAtlas sheetNamed(String name) {
        if (TextureAtlas.cachedRepeatingAtlases.size == 0) return null;
        if (name == null && level != null && level.genTheme != null) name = level.genTheme.defaultTextureAtlas;
        TextureAtlas sheet = name == null ? null : TextureAtlas.cachedRepeatingAtlases.get(name);
        return sheet != null ? sheet : TextureAtlas.cachedRepeatingAtlases.firstValue();
    }

    private Pixmap sheet(String file) {
        if (sheets.containsKey(file)) return sheets.get(file);
        Pixmap picture = null;
        try {
            picture = Art.loadPixmap(file);
        } catch (Throwable notThere) {
            System.out.println("[Delver HD] no chips in the colours of " + file + ": " + notThere);
        }
        sheets.put(file, picture);
        return picture;
    }

    /** One texture of a sheet of walls, laid out as the game lays it out. */
    private Made of(String sheetName, byte tex) {
        TextureAtlas atlas = sheetNamed(sheetName);
        if (atlas == null || atlas.filename == null) return null;
        int cell = tex & 0xff;
        String name = "hd-chips/" + atlas.filename + "/" + cell;
        if (cuts.containsKey(name)) return cuts.get(name);
        Made result = null;
        Pixmap sheet = sheet(atlas.filename);
        if (sheet != null) {
            int columns = Math.max(atlas.columns, 1), rows = Math.max(atlas.rowScale, 1);
            int wide = sheet.getWidth() / columns, high = wide * rows;
            result = cut(name, sheet, (cell % columns) * wide, (cell / columns) * high, wide, high);
            if (result != null) {
                result.across = Math.max(1, (int) atlas.scale);
                result.down = result.across * rows;
            }
        }
        cuts.put(name, result);
        return result;
    }

    /** A part of a sheet as a picture, with a texture of its own if it has a name; null if it is outside the sheet or see-through. */
    private static Made cut(String name, Pixmap sheet, int left, int top, int wide, int high) {
        if (wide < 1 || high < 1 || left < 0 || top < 0 || left + wide > sheet.getWidth() || top + high > sheet.getHeight()) return null;
        Voxels.Picture picture = new Voxels.Picture();
        picture.size = Math.max(wide, high);
        picture.solid = new boolean[picture.size * picture.size];
        picture.rgba = new int[picture.size * picture.size];
        boolean any = false;
        for (int y = 0; y < high; y++) {
            for (int x = 0; x < wide; x++) {
                int rgba = sheet.getPixel(left + x, top + y), at = y * picture.size + x;
                picture.rgba[at] = rgba;
                picture.solid[at] = (rgba & 255) > 127;
                any |= picture.solid[at];
            }
        }
        if (!any) return null;
        Made result = new Made();
        result.picture = picture;
        result.texture = name;
        result.wide = wide;
        result.high = high;
        if (name != null) Voxels.ensureTextureWithSides(picture, name, 0.6f);
        return result;
    }

    private static java.lang.reflect.Field placing;
    private final Matrix4 back = new Matrix4();
    private final Vector3 local = new Vector3(), p1 = new Vector3(), p2 = new Vector3(), p3 = new Vector3(), foot = new Vector3();

    /** How a model is placed in the level; null if that can't be told. */
    private static Matrix4 placeOf(DrawableMesh model) {
        try {
            if (placing == null) {
                placing = DrawableMesh.class.getDeclaredField("modelView");
                placing.setAccessible(true);
            }
            Matrix4 placed = (Matrix4) placing.get(model);
            return placed == null || placed.det() == 0f ? null : placed;
        } catch (Exception unreadable) {
            return null;
        }
    }

    /** The part of a model's texture at the place, with u and v where in it; null if no model is there. */
    private Made ofModel(Level now) {
        Made found = ofModel(now.static_entities);
        if (found == null) found = ofModel(now.entities);
        return found != null ? found : ofModel(now.non_collidable_entities);
    }

    private Made ofModel(Array<Entity> list) {
        for (int i = 0; list != null && i < list.size; i++) {
            Entity entity = list.get(i);
            if (!(entity.drawable instanceof DrawableMesh) || Math.abs(entity.x - at.x) > 8f || Math.abs(entity.y - at.z) > 8f) continue;
            DrawableMesh model = (DrawableMesh) entity.drawable;
            if (model.loadedMesh == null || model.textureFile == null) continue;
            Matrix4 placed = placeOf(model);
            if (placed == null) continue;
            local.set(at).mul(back.set(placed).inv());
            if (!touches(model.loadedMesh, 0.02f / Math.max(0.05f, Math.abs(model.scale)))) continue;
            Made part = partOf(model);
            if (part != null) return part;
        }
        return null;
    }

    /** The part of a model's texture round u and v, which become where in that part they are; null if it can't be read. */
    private Made partOf(DrawableMesh model) {
        Pixmap sheet = sheet(model.textureFile);
        if (sheet == null) return null;
        int px = (int) ((u - Math.floor(u)) * sheet.getWidth()), py = (int) ((v - Math.floor(v)) * sheet.getHeight());
        int left = px / 16 * 16, top = py / 16 * 16;
        int wide = Math.min(16, sheet.getWidth() - left), high = Math.min(16, sheet.getHeight() - top);
        String name = "hd-chips/" + model.textureFile + "/" + left + "," + top;
        if (!cuts.containsKey(name)) cuts.put(name, cut(name, sheet, left, top, wide, high));
        u = px - left;
        v = py - top;
        return cuts.get(name);
    }

    /** A model's faces, read back from it. */
    private final class Faces {
        private float[] corners;
        private short[] order;
        private int step, position, texture;
        /** How many corners there are, three to a face; 0 if the model can't be read. */
        int count;

        Faces(Mesh mesh) {
            VertexAttributes attributes = mesh.getVertexAttributes();
            VertexAttribute places = attributes.findByUsage(VertexAttributes.Usage.Position);
            VertexAttribute textures = attributes.findByUsage(VertexAttributes.Usage.TextureCoordinates);
            if (places == null || textures == null) return;
            step = attributes.vertexSize / 4;
            position = places.offset / 4;
            texture = textures.offset / 4;
            corners = new float[mesh.getNumVertices() * step];
            mesh.getVertices(corners);
            count = mesh.getNumIndices();
            if (count > 0) {
                order = new short[count];
                mesh.getIndices(order);
            } else {
                count = mesh.getNumVertices();
            }
        }

        private int start(int corner) {
            return (order == null ? corner : order[corner] & 0xffff) * step;
        }

        private void read(int corner, Vector3 into) {
            int from = start(corner) + position;
            into.set(corners[from], corners[from + 1], corners[from + 2]);
        }

        /** Puts the corners of the face that starts at a corner in p1, p2 and p3. */
        void face(int first) {
            read(first, p1);
            read(first + 1, p2);
            read(first + 2, p3);
        }

        /** Whether the place (local) lies on that face; if so u and v are its texture's there. */
        boolean holds(int first, float within) {
            face(first);
            p2.sub(p1);
            p3.sub(p1);
            foot.set(local).sub(p1);
            float d22 = p2.dot(p2), d23 = p2.dot(p3), d33 = p3.dot(p3), df2 = foot.dot(p2), df3 = foot.dot(p3);
            float all = d22 * d33 - d23 * d23;
            if (Math.abs(all) < 1e-12f) return false;
            float m = (d33 * df2 - d23 * df3) / all, n = (d22 * df3 - d23 * df2) / all;
            if (m < -0.01f || n < -0.01f || m + n > 1.01f) return false;
            if (foot.mulAdd(p2, -m).mulAdd(p3, -n).len() > within) return false;
            int a = start(first) + texture, b = start(first + 1) + texture, c = start(first + 2) + texture;
            u = corners[a] + (corners[b] - corners[a]) * m + (corners[c] - corners[a]) * n;
            v = corners[a + 1] + (corners[b + 1] - corners[a + 1]) * m + (corners[c + 1] - corners[a + 1]) * n;
            return true;
        }
    }

    /** Whether the place (local) lies on one of a model's faces; if so u and v are its texture's there. */
    private boolean touches(Mesh mesh, float within) {
        Faces faces = new Faces(mesh);
        for (int i = 0; i + 2 < faces.count; i += 3) if (faces.holds(i, within)) return true;
        return false;
    }

    private final Vector3 end = new Vector3();

    /** Finds where a model is struck from a place going a way (of length one) or, if it is missed, any place on it. */
    boolean findModel(Level now, DrawableMesh model, Vector3 from, Vector3 way, float reach, Random dice) {
        ready(now);
        if (model.loadedMesh == null || model.textureFile == null) return false;
        Matrix4 placed = placeOf(model);
        if (placed == null) return false;
        Faces faces = new Faces(model.loadedMesh);
        if (faces.count < 3) return false;
        back.set(placed).inv();
        ray.origin.set(from).mul(back);
        ray.direction.set(end.set(from).mulAdd(way, reach).mul(back)).sub(ray.origin);
        float closest = ray.direction.len2();
        ray.direction.nor();
        int struck = -1;
        for (int i = 0; i + 2 < faces.count; i += 3) {
            faces.face(i);
            if (!Intersector.intersectRayTriangle(ray, p1, p2, p3, cross)) continue;
            float away = cross.dst2(ray.origin);
            if (away > closest) continue;
            closest = away;
            local.set(cross);
            struck = i;
        }
        if (struck < 0) {
            struck = dice.nextInt(faces.count / 3) * 3;
            faces.face(struck);
            local.set(p1).add(p2).add(p3).scl(1f / 3f);
        }
        if (!faces.holds(struck, Float.MAX_VALUE)) return false;
        at.set(local).mul(placed);
        normal.set(way).scl(-1f);
        layOut();
        lies = 3;
        made = partOf(model);
        return made != null;
    }

    /** Finds a thing drawn as a picture, any of whose pixels will do; false if its picture can't be read. */
    boolean findPicture(Level now, TextureAtlas atlas, int tex) {
        ready(now);
        if (atlas == null || atlas.filename == null || atlas.filename.isEmpty() || atlas.columns < 1 || tex < 0) return false;
        String name = "hd-chips/" + atlas.filename + "/thing/" + tex;
        if (!cuts.containsKey(name)) {
            Pixmap sheet = sheet(atlas.filename);
            int size = sheet == null ? 0 : sheet.getWidth() / atlas.columns;
            Made whole = sheet == null ? null : cut(null, sheet, tex % atlas.columns * size, tex / atlas.columns * size, size, size);
            if (whole != null) whole.texture = name;   // only a name: chips, which would be drawn with it, don't come off these
            cuts.put(name, whole);
        }
        lies = 4;
        made = cuts.get(name);
        return made != null;
    }
}
