package hddelver;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Breakable;
import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Particle;
import com.interrupt.dungeoneer.entities.ProjectedDecal;
import com.interrupt.dungeoneer.entities.items.Sword;
import com.interrupt.dungeoneer.entities.projectiles.Missile;
import com.interrupt.dungeoneer.game.Colors;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.drawables.Drawable;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;

/**
 * The colours of the plain bits that fly up when a sword or an arrow strikes something. The game makes them all
 * the same pale grey, whether it was grass, stone or a door; here each is found to have come from what was
 * struck, and given one of that thing's colours there.
 *
 * A bit doesn't say what struck what, so that is worked out from where it starts: a sword's blow on the level
 * leaves its mark at the same place (Sword.doHitEffect), one on a door or a thing that breaks leaves no mark
 * but is inside its bounds, and an arrow's bits start half a tile along both ways from it (Missile.doHitEffect).
 */
final class BitColours {
    /** Things farther from the eye than this are not looked at (tiles). */
    private static final float FAR = 18f;

    /** Which way an arrow last flew, in the renderer's terms (x, height, y). */
    private static final class Flight {
        final Vector3 way = new Vector3();
        int seen;
    }

    private final Surfaces surfaces;
    private final Random dice = new Random();
    /** The solid things about before the game last ran, and how each was drawn: one the blow broke is gone after it. */
    private final Array<Entity> things = new Array<Entity>();
    private final Array<Drawable> drawn = new Array<Drawable>();
    private final Map<Missile, Flight> flights = new IdentityHashMap<Missile, Flight>();
    private final Vector3 from = new Vector3(), way = new Vector3();
    private int frame;
    /** For the dev tools: what the last bit came off. */
    String last = "nothing";

    BitColours(Surfaces surfaces) {
        this.surfaces = surfaces;
    }

    void forget() {
        things.clear();
        drawn.clear();
        flights.clear();
    }

    /** Called once a frame, before the game runs and with its own drawings in place. */
    void look(Level now) {
        things.clear();
        drawn.clear();
        if (GameManager.renderer == null || GameManager.renderer.camera == null) return;
        Vector3 eye = Main.centreOf(GameManager.renderer.camera);
        frame++;
        for (int i = 0; now.entities != null && i < now.entities.size; i++) {
            Entity entity = now.entities.get(i);
            if (!entity.isActive || Math.abs(entity.x - eye.x) > FAR || Math.abs(entity.y - eye.z) > FAR) continue;
            if (entity instanceof Missile) {
                Flight flight = flights.get(entity);
                if (flight == null) {
                    flight = new Flight();
                    flights.put((Missile) entity, flight);
                }
                flight.seen = frame;
                // One that has come to rest is kept as it flew.
                if (entity.xa * entity.xa + entity.ya * entity.ya + entity.za * entity.za > 0.0004f) {
                    flight.way.set(entity.xa, entity.za, entity.ya).nor();
                }
            } else if (entity.isSolid && entity.drawable != null) {
                things.add(entity);
                drawn.add(entity.drawable);
            }
        }
        for (Iterator<Flight> each = flights.values().iterator(); each.hasNext(); ) if (each.next().seen != frame) each.remove();
    }

    /** Whether a thing is one of the game's plain bits, which it tints: a small square of its particle sheet. */
    static boolean plain(Particle p) {
        return p.tex == 0 && !p.fullbrite && p.artType == Entity.ArtType.particle && (p.spriteAtlas == null || p.spriteAtlas.equals("particle"));
    }

    /** A colour (RGBA) of what a plain bit that has just been thrown up was struck off; 0 if that can't be told. */
    int of(Level now, Particle p) {
        if (GameManager.renderer == null || GameManager.renderer.camera == null) return 0;
        if (!(p.movementRotateAmount == 0f ? offThing(now, p) : offMark(now, p) || offArrow(now, p))) return 0;
        int pixel = surfaces.pick(dice, (dice.nextFloat() - 0.5f) * 0.2f, (dice.nextFloat() - 0.5f) * 0.2f);
        last = surfaces.describe();
        return pixel < 0 ? 0 : surfaces.made.picture.rgba[pixel] | 255;
    }

    /** A sword's blow on a door or a thing that breaks: those bits don't spin. Bone chips off a monster look the same. */
    private boolean offThing(Level now, Particle p) {
        if (p.color == null || !p.color.equals(Colors.MUNDANE) || Game.instance == null || Game.instance.player == null) return false;
        if (!(Game.instance.player.GetHeldItem() instanceof Sword)) return false;
        for (int i = 0; i < things.size; i++) {
            Entity thing = things.get(i);
            if (thing instanceof Monster && Math.abs(thing.x - p.x) < 0.3f && Math.abs(thing.y - p.y) < 0.3f) return false;
        }
        from.set(GameManager.renderer.camera.position);
        way.set(GameManager.renderer.camera.direction).nor();
        for (int i = 0; i < things.size; i++) {
            Entity thing = things.get(i);
            if (!(thing instanceof Breakable || thing instanceof Door)) continue;
            if (within(thing, p.x, p.y, p.z - 0.06f, 0.26f) && colours(now, thing, drawn.get(i), 4f)) return true;
        }
        return false;
    }

    /** A sword's blow on the level, or on something that stands fixed in it. */
    private boolean offMark(Level now, Particle p) {
        ProjectedDecal mark = null;
        for (int i = now.entities.size - 1; i >= 0 && mark == null; i--) {
            Entity entity = now.entities.get(i);
            if (!(entity instanceof ProjectedDecal) || Math.abs(entity.x - p.x) > 0.12f || Math.abs(entity.y - p.y) > 0.12f) continue;
            if (Math.abs(entity.z + 0.42f - p.z) < 0.25f) mark = (ProjectedDecal) entity;
        }
        if (mark == null || mark.direction == null || mark.direction.isZero()) return false;
        // The mark can start a little inside what was struck, so it is looked for from before it.
        way.set(mark.direction.x, mark.direction.z, mark.direction.y).nor();
        from.set(mark.x, mark.z, mark.y).mulAdd(way, -0.5f);
        for (int i = 0; i < things.size; i++) {
            Entity thing = things.get(i);
            if (!thing.isDynamic && within(thing, mark.x, mark.y, mark.z + 0.36f, 0.2f) && colours(now, thing, drawn.get(i), 1.5f)) return true;
        }
        for (int i = 0; now.static_entities != null && i < now.static_entities.size; i++) {
            Entity thing = now.static_entities.get(i);
            if (!thing.isSolid || !thing.isActive || thing.drawable == null) continue;
            if (within(thing, mark.x, mark.y, mark.z + 0.36f, 0.2f) && colours(now, thing, thing.drawable, 1.5f)) return true;
        }
        return surfaces.find(now, from, way, 1.5f);
    }

    /** An arrow that has struck the level, a monster or any other thing. */
    private boolean offArrow(Level now, Particle p) {
        for (Map.Entry<Missile, Flight> each : flights.entrySet()) {
            Missile arrow = each.getKey();
            if (Math.abs(arrow.x + 0.5f - p.x) > 0.12f || Math.abs(arrow.y + 0.5f - p.y) > 0.12f || Math.abs(arrow.z + 0.1f - p.z) > 0.25f) continue;
            if (each.getValue().way.isZero()) continue;
            way.set(each.getValue().way);
            // The height an arrow flies at is its own less 0.45 (Missile.tick).
            from.set(arrow.x, arrow.z - 0.45f, arrow.y).mulAdd(way, -0.4f);
            for (int i = 0; i < things.size; i++) {
                if (within(things.get(i), arrow.x, arrow.y, arrow.z, 0.15f) && colours(now, things.get(i), drawn.get(i), 1.5f)) return true;
            }
            return surfaces.find(now, from, way, 1.2f);
        }
        return false;
    }

    /** Whether a place is inside a thing's bounds, or as near them as room (Level.checkEntityCollision). */
    private static boolean within(Entity thing, float x, float y, float z, float room) {
        return Math.abs(x - thing.x) < thing.collision.x + room && Math.abs(y - thing.y) < thing.collision.y + room
                && z > thing.z - room && z < thing.z + thing.collision.z + 0.05f;
    }

    /** Takes the colours of a thing struck from from, going way. */
    private boolean colours(Level now, Entity thing, Drawable drawing, float reach) {
        if (drawing instanceof DrawableMesh) {
            DrawableMesh model = (DrawableMesh) drawing;
            // One of the mod's own in its place: its picture has the same colours.
            if (model.textureFile != null && !model.textureFile.startsWith("hd-")) return surfaces.findModel(now, model, from, way, reach, dice);
        }
        return surfaces.findPicture(now, Pieces.atlasOf(thing), thing.tex);
    }
}
