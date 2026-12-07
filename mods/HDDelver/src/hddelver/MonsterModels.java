package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.Drawable;
import com.interrupt.dungeoneer.gfx.drawables.DrawableSprite;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Monsters as solid figures, as the held weapon is: each picture of a monster (each step of its walk, its
 * attack, its death) made into a model, every solid pixel a block. Not a flat slab: the blocks run further
 * back and forth the deeper they lie inside the figure's outline, so it is rounded, thin at its edges and
 * full in the middle. It stands turned to the eye, as its picture does, but follows the eye a little late
 * and leans the way it walks, so its sides and body show, and can stand a little turned (a three-quarter
 * view) so one side always shows, or sway slowly from side to side so each edge shows in turn; torches
 * light it as they light other models.
 *
 * Nothing of it is ever saved with a game: as with ItemModels, the models are only put in while a frame is
 * drawn (drawStarts) and the game's pictures put back before the game next runs (drawEnds).
 */
final class MonsterModels {
    /** How fast a figure turns to follow the eye: the part of the way it turns in a second. */
    private static final float FOLLOW = 7f;
    /** How far a figure leans the way it walks, in degrees, at a walk. */
    private static final float LEAN = 22f;

    private static final class Made {
        Mesh mesh;
        String name, texture;
        Voxels.Picture picture;
        /** How thick the figure is at each pixel, in pixels. */
        float[] thick;
        /** The size of the game's own picture, in pixels (with paper round it, the model's is bigger), and the thickest the figure is. */
        int pixels;
        float thickest;
    }

    private static final class Swap {
        MonsterMesh mesh;
        Drawable drawable;
        int tex = -1;
        float heading = Float.NaN, lean;
        /** How much it is walking, 0 (standing) to 1, eased, for the sway with its steps. */
        float walking;
        /** Where in its sway it is, 0 to 1, fixed for each. */
        final float phase = (float) Math.random();
        boolean in;
        /** How it was last drawn solid, for its burst: the model, its turn, the middle of its cell and a pixel's size. */
        Made last;
        float lastTurn, lastX, lastY, lastHeight, lastPixel;
        boolean burst;
    }

    private final CubeBursts cubes = new CubeBursts();
    private boolean bursting;
    private final Map<String, Made> made = new HashMap<String, Made>();
    private final Map<Entity, Swap> about = new HashMap<Entity, Swap>();
    private final java.util.Set<Entity> seen = java.util.Collections.newSetFromMap(new HashMap<Entity, Boolean>());
    private Level level;
    private int storeSeen = -1, age;
    private float depthMade = -1f;
    private int cardMade;
    private final FigureLooks looks;

    MonsterModels(FigureLooks looks) {
        this.looks = looks;
    }
    private boolean failed, announced;
    private float clock;
    /** How fast figures sway at a speed of 1: about once each way in four seconds. */
    private static final float SWAY = 1.6f;

    /** Called once a frame with the game's own pictures back in place: finds the monsters about. */
    void tick(Level now, boolean on, float depth, boolean burstsOn) {
        if (failed || now == null) return;
        bursting = on && burstsOn;
        try {
            if (bursting) burstTheDead(now);
            int store = Voxels.storeGeneration();
            // Switched off, the depth says nothing (F8 has every setting read 0), so the models are kept.
            boolean newShape = on && (depth != depthMade || looks.card != cardMade);
            if (now != level || store != storeSeen || newShape) {
                // Only a new depth, or paper or card, leaves the old models to be freed here; a new store has
                // freed them already.
                if (store == storeSeen && newShape) {
                    for (Made old : made.values()) if (old != null) Voxels.forget(old.name, old.mesh);
                }
                if (store != storeSeen) cubes.clear();   // their textures went with the store
                storeSeen = store;
                level = now;
                depthMade = depth;
                cardMade = looks.card;
                made.clear();
                about.clear();
                age = 0;
            }
            if (!on) {
                about.clear();
                return;
            }
            if (age-- <= 0) {
                age = 20;
                seen.clear();
                take(now.entities);
                take(now.non_collidable_entities);
                about.keySet().retainAll(seen);
            }
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] monsters stay flat: " + problem);
        }
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (!(entity instanceof Monster) && !standsIn(entity)) continue;
            Entity monster = entity;
            repair(monster);
            seen.add(monster);
            if (!about.containsKey(monster)) about.put(monster, new Swap());
        }
    }

    /**
     * Whether this monster, dying, bursts into its blocks here (so the mod's other burst leaves it be): it
     * was drawn solid, and bursts are on.
     */
    boolean bursts(Monster monster) {
        if (!bursting) return false;
        Swap swap = about.get(monster);
        return swap != null && swap.last != null;
    }

    /** The monsters drawn solid that have died since last time burst into their blocks; their bodies are hidden. */
    private void burstTheDead(Level now) {
        for (Map.Entry<Entity, Swap> each : about.entrySet()) {
            Entity entity = each.getKey();
            Swap swap = each.getValue();
            if (swap.burst || swap.last == null || !(entity instanceof Monster)) continue;
            Monster monster = (Monster) entity;
            if (monster.isActive || monster.hp > 0) continue;
            burst(now, monster, swap);
            // The body the game leaves (playing the death) goes as a body broken apart does (Corpse.gib).
            Array<Entity> list = now.entities;
            for (int i = 0; list != null && i < list.size; i++) {
                Entity body = list.get(i);
                if (body instanceof com.interrupt.dungeoneer.entities.Corpse && !body.hidden
                        && Math.abs(body.x - monster.x) < 0.3f && Math.abs(body.y - monster.y) < 0.3f) {
                    body.hidden = true;
                    body.isSolid = false;
                    body.isDynamic = false;
                }
            }
        }
    }

    private void burst(Level now, Entity monster, Swap swap) {
        swap.burst = true;
        CubeBursts.Start start = new CubeBursts.Start();
        start.picture = swap.last.picture;
        start.thick = swap.last.thick;
        start.texture = swap.last.texture;
        start.x = swap.lastX;
        start.y = swap.lastY;
        start.height = swap.lastHeight;
        start.pixel = swap.lastPixel;
        // The model's across direction, from how it was turned (as Pieces finds a heading from it).
        double turn = Math.toRadians(swap.lastTurn);
        start.rightX = (float) Math.cos(turn);
        start.rightY = (float) -Math.sin(turn);
        start.speedX = monster.xa * 60f;
        start.speedY = monster.ya * 60f;
        cubes.burst(now, start);
    }

    /** For the dev tools, in the test room: every figure drawn solid bursts, and is hidden. */
    void burstAll(Level now) {
        for (Map.Entry<Entity, Swap> each : about.entrySet()) {
            Swap swap = each.getValue();
            if (swap.last == null || swap.burst) continue;
            burst(now, each.getKey(), swap);
            each.getKey().hidden = true;
        }
    }

    /** In the mod's test room (which has no monsters, its level standing still) its figures stand in for them. */
    private static final boolean TEST_ROOM = System.getenv("HDDELVER_ROOM") != null;

    static boolean standsIn(Entity entity) {
        return TEST_ROOM && entity instanceof com.interrupt.dungeoneer.entities.Sprite && entity.spriteAtlas != null && entity.spriteAtlas.startsWith("entities");
    }

    /** Should a save ever have caught a monster with its model in, it is given its picture back. */
    private static void repair(Entity monster) {
        if (monster.drawable instanceof MonsterMesh) {
            monster.drawable = null;
            monster.updateDrawable();
        }
    }

    /** Only plain pictures are made solid: not see-through ones (ghosts), glowing ones, or ones turned flat. */
    private static boolean suits(Entity monster) {
        if (!monster.isActive || monster.hidden || monster.fullbrite) return false;
        if (!(monster.drawable instanceof DrawableSprite)) return false;
        DrawableSprite sprite = (DrawableSprite) monster.drawable;
        if (!sprite.billboard || sprite.atlas == null || sprite.fullbrite) return false;
        if (sprite.blendMode != Entity.BlendMode.OPAQUE) return false;
        return monster.color == null || monster.color.a >= 0.99f;
    }

    /** Called as a frame starts to be drawn: puts the models in. */
    /**
     * turn: degrees it stands turned from the eye; rightAhead: its right side comes forward, not its left
     * (the weapon arm, in most pictures); wobble: degrees it sways to either side and back, slowly, so both
     * its edges show in turn (0 is still).
     */
    void drawStarts(boolean on, float turn, boolean rightAhead, float wobble, float swaySpeed, boolean withSteps) {
        if (!failed) cubes.drawStarts(level, Math.min(Gdx.graphics.getDeltaTime(), 0.1f));
        if (failed || !on) return;
        if (Voxels.storeGeneration() != storeSeen) {
            about.clear();
            return;
        }
        PerspectiveCamera camera = GameManager.renderer != null ? GameManager.renderer.camera : null;
        if (camera == null) return;
        try {
            float passed = Math.min(Gdx.graphics.getDeltaTime(), 0.1f);
            clock += passed;
            for (Iterator<Map.Entry<Entity, Swap>> each = about.entrySet().iterator(); each.hasNext(); ) {
                Map.Entry<Entity, Swap> entry = each.next();
                Entity monster = entry.getKey();
                Swap swap = entry.getValue();
                if (swap.in || !suits(monster)) continue;
                DrawableSprite sprite = (DrawableSprite) monster.drawable;
                Made model = modelFor(sprite.atlas, monster.tex);
                if (model == null) continue;
                if (swap.mesh == null) swap.mesh = new MonsterMesh(model.name, model.texture);
                swap.mesh.meshFile = model.name;
                swap.mesh.textureFile = model.texture;
                swap.mesh.loadedMesh = model.mesh;
                swap.mesh.bbox = model.mesh.calculateBoundingBox();
                float pixel = sprite.atlas.scale * monster.scale / model.pixels;
                swap.mesh.looks = looks;
                swap.mesh.across = model.picture.size;
                swap.mesh.unit = Math.max(model.pixels / 16f, 1f);
                swap.mesh.perTile = model.pixels / swap.mesh.unit / sprite.atlas.scale;
                swap.mesh.line = 0.4f * swap.mesh.unit * pixel;
                // Past the steps its rounded body is made of, or they would be inked too.
                swap.mesh.behind = 0.5f * model.thickest * pixel + 0.02f;
                swap.tex = monster.tex;

                // Turned to the eye, as the picture stands, a little late; leaning the way it walks.
                float lookX = monster.x - camera.position.x, lookAlong = monster.y - camera.position.z;
                float length = (float) Math.sqrt(lookX * lookX + lookAlong * lookAlong);
                if (length < 0.0001f) continue;
                float rightX = -lookAlong / length, rightAlong = lookX / length;
                float facing = (float) Math.toDegrees(Math.atan2(-rightAlong, rightX));
                if (Float.isNaN(swap.heading)) swap.heading = facing;
                float behind = ((facing - swap.heading) % 360f + 540f) % 360f - 180f;
                swap.heading += behind * Math.min(1f, FOLLOW * passed);
                float sideways = monster.xa * rightX + monster.ya * rightAlong;
                float leanWanted = Math.max(-1f, Math.min(1f, sideways / 0.02f)) * LEAN;
                swap.lean += (leanWanted - swap.lean) * Math.min(1f, 4f * passed);

                swap.drawable = monster.drawable;
                monster.drawable = swap.mesh;
                swap.in = true;
                swap.mesh.update(monster);
                swap.mesh.drawOffset.set(sprite.drawOffset);
                // Each sways at its own pace and from its own place in the sway, so a group doesn't move as one.
                float sway = 0f;
                float step = withSteps && wobble > 0f ? stepAt(monster) : Float.NaN;
                if (!Float.isNaN(step)) {
                    // In time with its walk: leaning one way on one step, the other way on the next, and
                    // only while it walks.
                    float speed = (float) Math.sqrt(monster.xa * monster.xa + monster.ya * monster.ya);
                    float walkingNow = Math.min(1f, speed / 0.01f);
                    swap.walking += (walkingNow - swap.walking) * Math.min(1f, 5f * passed);
                    sway = wobble * swap.walking * (float) Math.sin(step * 6.2832f);
                    if (!steppingAnnounced) {
                        steppingAnnounced = true;
                        System.out.println("[Delver HD] solid monsters sway with their steps");
                    }
                } else if (wobble > 0f) {
                    float pace = SWAY * swaySpeed * (0.85f + 0.3f * swap.phase);
                    sway = wobble * (float) Math.sin(clock * pace + swap.phase * 6.2832f);
                }
                swap.mesh.rotZ = swap.heading + swap.lean + (rightAhead ? turn : -turn) + sway;
                swap.last = model;
                swap.lastTurn = swap.mesh.rotZ;
                swap.lastX = monster.x;
                swap.lastY = monster.y;
                swap.lastHeight = monster.z + sprite.drawOffset.z - sprite.atlas.y_offset;
                swap.lastPixel = pixel;
                swap.mesh.update();
            }
            if (!announced && !about.isEmpty()) {
                announced = true;
                System.out.println("[Delver HD] monsters are solid");
            }
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            System.out.println("[Delver HD] monsters stay flat: " + problem);
        }
    }

    private boolean steppingAnnounced, stepsUnknown;
    private java.lang.reflect.Field walkField, tickField, animTimeField, animSpeedField;

    /**
     * Where a monster is in its walk, in walk cycles (one cycle is a step with each foot), or NaN when it
     * can't be told. A monster with its own walk animation is read from that animation's clock; others
     * swap between their two walk pictures every 16 ticks of their own clock (Monster.tick), so a cycle
     * is 32 ticks.
     */
    private float stepAt(Entity entity) {
        if (stepsUnknown || !(entity instanceof Monster)) return Float.NaN;
        try {
            if (tickField == null) {
                tickField = Monster.class.getDeclaredField("tickcount");
                tickField.setAccessible(true);
                walkField = Monster.class.getDeclaredField("walkAnimation");
                walkField.setAccessible(true);
                Class<?> animation = walkField.getType();
                animTimeField = animation.getDeclaredField("time");
                animTimeField.setAccessible(true);
                animSpeedField = animation.getDeclaredField("speed");
                animSpeedField.setAccessible(true);
            }
            Object walk = walkField.get(entity);
            if (walk != null) {
                float speed = animSpeedField.getFloat(walk);
                if (speed > 0f) return animTimeField.getFloat(walk) / speed;
            }
            return tickField.getFloat(entity) / 32f;
        } catch (Throwable problem) {
            stepsUnknown = true;
            System.out.println("[Delver HD] solid monsters can't tell their steps, so they sway by the clock: " + problem);
            return Float.NaN;
        }
    }

    /** Called before the game runs again (and so before it can save): puts the pictures back. */
    void drawEnds() {
        for (Map.Entry<Entity, Swap> each : about.entrySet()) {
            Swap swap = each.getValue();
            if (!swap.in) continue;
            Entity monster = each.getKey();
            if (monster.drawable == swap.mesh) monster.drawable = swap.drawable;
            swap.in = false;
        }
    }

    /** A picture of a monster made solid and rounded, standing as the game stands the picture. */
    private Made modelFor(TextureAtlas atlas, int tex) {
        if (atlas.filename == null || atlas.filename.isEmpty()) return null;
        String key = atlas.name + "/" + tex;
        if (made.containsKey(key)) return made.get(key);
        Made model = null;
        Pixmap sheet = Art.loadPixmap(atlas.filename);
        try {
            Voxels.Picture picture = Voxels.read(sheet, atlas.columns, tex);
            if (picture != null) {
                int pixels = picture.size;
                // Thickness in pixels of a 32-pixel picture, scaled to the picture's own: 1.5 at the outline,
                // growing by 1 a pixel inward, to 5.5 in the middle; all times the chosen depth.
                float per = pixels / 32f * depthMade;
                float[] thick = Voxels.thickness(picture, 1.5f * per, 1f * per, 5);
                String textureName = "hd-monster/" + key;
                if (cardMade != FigureLooks.BARE) {
                    // On paper its body stands out of a thin sheet; on card it is printed, all one thickness.
                    boolean card = cardMade == FigureLooks.CARD;
                    Voxels.Picture figure = picture;
                    picture = Voxels.onPaper(figure, Math.max(pixels / 16f, 1f), card);
                    float[] body = thick;
                    thick = new float[picture.size * picture.size];
                    int room = (picture.size - pixels) / 2;
                    for (int i = 0; i < thick.length; i++) {
                        if (!picture.solid[i]) continue;
                        if (card) thick[i] = 2.2f * per;
                        else if (picture.paper[i]) thick[i] = 0.6f * pixels / 32f;
                        else thick[i] = body[(i / picture.size - room) * pixels + i % picture.size - room];
                    }
                    textureName += card ? "/card" : "/paper";
                }
                Voxels.ensureTextureWithSides(picture, textureName, 0.5f);
                // The game stands the middle of the picture's cell at the monster's height less the sheet's
                // offset; a model's origin is half a tile below the monster's height (as for items lying about).
                float unit = atlas.scale * picture.size / pixels;
                float middleUp = 0.5f - atlas.y_offset;
                Mesh mesh = Voxels.meshRounded(picture, unit, picture.size * 0.5f, picture.size * 0.5f + middleUp * picture.size / unit, thick);
                if (mesh != null) {
                    model = new Made();
                    model.mesh = mesh;
                    model.name = textureName;
                    model.texture = textureName;
                    model.picture = picture;
                    model.thick = thick;
                    model.pixels = pixels;
                    for (float each : thick) model.thickest = Math.max(model.thickest, each);
                    Voxels.remember(model.name, mesh);
                }
            }
        } finally {
            sheet.dispose();
        }
        made.put(key, model);
        return model;
    }
}
