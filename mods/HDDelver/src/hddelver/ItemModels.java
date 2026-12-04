package hddelver;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.Art;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.items.Gun;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Decoration;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.TextureAtlas;
import com.interrupt.dungeoneer.gfx.drawables.Drawable;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Items as small solid things: those lying about (turning slowly where they lie, as dropped things do in
 * Minecraft) and the one in the hand. Each is made from its own picture, every solid pixel a little
 * block, lit as the room is.
 *
 * Nothing of it is ever saved with a game: the game saves each thing's drawing with it, so the models
 * are only put in while a frame is being drawn (drawStarts) and the game's own are put back before the
 * game next runs (drawEnds), which is when it saves.
 */
final class ItemModels {
    /** How fast items lying about turn, in degrees a second. */
    private static final float TURN = 40f;

    private static final class Made {
        Mesh mesh;
        String name, texture;
        float sheetScale;
    }

    /** What an item had before its model was put in, to be put back. */
    private static final class Swap {
        DrawableMesh mesh;
        Made made;
        int tex;
        Drawable drawable;
        String meshFile, viewMeshFile, textureFile, lastMeshFile, lastTextureFile;
        /** Where the item was before it was drawn: the game moves a held one to where its model is drawn. */
        float x, y, z;
        boolean in, inHand;
    }

    private final Map<String, Made> made = new HashMap<String, Made>();
    private final Map<Item, Swap> lying = new java.util.HashMap<Item, Swap>();
    private Item heldItem;
    private Swap held;
    private HeldMesh heldMesh;
    private Level level;
    private int age;
    private boolean failed, announced;

    /** The store of textures and models the models were made in (see Voxels.storeGeneration). */
    private int storeSeen = -1;

    /** Called once a frame with the game's own drawings back in place: finds items lying about. */
    void tick(Level now, boolean lyingOn) {
        if (failed || now == null) return;
        try {
            // A new level, or the game has emptied its store of textures and models (as a level loads): begin again.
            int store = Voxels.storeGeneration();
            if (now != level || store != storeSeen) {
                storeSeen = store;
                level = now;
                made.clear();
                lying.clear();
                age = 0;
            }
            if (!lyingOn) {
                lying.clear();
                return;
            }
            if (age-- <= 0) {
                age = 30;
                stillAbout.clear();
                take(now.entities);
                take(now.non_collidable_entities);
                take(now.static_entities);
                // Picked up (or otherwise gone from the level) but still "active": no longer lying about.
                lying.keySet().retainAll(stillAbout);
            }
        } catch (Throwable problem) {
            failed = true;
            System.out.println("[Delver HD] items stay flat: " + problem);
        }
    }

    private final java.util.Set<Item> stillAbout = java.util.Collections.newSetFromMap(new java.util.HashMap<Item, Boolean>());

    private void take(Array<Entity> list) {
        if (list == null) return;
        for (int i = 0; i < list.size; i++) {
            Entity entity = list.get(i);
            if (entity instanceof Item) stillAbout.add((Item) entity);
            if (!(entity instanceof Item) || lying.containsKey(entity)) continue;
            // Arrows and thrown things point the way they fly: ProjectileModels makes those.
            if (entity instanceof com.interrupt.dungeoneer.entities.projectiles.Missile) continue;
            Item item = (Item) entity;
            repair(item);
            if (!item.isActive || hasOwnModel(item)) continue;
            Made model = modelFor(item.getTextureAtlas(), item.tex, false, false);
            if (model == null) continue;
            Swap swap = new Swap();
            swap.made = model;
            swap.tex = item.tex;
            swap.mesh = new ItemMesh(model.name, model.texture);
            swap.mesh.loadedMesh = model.mesh;
            swap.mesh.bbox = model.mesh.calculateBoundingBox();
            lying.put(item, swap);
        }
    }

    /** Should a save ever have caught an item with its model in, it is given its own drawing back. */
    private static void repair(Item item) {
        // Here only when the mod's drawings are out: a model of ours on it is one left over (or loaded).
        boolean ours = item.drawable instanceof ItemMesh;
        if (item.meshFile != null && item.meshFile.startsWith("hd-item/")) {
            item.meshFile = null;
            ours = true;
        }
        if (item.viewMeshFile != null && item.viewMeshFile.startsWith("hd-item/")) {
            item.viewMeshFile = null;
            ours = true;
        }
        if (item.textureFile != null && item.textureFile.startsWith("hd-item/")) {
            item.textureFile = "";
            ours = true;
        }
        if (ours) {
            item.lastMeshFile = null;
            item.lastTextureFile = null;
            item.drawable = null;
            item.updateDrawable();
        }
    }

    /** Items the game, or a mod, already gives a model of their own are left to it. */
    private static boolean hasOwnModel(Item item) {
        return (item.meshFile != null && !item.meshFile.isEmpty()) || (item.viewMeshFile != null && !item.viewMeshFile.isEmpty());
    }

    /** Called as a frame starts to be drawn: puts the models in. */
    void drawStarts(boolean lyingOn, boolean heldOn, float time) {
        if (failed) return;
        // The game may have emptied its store of models since tick (a level loading in this frame): what was
        // made is freed, so nothing goes in until tick has begun again.
        if (Voxels.storeGeneration() != storeSeen) {
            lying.clear();
            return;
        }
        try {
            if (lyingOn) {
                for (Iterator<Map.Entry<Item, Swap>> each = lying.entrySet().iterator(); each.hasNext(); ) {
                    Map.Entry<Item, Swap> entry = each.next();
                    Item item = entry.getKey();
                    Swap swap = entry.getValue();
                    if (!item.isActive || item.tex != swap.tex || hasOwnModel(item) || carried(item)) {
                        each.remove();   // gone, picked up, or changed: found again if it is still about
                        continue;
                    }
                    putIn(item, swap, false);
                    // Turning slowly where it lies, each at its own angle.
                    swap.mesh.rotZ = (time * TURN + (item.x * 37f + item.y * 91f)) % 360f;
                    swap.mesh.update(item);
                }
            }
            if (heldOn) holdIn();
            if (!announced && (!lying.isEmpty() || held != null)) {
                announced = true;
                System.out.println("[Delver HD] items are solid");
            }
        } catch (Throwable problem) {
            failed = true;
            drawEnds();
            System.out.println("[Delver HD] items stay flat: " + problem);
        }
    }

    /**
     * Whether the player has the item: held or in the inventory. A thing picked up stays "active", and the
     * game draws the one in the hand as a model whenever its drawing is one: lying about, it is not.
     */
    private static boolean carried(Item item) {
        Player player = Game.instance != null ? Game.instance.player : null;
        if (player == null) return false;
        if (player.GetHeldItem() == item) return true;
        return player.inventory != null && player.inventory.contains(item, true);
    }

    /** The item in the hand, if any, posed as the game poses its picture. */
    private void holdIn() {
        Player player = Game.instance != null ? Game.instance.player : null;
        Item item = player != null ? player.GetHeldItem() : null;
        if (item == null || (held != null && held.in)) return;
        repair(item);
        if (hasOwnModel(item)) return;
        int frame = player.handAnimation != null ? player.handAnimation.getTexOffset() : 0;
        Made model = modelFor(item.getTextureAtlas(), item.getHeldTex() + frame, true, item instanceof Gun);
        if (model == null) return;
        if (heldMesh == null) heldMesh = new HeldMesh(model.name, model.texture);
        heldMesh.meshFile = model.name;
        heldMesh.textureFile = model.texture;
        heldMesh.loadedMesh = model.mesh;
        heldMesh.bbox = model.mesh.calculateBoundingBox();
        heldMesh.turn = item instanceof Decoration ? 150f : 100f;
        heldMesh.size = 0.5f * model.sheetScale;   // the picture's size in the hand: half its sheet's
        Swap swap = new Swap();
        swap.mesh = heldMesh;
        swap.made = model;
        putIn(item, swap, true);
        heldItem = item;
        held = swap;
    }

    /** For the dev tools: held guns are made again, with a new length and way back. */
    void reshapeGuns(float length, float back) {
        GUN_LENGTH = length;
        GUN_BACK = back;
        for (Iterator<String> each = made.keySet().iterator(); each.hasNext(); ) if (each.next().endsWith("/gun")) each.remove();
    }

    /** For the dev tools: what the hand holds and what holdIn would make of it. */
    String describeHand(boolean heldOn) {
        Player player = Game.instance != null ? Game.instance.player : null;
        Item item = player != null ? player.GetHeldItem() : null;
        if (item == null) return "{\"held\":null}";
        TextureAtlas atlas = item.getTextureAtlas();
        int frame = player.handAnimation != null ? player.handAnimation.getTexOffset() : 0;
        Made model = hasOwnModel(item) ? null : modelFor(atlas, item.getHeldTex() + frame, true, item instanceof Gun);
        return "{\"held\":" + DevTools.quote(item.name) + ",\"class\":" + DevTools.quote(item.getClass().getName())
                + ",\"heldOn\":" + heldOn + ",\"failed\":" + failed
                + ",\"atlas\":" + DevTools.quote(atlas == null ? "none" : atlas.name + " " + atlas.filename + " cols " + atlas.columns)
                + ",\"heldTex\":" + item.getHeldTex() + ",\"frame\":" + frame
                + ",\"ownModel\":" + hasOwnModel(item) + ",\"meshFile\":" + DevTools.quote(String.valueOf(item.meshFile))
                + ",\"viewMeshFile\":" + DevTools.quote(String.valueOf(item.viewMeshFile))
                + ",\"drawable\":" + DevTools.quote(item.drawable == null ? "none" : item.drawable.getClass().getName())
                + ",\"model\":" + (model != null) + ",\"heldNow\":" + (held != null && held.in) + ",\"gunLength\":" + GUN_LENGTH + "}";
    }

    /** Puts a model in, keeping what is to be put back. */
    private static void putIn(Item item, Swap swap, boolean inHand) {
        if (swap.in) return;   // in already: what it keeps to put back would be our own model
        swap.drawable = item.drawable;
        swap.meshFile = item.meshFile;
        swap.viewMeshFile = item.viewMeshFile;
        swap.textureFile = item.textureFile;
        swap.lastMeshFile = item.lastMeshFile;
        swap.lastTextureFile = item.lastTextureFile;
        // Drawing a held model, the game moves the item to where the model is drawn, by the eye: where it was
        // is kept, to tell in putBack whether the game drew it this frame.
        swap.x = item.x;
        swap.y = item.y;
        swap.z = item.z;
        // The game redraws an item from these each frame: with them pointing at the model, it keeps it.
        if (inHand) item.viewMeshFile = swap.made.name;
        else item.meshFile = swap.made.name;
        item.textureFile = swap.made.texture;
        item.lastMeshFile = swap.made.name;
        item.lastTextureFile = swap.made.texture;
        item.drawable = swap.mesh;
        swap.inHand = inHand;
        swap.in = true;
    }

    private static void putBack(Item item, Swap swap) {
        if (!swap.in) return;
        item.drawable = swap.drawable;
        item.meshFile = swap.meshFile;
        item.viewMeshFile = swap.viewMeshFile;
        item.textureFile = swap.textureFile;
        item.lastMeshFile = swap.lastMeshFile;
        item.lastTextureFile = swap.lastTextureFile;
        if (swap.inHand && (item.x != swap.x || item.y != swap.y || item.z != swap.z)) {
            // The game has moved it to where it drew the model. Drawing its flat picture it leaves the item
            // by the hand too, a little higher and carried along with the player, and that is where a wand
            // casts from and a gun fires from. It is left there, as the game would have: put back where it
            // was before the frame, an item that was never drawn flat would still be where it was picked up
            // (or at the corner of the map, if the player began with it) and cast from there.
            com.interrupt.dungeoneer.entities.Player player = com.interrupt.dungeoneer.game.Game.instance != null
                    ? com.interrupt.dungeoneer.game.Game.instance.player : null;
            item.z += item.yOffset - 0.15f;
            if (player != null) {
                item.x += player.xa;
                item.y += player.ya;
                item.z += player.za;
            }
        }
        swap.in = false;
    }

    /** Called before the game runs again (and so before it can save): puts its own drawings back. */
    void drawEnds() {
        HeldMesh.putLightsBack();
        for (Map.Entry<Item, Swap> each : lying.entrySet()) putBack(each.getKey(), each.getValue());
        if (heldItem != null && held != null) putBack(heldItem, held);
        heldItem = null;
        held = null;
    }

    /**
     * A picture made solid: for an item lying about, standing on the foot of its picture as the game
     * stands the picture; for one in the hand, round the middle of its picture as the game holds it.
     */
    /** How far a held gun's top runs back, in parts of its picture's size, and which way back is. */
    static float GUN_LENGTH = 0.12f, GUN_BACK = -1f;   // longer reads as a dark wedge round the gun

    private Made modelFor(TextureAtlas atlas, int tex, boolean inHand, boolean gun) {
        if (atlas == null || atlas.filename == null || atlas.filename.isEmpty()) return null;
        String key = atlas.name + "/" + tex + (inHand ? "/hand" : "") + (gun ? "/gun" : "");
        if (made.containsKey(key)) return made.get(key);
        Made model = null;
        Pixmap sheet = Art.loadPixmap(atlas.filename);
        try {
            Voxels.Picture picture = Voxels.read(sheet, atlas.columns, tex);
            if (picture != null) {
                String textureName = "hd-item/" + atlas.name + "/" + tex;
                Voxels.ensureTexture(picture, textureName);
                Mesh mesh;
                if (inHand && gun) {
                    // First-person gun art is drawn from behind: it runs away from the eye (see meshReceding).
                    mesh = Voxels.meshReceding(picture, 1f, picture.size * 0.5f, picture.size * 0.5f, 2f, picture.size * GUN_LENGTH, GUN_BACK);
                } else if (inHand) {
                    mesh = Voxels.mesh(picture, 1f, picture.size * 0.5f, picture.size * 0.5f, 1f);
                } else {
                    // The game draws the picture with the middle of its cell at the item's height less the
                    // sheet's offset; the model's own origin is half a tile below the item's height.
                    float unit = atlas.scale;
                    float middleUp = 0.5f - atlas.y_offset;
                    mesh = Voxels.mesh(picture, unit, picture.size * 0.5f, picture.size * 0.5f + middleUp * picture.size / unit, 1f);
                }
                if (mesh != null) {
                    model = new Made();
                    model.mesh = mesh;
                    model.name = "hd-item/" + key;
                    model.texture = textureName;
                    model.sheetScale = atlas.scale;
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
