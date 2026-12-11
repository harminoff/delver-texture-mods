package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.ProjectedDecal;
import com.interrupt.dungeoneer.entities.projectiles.Missile;
import com.interrupt.dungeoneer.game.Level;

import java.util.ArrayList;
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

    private final CubeBursts blocks = new CubeBursts();
    private final Random dice = new Random();
    private final List<Hit> hits = new ArrayList<Hit>();
    private final Surfaces surface;
    private Map<Entity, Boolean> marks = new IdentityHashMap<Entity, Boolean>();
    private Map<Entity, Boolean> marksNow = new IdentityHashMap<Entity, Boolean>();
    private final Map<Missile, Flight> flights = new IdentityHashMap<Missile, Flight>();
    private Level level;
    private int storeSeen = -1, frame;
    private boolean failed, announced;
    /** For the dev tools: how many marks were found, how many hits have thrown chips, and what the last one struck. */
    private int marked, thrown;
    private String last = "nothing";

    WallChips(Surfaces surfaces) {
        surface = surfaces;
    }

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
        marks.clear();
        flights.clear();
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

    private final Vector3 place = new Vector3();

    private void throwFrom(Level now, Hit hit, float amount) {
        if (GameManager.renderer == null || GameManager.renderer.camera == null) return;
        if (Main.centreOf(GameManager.renderer.camera).dst2(hit.from) > FAR * FAR) return;
        if (!surface.find(now, hit.from, hit.way, hit.reach)) return;
        Surfaces.Made from = surface.made;
        Vector3 normal = surface.normal, side = surface.side, up = surface.up;
        int count = Math.round(hit.count * amount * (0.8f + dice.nextFloat() * 0.4f));
        if (count < 1) count = 1;
        List<CubeBursts.Block> chips = new ArrayList<CubeBursts.Block>(count);
        for (int i = 0; i < count; i++) {
            float angle = dice.nextFloat() * 6.2832f, out = (float) Math.sqrt(dice.nextFloat());
            float across = (float) Math.cos(angle) * out, above = (float) Math.sin(angle) * out;
            int pixel = surface.pick(dice, across * hit.spread, above * hit.spread);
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

    /** For the dev tools. */
    String report() {
        return "{\"marks\":" + marked + ",\"hits\":" + thrown + ",\"blocks\":" + blocks.count() + ",\"failed\":" + failed + ",\"last\":" + DevTools.quote(last) + "}";
    }
}
