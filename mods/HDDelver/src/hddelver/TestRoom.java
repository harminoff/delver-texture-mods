package hddelver;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Light;
import com.interrupt.dungeoneer.entities.Sprite;
import com.interrupt.dungeoneer.entities.Torch;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.screens.BaseScreen;
import com.interrupt.dungeoneer.tiles.Tile;

import java.lang.reflect.Field;

/**
 * A room for checking the mod's effects without playing. It is never part of a game: it is only made
 * when HDDELVER_ROOM is set as the game starts, and then it replaces the scene behind the menus.
 *
 *   HDDELVER_ROOM=1                 make the room
 *   HDDELVER_VIEW=name              where to look from: hall (default), torch, pool, pillar, ledge, lamp, waterlight,
 *                                   figures, backlit, lava, fire, waterfall, lavafall, ice, channel, bend, missiles, pots, beams, puffs, lowtorch
 *   HDDELVER_VIEW=all               each view in turn, one to a picture (with HDDELVER_SHOT)
 *   HDDELVER_VIEW=x,y,h,x,y,h       or the eye's place and the place it looks at, in tiles (h is height)
 *   HDDELVER_FIGURE=n               the monster by the west torch is picture n of entities_dungeon (0, a slime)
 *   HDDELVER_FOG=r,g,b              the colour of the room's fog (black without it), as a place's is
 *   HDDELVER_NOBEAMS=1              leave out the two beams, which cross in front of the waterfall and light the pool
 *
 * The room is 16 tiles by 12 with a floor at -0.5 and a ceiling at 1.5:
 *   four pillars, a pool three tiles square in the middle, a ledge half a tile high along the east
 *   side, a low beam in the north-west corner, a pool of lava in the south-west corner, a fire burning
 *   on the floor to the north-east, torches on
 *   the west and north walls and a white one on the south, one of the dungeon's under the beam, a blue lamp over the ledge, and a few
 *   monsters and items standing about as pictures (they do nothing). North of the pool a raised pool
 *   spills into it, and north of the lava a raised channel of lava, three tiles long, runs to its lip and
 *   spills into that, an arm of it joining from the east and turning into it: a waterfall and a lava fall. A
 *   slime wades round the pool, leaving ripples. The ledge is ice from the Cold area, with its walls.
 */
final class TestRoom {
    static final int WIDTH = 18;
    static final int HEIGHT = 14;

    private static final float[][] VIEWS = {
        // eye x, y, height; looks at x, y, height
        {1.5f, 5.6f, 0.7f, 12.0f, 8.5f, -0.3f},      // hall: the whole room from the west
        {4.5f, 6.5f, 0.2f, 1.2f, 6.5f, 0.1f},        // torch: the west wall's torch, head on
        {8.5f, 10.2f, 0.35f, 8.5f, 6.0f, -0.7f},     // pool: across the water to the north torch
        {3.0f, 4.5f, 0.2f, 11.5f, 4.5f, -0.3f},      // pillar: past two pillars, torch behind the eye
        {10.5f, 10.5f, 0.4f, 15.5f, 9.5f, 0.2f},     // ledge: the step up and the blue lamp
        {15.5f, 4.0f, 0.9f, 15.5f, 11.0f, 0.3f},     // lamp: along the ledge towards the lamp
        {4.6f, 7.6f, 0.0f, 3.2f, 6.4f, -0.1f},       // figures: a monster beside the west torch
        {8.5f, 5.6f, 0.0f, 8.5f, 2.2f, 0.0f},        // backlit: a monster with the north torch behind it
        {6.2f, 12.3f, 0.6f, 2.0f, 11.4f, -0.6f},     // lava: the lava pool in its corner
        {12.5f, 6.2f, 0.0f, 12.5f, 3.5f, -0.1f},     // fire: the fire burning on the floor
        {8.5f, 10.4f, 0.3f, 8.5f, 5.6f, 0.0f},       // waterfall: the fall into the pool
        {5.6f, 12.3f, 0.4f, 1.5f, 10.4f, -0.1f},     // lavafall: the fall into the lava
        {15.2f, 2.6f, 0.45f, 15.5f, 10.0f, 0.2f},    // ice: along the icy ledge towards the lamp
        {1.5f, 8.1f, 1.0f, 1.6f, 11.6f, -0.4f},      // channel: down the lava channel to its lip and the pool below
        {4.6f, 9.5f, 1.05f, 1.2f, 10.4f, -0.3f},     // bend: along the arm where it turns into the channel
        {4.4f, 6.3f, 0.25f, 6.6f, 5.9f, 0.0f},       // missiles: two arrows and a bolt of magic, held in the air
        {6.6f, 9.7f, 0.1f, 6.6f, 11.6f, -0.35f},     // pots: pots and spider eggs by the south wall
        {3.0f, 6.5f, 0.35f, 10.0f, 6.5f, 0.05f},     // beams: the Storm wand's lightning and a staff's beam, held still
        {12.5f, 10.6f, 0.0f, 12.5f, 7.5f, -0.35f},   // puffs: puffs of dust and smoke on the floor and in the air, held still
        {7.7f, 7.4f, 0.1f, 10.0f, 8.4f, -0.2f},      // waterlight: the wall beside the pool, lit off the water, and the wet stone under it
        {3.0f, 3.4f, 0.0f, 2.5f, 1.15f, 0.15f},      // lowtorch: a dungeon torch under the low beam, its flame kept short by it
    };
    private static final String[] VIEW_NAMES = {"hall", "torch", "pool", "pillar", "ledge", "lamp", "figures", "backlit", "lava", "fire", "waterfall", "lavafall", "ice", "channel", "bend", "missiles", "pots", "beams", "puffs", "waterlight", "lowtorch"};

    private boolean built;
    /** A figure that wades round the pool, for ripples. */
    private static Sprite wader;
    private static com.interrupt.dungeoneer.entities.Entity hand;
    private static String handSheet;
    private static int handPicture;
    private HeldMesh handMesh;
    private float turned;
    private float[] view;
    private final boolean cycle;

    TestRoom(String viewName) {
        cycle = "all".equals(viewName);
        view = viewFor(viewName);
    }

    /** With HDDELVER_VIEW=all, each picture taken is of the next view; this is how many there are. */
    int picturesWanted() {
        return cycle ? VIEWS.length : 5;
    }

    /** Called after each picture is taken, with how many have been. */
    void pictureTaken(int soFar) {
        if (cycle) view = VIEWS[Math.min(soFar, VIEWS.length - 1)];
    }

    static String nameOfPicture(int number) {
        return number >= 1 && number <= VIEW_NAMES.length ? VIEW_NAMES[number - 1] : String.valueOf(number);
    }

    boolean cycles() {
        return cycle;
    }

    private static float[] viewFor(String name) {
        if (name != null) {
            for (int i = 0; i < VIEW_NAMES.length; i++) if (VIEW_NAMES[i].equals(name)) return VIEWS[i];
            String[] parts = name.split(",");
            if (parts.length == 6) {
                try {
                    float[] own = new float[6];
                    for (int i = 0; i < 6; i++) own[i] = Float.parseFloat(parts[i].trim());
                    return own;
                } catch (NumberFormatException notNumbers) {
                    // Fall through to the usual view.
                }
            }
        }
        return VIEWS[0];
    }

    /** For the dev tools: looks from another place (eye x, y, height, and the place looked at). */
    void lookFrom(float... eyeAndPlace) {
        view = eyeAndPlace;
    }

    /** Called once a frame: makes the room the first time a menu screen is up, then holds the view. */
    void everyFrame() throws Exception {
        com.badlogic.gdx.Screen screen = com.interrupt.dungeoneer.GameApplication.instance.getScreen();
        if (!(screen instanceof BaseScreen)) return;
        Field levelField = BaseScreen.class.getDeclaredField("level");
        levelField.setAccessible(true);
        if (!built) {
            if (levelField.get(null) == null) return;   // wait for the game's own scene, then take its place
            levelField.set(null, build());
            built = true;
            // A plain screen shows the room with no logo or menu over it.
            com.interrupt.dungeoneer.GameApplication.SetScreen(new BaseScreen());
            System.out.println("[Delver HD] the test room is up");
        }
        if (wader != null) {
            double t = Float.isNaN(Main.still) ? System.nanoTime() / 1e9 : Main.still;
            wader.x = 8.5f + 0.75f * (float) Math.sin(t * 0.7);
            wader.y = 7.2f + 0.5f * (float) Math.sin(t * 1.1);
        }
        PerspectiveCamera camera = GameManager.renderer.camera;
        // The game's axes are across, along, height; the camera's are across, height, along.
        camera.position.set(view[0], view[2], view[1]);
        camera.up.set(0f, 1f, 0f);
        camera.lookAt(view[3], view[5], view[4]);
        // HDDELVER_SPIN turns the view steadily, for checking effects that depend on it moving.
        if (System.getenv("HDDELVER_SPIN") != null) camera.rotate(com.badlogic.gdx.math.Vector3.Y, (turned += 1.2f));
        camera.update();
        if (hand != null) holdInHand(camera);
    }

    /**
     * Places the stand-in hand's model as the game places a held one: in front of the eye by the player's
     * hand offset, turned with the eye, with the hand at rest.
     */
    private void holdInHand(PerspectiveCamera camera) {
        if (handMesh == null) {
            com.interrupt.dungeoneer.gfx.TextureAtlas atlas = com.interrupt.dungeoneer.gfx.TextureAtlas.getCachedRegion(handSheet);
            if (atlas == null) return;
            com.badlogic.gdx.graphics.Pixmap sheet = com.interrupt.dungeoneer.Art.loadPixmap(atlas.filename);
            Voxels.Picture picture = Voxels.read(sheet, atlas.columns, handPicture);
            sheet.dispose();
            if (picture == null) return;
            Voxels.texture(picture, "hd-test-hand");
            handMesh = new HeldMesh("hd-test-hand", "hd-test-hand");
            handMesh.loadedMesh = Voxels.mesh(picture, 1f, picture.size * 0.5f, picture.size * 0.5f, 1f);
            handMesh.bbox = handMesh.loadedMesh.calculateBoundingBox();
            handMesh.size = 0.5f * atlas.scale * (System.getenv("HDDELVER_HELDSCALE") != null ? Float.parseFloat(System.getenv("HDDELVER_HELDSCALE")) : 1f);
            hand.drawable = handMesh;
            System.out.println("[Delver HD] test hand holds " + handSheet + " " + handPicture + " (" + picture.size + " pixels)");
        }
        com.badlogic.gdx.math.Vector3 dir = camera.direction, up = camera.up;
        com.badlogic.gdx.math.Vector3 right = new com.badlogic.gdx.math.Vector3(dir).crs(up).nor();
        float ox = -0.12f, oy = -0.07f, oz = 0.28f;   // the player's hand offset
        if (System.getenv("HDDELVER_HELDFAR") != null && !System.getenv("HDDELVER_HELDFAR").isEmpty()) oz = 1.5f;
        float x = camera.position.x + dir.x * oz + right.x * ox + up.x * oy;
        float height = camera.position.y + dir.y * oz + right.y * ox + up.y * oy;
        float along = camera.position.z + dir.z * oz + right.z * ox + up.z * oy;
        hand.x = x;
        hand.y = along;
        hand.z = height + 0.5f;
        handMesh.dir.set(dir);
        handMesh.rotX = 0f;
        handMesh.rotY = 0f;
        handMesh.rotZ = 0f;
    }

    private static Level build() {
        Level level = new Level(WIDTH, HEIGHT);
        for (int y = 1; y <= 12; y++) {
            for (int x = 1; x <= 16; x++) {
                boolean pillar = (x == 5 || x == 11) && (y == 4 || y == 9);
                // Round the lava channel and the arm that joins it from the east, turning into it.
                boolean channelWall = (x == 3 && y >= 7 && y <= 10 && y != 9) || (x <= 2 && y == 7)
                        || (x == 4 && (y == 8 || y == 10));
                // A stub of wall at the pool's south-east corner, for the light the water throws on it.
                boolean stub = x == 10 && y == 8;
                if (pillar || channelWall || stub) continue;   // a tile left out is solid wall
                Tile tile = new Tile();
                tile.floorHeight = -0.5f;
                tile.ceilHeight = 1.5f;
                if (x >= 7 && x <= 9 && y >= 6 && y <= 8) {   // the pool
                    tile.floorTex = 3;
                    tile.floorHeight = -0.62f;
                }
                if (x >= 14) {                                // the ledge, in the Cold area's ice
                    tile.floorHeight = 0.0f;
                    tile.floorTexAtlas = "cold";
                    tile.floorTex = 12;
                    tile.wallTexAtlas = "cold";
                    tile.wallTex = 2;
                }
                if (x <= 3 && y <= 3) tile.ceilHeight = 0.6f; // the low beam
                if (x <= 4 && y >= 11) tile.floorTex = 24;    // a pool of lava
                if (x == 8 && y == 5) {                       // a raised pool spilling into the pool: a waterfall
                    tile.floorTex = 3;
                    tile.floorHeight = 0.55f;
                }
                if ((x <= 2 && y >= 8 && y <= 10) || ((x == 3 || x == 4) && y == 9)) {   // and a channel of lava spilling into the lava
                    tile.floorTex = 24;
                    tile.floorHeight = 0.25f;
                }
                level.setTile(x, y, tile);
            }
        }
        level.entities.add(torch(1.15f, 6.5f, 0.15f, new Color(1.0f, 0.75f, 0.4f, 1f)));
        level.entities.add(torch(8.5f, 1.15f, 0.15f, new Color(1.0f, 0.75f, 0.4f, 1f)));
        level.entities.add(torch(8.5f, 12.85f, 0.15f, new Color(1.0f, 1.0f, 1.0f, 1f)));
        // The dungeon's own torch, whose picture has a bigger flame with sparks flying loose above it, under
        // the low beam, where it has little room.
        Torch low = torch(2.5f, 1.15f, 0.05f, new Color(1.0f, 0.75f, 0.4f, 1f));
        low.tex = low.texAnimStart = 32;
        low.texAnimEnd = 39;
        level.entities.add(low);
        // Puffs of fire as the dungeon's torches send up, held at different ages, and one with no torch by it.
        level.static_entities.add(new StillFire(2.57f, 1.18f, 0.5f, 0.35f));
        level.static_entities.add(new StillFire(8.43f, 1.2f, 0.6f, 0.5f));
        level.static_entities.add(new StillFire(1.2f, 6.57f, 0.6f, 0.75f));
        level.static_entities.add(new StillFire(13.3f, 3.3f, 0.1f, 0.3f));
        level.entities.add(new Light(15.5f, 11.0f, 1.0f, new Color(0.45f, 0.65f, 1.0f, 1f), 8f));
        // An arch set against the north wall beside its torch, for the shadow it throws up the wall.
        com.interrupt.dungeoneer.entities.Model arch = new com.interrupt.dungeoneer.entities.Model("meshes/arch.obj");
        arch.x = 7.2f;
        arch.y = 1.2f;
        arch.z = 0.5f;
        arch.isDynamic = false;   // it stays where it is put
        arch.updateDrawable();
        level.static_entities.add(arch);

        // A fire that neither burns out nor spreads.
        com.interrupt.dungeoneer.entities.Fire fire = new com.interrupt.dungeoneer.entities.Fire();
        fire.x = 12.5f;
        fire.y = 3.5f;
        fire.z = -0.5f;
        fire.lifeTime = 1e9f;
        fire.spreadChance = 0f;
        fire.hurtChance = 0f;
        level.entities.add(fire);
        // HDDELVER_FIGURE=n puts picture n of the monster sheet here in place of the slime.
        int figurePicture = 0;
        try {
            if (System.getenv("HDDELVER_FIGURE") != null) figurePicture = Integer.parseInt(System.getenv("HDDELVER_FIGURE").trim());
        } catch (NumberFormatException notNumber) {
            // The slime.
        }
        figure(level, 3.0f, 6.5f, "entities_dungeon", figurePicture);
        // Tufts of grass between the west torch and the eye, for the long thin shadows they cast.
        figure(level, 2.4f, 6.3f, "sprite", 1);
        figure(level, 2.6f, 5.7f, "sprite", 1);
        // And in front of the north torch, lit from behind.
        figure(level, 7.9f, 2.7f, "sprite", 1);
        figure(level, 8.8f, 2.5f, "sprite", 1);
        figure(level, 9.6f, 2.9f, "sprite", 1);
        figure(level, 8.5f, 3.2f, "entities_dungeon", 8);
        figure(level, 12.5f, 6.5f, "entities_undead", 0);
        figure(level, 6.0f, 10.0f, "item", 2);
        figure(level, 10.5f, 10.5f, "entities_cave", 0);
        wader = figure(level, 8.5f, 7.2f, "entities_dungeon", 0);
        // HDDELVER_WALKER=n: a monster (picture n of the monster sheet) pacing back and forth across the
        // torch view, in front of the west torch, stepping as the game's monsters step, for the sway with steps.
        if (System.getenv("HDDELVER_WALKER") != null) {
            Pacer pacer = new Pacer(Integer.parseInt(System.getenv("HDDELVER_WALKER").trim()));
            level.entities.add(pacer);
        }
        // Things in flight, held still in the air west of the pool (among the static things, which the
        // menu's level doesn't run, and only once the level is made: its pathfinding can't take them):
        // two arrows going different ways and a bolt of magic.
        com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.entities.Entity> flying = new com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.entities.Entity>();
        com.interrupt.dungeoneer.entities.projectiles.Missile arrow = new StillMissile();
        arrow.x = 6.1f;
        arrow.y = 5.4f;
        arrow.z = 0.35f;
        arrow.floating = true;
        arrow.setRotation(0f, 0f, 25f);
        flying.add(arrow);
        com.interrupt.dungeoneer.entities.projectiles.Missile across = new StillMissile();
        across.x = 6.3f;
        across.y = 6.6f;
        across.z = 0.15f;
        across.floating = true;
        across.setRotation(0f, -15f, 115f);
        flying.add(across);
        com.interrupt.dungeoneer.entities.projectiles.MagicMissileProjectile bolt = new StillBolt(
                6.9f, 6.0f, 0.1f, 0.0f, 0.0f, 1, com.interrupt.dungeoneer.entities.items.Weapon.DamageType.MAGIC,
                new Color(0.45f, 0.6f, 1.0f, 1f), null);
        bolt.ya = -0.09f;   // flying away north, for its streak (it is held still: the room's level isn't run)
        flying.add(bolt);
        // Where a bolt has hit: sparks flying out, held still, and a burst going off again and again.
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI * 2.0 / 8.0;
            com.interrupt.dungeoneer.entities.Particle spark = new StillSpark(6.6f + 0.12f * (float) Math.cos(a), 6.5f + 0.12f * (float) Math.sin(a),
                    0.0f + 0.05f * (i % 3), 0.02f * (float) Math.cos(a), 0.02f * (float) Math.sin(a), 0.015f * (i % 3 - 0.5f),
                    new Color(0.45f, 0.6f, 1.0f, 1f));
            flying.add(spark);
        }
        ProjectileModels.testBurst = new float[] {6.6f, 0.0f, 6.5f, 0.45f, 0.6f, 1.0f};
        // Puffs of dust and smoke, held still: a cluster on the floor as a landing or a blast leaves them, of
        // the three puff pictures, big and small, new and nearly worn away; and one in the air.
        float[][] puffs = {
            {12.2f, 8.0f, -0.38f, 0, 1.25f, 1.0f}, {12.6f, 8.15f, -0.36f, 1, 1.0f, 0.85f}, {12.9f, 7.9f, -0.38f, 2, 1.25f, 0.65f},
            {12.4f, 7.7f, -0.3f, 1, 0.75f, 0.45f}, {12.75f, 7.6f, -0.28f, 0, 0.6f, 0.25f}, {12.0f, 7.75f, -0.4f, 2, 0.9f, 0.9f},
            {13.2f, 8.2f, 0.25f, 0, 1.0f, 0.8f},
        };
        for (float[] f : puffs) flying.add(new StillPuff(f[0], f[1], f[2], (int) f[3], f[4], f[5]));
        // Two beams across the room, held still: the Storm wand's white lightning, and the Demonhorn Staff's
        // purple beam the other way.
        if (System.getenv("HDDELVER_NOBEAMS") == null) {
            flying.add(beam(5.0f, 8.4f, 0.15f, 11.5f, 5.2f, 0.3f, com.interrupt.dungeoneer.entities.items.Weapon.DamageType.LIGHTNING,
                    new Color(1f, 1f, 1f, 1f)));
            flying.add(beam(5.0f, 4.8f, 0.0f, 11.0f, 7.8f, 0.2f, com.interrupt.dungeoneer.entities.items.Weapon.DamageType.MAGIC,
                    new Color(0.6172f, 0.0937f, 0.7695f, 1f)));
        }
        // Pots and spider eggs along the south wall, east of the lava, and an egg hanging above them.
        float[][] pots = {{5.4f, 11.5f, 4f}, {6.0f, 11.7f, 5f}, {6.6f, 11.4f, 6f}};
        for (float[] p : pots) flying.add(pot(p[0], p[1], "dungeon_sprite", (int) p[2], -0.125f));
        flying.add(pot(7.3f, 11.5f, "cave_sprite", 4, -0.125f));
        flying.add(pot(7.9f, 11.7f, "cave_sprite", 5, -0.125f));
        flying.add(pot(6.9f, 11.0f, "cave_sprite", 8, -0.375f));
        // Tufts of the game's own grass (Foliage) in front of the pots.
        float[][] tufts = {{5.7f, 10.7f}, {6.25f, 10.45f}, {7.5f, 10.9f}, {8.1f, 10.55f}, {6.9f, 10.2f}};
        for (float[] t : tufts) {
            com.interrupt.dungeoneer.entities.Foliage tuft = new StillFoliage();
            tuft.x = t[0];
            tuft.y = t[1];
            tuft.z = 0.0f;
            tuft.spriteAtlas = "sprite";
            tuft.tex = 1;
            tuft.artType = com.interrupt.dungeoneer.entities.Entity.ArtType.sprite;
            tuft.updateDrawable();
            flying.add(tuft);
        }
        // Items lying about between the west torch and the pool.
        for (int i = 0; i < 3; i++) {
            com.interrupt.dungeoneer.entities.Item item = new com.interrupt.dungeoneer.entities.Item(
                    5.6f + i * 0.55f, 8.4f + (i % 2) * 0.35f, new int[] {0, 9, 18}[i], com.interrupt.dungeoneer.entities.Item.ItemType.junk, "test");
            item.spriteAtlas = "item";
            item.z = 0f;
            level.entities.add(item);
        }
        // HDDELVER_HELD=<sheet>:<picture> holds that picture's model where the game holds one in the hand.
        String heldWanted = System.getenv("HDDELVER_HELD");
        if (heldWanted != null && heldWanted.contains(":")) {
            hand = new com.interrupt.dungeoneer.entities.Entity();
            hand.isActive = true;
            handSheet = heldWanted.substring(0, heldWanted.indexOf(':'));
            handPicture = Integer.parseInt(heldWanted.substring(heldWanted.indexOf(':') + 1).trim());
            level.entities.add(hand);
        }

        level.fogStart = 8f;
        level.fogEnd = 26f;
        level.viewDistance = 30f;
        level.fogColor.set(0f, 0f, 0f, 1f);
        // HDDELVER_FOG=r,g,b gives the room a place's fog, for the tone the picture takes from it.
        String fog = System.getenv("HDDELVER_FOG");
        if (fog != null) {
            try {
                String[] parts = fog.split(",");
                level.fogColor.set(Float.parseFloat(parts[0].trim()), Float.parseFloat(parts[1].trim()), Float.parseFloat(parts[2].trim()), 1f);
            } catch (RuntimeException notThree) {
                System.out.println("[Delver HD] HDDELVER_FOG wants three numbers, as 0.1,0.56,0.53");
            }
        }
        level.init(Level.Source.LEVEL_START);
        level.static_entities.addAll(flying);
        // The figures take their brightness from the level's light where they stand.
        for (int i = 0; i < level.entities.size; i++) {
            if (level.entities.get(i) instanceof Sprite) {
                Sprite sprite = (Sprite) level.entities.get(i);
                sprite.updateLight(level);
            }
        }
        level.isDirty = true;
        level.rendererDirty = true;
        return level;
    }

    /** A picture from one of the game's sheets, standing on the floor. */
    /** An arrow held still in the air: the menu's level runs its things, and a missile can't run there. */
    /**
     * A monster that only paces: back and forth along a line, its two walk pictures taking turns every 16
     * ticks of its own clock as Monster.tick has them (that clock is the monster's own, so it is moved here
     * the way the game moves it). The rest of a monster's thinking needs a running game, so it is left out.
     */
    private static final class Pacer extends com.interrupt.dungeoneer.entities.Monster {
        private final int picture;
        private float going = 0.02f;
        private java.lang.reflect.Field clock;

        Pacer(int picture) {
            super(3.4f, 5.8f, picture);
            this.picture = picture;
            spriteAtlas = "entities_dungeon";
            z = 0.0f;
            isSolid = false;
            updateDrawable();
        }

        @Override
        public void tick(Level level, float delta) {
            try {
                if (clock == null) {
                    clock = com.interrupt.dungeoneer.entities.Monster.class.getDeclaredField("tickcount");
                    clock.setAccessible(true);
                }
                float now = clock.getFloat(this) + delta;
                clock.setFloat(this, now);
                tex = (int) (now / 16f) % 2 + picture;
            } catch (Exception problem) {
                throw new RuntimeException(problem);
            }
            if (y > 7.2f) going = -0.02f;
            if (y < 5.8f) going = 0.02f;
            xa = 0f;
            ya = going;
            y += ya * delta;
        }
    }

    private static final class StillMissile extends com.interrupt.dungeoneer.entities.projectiles.Missile {
        @Override
        public void tick(Level level, float delta) {
        }
    }

    /** A pot (or egg) as the game makes one: a breakable drawn as a picture, held still. */
    private static com.interrupt.dungeoneer.entities.Entity pot(float x, float y, String sheet, int picture, float yOffset) {
        com.interrupt.dungeoneer.entities.Breakable pot = new StillPot();
        pot.x = x;
        pot.y = y;
        pot.z = 0.0f;
        pot.drawAsSprite = true;
        pot.spriteAtlas = sheet;
        pot.tex = picture;
        pot.scale = 0.75f;
        pot.yOffset = yOffset;
        pot.artType = com.interrupt.dungeoneer.entities.Entity.ArtType.sprite;
        pot.updateDrawable();
        return pot;
    }

    /** A tuft of grass that doesn't rustle: the menu's level runs its things. */
    private static final class StillFoliage extends com.interrupt.dungeoneer.entities.Foliage {
        @Override
        public void tick(Level level, float delta) {
        }
    }

    private static final class StillPot extends com.interrupt.dungeoneer.entities.Breakable {
        @Override
        public void tick(Level level, float delta) {
            updateDrawable();
        }
    }

    /** A puff of dust held still, as far worn away as asked (1 new, 0 gone). */
    private static final class StillPuff extends com.interrupt.dungeoneer.entities.Particle {
        StillPuff(float x, float y, float z, int picture, float size, float left) {
            super(x, y, z, 0f, 0f, 0f, picture, new Color(0.85f, 0.82f, 0.78f, left), false);
            shader = "dust";
            spriteAtlas = "dust_puffs";
            scale = size;
            startScale = size;
            endScale = size;
            floating = true;
            checkCollision = false;
            lifetime = 50f * left + 1f;
            starttime = 50f;
            initialized = true;
        }

        @Override
        public void tick(Level level, float delta) {
        }
    }

    /** One of the game's puffs of fire, held still at an age (0 new, 1 gone). */
    private static final class StillFire extends com.interrupt.dungeoneer.entities.Particle {
        StillFire(float x, float y, float z, float age) {
            super(x, y, z, 0f, 0f, 0f, 64 + (int) (age * 6f), new Color(1f, 0.957f, 0.957f, 1f), true);
            starttime = 25f;
            lifetime = 25f * (1f - age);
            initialized = true;
        }

        @Override
        public void tick(Level level, float delta) {
        }
    }

    /** A spark held still in the air, still glowing. */
    private static final class StillSpark extends com.interrupt.dungeoneer.entities.Particle {
        StillSpark(float x, float y, float z, float xa, float ya, float za, Color colour) {
            super(x, y, z, xa, ya, za, 0, colour, true);
            lifetime = 100f;
            starttime = 150f;
            initialized = true;
        }

        @Override
        public void tick(Level level, float delta) {
        }
    }

    /** A beam cast from one place, its head held still at another (the game draws it no longer than 10). */
    private static com.interrupt.dungeoneer.entities.projectiles.BeamProjectile beam(float fromX, float fromY, float fromZ,
            float toX, float toY, float toZ, com.interrupt.dungeoneer.entities.items.Weapon.DamageType type, Color colour) {
        float dx = toX - fromX, dy = toY - fromY, dz = toZ - fromZ;
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float speed = 0.9f / length;
        com.interrupt.dungeoneer.entities.projectiles.BeamProjectile beam = new StillBeam(fromX, fromY, fromZ,
                dx * speed, dy * speed, dz * speed, 1, type, colour);
        beam.scale = 1.5f;
        beam.x = toX;
        beam.y = toY;
        beam.z = toZ;
        return beam;
    }

    /** A beam held still: the room's level isn't run. */
    private static final class StillBeam extends com.interrupt.dungeoneer.entities.projectiles.BeamProjectile {
        StillBeam(float x, float y, float z, float xa, float ya, float za, int damage, com.interrupt.dungeoneer.entities.items.Weapon.DamageType type, Color colour) {
            super(x, y, z, xa, ya, za, damage, type, colour, null);
        }

        @Override
        public void tick(Level level, float delta) {
        }
    }

    /** A bolt of magic held still in the air. */
    private static final class StillBolt extends com.interrupt.dungeoneer.entities.projectiles.MagicMissileProjectile {
        StillBolt(float x, float y, float z, float xa, float za, int damage, com.interrupt.dungeoneer.entities.items.Weapon.DamageType type, Color colour, com.interrupt.dungeoneer.entities.Entity owner) {
            super(x, y, z, xa, za, damage, type, colour, owner);
        }

        @Override
        public void tick(Level level, float delta) {
        }
    }

    private static Sprite figure(Level level, float x, float y, String sheet, int picture) {
        Sprite sprite = new Sprite(x, y, 0.0f, picture);   // a figure stands with its middle half a tile above the floor
        sprite.spriteAtlas = sheet;
        sprite.updateDrawable();
        level.entities.add(sprite);
        return sprite;
    }

    private static Torch torch(float x, float y, float height, Color colour) {
        Torch torch = new Torch(x, y, 4, colour);
        torch.z = height;
        torch.range = 7f;
        return torch;
    }
}
