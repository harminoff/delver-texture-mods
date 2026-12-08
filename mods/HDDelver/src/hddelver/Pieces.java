package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Particle;
import com.interrupt.dungeoneer.game.CachePools;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.Drawable;
import com.interrupt.dungeoneer.gfx.drawables.DrawableSprite;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * What flies off broken things, no longer flat; and monsters that only vanished, bursting.
 *
 * The game throws out bits when a barrel, a crate or a pot breaks, when an arrow snaps or a door is broken
 * down: small pictures turned to the eye, spinning as they fly. Here each is made solid from its own picture,
 * every pixel a little block: it tumbles end over end while it flies and flops flat where it lands. They are
 * the game's own bits still (it moves them, bounces them and takes them away); only how each is drawn
 * changes, and only while a frame is drawn, so nothing of it is ever saved. The plain pale ones thrown up where
 * a sword or an arrow strikes take the colours of what was struck (see BitColours).
 *
 * A monster the game gives a death (most of them) falls as the game shows it. One with none just vanishes
 * where it stood, as does one hit so hard that the game leaves no body. Such a monster bursts: its picture
 * as it was at that moment comes apart into a few solid chunks that fly out from where each was, fall,
 * and lie a while. One made of light (a ghost) leaves no chunks: it goes up in a drift of glowing motes.
 * The chunks and motes are the game's own particles, so the game moves them and a save holds nothing new.
 */
final class Pieces {
    /** How thick a broken-off bit is, in pixels of its picture. */
    private static final float DEEP = 2f;
    /** A monster's picture is cut into no more than this many chunks a side. */
    private static final int CUTS = 5;
    /** The game's own small bits (its particle sheet), one of which a chunk is to the game. */
    private static final int PLAIN_FIRST = 45, PLAIN_COUNT = 3;

    private static final class Made {
        Mesh mesh;
        String name, texture;
        /** Half its longest side and half its thickness, in tiles at a scale of one. */
        float halfLong, halfThick;
    }

    private static final class Swap {
        PieceMesh mesh;
        Made made;
        int tex;
        Drawable drawable;
        boolean in;
        /** How it is turned: round the upright, tipped over (90 lies flat), and how far it has come to rest. */
        float heading, tilt, rest, turn;
        float lastLife, lift;
    }

    /** A chunk of a monster: the model for the particle that carries it, and how it faced at first. */
    private static final class Chunk {
        Made made;
        float heading, lastLife;
    }

    private final Map<String, Made> made = new HashMap<String, Made>();
    /** A monster's picture cut up: its chunks, and where the middle of each was (pixels from the crop's middle). */
    private final Map<String, Made[]> cut = new HashMap<String, Made[]>();
    private final Map<String, float[]> cutAt = new HashMap<String, float[]>();
    private final Map<Particle, Swap> pieces = new IdentityHashMap<Particle, Swap>();
    private final Map<Particle, Chunk> chunks = new IdentityHashMap<Particle, Chunk>();
    private final Map<Particle, Boolean> about = new IdentityHashMap<Particle, Boolean>();
    /** The monsters alive when last looked at. */
    private final Map<Monster, Boolean> alive = new IdentityHashMap<Monster, Boolean>();
    private final Array<Monster> seen = new Array<Monster>();
    private Level level;
    private int storeSeen = -1;
    private boolean failed, burstFailed, announced, burstAnnounced;
    /** Monsters another part of the mod bursts (solid ones into their blocks): left to it. */
    java.util.function.Predicate<Monster> leaveTo;
    private final BitColours colours;
    private static java.lang.reflect.Field dieAnimation;
    private static boolean dieUnreadable;

    Pieces(Surfaces surfaces) {
        colours = new BitColours(surfaces);
    }

    /** Called once a frame with the game's own drawings back in place. */
    void tick(Level now, boolean on, boolean bursts) {
        if (now == null) return;
        int store = Voxels.storeGeneration();
        if (now != level || store != storeSeen) {
            storeSeen = store;
            level = now;
            made.clear();
            cut.clear();
            cutAt.clear();
            pieces.clear();
            chunks.clear();
            alive.clear();
            colours.forget();
            // Nothing bursts for what died before this level was seen.
            watch(now, false);
            return;
        }
        if (!on || failed) pieces.clear();
        else colours.look(now);
        watch(now, bursts && !burstFailed);
    }

    /** Notes the monsters alive, and bursts those that have died since last time and leave nothing behind. */
    private void watch(Level now, boolean bursts) {
        try {
            seen.clear();
            Array<Entity> list = now.entities;
            for (int i = 0; list != null && i < list.size; i++) {
                Entity entity = list.get(i);
                if (entity instanceof Monster && entity.isActive) seen.add((Monster) entity);
            }
            if (bursts) {
                for (Monster monster : alive.keySet()) {
                    if (monster.isActive || monster.hp > 0) continue;
                    if (monster.hp >= -500 && hasDeath(monster)) continue;
                    if (leaveTo != null && leaveTo.test(monster)) continue;   // it bursts into its blocks instead
                    burst(now, monster);
                }
            }
            alive.clear();
            for (int i = 0; i < seen.size; i++) alive.put(seen.get(i), Boolean.TRUE);
        } catch (Throwable problem) {
            burstFailed = true;
            alive.clear();
            System.out.println("[Delver HD] monsters that vanish do not burst: " + problem);
        }
    }

    /** Whether the game shows this monster dying (and leaves its body). */
    private static boolean hasDeath(Monster monster) {
        if (dieUnreadable) return true;
        try {
            if (dieAnimation == null) {
                dieAnimation = Monster.class.getDeclaredField("dieAnimation");
                dieAnimation.setAccessible(true);
            }
            return dieAnimation.get(monster) != null;
        } catch (Throwable unreadable) {
            dieUnreadable = true;
            return true;
        }
    }

    private static boolean ofLight(Monster monster) {
        return monster.blendMode == Entity.BlendMode.ADD || "fog".equals(monster.shader);
    }

    static TextureAtlas atlasOf(Entity entity) {
        if (entity.drawable instanceof DrawableSprite && ((DrawableSprite) entity.drawable).atlas != null) return ((DrawableSprite) entity.drawable).atlas;
        TextureAtlas atlas = entity.spriteAtlas != null ? TextureAtlas.getCachedRegion(entity.spriteAtlas) : null;
        if (atlas == null && entity.artType != null) atlas = TextureAtlas.getCachedRegion(entity.artType.toString());
        return atlas;
    }

    private void burst(Level now, Monster monster) {
        if (ofLight(monster)) {
            wisps(now, monster);
        } else {
            chunks(now, monster);
        }
        if (!burstAnnounced) {
            burstAnnounced = true;
            System.out.println("[Delver HD] monsters that vanish burst");
        }
    }

    /** A drift of glowing motes where a monster of light stood: rising, wandering and going out. */
    private void wisps(Level now, Monster monster) {
        Color colour = new Color(0.7f, 0.8f, 1f, 1f);
        Array<Entity> attached = monster.getAttached();
        for (int i = 0; attached != null && i < attached.size; i++) {
            if (attached.get(i) instanceof com.interrupt.dungeoneer.entities.DynamicLight) {
                Vector3 light = ((com.interrupt.dungeoneer.entities.DynamicLight) attached.get(i)).lightColor;
                float most = Math.max(Math.max(light.x, light.y), Math.max(light.z, 0.01f));
                colour.set(light.x / most, light.y / most, light.z / most, 1f);
            }
        }
        java.util.Random dice = Game.rand;
        float wide = Math.max(monster.collision.x, 0.2f), tall = Math.max(monster.collision.z, 0.5f);
        for (int i = 0; i < 20; i++) {
            float angle = dice.nextFloat() * 6.2832f, out = dice.nextFloat();
            Particle p = CachePools.getParticle(
                    monster.x + (float) Math.cos(angle) * wide * out,
                    monster.y + (float) Math.sin(angle) * wide * out,
                    monster.z + monster.yOffset - 0.4f + tall * dice.nextFloat(),
                    (float) Math.cos(angle) * 0.0015f * out, (float) Math.sin(angle) * 0.0015f * out, 0.002f + dice.nextFloat() * 0.004f,
                    50f + dice.nextInt(90), 1f, 0f, 0, colour, true);
            p.floating = true;
            p.checkCollision = false;
            p.turbulenceAmount = 0.02f;
            p.turbulenceMoveModifier = 0.006f;
            now.SpawnNonCollidingEntity(p);
        }
    }

    /** The monster's picture as it was, in chunks: each flies out from where it was in the picture. */
    private void chunks(Level now, Monster monster) {
        TextureAtlas atlas = atlasOf(monster);
        if (atlas == null || GameManager.renderer == null || GameManager.renderer.camera == null) return;
        String key = atlas.name + "/" + monster.tex;
        Made[] parts = cutUp(atlas, monster.tex, key);
        if (parts == null) return;
        float[] at = cutAt.get(key);
        // The picture stands turned to the eye: across it is the eye's right.
        Vector3 looks = GameManager.renderer.camera.direction;
        float rightX = -looks.z, rightAlong = looks.x;
        float length = (float) Math.sqrt(rightX * rightX + rightAlong * rightAlong);
        if (length < 0.0001f) return;
        rightX /= length;
        rightAlong /= length;
        float heading = (float) Math.toDegrees(Math.atan2(-rightAlong, rightX));
        float size = at[0], unit = atlas.scale * monster.scale;
        // The middle of the picture's crop is at the monster, a little above the middle of its height.
        float middleUp = monster.z + monster.yOffset - atlas.y_offset - at[1] * unit;
        java.util.Random dice = Game.rand;
        for (int i = 0; i < parts.length; i++) {
            float across = at[2 + i * 2] / size * unit, up = at[3 + i * 2] / size * unit;
            Particle p = CachePools.getParticle(
                    monster.x + rightX * across, monster.y + rightAlong * across, middleUp + up + 0.5f,
                    rightX * across * 0.03f + (dice.nextFloat() - 0.5f) * 0.014f + monster.xa * 0.25f,
                    rightAlong * across * 0.03f + (dice.nextFloat() - 0.5f) * 0.014f + monster.ya * 0.25f,
                    up * 0.02f + 0.006f + dice.nextFloat() * 0.012f,
                    420f + dice.nextInt(360), 1f, 0f, PLAIN_FIRST + dice.nextInt(PLAIN_COUNT), Color.WHITE, false);
            p.scale = monster.scale;
            p.movementRotateAmount = (dice.nextFloat() - 0.5f) * 5f;
            if (p.movementRotateAmount == 0f) p.movementRotateAmount = 1f;
            p.mass = 0.1f;
            now.SpawnNonCollidingEntity(p);
            Chunk chunk = new Chunk();
            chunk.made = parts[i];
            chunk.heading = heading;
            chunk.lastLife = p.lifetime;
            chunks.put(p, chunk);
        }
    }

    /** A cell of a sheet cut into chunks: null if it cannot be. */
    private Made[] cutUp(TextureAtlas atlas, int tex, String key) {
        if (cut.containsKey(key)) return cut.get(key);
        Made[] parts = null;
        if (atlas.filename != null && !atlas.filename.isEmpty()) {
            Pixmap sheet = Art.loadPixmap(atlas.filename);
            try {
                Voxels.Picture picture = Voxels.read(sheet, atlas.columns, tex);
                if (picture != null) {
                    int size = picture.size;
                    int[] box = bounds(picture);
                    int side = Math.max(1, (int) Math.ceil(Math.max(box[2] - box[0], box[3] - box[1]) / (float) CUTS));
                    float middleX = (box[0] + box[2]) * 0.5f, middleY = (box[1] + box[3]) * 0.5f;
                    String textureName = "hd-item/piece/" + key;
                    Voxels.ensureTexture(picture, textureName);
                    java.util.List<Made> found = new java.util.ArrayList<Made>();
                    com.badlogic.gdx.utils.FloatArray where = new com.badlogic.gdx.utils.FloatArray();
                    // The crop's middle row, as the game places it: so far below the middle of the cell, in cells.
                    where.add(size);
                    where.add((Voxels.cropMiddleRow(atlas, tex, size) - size * 0.5f) / size);
                    for (int by = box[1]; by < box[3]; by += side) {
                        for (int bx = box[0]; bx < box[2]; bx += side) {
                            Voxels.Picture part = new Voxels.Picture();
                            part.size = size;
                            part.rgba = picture.rgba;
                            part.glow = picture.glow;
                            part.solid = new boolean[size * size];
                            int filled = 0;
                            for (int y = by; y < Math.min(by + side, box[3]); y++) {
                                for (int x = bx; x < Math.min(bx + side, box[2]); x++) {
                                    if (!picture.solid[y * size + x]) continue;
                                    part.solid[y * size + x] = true;
                                    filled++;
                                }
                            }
                            if (filled * 4 < side * side) continue;
                            float partX = bx + side * 0.5f, partY = by + side * 0.5f;
                            Mesh mesh = Voxels.mesh(part, atlas.scale, partX, partY, side * 0.5f);
                            if (mesh == null) continue;
                            Made model = new Made();
                            model.mesh = mesh;
                            model.name = "hd-item/piece/" + key + "/" + found.size();
                            model.texture = textureName;
                            model.halfLong = side * 0.5f / size * atlas.scale;
                            model.halfThick = side * 0.25f / size * atlas.scale;
                            Voxels.remember(model.name, mesh);
                            found.add(model);
                            where.add(partX - middleX);
                            where.add(middleY - partY);
                        }
                    }
                    if (!found.isEmpty()) {
                        parts = found.toArray(new Made[0]);
                        cutAt.put(key, where.toArray());
                    }
                }
            } finally {
                sheet.dispose();
            }
        }
        cut.put(key, parts);
        return parts;
    }

    /** The solid part of a picture: left, top, and one past its right and bottom. */
    private static int[] bounds(Voxels.Picture picture) {
        int size = picture.size, left = size, top = size, right = 0, bottom = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (!picture.solid[y * size + x]) continue;
                left = Math.min(left, x);
                top = Math.min(top, y);
                right = Math.max(right, x + 1);
                bottom = Math.max(bottom, y + 1);
            }
        }
        return new int[] {left, top, right, bottom};
    }

    /** Whether a thing is one of the game's bits that fall and lie about. Those that tumble (splinters, shards, halves of an arrow) are made solid. */
    private static boolean falls(Particle p) {
        if (!p.isActive || p.hidden || p.fullbrite || p.floating || !p.checkCollision || p.scale <= 0f) return false;
        if (p.blendMode != Entity.BlendMode.OPAQUE) return false;
        return p.shader == null || p.shader.isEmpty();
    }

    /** Whether a bit has only just been thrown up (its life is counted in sixtieths of a second). */
    private static boolean fresh(Particle p) {
        return !p.initialized || p.starttime - p.lifetime < 10f;
    }

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (!(entity instanceof Particle)) continue;
            Particle p = (Particle) entity;
            Swap swap = pieces.get(p);
            // A model of ours on it that is not in: one a save caught. It is given its own picture back.
            if (p.drawable instanceof PieceMesh && (swap == null || !swap.in)) repair(p);
            if (!falls(p)) continue;
            int colour = 0;
            if (p.movementRotateAmount == 0f && (swap == null || p.lifetime > swap.lastLife + 0.5f)) {
                // Blood and the like, left flat, but for what is struck off a door or a thing that breaks.
                if (!BitColours.plain(p) || !fresh(p)) continue;
                colour = colours.of(level, p);
                if (colour == 0) continue;
            }
            about.put(p, Boolean.TRUE);
            Chunk chunk = chunks.get(p);
            // The game keeps its particles and uses them again: one that has more life left than it had is another.
            if (chunk != null && p.lifetime > chunk.lastLife + 0.5f) {
                chunks.remove(p);
                chunk = null;
            }
            if (chunk != null) chunk.lastLife = p.lifetime;
            if (swap != null && (p.lifetime > swap.lastLife + 0.5f || (chunk != null ? swap.made != chunk.made : swap.tex != p.tex))) {
                pieces.remove(p);
                swap = null;
            }
            if (swap != null) {
                swap.lastLife = p.lifetime;
                continue;
            }
            if (!(p.drawable instanceof DrawableSprite)) continue;
            Made model;
            if (chunk != null) {
                model = chunk.made;
            } else if (BitColours.plain(p)) {
                if (colour == 0 && fresh(p)) colour = colours.of(level, p);
                if (colour == 0) colour = com.badlogic.gdx.graphics.Color.rgba8888(p.color);
                model = plainBit(atlasOf(p), colour);
            } else {
                model = modelFor(atlasOf(p), p.tex);
            }
            if (model == null) continue;
            swap = new Swap();
            swap.made = model;
            swap.tex = p.tex;
            swap.mesh = new PieceMesh(model.name, model.texture);
            swap.mesh.loadedMesh = model.mesh;
            swap.mesh.bbox = model.mesh.calculateBoundingBox();
            swap.lastLife = p.lifetime;
            int own = System.identityHashCode(p);
            swap.turn = (own & 1) == 0 ? 1f : -1f;
            // Bits that land in a heap lie at heights a hair apart, so that their faces do not flicker through each other.
            swap.lift = 0.004f + ((own >>> 8) & 7) * 0.0025f;
            if (chunk != null) {
                swap.heading = chunk.heading;
            } else {
                swap.heading = (own >>> 4) % 360;
                // Seen first where it lies (a level come back to): flat already.
                if (p.isOnFloor || p.physicsSleeping) {
                    swap.tilt = (own & 2) == 0 ? 90f : 270f;
                    swap.rest = 1f;
                } else {
                    swap.tilt = (own >>> 12) % 360;
                }
            }
            pieces.put(p, swap);
        }
    }

    private static void repair(Particle p) {
        p.drawable = new DrawableSprite(p.tex, p.artType, false);
        p.drawable.refresh();
        p.updateDrawable();
    }

    /** Called as a frame starts to be drawn: finds the bits (those thrown out since the game last ran too) and puts their models in. */
    void drawStarts(boolean on) {
        if (failed || !on || level == null) return;
        if (Voxels.storeGeneration() != storeSeen) return;
        try {
            about.clear();
            take(level.non_collidable_entities);
            take(level.entities);
            pieces.keySet().retainAll(about.keySet());
            chunks.keySet().retainAll(about.keySet());
            float passed = Math.min(Gdx.graphics.getDeltaTime(), 0.05f);
            for (Iterator<Map.Entry<Particle, Swap>> each = pieces.entrySet().iterator(); each.hasNext(); ) {
                Map.Entry<Particle, Swap> entry = each.next();
                Particle p = entry.getKey();
                Swap swap = entry.getValue();
                if (!swap.in && !(p.drawable instanceof DrawableSprite)) {
                    each.remove();
                    continue;
                }
                boolean down = p.isOnFloor || p.physicsSleeping;
                if (down) {
                    // It flops flat, on whichever side is nearer, and settles onto the floor.
                    swap.rest = Math.min(1f, swap.rest + passed * 6f);
                    float flat = Math.round((swap.tilt - 90f) / 180f) * 180f + 90f;
                    float step = 720f * passed;
                    swap.tilt += Math.max(-step, Math.min(step, flat - swap.tilt));
                } else {
                    swap.rest = Math.max(0f, swap.rest - passed * 6f);
                    float speed = (float) Math.sqrt(p.xa * p.xa + p.ya * p.ya + p.za * p.za);
                    swap.tilt += swap.turn * (90f + Math.min(speed, 0.2f) * 9000f) * passed;
                }
                putIn(p, swap);
                swap.mesh.update(p);
                swap.mesh.rotZ = swap.heading;
                swap.mesh.rotX = swap.tilt;
                swap.mesh.rotY = p.roll;
                // The game keeps a bit half a tile above what it rests on (as it does all things): the model's
                // middle is as far above that as keeps it clear while it tumbles, and half its thickness once
                // flat. A fast bit is stopped by the game some way into the floor, where its flat picture
                // still shows: the model is held up at the floor there.
                float clear = swap.made.halfLong * 0.7f * (1f - swap.rest) + swap.made.halfThick * swap.rest;
                float sunk = Math.max(0f, level.maxFloorHeight(p.x, p.y, p.z, 0f) - (p.z - 0.5f));
                swap.mesh.drawOffset.set(0f, 0f, sunk + clear * p.scale + swap.lift);
                swap.mesh.update();
            }
            if (!announced && !pieces.isEmpty()) {
                announced = true;
                System.out.println("[Delver HD] broken bits are solid");
            }
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            pieces.clear();
            System.out.println("[Delver HD] broken bits stay flat: " + problem);
        }
    }

    private static void putIn(Particle p, Swap swap) {
        if (swap.in) return;   // in already: what it keeps to put back would be our own model
        swap.drawable = p.drawable;
        p.drawable = swap.mesh;
        swap.in = true;
    }

    /** Called before the game runs again (and so before it can save): puts its own pictures back. */
    void drawEnds() {
        for (Map.Entry<Particle, Swap> each : pieces.entrySet()) {
            Swap swap = each.getValue();
            if (!swap.in) continue;
            each.getKey().drawable = swap.drawable;
            swap.in = false;
        }
    }

    /** A bit of the game's own made solid: its picture, as thick as a couple of its pixels, turning about its middle. */
    private Made modelFor(TextureAtlas atlas, int tex) {
        if (atlas == null || atlas.filename == null || atlas.filename.isEmpty()) return null;
        String key = atlas.name + "/" + tex;
        if (made.containsKey(key)) return made.get(key);
        Made model = null;
        Pixmap sheet = Art.loadPixmap(atlas.filename);
        try {
            Voxels.Picture picture = Voxels.read(sheet, atlas.columns, tex);
            if (picture != null) {
                int[] box = bounds(picture);
                String textureName = "hd-item/bit/" + key;
                Voxels.ensureTexture(picture, textureName);
                Mesh mesh = Voxels.mesh(picture, atlas.scale, (box[0] + box[2]) * 0.5f, (box[1] + box[3]) * 0.5f, DEEP);
                if (mesh != null) {
                    model = new Made();
                    model.mesh = mesh;
                    model.name = "hd-item/bit/" + key;
                    model.texture = textureName;
                    model.halfLong = Math.max(box[2] - box[0], box[3] - box[1]) * 0.5f / picture.size * atlas.scale;
                    model.halfThick = DEEP * 0.5f / picture.size * atlas.scale;
                    Voxels.remember(model.name, mesh);
                }
            }
        } finally {
            sheet.dispose();
        }
        made.put(key, model);
        return model;
    }

    /** The game's plain bit, a block, in a colour (near enough: 32 steps of each of red, green and blue). */
    private Made plainBit(TextureAtlas atlas, int rgba) {
        int near = rgba & 0xf8f8f800 | 0x040404ff;
        String texture = "hd-item/bit/plain/" + Integer.toHexString(near);
        if (made.containsKey(texture)) return made.get(texture);
        Made white = modelFor(atlas, 0), model = null;
        if (white != null) {
            Voxels.Picture picture = new Voxels.Picture();
            picture.size = 4;
            picture.solid = new boolean[16];
            picture.rgba = new int[16];
            java.util.Arrays.fill(picture.solid, true);
            java.util.Arrays.fill(picture.rgba, near);
            Voxels.ensureTexture(picture, texture);
            model = new Made();
            model.mesh = white.mesh;
            model.name = white.name;
            model.texture = texture;
            model.halfLong = white.halfLong;
            model.halfThick = white.halfThick;
        }
        made.put(texture, model);
        return model;
    }

    /** For the dev tools: how many bits have a model, how many of them are a monster's chunks, and the plain bits' colours with what each came off. */
    String report() {
        StringBuilder plain = new StringBuilder();
        for (Map.Entry<Particle, Swap> each : pieces.entrySet()) {
            String texture = each.getValue().made.texture;
            if (!texture.startsWith("hd-item/bit/plain/")) continue;
            plain.append(plain.length() > 0 ? "," : "").append(DevTools.quote(texture.substring(18, texture.length() - 2) + (each.getKey().movementRotateAmount == 0f ? " off a thing" : "")));
        }
        return "{\"pieces\":" + pieces.size() + ",\"chunks\":" + chunks.size() + ",\"watched\":" + alive.size() + ",\"failed\":" + (failed || burstFailed)
                + ",\"plain\":[" + plain + "],\"lastStruck\":" + DevTools.quote(colours.last) + "}";
    }
}
