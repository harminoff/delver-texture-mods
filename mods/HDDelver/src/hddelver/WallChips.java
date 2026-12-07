package hddelver;

import com.badlogic.gdx.Gdx;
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
import com.interrupt.dungeoneer.entities.ProjectedDecal;
import com.interrupt.dungeoneer.entities.projectiles.Missile;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.helpers.TileEdges;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Chips knocked out of the walls, floors and ceilings by what is shot at them: small blocks in the colours of
 * the surface where it was struck, thrown off it, that bounce, lie a few seconds and shrink away (CubeBursts
 * moves and draws them). Only what is seen changes: the level is never touched, and the chips are not in it,
 * so nothing is saved.
 *
 * Hits are found from what the game leaves behind. A gun's shot, a bolt and a blast each leave a scorch mark
 * (picture 19 of the sprites; a sword's cut and blood are other pictures), which says where and which way; a
 * blast leaves one for each side. An arrow leaves none, so arrows are watched as they fly: one that stops or
 * turns has struck something, and it was the level if the level lies within its last step.
 */
final class WallChips {
    /** The picture of the mark a shot, a bolt or a blast leaves. */
    private static final int SCORCH = 19;
    /** Hits farther from the eye than this throw nothing (tiles). */
    private static final float FAR = 18f;
    /** How long chips lie before they shrink away, in seconds from the hit. */
    private static final float STAY = 4f;

    /** A hit to be thrown chips for: where it is looked for and how hard it was. */
    private static final class Hit {
        final Vector3 from = new Vector3(), way = new Vector3();
        float reach, count, spread, force;
        boolean shot;
    }

    /** An arrow in flight, as it was last frame, in the renderer's terms (x, height, y). */
    private static final class Flight {
        final Vector3 at = new Vector3(), speed = new Vector3();
        int seen;
    }

    /** A picture chips take their colours from. */
    private static final class Made {
        Voxels.Picture picture;
        String texture;
        /** The picture's size in pixels, and how many tiles it covers. */
        int wide, high;
        float across = 1f, down = 1f;
    }

    /** What was struck: the place, the way it faces, and how its picture lies on it. */
    private final class Surface {
        final Vector3 at = new Vector3(), normal = new Vector3();
        Made made;
        /** 0: a wall along x; 1: a wall along y; 2: a floor or ceiling; 3: a model. */
        int lies;
        boolean flipped;
        float shift, u, v;

        /** The pixel of the picture at a place on the surface, across and up from where it was struck; -1 if see-through. */
        int pixel(Vector3 place, float across, float up) {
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
    }

    private final CubeBursts blocks = new CubeBursts();
    private final Random dice = new Random();
    private final List<Hit> hits = new ArrayList<Hit>();
    private final Surface surface = new Surface();
    private final Map<String, Made> made = new HashMap<String, Made>();
    /** Sheets of textures, kept as pictures while the level lasts: reading one from disk would hold up a shot. */
    private final Map<String, Pixmap> sheets = new HashMap<String, Pixmap>();
    private Map<Entity, Boolean> marks = new IdentityHashMap<Entity, Boolean>();
    private Map<Entity, Boolean> marksNow = new IdentityHashMap<Entity, Boolean>();
    private final Map<Missile, Flight> flights = new IdentityHashMap<Missile, Flight>();
    private Level level;
    private int storeSeen = -1, frame;
    private boolean failed, announced;
    /** For the dev tools: how many marks were found, how many hits have thrown chips, and what the last one struck. */
    private int marked, thrown;
    private String last = "nothing";

    /** Called once a frame, before the game runs: finds what was hit since last time. amount: 1 is usual, 0 off. */
    void tick(Level now, float amount) {
        if (failed || now == null) return;
        if (amount <= 0f) {
            if (level != null) forget();
            return;
        }
        try {
            int store = Voxels.storeGeneration();
            boolean fresh = now != level || store != storeSeen;
            if (fresh) {
                forget();
                level = now;
                storeSeen = store;
                // Read now, as the level starts, not at the first shot.
                TextureAtlas usual = sheetNamed(null);
                if (usual != null) sheet(usual.filename);
            }
            frame++;
            hits.clear();
            marksNow.clear();
            look(now.entities, fresh);
            look(now.non_collidable_entities, fresh);
            Map<Entity, Boolean> was = marks;
            marks = marksNow;
            marksNow = was;
            for (Iterator<Map.Entry<Missile, Flight>> each = flights.entrySet().iterator(); each.hasNext(); ) {
                Flight flight = each.next().getValue();
                if (flight.seen == frame) continue;
                struck(flight);   // it broke, or is gone into what it struck
                each.remove();
            }
            // The pellets of one shot share its chips out between them.
            int shots = 0;
            for (Hit hit : hits) if (hit.shot) shots++;
            for (Hit hit : hits) throwFrom(now, hit, amount * (hit.shot ? 1f / (float) Math.sqrt(shots) : 1f));
        } catch (Throwable problem) {
            failed = true;
            forget();
            System.out.println("[Delver HD] shots knock no chips off walls: " + problem);
        }
    }

    /** Called as a frame starts to be drawn. */
    void drawStarts(Level now) {
        if (!failed && level != null) blocks.drawStarts(now, Math.min(Gdx.graphics.getDeltaTime(), 0.1f));
    }

    private void forget() {
        blocks.clear();
        made.clear();
        marks.clear();
        flights.clear();
        for (Pixmap sheet : sheets.values()) if (sheet != null) sheet.dispose();
        sheets.clear();
        level = null;
    }

    private void look(Array<Entity> list, boolean fresh) {
        for (int i = 0; list != null && i < list.size; i++) {
            Entity entity = list.get(i);
            if (entity instanceof ProjectedDecal) {
                marksNow.put(entity, Boolean.TRUE);
                // What was there when the level came was made before.
                if (!fresh && !marks.containsKey(entity)) marked((ProjectedDecal) entity);
            } else if (entity instanceof Missile && entity.isActive) {
                watch((Missile) entity);
            }
        }
    }

    private void marked(ProjectedDecal mark) {
        if (mark.tex != SCORCH || mark.spriteAtlas != null || mark.artType != Entity.ArtType.sprite) return;
        if (mark.direction == null || mark.direction.isZero()) return;
        Hit hit = new Hit();
        hit.from.set(mark.x, mark.z, mark.y);
        hit.way.set(mark.direction.x, mark.direction.z, mark.direction.y).nor();
        hit.reach = Math.min(mark.end, 1.5f) + 0.05f;
        // A gun's mark is half a tile wide and a bolt's a little more; a blast's is over a tile.
        float big = Math.max(0f, Math.min(1f, (mark.decalWidth - 0.6f) / 0.6f));
        hit.shot = big == 0f;
        hit.count = 14f + 14f * big;
        hit.spread = 0.06f + 0.22f * big;
        hit.force = 1f + 0.5f * big;
        hits.add(hit);
        marked++;
    }

    private void watch(Missile missile) {
        Flight flight = flights.get(missile);
        float speed = (float) Math.sqrt(missile.xa * missile.xa + missile.ya * missile.ya + missile.za * missile.za);
        if (flight != null) {
            float was = flight.speed.len();
            float along = (missile.xa * flight.speed.x + missile.za * flight.speed.y + missile.ya * flight.speed.z) / was;
            if (along < was * 0.6f) struck(flight);
        }
        if (speed < 0.08f) {
            if (flight != null) flights.remove(missile);
            return;
        }
        if (flight == null) {
            flight = new Flight();
            flights.put(missile, flight);
        }
        // The height an arrow flies at is its own less 0.45 (Missile.tick).
        flight.at.set(missile.x, missile.z - 0.45f, missile.y);
        flight.speed.set(missile.xa, missile.za, missile.ya);
        flight.seen = frame;
    }

    private void struck(Flight flight) {
        Hit hit = new Hit();
        hit.from.set(flight.at);
        hit.way.set(flight.speed).nor();
        hit.reach = flight.speed.len() + 0.1f;   // an arrow goes its speed each frame
        hit.count = 8f;
        hit.spread = 0.04f;
        hit.force = 0.9f;
        hits.add(hit);
    }

    private final Vector3 side = new Vector3(), up = new Vector3(), place = new Vector3();

    private void throwFrom(Level now, Hit hit, float amount) {
        if (GameManager.renderer == null || GameManager.renderer.camera == null) return;
        if (GameManager.renderer.camera.position.dst2(hit.from) > FAR * FAR) return;
        if (!find(now, hit)) return;
        Made from = surface.made;
        Vector3 normal = surface.normal;
        if (Math.abs(normal.y) > 0.7f) side.set(1f, 0f, 0f);
        else side.set(-normal.z, 0f, normal.x).nor();
        up.set(normal).crs(side).nor();
        if (up.y < 0f) up.scl(-1f);
        int count = Math.round(hit.count * amount * (0.8f + dice.nextFloat() * 0.4f));
        if (count < 1) count = 1;
        List<CubeBursts.Block> chips = new ArrayList<CubeBursts.Block>(count);
        for (int i = 0; i < count; i++) {
            float angle = dice.nextFloat() * 6.2832f, out = (float) Math.sqrt(dice.nextFloat());
            float across = (float) Math.cos(angle) * out, above = (float) Math.sin(angle) * out;
            // Of a few pixels near where it comes from it takes the brightest: the stone, not the gap beside it.
            int pixel = -1, bright = -1;
            for (int k = 0; k < 4; k++) {
                float sideways = across * hit.spread + (k == 0 ? 0f : (dice.nextFloat() - 0.5f) * 0.2f);
                float upwards = above * hit.spread + (k == 0 ? 0f : (dice.nextFloat() - 0.5f) * 0.2f);
                int there = surface.pixel(place.set(surface.at).mulAdd(side, sideways).mulAdd(up, upwards), sideways, upwards);
                if (there < 0) continue;
                int rgba = from.picture.rgba[there], light = (rgba >>> 24) + (rgba >> 16 & 255) + (rgba >> 8 & 255);
                if (light <= bright) continue;
                bright = light;
                pixel = there;
            }
            if (pixel < 0) continue;
            place.set(surface.at).mulAdd(side, across * hit.spread).mulAdd(up, above * hit.spread);
            CubeBursts.Block b = new CubeBursts.Block();
            float small = dice.nextFloat();
            b.size = (0.028f + 0.047f * small * small) * (0.6f + 0.4f * hit.force);
            place.mulAdd(normal, b.size);
            b.x = place.x;
            b.h = place.y;
            b.y = place.z;
            // Off the surface, spreading from the middle of the hit, the small ones fastest.
            float off = (0.7f + dice.nextFloat() * 2f) * hit.force * (1.2f - 0.5f * small);
            float a = (across * 0.8f + (dice.nextFloat() - 0.5f) * 0.8f) * hit.force;
            float c = (above * 0.8f + (dice.nextFloat() - 0.5f) * 0.8f) * hit.force;
            b.vx = normal.x * off + side.x * a + up.x * c;
            b.vh = normal.y * off + side.y * a + up.y * c + (normal.y < -0.5f ? 0f : dice.nextFloat() * 1.2f);
            b.vy = normal.z * off + side.z * a + up.z * c;
            b.spinX = (dice.nextFloat() - 0.5f) * 1400f;
            b.spinY = (dice.nextFloat() - 0.5f) * 1400f;
            b.spinZ = (dice.nextFloat() - 0.5f) * 1400f;
            b.turn.setEulerAngles(dice.nextFloat() * 360f, dice.nextFloat() * 360f, 0f);
            b.u = (pixel % from.picture.size + 0.5f) / from.picture.size;
            b.v = (pixel / from.picture.size + 0.5f) / (from.picture.size * 2f);
            chips.add(b);
        }
        if (chips.isEmpty()) return;
        // Lit as it is a little way off the surface, not inside it.
        blocks.add(now, chips, from.texture, surface.at.x + normal.x * 0.15f, surface.at.z + normal.z * 0.15f,
                surface.at.y + normal.y * 0.15f, STAY + dice.nextFloat());
        thrown++;
        last = from.texture + ", " + chips.size() + " chips, facing " + normal;
        if (!announced) {
            announced = true;
            System.out.println("[Delver HD] shots knock chips off walls");
        }
    }

    private final Ray ray = new Ray(new Vector3(), new Vector3());
    private final Vector3 cross = new Vector3(), edge = new Vector3();

    /** The nearest of the level's faces within the hit's reach, and in surface.at where it is struck; null if none. */
    private CollisionTriangle nearest(Hit hit) {
        ray.origin.set(hit.from);
        ray.direction.set(hit.way);
        // Not the game's search along a ray: it knows a face only by the tiles its corners are in, and looks in one
        // tile for a ray straight up or down, so it misses half of every floor and ceiling.
        Array<CollisionTriangle> near = GameManager.renderer.GetCollisionTrianglesAt(hit.from.x, hit.from.z, hit.reach + 1f);
        CollisionTriangle best = null;
        float closest = hit.reach * hit.reach;
        for (int i = 0; near != null && i < near.size; i++) {
            CollisionTriangle t = near.get(i);
            if (!Intersector.intersectRayTriangle(ray, t.v1, t.v2, t.v3, cross)) continue;
            float far = cross.dst2(hit.from);
            if (far > closest) continue;
            closest = far;
            best = t;
            surface.at.set(cross);
        }
        return best;
    }

    /** Finds what the hit struck; false if nothing that chips (nothing in reach, or water). */
    private boolean find(Level now, Hit hit) {
        CollisionTriangle best = nearest(hit);
        if (best == null || best.collisionType == CollisionTriangle.TriangleCollisionType.WATER) return false;
        Vector3 normal = surface.normal;
        normal.set(best.v2).sub(best.v1).crs(edge.set(best.v3).sub(best.v1));
        if (normal.isZero()) return false;
        normal.nor();
        if (normal.dot(hit.way) > 0f) normal.scl(-1f);
        surface.made = null;
        surface.flipped = false;
        surface.shift = 0f;

        Vector3 at = surface.at;
        int x = (int) Math.floor(at.x + normal.x * 0.02f), y = (int) Math.floor(at.z + normal.z * 0.02f);
        Tile open = now.getTile(x, y);
        if (Math.abs(normal.y) > 0.25f) {
            surface.lies = 2;
            if (normal.y > 0f && Math.abs(open.getFloorHeight(at.x, at.z) - at.y) < 0.05f) {
                surface.made = of(open.floorTexAtlas, open.floorTex);
            } else if (normal.y < 0f && !open.skyCeiling() && Math.abs(open.getCeilHeight(at.x, at.z) - at.y) < 0.05f) {
                surface.made = of(open.ceilTexAtlas, open.ceilTex);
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
                    surface.lies = by != y ? 0 : 1;
                    surface.flipped = by > y || bx < x;
                    if (below) {
                        surface.made = of(behind.getWallBottomTexAtlas(edgeShown), behind.getWallBottomTex(edgeShown));
                        surface.shift = behind.getBottomWallYOffset(edgeShown);
                    } else {
                        surface.made = of(behind.getWallTexAtlas(edgeShown), behind.getWallTex(edgeShown));
                        surface.shift = behind.getWallYOffset(edgeShown);
                    }
                }
            } else if (open.tileSpaceType != Tile.TileSpaceType.EMPTY && Math.abs(Math.abs(normal.x) - Math.abs(normal.z)) < 0.05f) {
                // A wall across a tile's corner, in the tile's own texture.
                surface.lies = 0;
                surface.made = of(open.wallTexAtlas, open.wallTex);
            }
        }
        if (surface.made == null) {
            // Not the level's own walls, so a model standing in it: its colours where it was struck.
            surface.lies = 3;
            surface.made = ofModel(now, at);
        }
        if (surface.made == null) {
            surface.lies = Math.abs(normal.y) > 0.25f ? 2 : Math.abs(normal.z) > Math.abs(normal.x) ? 0 : 1;
            surface.made = of(open.wallTexAtlas, open.wallTex);
        }
        return surface.made != null;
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
        if (made.containsKey(name)) return made.get(name);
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
        made.put(name, result);
        return result;
    }

    /** A part of a sheet as a picture with a texture of its own; null if it is outside the sheet or see-through. */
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
        Voxels.ensureTextureWithSides(picture, name, 0.6f);
        return result;
    }

    private static java.lang.reflect.Field placing;
    private final Matrix4 back = new Matrix4();
    private final Vector3 local = new Vector3(), p1 = new Vector3(), p2 = new Vector3(), p3 = new Vector3(), foot = new Vector3();

    /** The part of a model's texture at the place, with surface.u and v where in it; null if no model is there. */
    private Made ofModel(Level now, Vector3 at) {
        Made found = ofModel(now.static_entities, at);
        if (found == null) found = ofModel(now.entities, at);
        return found != null ? found : ofModel(now.non_collidable_entities, at);
    }

    private Made ofModel(Array<Entity> list, Vector3 at) {
        for (int i = 0; list != null && i < list.size; i++) {
            Entity entity = list.get(i);
            if (!(entity.drawable instanceof DrawableMesh) || Math.abs(entity.x - at.x) > 8f || Math.abs(entity.y - at.z) > 8f) continue;
            DrawableMesh model = (DrawableMesh) entity.drawable;
            if (model.loadedMesh == null || model.textureFile == null) continue;
            try {
                if (placing == null) {
                    placing = DrawableMesh.class.getDeclaredField("modelView");
                    placing.setAccessible(true);
                }
                Matrix4 placed = (Matrix4) placing.get(model);
                if (placed == null || placed.det() == 0f) continue;
                local.set(at).mul(back.set(placed).inv());
                if (!touches(model.loadedMesh, 0.02f / Math.max(0.05f, Math.abs(model.scale)))) continue;
            } catch (Exception unreadable) {
                continue;
            }
            Pixmap sheet = sheet(model.textureFile);
            if (sheet == null) continue;
            int px = (int) ((surface.u - Math.floor(surface.u)) * sheet.getWidth()), py = (int) ((surface.v - Math.floor(surface.v)) * sheet.getHeight());
            int left = px / 16 * 16, top = py / 16 * 16;
            int wide = Math.min(16, sheet.getWidth() - left), high = Math.min(16, sheet.getHeight() - top);
            String name = "hd-chips/" + model.textureFile + "/" + left + "," + top;
            if (!made.containsKey(name)) made.put(name, cut(name, sheet, left, top, wide, high));
            surface.u = px - left;
            surface.v = py - top;
            if (made.get(name) != null) return made.get(name);
        }
        return null;
    }

    /** Whether the place (local) lies on one of a model's faces; if so surface.u and v are its texture's there. */
    private boolean touches(Mesh mesh, float within) {
        VertexAttributes attributes = mesh.getVertexAttributes();
        VertexAttribute position = attributes.findByUsage(VertexAttributes.Usage.Position);
        VertexAttribute texture = attributes.findByUsage(VertexAttributes.Usage.TextureCoordinates);
        if (position == null || texture == null) return false;
        int step = attributes.vertexSize / 4, p = position.offset / 4, t = texture.offset / 4;
        float[] v = new float[mesh.getNumVertices() * step];
        mesh.getVertices(v);
        int count = mesh.getNumIndices();
        short[] order = null;
        if (count > 0) {
            order = new short[count];
            mesh.getIndices(order);
        } else {
            count = mesh.getNumVertices();
        }
        for (int i = 0; i + 2 < count; i += 3) {
            int a = (order == null ? i : order[i] & 0xffff) * step, b = (order == null ? i + 1 : order[i + 1] & 0xffff) * step;
            int c = (order == null ? i + 2 : order[i + 2] & 0xffff) * step;
            p1.set(v[a + p], v[a + p + 1], v[a + p + 2]);
            p2.set(v[b + p], v[b + p + 1], v[b + p + 2]).sub(p1);
            p3.set(v[c + p], v[c + p + 1], v[c + p + 2]).sub(p1);
            foot.set(local).sub(p1);
            float d22 = p2.dot(p2), d23 = p2.dot(p3), d33 = p3.dot(p3), df2 = foot.dot(p2), df3 = foot.dot(p3);
            float all = d22 * d33 - d23 * d23;
            if (Math.abs(all) < 1e-12f) continue;
            float m = (d33 * df2 - d23 * df3) / all, n = (d22 * df3 - d23 * df2) / all;
            if (m < -0.01f || n < -0.01f || m + n > 1.01f) continue;
            if (foot.mulAdd(p2, -m).mulAdd(p3, -n).len() > within) continue;
            surface.u = v[a + t] + (v[b + t] - v[a + t]) * m + (v[c + t] - v[a + t]) * n;
            surface.v = v[a + t + 1] + (v[b + t + 1] - v[a + t + 1]) * m + (v[c + t + 1] - v[a + t + 1]) * n;
            return true;
        }
        return false;
    }

    /** For the dev tools. */
    String report() {
        return "{\"marks\":" + marked + ",\"hits\":" + thrown + ",\"blocks\":" + blocks.count() + ",\"failed\":" + failed + ",\"last\":" + DevTools.quote(last) + "}";
    }
}
