package delverhd;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Delver HD's strengths. Each is a number written near the top of one of the mod's shader files, as
 * "const float c_name = 0.5;". The app changes those numbers in the installed mod, which works with or
 * without the code mod loader, and the game reads them the next time it starts.
 *
 * What was chosen here is also kept in the game's save folder (save\hd-settings.txt), so that it survives
 * the mod being installed again or a Workshop update; the mod reads it as the game starts.
 */
final class Settings {
    static final String FILE = "hd-settings.txt";

    static final class Setting {
        final String group, label, name, hint;
        final String[] files;
        final double low, high;
        final boolean needsLoader;
        /** Where the app shows it: which tab, under which heading, in what order, and whether in Simple too. */
        String tab, part;
        int rank;
        boolean simple;
        /** How much it changes the picture: 0 hardly at all, to 3 a lot. */
        int effect = 2;
        /** On or off, nothing between: the mod only asks whether it is on. Shown as a switch. */
        boolean toggle;

        Setting(String group, String label, String name, double low, double high, boolean needsLoader, String hint, String... files) {
            this.group = group;
            this.label = label;
            this.name = name;
            this.low = low;
            this.high = high;
            this.needsLoader = needsLoader;
            this.hint = hint;
            this.files = files;
        }
    }

    private static final String[] WORLD = {"shaders/main.frag", "shaders/main-transparent.frag"};
    /** Walls, floors and ceilings only: what see-through ones (main-transparent) don't do. */
    private static final String MAIN = "shaders/main.frag";
    private static final String FILTER = "shaders/post_filter_hd.frag";
    private static final String WATER = "shaders/water.frag";
    private static final String SPRITE = "shaders/sprite.frag";
    private static final String EDGES = "shaders/water-edges.frag";
    /** Everything that draws something giving light of its own. */
    private static final String[] GLOWING = {"shaders/main.frag", "shaders/main-transparent.frag", "shaders/sprite-fullbrite.frag", "shaders/water.frag", "shaders/post_filter_hd.frag"};
    private static final String[] LIT = {"shaders/main.frag", "shaders/main-transparent.frag", "shaders/sprite.frag"};

    static final List<Setting> ALL = new ArrayList<Setting>();

    static {
        add("Picture", "Glow round bright things", "c_glow", 0, 2, false, "Light spilling from flames and bright surfaces.", FILTER);
        add("Picture", "Clarity", "c_clarity", 0, 0.8, false, "Local contrast: makes detail stand out.", FILTER);
        add("Picture", "Film look", "c_film", 0, 1, false, "A film-like response to light: soft highlights, firm darks.", FILTER);
        add("Picture", "Colour", "c_colour", 0.5, 1.6, false, "1 leaves colour as the game has it.", FILTER);
        add("Picture", "Brighter darks", "c_lift", 0, 1, false, "Lifts the darkest half of the picture and leaves the light as it is: for a dim screen or tired eyes.", FILTER);
        add("Picture", "Colour-blind aid", "c_colourAid", 0, 3, false, "0 is off. 1 for red-weak eyes, 2 for green-weak, 3 for blue-weak: the differences those eyes miss are moved into colours they see.", FILTER);
        add("Picture", "Size of the picture drawn", "c_canvas", 0, 2, true, "0 is the game's own size, often over twice the window's pixels: smoothest and slowest. 1 draws exactly the window's pixels, much quicker on a weak graphics card. Less is quicker still, drawn up to the window with FSR.", FILTER);
        add("Picture", "Soft light at half size", "c_halfLight", 0, 1, true, "Haze round torches, the mist and the light passed on between surfaces are worked out at half the screen's size each way, a quarter of the work, and filled out again along the depth. Off works them out for every pixel: a little slower, and hardly different.", FILTER);
        add("Picture", "FSR upscale", "c_upscale", 0, 1, true, "A picture smaller than the window is drawn up to the window with AMD's FidelityFX Super Resolution 1, which keeps edges clean and sharp, rather than simply stretched.", FILTER);
        add("Picture", "FSR sharpening", "c_upSharp", 0, 2, true, "How much FSR sharpens the picture it has drawn up. 0 not at all.", FILTER);
        add("Picture", "Light brighter than full", "c_hdr", 0, 1, true, "Flames, lava and bright light are kept brighter than a lit wall in the picture the game draws, and toned down to the screen at the end, so they glow by how bright they really are. Off cuts light off at full, as the game does.", FILTER);
        add("Picture", "Glow from very bright light", "c_hdrGlow", 0, 2, false, "How much more the brightest things glow. 0 glows no more than a full white.", FILTER);
        add("Picture", "Brightness of glowing things", "c_hdrBright", 1, 4, true, "How many times brighter than their pictures lava, flames and other things giving light are drawn, so they outshine the stone they light. 1 leaves them as bright as their pictures.", GLOWING);
        add("Picture", "Glow round torches and fires", "c_flameGlow", 0, 3, true, "The soft light spilling into the air round each flame. Turn it down if torches dazzle; 0 leaves the bare flame. It grows and shrinks with Glow round bright things.", FILTER);
        add("Picture", "Tone of the place", "c_place", 0, 1.5, true, "Each place's shade leans to the colour of its own fog: red in the dungeon, green in the caves, violet among the undead.", FILTER);
        add("Picture", "Softer under the open sky", "c_skyEase", 0, 1, true, "The filter lifts the light for torchlit halls. Under an open sky lit as day (a mod's outdoor land), that washed the land out: there the lift eases back. 0 lifts it everywhere alike.", FILTER);
        add("Picture", "Eyes in the dark", "c_night", 0, 1, false, "Where there is little light about you, the darkest parts of the picture lose their colour and lean blue.", FILTER);
        add("Picture", "Depth of field", "c_focus", 0, 1, true, "Things well beyond what you look at go soft.", FILTER);
        add("Picture", "Motion blur", "c_motion", 0, 2, true, "The picture streaks as the view turns. Off as the mod comes.", FILTER);
        add("Picture", "Dark screen corners", "c_corners", 0, 0.8, false, "How much darker the corners of the screen are.", FILTER);

        add("Shade and air", "Shade where surfaces meet", "c_occlusion", 0, 6, true, "Corners, the foot of walls, doorways.", FILTER);
        add("Shade and air", "Exact corner shade", "c_horizonAO", 0, 1, true, "Works out the shade where surfaces meet from how high the surroundings rise round each point: true creases, no dark rims or blobs, pale stone keeps some light. Off brings back the older shade.", FILTER);
        add("Shade and air", "Steady shade", "c_temporal", 0, 1, true, "Shade and shadows are kept from frame to frame and blended, so they are smoother and steadier; also faster. Off works them out afresh every frame.", FILTER);
        add("Shade and air", "Shadows in torchlight", "c_shadows", 0, 1, true, "Things between a surface and a torch shade it.", FILTER);
        add("Shade and air", "Soft shadow ends", "c_flame", 0, 0.4, true, "How wide a torch's flame is: shadows are sharp where they touch and soften as they reach out, so grass casts no long spikes.", FILTER);
        add("Shade and air", "Shadows on bright stone", "c_keepsLit", 0.6, 1, true, "How bright a place can be and still take shade and shadow: higher lets the walls round a torch show shadows; only flames keep all their light at 1.", FILTER);
        add("Shade and air", "Shadows from the level", "c_gridShadows", 0, 1, true, "Walls, floors and ceilings cast torch shadows worked out from the level itself, tile by tile, so they stay put however you move; 0 works all shadows out from the screen.", FILTER);
        add("Shade and air", "Models in level shadows", "c_gridModels", 0, 1, true, "Columns, arches and other fixed models join the level's own shadows: torches set in niches light only what is in front of them. Models set right against a wall are left to the screen's shadows.", FILTER);
        add("Shade and air", "Contact shadows", "c_contact", 0, 1, true, "Short, soft shadows where things touch, from what is on screen: shelves, trims and what lies on them, without jagged teeth. Off brings back the older, longer screen shadows.", FILTER);
        add("Shade and air", "Light passed between surfaces", "c_bounce", 0, 3, true, "A surface picks up light and colour from lit ones beside it.", FILTER);
        add("Shade and air", "Light carried across the level", "c_spread", 0, 1, true, "Light thrown back by lit stone is carried a few tiles through the level, round corners and down passages but never through a wall, so a lit room spills into the hall beside it and lava reddens the walls round it. Works from the level's map, so it is there off screen too; made again every few seconds.", new String[] {"shaders/main.frag", SPRITE});
        add("Shade and air", "Shade in closed-in places", "c_mapShade", 0, 1, true, "Corridors, alcoves, small rooms and places under a low roof are darker than open halls, worked out from the level's map, so it holds whatever is on screen and reaches further than the shade in corners. Torches still light their corridors.", new String[] {"shaders/main.frag", SPRITE});
        add("Shade and air", "The game's halos round lights", "c_gameHalos", 0, 1, true, "The round glow with a hard edge the game lays round each torch and lamp. Off (as the mod comes) hides them; the game's own Shadows option stays as it is.", FILTER);
        add("Shade and air", "Haze round torches", "c_haze", 0, 0.06, true, "A glow in the air near each torch.", FILTER);
        add("Shade and air", "Shafts in the haze", "c_shafts", 0, 1, true, "Things in front of a torch cut into its haze.", FILTER);
        add("Shade and air", "Dust in torchlight", "c_dust", 0, 4, true, "Specks drifting in the air near torches.", FILTER);
        add("Shade and air", "Heat shimmer", "c_shimmer", 0, 3, true, "The air wavers above flames and lava.", FILTER);
        add("Shade and air", "Flicker of torchlight", "c_flicker", 0, 0.5, true, "The light round each torch wavers with its flame.", FILTER);
        add("Shade and air", "Sparks from flames and lava", "c_embers", 0, 3, true, "Glowing sparks rise and fade.", FILTER);
        add("Shade and air", "Mist on the floor", "c_mist", 0, 0.4, true, "A thin mist lying on the lowest floor near you.", FILTER);
        add("Picture", "Smooth edges over frames", "c_taa", 0, 1, true, "Each frame is drawn a fraction of a pixel aside from the last and blended with the frames before, where the same place was seen: the edges of everything and the fine detail of far floors stop crawling and stepping. Textures come out a little softer. Needs a graphics card with OpenGL 4.1.", FILTER);
        add("Shade and air", "Smooth edges", "c_smooth", 0, 1, true, "The outlines of things and the creases where walls meet floors are smoothed, not stepped.", FILTER);
        add("Shade and air", "Ice that mirrors", "c_ice", 0, 1.5, true, "Ice floors in cold places mirror the room clearly.", FILTER);
        add("Shade and air", "Slippery ice", "c_slide", 0, 1, true, "Ice in cold places is slippery to walk on: you slide, and turn more slowly.", FILTER);
        add("Shade and air", "Frost on walls", "c_frost", 0, 2, true, "Rime on walls in cold places, gathered low and in corners, glinting.", FILTER);
        add("Shade and air", "Reflections in floors", "c_wet", 0, 1, true, "Floors mirror the room a little.", FILTER);
        add("Surfaces", "Soot over flames", "c_soot", 0, 1.5, true, "A torch blackens the wall over it and the ceiling above.", MAIN);
        add("Surfaces", "Worn stone", "c_worn", 0, 2, false, "Walls and floors vary a little from patch to patch, so one texture over a whole room looks less the same everywhere.", MAIN);
        add("Surfaces", "Wet stone beside water", "c_damp", 0, 1, true, "Stone at the edge of water is wet: darker, glossy, and mirroring the room.", MAIN, FILTER);

        add("Light", "Colour of the light", "c_lightColour", 0, 1, false, "1 keeps the game's orange torches and coloured lamps; 0 makes all light white.", LIT);
        add("Light", "Contrast of the light", "c_lightContrast", 0.5, 2.5, false, "Above 1, dim places grow darker and lit ones stay bright: deeper shade, as in daylight.", LIT);
        add("Light", "Soft highlights", "c_highlights", 0, 1, false, "Light past full brightness rolls off, so stone right by a torch keeps its detail instead of going flat.", LIT);

        add("Surfaces", "Smooth texture pixels", "c_texSmooth", 0, 1, true, "Slanted lines in textures are smooth instead of stepped, and distant ones don't sparkle; 0 is hard pixels.", WORLD);
        add("Surfaces", "Light by texture pixel", "c_texelLight", 0, 1, true, "Each pixel of a wall or floor texture is lit as one, so light and its edges fall in the art's own blocky steps and don't crawl across it as you move.", MAIN);
        add("Surfaces", "Light from above", "c_upLight", 0, 0.3, false, "Floors a little brighter than walls, ceilings a little darker.", WORLD);
        add("Surfaces", "Relief", "c_relief", 0, 0.15, false, "How deep the light and dark of a texture are taken to be.", WORLD);
        add("Surfaces", "Relief from texture maps", "c_mapRelief", 0, 6, true, "How strongly the light catches the fine relief in texture maps.", WORLD);
        add("Surfaces", "Depth in surfaces", "c_depthMap", 0, 0.3, true, "Textures with maps are drawn with real depth: bricks stand proud of mortar.", WORLD);
        add("Surfaces", "Shadows in surfaces", "c_depthShadow", 0, 1, true, "Raised parts of a texture shade the parts beside them from torches.", WORLD);
        add("Surfaces", "Glow from a pack's own maps", "c_mapGlow", 0, 2, true, "Parts of a converted pack's textures that it marks as giving light. Delver's own have none.", WORLD);
        add("Surfaces", "Relief from torches", "c_torchRelief", 0, 5, true, "How strongly stone catches torchlight on the side facing it.", WORLD);
        add("Surfaces", "Shade facing away from torches", "c_torchFacing", 0, 1, true, "Surfaces turned away from every torch are darker.", WORLD);
        add("Surfaces", "Pool of light near torches", "c_torchGlow", 0, 0.6, true, "Extra light close to a torch, pixel by pixel.", WORLD);
        add("Surfaces", "Highlights from torches", "c_torchShine", 0, 3, true, "Small bright highlights from fixed lights.", WORLD);
        add("Surfaces", "Highlights from moving lights", "c_shine", 0, 1.5, false, "Highlights from a torch you carry, fireballs and the like.", WORLD);

        add("Water", "Reflections", "c_mirror", 0, 1.5, true, "Water mirrors what stands above it, and what you hold while you are in it or beside it.", WATER);
        add("Water", "Mirroring past the screen", "c_offScreen", 0, 1, true, "Where what water would mirror is off the screen (looking down into it), the room stands in for it: from the level's map where it can, or else the room at the screen's edge.", WATER);
        add("Water", "Reflections from the map", "c_mapMirror", 0, 1, true, "A reflection in water or a wet floor that leaves the screen is followed through the level's map to the wall or ceiling it meets, and drawn in that surface's colour and light, so it doesn't smear or fade at the edge. 0 goes back to guessing from the screen.", new String[] {WATER, "shaders/post_filter_hd.frag"});
        add("Water", "Fire in reflections", "c_fireMirror", 0, 2, true, "Torch flames, fires, and bolts and beams of magic show in water, ice and the wet floor beside water. Water breaks them up with its ripples. Higher is brighter, 0 leaves them out. Torches and fires show if they have living flames.", new String[] {WATER, FILTER});
        add("Water", "Waves in reflections", "c_waves", 0, 0.04, true, "How much the swell disturbs reflections.", WATER);
        add("Water", "Light on the bed", "c_bedLight", 0, 1.2, true, "Rippling light under the surface.", WATER);
        add("Water", "Light off water on walls", "c_waterLight", 0, 2, true, "Water throws its rippling light on the walls and ceiling close over it.", MAIN);
        add("Water", "Molten lava", "c_lava", 0, 1, false, "Lava as white-hot liquid under thick plates of grey crust that drift, crack and tear open, pouring down its falls with scraps of crust carried in it.", WATER, "shaders/water.vert");
        add("Water", "Size of lava's crust", "c_lavaScale", 0.4, 3, false, "How big the plates of lava's crust and the ropes of its falls are: more makes them smaller.", WATER);
        add("Water", "Heat of lava", "c_lavaHeat", 0, 2, false, "How hot lava runs: more opens the gaps in its crust into wide rifts of glowing liquid, less crusts it over, down to hairline cracks.", WATER);
        add("Water", "Thickness of lava's crust", "c_lavaDepth", 0, 2, true, "How thick the crust is: the plates stand up from the liquid as slabs, each to its own height and tipped its own way, and hide the gaps behind them as you move. Also how far the ropes of a fall of lava stand out from its face; 0 lays both flat.", WATER);
        add("Water", "Lava flow speed", "c_lavaFlow", 0.2, 3, false, "How fast lava pours down falls and its crust drifts: 1 as thick lava does, more is runnier.", WATER);
        add("Water", "Relief on lava's crust", "c_lavaRelief", 0, 2, false, "How much the plates of lava's crust, and the ropes of a fall of it, stand out, shaded by the light and catching a dull sheen; 0 leaves them flat.", WATER);
        add("Water", "Bubbles in lava", "c_bubbles", 0, 2, false, "How often liquid wells up under lava's crust, tears it open, swells into a bubble and bursts.", WATER);
        add("Water", "Slime and blood", "c_ooze", 0, 1, false, "Green slime glows from within and bubbles, as Doom's nukage does; blood lies dark, thick and glossy. Told apart by their colour; off draws them as water.", WATER);
        add("Water", "Ripples where things move", "c_rings", 0, 3, true, "Rings spread across water where you, monsters or things thrown go in or wade.", WATER);
        add("Water", "Drips into water", "c_drips", 0, 3, true, "Under a roof, drops fall into water near you now and then and ring it. More is more often.", FILTER);
        add("Water", "Waterfalls", "c_falls", 0, 1, false, "Falling water as a rushing sheet of white streaks.", WATER);
        add("Water", "Depth of waterfalls", "c_fallDepth", 0, 2, false, "How far a waterfall falls clear of the rock behind it. The water bends over the lip, falls in a curve and parts into strands, with dark wet rock seen between them; 0 leaves it a flat sheet of streaks.", WATER);
        add("Water", "Speed of waterfalls", "c_fallSpeed", 0.3, 2.5, false, "How fast waterfalls rush down. Less is slower and dreamier, more is wilder.", new String[] {WATER, "shaders/hd-fall.frag"});
        add("Water", "Torch glints", "c_torchGlint", 0, 2, true, "A carried torch and other moving lights glint on the water, broken up by its ripples.", WATER);
        add("Water", "Soft foam at the edges", "c_shore", 0, 2, true, "Where water meets the floor and walls, a soft line of foam laps; 0 is the game's blocky edge.", EDGES);
        add("Water", "Crust at lava's edges", "c_lavaRim", 0, 2, true, "Where lava meets rock, a rim of chilled dark crust with a glowing inner line; 0 gives lava the water's foam.", EDGES);
        add("Water", "Churning under falls", "c_churn", 0, 2, true, "Where a waterfall lands, white water piles up at its foot, wells up in boils, and a lace of foam and waves is carried out across the pool. Where a fall of lava lands it folds into glowing ropes that are carried out, and the crust round them is broken up.", WATER);
        add("Water", "Spray and mist", "c_spray", 0, 2, true, "A ragged crown of splash along the foot of a waterfall, mist round it, and drops flung out in arcs; glowing gobs of lava where a fall of lava lands.", FILTER);
        add("Water", "Light from lava", "c_lavaLight", 0, 2, true, "Lava lights the walls, floor and figures round it, pulsing with its seams.", FILTER);
        add("Water", "Glints", "c_glint", 0, 1.2, false, "Sparkle where ripples meet.", WATER);

        add("Monsters and items", "Smooth enemies and items", "c_spriteSmooth", 0, 1, false, "Stepped outlines become clean slants and pixels meet smoothly; 0 is hard pixels.", SPRITE);
        add("Monsters and items", "Solid plants", "c_solidPlants", 0, 1, true, "Grass, weeds and hanging plants near you are two crossed solid layers of their picture, the same from every side.", FILTER);
        add("Monsters and items", "Living fires", "c_fireFlames", 0, 1, true, "Burning monsters, fires, doors and crates alight, braziers, camp fires and you yourself when on fire get living flames, in place of the game's flat puffs. Hits with an enchanted weapon flare in its colour.", FILTER);
        add("Monsters and items", "Explosions are balls of fire", "c_blasts", 0, 1, true, "Bombs and fire wands go off in a ball of fire that flashes, swells, cools and turns to soot, round from every side; 0 is the game's flat picture.", FILTER);
        add("Monsters and items", "Round pots", "c_solidPots", 0, 1, true, "Pots, urns and spider eggs are round solid shapes wrapped in their own picture, not flat pictures.", FILTER);
        add("Monsters and items", "Solid arrows and glowing bolts", "c_projectiles", 0, 1, true, "Arrows and thrown things are solid and fly point first; bolts of magic are glowing cores with a streak behind them, not flat pictures.", FILTER);
        add("Monsters and items", "Solid items", "c_solidItems", 0, 1, true, "Items lying about are small solid models made from their picture, turning slowly where they lie; 0 is flat pictures.", FILTER);
        add("Monsters and items", "Soft dust and smoke", "c_puffs", 0, 1, true, "Puffs of dust and smoke (where things land, are struck or burst) are lumpy balls of smoke, round from every side, that thin out where they meet a wall or the floor, in place of flat pictures.", FILTER);
        add("Monsters and items", "Solid broken bits", "c_pieces", 0, 1, true, "The bits that fly off a broken barrel, crate or pot, and the halves of a snapped arrow, are solid: they tumble as they fly and lie flat where they land. What a sword or an arrow knocks off the ground, a wall or a door is in its colours. 0 is flat pictures.", FILTER);
        add("Monsters and items", "Vanishing enemies burst", "c_burst", 0, 1, true, "An enemy the game gives no death, which would only vanish, bursts into chunks of its own picture; a ghost goes up in a drift of glowing motes. 0 leaves them vanishing.", FILTER);
        add("Monsters and items", "Solid held weapon", "c_solidHeld", 0, 1, true, "What you hold is a solid model posed as the game poses its picture, swings included; 0 is the flat picture.", FILTER);
        add("Monsters and items", "Solid torches", "c_solidTorches", 0, 1, true, "Torches are small solid models made from their picture, leaning out from the wall, instead of flat cards; 0 is the game's flat ones.", FILTER);
        add("Monsters and items", "Brightness of torch flames", "c_torchFlames", 0, 1.5, true, "How bright the living flames on torches and fires burn. Lower is dimmer and a deeper orange, higher is white-hot; 0 goes back to the few flame pixels in the game's picture.", new String[] {FILTER, WATER});
        add("Monsters and items", "Licks of flame off torches", "c_looseFlames", 0, 2, true, "How big the small flames are that tear off the top of a torch every second or two and rise; also those off anything burning. 0 is none.", FILTER);
        add("Monsters and items", "Light from the side", "c_side", 0, 1.5, true, "Enemies and items are brighter towards a torch, darker away from it, solid ones too.", SPRITE);
        add("Monsters and items", "Soft smoke and dust", "c_soft", 0, 0.5, true, "See-through pictures fade where they meet walls and floors.", SPRITE);
        add("Monsters and items", "Swaying flame pictures", "c_flames", 0, 2, false, "Flames still drawn as pictures (fires where Living fires is off, burning monsters) sway and lick upward.", "shaders/sprite-fullbrite.frag");
        add("Monsters and items", "Rim light", "c_rim", 0, 1.5, true, "A lit outline when a torch is behind an enemy or item, solid ones too.", SPRITE);
        add("Monsters and items", "Backlight", "c_backlight", 0, 1.5, true, "A look to try, on enemies only: a strong bright rim on the side away from the light, the body darker, so an enemy stands out from the room as a lit silhouette. Works with cel shading too. 0 is off.", SPRITE);
        add("Monsters and items", "Cel shading", "c_cel", 0, 1, true, "A look to try, on enemies only: they are lit in three flat bands with hard edges, the shadow cool, with a dark ink line round them, like a cartoon. Works with the backlight too.", SPRITE);
        add("Monsters and items", "Paper cut-out", "c_paper", 0, 1, true, "A look to try, on enemies only: they stand in a hand-cut paper margin, like cut-outs, the paper lit as they are. A solid enemy stands out of the sheet.", SPRITE);
        add("Monsters and items", "Card standee", "c_standee", 0, 1, true, "A look to try, on enemies only: a paper cut-out on card, the card's thickness showing to one side. A solid enemy becomes a real piece of card, as thick as Depth of their bodies says.", SPRITE);
        add("Monsters and items", "Pop", "c_pop", 0, 1.5, true, "A look to try, on enemies only: richer colour and more contrast, so they stand out from the stone. 0 is off.", SPRITE);
        add("Monsters and items", "Comic dots", "c_halftone", 0, 1, true, "A look to try, on enemies only: the shade on them drawn as printed dots, as in a comic; the dots show on the side away from a torch. Good with cel shading. 0 is off.", SPRITE);
        add("Monsters and items", "Solid enemies", "c_solidMonsters", 0, 1, true, "Enemies are solid figures built from their own pictures, as the held weapon is, rounded (thin at the outline, full in the middle). They turn to face you a little late and lean as they walk, so their sides show, and torches light them as solid things. 0 is the game's flat pictures.", FILTER);
        add("Monsters and items", "Turned to the side", "c_monsterTurn", 0, 45, true, "How far they stand turned from facing you, in degrees, so one side of them always shows; 0 faces them straight at you.", FILTER);
        add("Monsters and items", "Right side ahead", "c_monsterRight", 0, 1, true, "They stand turned with their right side towards you; off, their left side (in most pictures the weapon arm).", FILTER);
        add("Monsters and items", "How far they sway", "c_monsterWobble", 0, 30, true, "They sway to either side and back, in degrees, so each of their edges shows in turn. Set the turn to 0 to have them face you and sway about that. 0 is still.", FILTER);
        add("Monsters and items", "Sway speed", "c_swaySpeed", 0.25, 5, true, "How fast they sway: 1 is once each way in about four seconds, 2 twice as fast.", FILTER);
        add("Monsters and items", "Sway with their steps", "c_swaySteps", 0, 1, true, "They sway in time with their walking steps, leaning one way on one step and the other way on the next, and stand still when they stop. How far they sway is above. Off, they sway steadily by the sway speed.", FILTER);
        add("Monsters and items", "Burst into blocks", "c_cubeBurst", 0, 1, true, "An enemy, as it dies, bursts into the blocks it is made of: they tumble out, bounce, lie on the floor a few seconds and shrink away. Its body is not left behind. Off, the game's own death plays.", FILTER);
        add("Monsters and items", "Chips off walls when hit", "c_wallChips", 0, 3, true, "Shots, magic bolts, bombs and arrows knock small blocks out of the wall, floor or ceiling they hit, in that surface's own colours. They bounce, lie a few seconds and shrink away; the wall itself is not changed. Higher throws more, 0 none.", FILTER);
        add("Monsters and items", "Depth of their bodies", "c_monsterDepth", 0.25, 2.5, true, "How deep they are: 1 is a rounded body, 2 twice as deep.", FILTER);
    }

    /**
     * The app's tabs, each with its parts: a heading, then what is under it in the order shown. A name marked * is
     * shown in Simple as well as Expert. A setting left out of these goes at the end of the last tab, in Expert
     * only, and one that hardly changes the picture (EFFECT) goes under LITTLE at the end of its tab.
     */
    private static final String[][] LAYOUT = {
        {"Fire and torches",
            "Torches: *c_torchFlames *c_solidTorches *c_flameGlow *c_looseFlames c_soot c_torchGlow c_flicker c_gameHalos",
            "Fires and explosions: *c_fireFlames *c_blasts c_embers c_flames"},
        {"Light",
            "Strength and colour: *c_lightContrast *c_lightColour c_highlights c_texelLight",
            "Where it reaches: *c_spread *c_bounce c_torchFacing c_upLight"},
        {"Shadow",
            "Shadows from torches: *c_shadows *c_gridShadows c_gridModels c_flame c_contact",
            "Shade in corners and corridors: *c_occlusion *c_mapShade c_horizonAO c_keepsLit"},
        {"Enemies",
            "Solid bodies: *c_solidMonsters *c_monsterTurn c_monsterRight c_monsterDepth",
            "Sway: *c_monsterWobble *c_swaySteps c_swaySpeed",
            "Looks to try: *c_cel *c_paper *c_standee *c_halftone *c_backlight *c_pop",
            "When they die: *c_cubeBurst c_burst",
            "Light on enemies and items: c_rim c_side"},
        {"Items and objects",
            "Solid, not flat: *c_solidHeld *c_solidPlants *c_solidPots *c_projectiles *c_solidItems",
            "Breaking and hitting: *c_wallChips *c_pieces *c_puffs c_soft"},
        {"Water",
            "Reflections: *c_mirror *c_fireMirror c_waves c_offScreen c_mapMirror",
            "On and under the surface: *c_ooze c_shore c_bedLight c_glint c_torchGlint",
            "Falls, drips and ripples: *c_falls c_fallDepth c_fallSpeed *c_rings c_churn c_spray c_drips",
            "Round the water: c_damp c_waterLight"},
        {"Lava",
            "Lava: *c_lava *c_lavaLight *c_lavaHeat *c_lavaScale c_lavaDepth c_lavaRelief c_lavaFlow c_bubbles c_lavaRim"},
        {"Walls and floors",
            "Depth, from texture maps: *c_depthMap c_depthShadow c_mapRelief c_mapGlow",
            "Relief and shine: *c_torchRelief c_relief c_shine c_torchShine c_wet",
            "Wear: c_worn",
            "In cold places: *c_ice c_frost c_slide"},
        {"Air",
            "Round torches and lava: *c_haze c_shafts c_shimmer",
            "Everywhere: *c_mist c_dust"},
        {"Colour and lens",
            "Glow: *c_glow *c_hdr c_hdrGlow c_hdrBright",
            "Colour: *c_colour *c_film *c_night *c_place *c_clarity c_skyEase",
            "Lens: *c_corners c_motion *c_focus",
            "Easier to see: *c_lift *c_colourAid"},
        {"Sharpness and speed",
            "Size of the picture: *c_canvas c_upscale c_upSharp c_halfLight",
            "Edges: *c_taa c_smooth c_texSmooth c_spriteSmooth c_temporal"},
    };
    static final String[] TABS = new String[LAYOUT.length];
    static final String LITTLE = "Little or no effect";

    /** How much a setting changes the picture: its Setting.effect, in words. */
    static final String[] EFFECTS = {"Hardly at all", "A little", "Clearly", "A lot"};
    /**
     * The settings by effect, in that order. Found by photographing each at its lowest and its highest from the same
     * thirty-odd places, with the clock held, and comparing the two where each shows most. What happens only now and
     * then, or only moves (explosions, deaths, chips, ripples, sway, sliding), was judged by watching it.
     */
    private static final String[] EFFECT = {
        "c_hdrGlow c_halfLight c_contact c_shafts c_smooth c_highlights c_texSmooth c_texelLight c_spray c_spriteSmooth c_soft c_flames",
        "c_focus c_temporal c_flame c_keepsLit c_gameHalos c_dust c_flicker c_embers c_taa c_wet c_damp c_torchGlow c_mapMirror "
            + "c_bedLight c_waterLight c_drips c_torchGlint c_churn c_glint c_side",
        "c_clarity c_canvas c_upscale c_upSharp c_hdr c_hdrBright c_flameGlow c_place c_skyEase c_motion c_horizonAO c_gridShadows "
            + "c_gridModels c_mapShade c_haze c_shimmer c_mist c_ice c_slide c_frost c_soot c_worn c_upLight c_relief c_mapRelief "
            + "c_mapGlow c_torchRelief c_torchFacing c_torchShine c_shine c_offScreen c_waves c_lavaFlow c_lavaRelief c_lavaDepth c_bubbles c_ooze "
            + "c_rings c_falls c_fallDepth c_fallSpeed c_shore c_lavaRim c_solidItems c_puffs c_pieces c_burst c_solidTorches c_looseFlames c_rim c_backlight "
            + "c_pop c_halftone c_monsterTurn c_monsterRight c_monsterWobble c_swaySpeed c_swaySteps c_wallChips c_monsterDepth",
        "c_glow c_film c_colour c_lift c_colourAid c_night c_corners c_occlusion c_shadows c_bounce c_spread c_lightColour "
            + "c_lightContrast c_depthMap c_depthShadow c_mirror c_fireMirror c_lava c_lavaScale c_lavaHeat c_lavaLight c_solidPlants c_fireFlames "
            + "c_blasts c_solidPots c_projectiles c_solidHeld c_torchFlames c_cel c_paper c_standee c_solidMonsters c_cubeBurst",
    };

    /**
     * What a setting needs from others to do anything: "c_x" is on, "!c_x" off, "c_x<1" between 0 and 1,
     * "a|b" either, "maps" texture maps, "pack" a converted pack. One whose need isn't met is dimmed, and says what it wants.
     */
    private static final String[] NEEDS = {
        "c_torchFlames c_solidTorches|c_fireFlames", "c_looseFlames c_torchFlames c_solidTorches|c_fireFlames",
        "c_flameGlow c_hdr c_torchFlames c_glow", "c_fireFlames c_torchFlames", "c_flames !c_fireFlames",
        "c_highlights !c_hdr", "c_halfLight c_haze|c_bounce|c_mist", "c_skyEase c_film", "c_hdrGlow c_hdr c_glow", "c_hdrBright c_hdr",
        "c_gridShadows c_shadows", "c_gridModels c_shadows c_gridShadows", "c_flame c_shadows", "c_contact c_shadows",
        "c_keepsLit c_shadows|c_occlusion", "c_horizonAO c_occlusion", "c_temporal c_shadows|c_occlusion",
        "c_monsterTurn c_solidMonsters", "c_monsterRight c_solidMonsters c_monsterTurn", "c_monsterDepth c_solidMonsters",
        "c_monsterWobble c_solidMonsters", "c_swaySteps c_solidMonsters c_monsterWobble", "c_swaySpeed c_solidMonsters c_monsterWobble !c_swaySteps",
        "c_cubeBurst c_solidMonsters", "c_fireMirror c_mirror|c_wet|c_damp", "c_waves c_mirror", "c_offScreen c_mirror",
        "c_mapMirror c_gridShadows c_mirror|c_wet|c_damp",
        "c_lavaScale c_lava", "c_lavaHeat c_lava", "c_lavaDepth c_lava", "c_fallDepth c_falls", "c_fallSpeed c_falls", "c_lavaRelief c_lava", "c_lavaFlow c_lava", "c_bubbles c_lava",
        "c_depthMap maps", "c_depthShadow maps c_depthMap", "c_mapRelief maps", "c_mapGlow pack",
        "c_shafts c_haze", "c_upscale c_canvas<1", "c_upSharp c_canvas<1 c_upscale",
    };

    /** The settings the mod only switches on or off (at their highest, on; at their lowest, off). */
    private static final String TOGGLES = "c_halfLight c_solidPlants c_fireFlames c_blasts c_solidPots c_projectiles c_puffs c_pieces c_burst c_gameHalos c_solidItems c_solidHeld"
            + " c_solidTorches c_gridShadows c_gridModels c_contact c_horizonAO c_temporal c_hdr c_taa c_upscale"
            // These two blend the new look with the game's half and half in between: no use but on or off.
            + " c_lava c_falls c_cel c_paper c_standee c_solidMonsters c_monsterRight c_swaySteps c_cubeBurst";

    static {
        for (String name : TOGGLES.split(" ")) {
            Setting setting = named(name);
            if (setting != null) setting.toggle = true;
        }
        for (int e = 0; e < EFFECT.length; e++) {
            for (String name : EFFECT[e].split(" ")) {
                Setting setting = named(name);
                if (setting != null) setting.effect = e;
            }
        }
        int rank = 0;
        for (int t = 0; t < LAYOUT.length; t++) {
            TABS[t] = LAYOUT[t][0];
            for (int p = 1; p < LAYOUT[t].length; p++) {
                int colon = LAYOUT[t][p].indexOf(": ");
                for (String word : LAYOUT[t][p].substring(colon + 2).split(" ")) {
                    Setting setting = named(word.replace("*", ""));
                    if (setting == null) continue;
                    setting.tab = TABS[t];
                    setting.part = LAYOUT[t][p].substring(0, colon);
                    setting.rank = rank++;
                    setting.simple = word.startsWith("*");
                }
            }
        }
        for (Setting setting : ALL) {
            if (setting.tab == null) {
                setting.tab = TABS[TABS.length - 1];
                setting.part = "Others";
                setting.rank = rank++;
            }
            if (setting.effect > 0) continue;
            setting.part = LITTLE;
            setting.simple = false;
            setting.rank += 1000;   // after the rest of its tab
        }
    }

    /** Why a setting can do nothing as the others stand, or null if it can do something. */
    static String idle(Setting setting, Map<String, Double> values, boolean maps, boolean pack, boolean loader) {
        if (setting.needsLoader && !loader) return "it needs the loader.";
        for (String line : NEEDS) {
            if (!line.startsWith(setting.name + " ")) continue;
            for (String need : line.substring(setting.name.length() + 1).split(" ")) {
                if (need.equals("maps")) {
                    if (!maps) return "it needs texture maps, made on Texture packs.";
                    continue;
                }
                if (need.equals("pack")) {
                    if (!pack) return "it needs a converted texture pack.";
                    continue;
                }
                boolean met = false;
                String wants = "";
                for (String one : need.split("\\|")) {
                    boolean off = one.startsWith("!"), part = one.endsWith("<1");
                    Setting other = named(one.replace("!", "").replace("<1", ""));
                    Double value = values.get(other.name);
                    boolean on = value == null || value > (other.toggle ? (other.low + other.high) * 0.5 : 0);
                    met |= off ? !on : part ? on && (value == null || value < 1) : on;
                    wants += (wants.isEmpty() ? "" : " or ") + other.label + (other.tab.equals(setting.tab) ? "" : " (in " + other.tab + ")")
                            + (off ? " off" : part ? " between 0 and 1" : other.toggle ? " on" : " above 0");
                }
                if (!met) return "it needs " + wants + ".";
            }
        }
        return null;
    }

    /** What a setting needs, as NEEDS has it with the setting's own name left off; "" if it needs nothing. */
    static String needs(Setting setting) {
        for (String line : NEEDS) if (line.startsWith(setting.name + " ")) return line.substring(setting.name.length() + 1);
        return "";
    }

    /** The settings of one tab, in the order shown. */
    static List<Setting> inTab(String tab) {
        List<Setting> those = new ArrayList<Setting>();
        for (Setting setting : ALL) if (tab.equals(setting.tab)) those.add(setting);
        java.util.Collections.sort(those, (a, b) -> Integer.compare(a.rank, b.rank));
        return those;
    }

    private static void add(String group, String label, String name, double low, double high, boolean loader, String hint, String... files) {
        ALL.add(new Setting(group, label, name, low, high, loader, hint, files));
    }

    private Settings() {
    }

    static Setting named(String name) {
        for (Setting setting : ALL) if (setting.name.equals(name)) return setting;
        return null;
    }

    private static Pattern line(String name) {
        return Pattern.compile("(const\\s+float\\s+" + Pattern.quote(name) + "\\s*=\\s*)([0-9.]+)(\\s*;)");
    }

    static Double in(String shader, String name) {
        Matcher found = line(name).matcher(shader);
        return found.find() ? Double.valueOf(found.group(2)) : null;
    }

    /** The value the mod ships with. */
    static double shipped(Setting setting) throws IOException {
        Double value = in(Payload.text("HDDelver/" + setting.files[0]), setting.name);
        if (value == null) throw new IOException(setting.name + " is not in the app's copy of " + setting.files[0]);
        return value;
    }

    /** The value in the installed mod, or null if the mod there has no such setting. */
    static Double installed(Game game, Setting setting) {
        try {
            File shader = new File(game.hdFolder(), setting.files[0]);
            return shader.isFile() ? in(Game.read(shader), setting.name) : null;
        } catch (IOException unreadable) {
            return null;
        }
    }

    static String number(double value) {
        String text = String.format(Locale.ROOT, "%.4f", value).replaceAll("0+$", "");
        return text.endsWith(".") ? text + "0" : text;
    }

    /** Writes values into the installed mod and records those that differ from what it ships with. */
    static void apply(Game game, Map<String, Double> values) throws IOException {
        Map<String, String> shaders = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Double> each : values.entrySet()) {
            Setting setting = named(each.getKey());
            if (setting == null) continue;
            double value = Math.max(setting.low, Math.min(setting.high, each.getValue()));
            for (String file : setting.files) {
                String shader = shaders.get(file);
                if (shader == null) {
                    File on = new File(game.hdFolder(), file);
                    if (!on.isFile()) throw new IOException("Delver HD is not installed, or is an older copy: " + file + " is missing");
                    shader = Game.read(on);
                }
                Matcher found = line(setting.name).matcher(shader);
                if (!found.find()) {
                    // Missing from the shader the setting is read from: an older copy. From a second shader it
                    // shares with others: that one doesn't do it, and the rest are still written.
                    if (file.equals(setting.files[0])) throw new IOException("the installed Delver HD has no " + setting.label + " setting; install it again from the Setup page");
                    continue;
                }
                shaders.put(file, shader.substring(0, found.start(2)) + number(value) + shader.substring(found.end(2)));
            }
        }
        for (Map.Entry<String, String> each : shaders.entrySet()) {
            Game.write(new File(game.hdFolder(), each.getKey()), each.getValue());
        }

        Map<String, Double> chosen = saved(game);
        chosen.putAll(values);
        StringBuilder text = new StringBuilder("# Chosen in the DelverHD app; kept when the mod is installed again.\n");
        for (Map.Entry<String, Double> each : chosen.entrySet()) {
            Setting setting = named(each.getKey());
            if (setting == null || Math.abs(shipped(setting) - each.getValue()) < 1e-6) continue;
            text.append(each.getKey()).append(" = ").append(number(each.getValue())).append('\n');
        }
        game.settingsFile().getParentFile().mkdirs();
        Game.write(game.settingsFile(), text.toString());
    }

    /** Settings kept the old way, in the mod's own folder, move to the save folder. */
    static void keepOldSettings(Game game) throws IOException {
        if (game.settingsFile().isFile()) return;
        for (File mod : new File[] {game.localHd(), game.hdFolder()}) {
            File old = new File(mod, FILE);
            if (!old.isFile()) continue;
            game.settingsFile().getParentFile().mkdirs();
            Game.write(game.settingsFile(), Game.read(old));
            return;
        }
    }

    static Map<String, Double> saved(Game game) throws IOException {
        Map<String, Double> chosen = new LinkedHashMap<String, Double>();
        keepOldSettings(game);
        File file = game.settingsFile();
        if (!file.isFile()) return chosen;
        for (String line : Game.read(file).split("\\r?\\n")) {
            int equals = line.indexOf('=');
            if (line.trim().startsWith("#") || equals < 0) continue;
            try {
                chosen.put(line.substring(0, equals).trim(), Double.valueOf(line.substring(equals + 1).trim()));
            } catch (NumberFormatException skipped) {
                // A line someone edited by hand into something else is left out.
            }
        }
        return chosen;
    }

    static void applySaved(Game game) throws IOException {
        Map<String, Double> chosen = saved(game);
        if (!chosen.isEmpty()) apply(game, chosen);
    }

    /** The presets the app comes with, in the order it shows them: name, what it says of it, and what it changes. */
    private static final String[][] CHANGES = {
        // Every effect at the value that switches it off. Moving lights are still lit pixel by pixel and water still
        // ripples smoothly: no setting reaches those.
        {"Off", "Every effect off, to compare with the game's own look.",
            "c_pieces=0 c_burst=0 c_soot=0 c_worn=0 c_drips=0 c_damp=0 c_waterLight=0 c_place=0 c_skyEase=0 c_halfLight=0 c_night=0 c_glow=0 c_clarity=0 c_film=0 c_colour=1 c_focus=0 c_motion=0 c_corners=0 c_occlusion=0 c_shadows=0 c_bounce=0 c_haze=0 c_shafts=0 c_dust=0 c_shimmer=0 c_flicker=0 c_embers=0 c_mist=0 c_wet=0 c_lightColour=1 c_lightContrast=1 c_upLight=0 c_relief=0 c_mapRelief=0 c_depthMap=0 c_depthShadow=0 c_mapGlow=0 c_torchRelief=0 c_torchFacing=0 c_torchGlow=0 c_torchShine=0 c_shine=0 c_mirror=0 c_waves=0 c_bedLight=0 c_lava=0 c_ooze=0 c_glint=0 c_side=0 c_backlight=0 c_cel=0 c_paper=0 c_standee=0 c_pop=0 c_halftone=0 c_wallChips=0 c_solidMonsters=0 c_cubeBurst=0 c_soft=0 c_flames=0 c_rim=0 c_bubbles=0 c_lavaDepth=0 c_lavaLight=0 c_falls=0 c_fallDepth=0 c_churn=0 c_fireMirror=0 c_spray=0 c_rings=0 c_ice=0 c_frost=0 c_slide=0 c_smooth=0 c_texSmooth=0 c_spriteSmooth=0 c_torchGlint=0 c_shore=0 c_offScreen=0 c_flame=0 c_highlights=0 c_hdr=0 c_hdrGlow=0 c_hdrBright=1 c_flameGlow=0 c_spread=0 c_mapShade=0 c_mapMirror=0 c_taa=0 c_upscale=0 c_solidTorches=0 c_torchFlames=0 c_solidItems=0 c_solidHeld=0 c_gridShadows=0 c_gridModels=0 c_contact=0 c_texelLight=0 c_horizonAO=0 c_temporal=0 c_projectiles=0 c_solidPots=0 c_fireFlames=0 c_blasts=0 c_solidPlants=0 c_puffs=0 c_gameHalos=1"},
        // Three quarters of the window each way, for FSR to draw up. Frames are still blended: FSR needs clean edges.
        {"Handheld", "The lightest HD look: a smaller picture drawn up to the screen with FSR, for a handheld or an old laptop.",
            "c_canvas=0.75 c_upscale=1 c_upSharp=1 c_bounce=0 c_shadows=0 c_wet=0 c_shafts=0 c_mirror=0 c_occlusion=0 c_dust=0 c_embers=0 c_focus=0 c_depthMap=0 c_mist=0 c_hdr=0"},
        // No shadows, reflections, bounce, depth or corner shading.
        {"Performance", "Only what costs little: no shadows, reflections or shade in corners.",
            "c_canvas=1 c_bounce=0 c_shadows=0 c_wet=0 c_shafts=0 c_mirror=0 c_occlusion=0 c_dust=0 c_embers=0 c_focus=0 c_depthMap=0 c_mist=0"},
        // The game's own picture has about twice the window's pixels, and that costs more than any effect.
        {"Balanced", "The full look drawn at the window's own size: much quicker, and hard to tell from Full.",
            "c_canvas=1"},
        // The shaders' own values.
        {"Full", "Delver HD as it comes.",
            ""},
        // Near Minecraft's shader packs with a converted pack.
        {"Natural", "Near-white light, plainer stone and deeper shade, with less glow. Good with converted Minecraft packs.",
            "c_colour=0.85 c_film=0.8 c_glow=0.5 c_clarity=0.2 c_depthShadow=0.85 c_occlusion=4 c_lightColour=0.35 c_lightContrast=1.3 c_shadows=0.8 c_torchFacing=1 c_place=0.2 c_night=0.2 c_hdrGlow=0.6 c_mapShade=0.65"},
        {"Cinematic", "A film look: soft distance, thick air, dark corners and a little streaking.",
            "c_focus=0.9 c_film=0.85 c_corners=0.45 c_haze=0.03 c_mist=0.2 c_glow=1.1 c_motion=0.4 c_dust=2.2 c_shafts=1"},
        {"Moody", "Darker and heavier: deep shadows, black corridors, low mist and restless torchlight.",
            "c_place=0.9 c_night=0.8 c_shadows=0.95 c_occlusion=4.5 c_corners=0.5 c_colour=1 c_mist=0.25 c_torchFacing=1 c_glow=0.7 c_flicker=0.3 c_bounce=0.8 c_mapShade=0.85 c_backlight=0.3"},
        {"Subtle", "Close to the game's own look, with better light: no mist or dust, little gloss, less glow.",
            "c_place=0.25 c_night=0.25 c_mist=0 c_dust=0 c_wet=0.15 c_damp=0.6 c_waterLight=0.6 c_focus=0 c_haze=0.01 c_shimmer=0.5 c_embers=0.5 c_bounce=0.8 c_film=0.4 c_corners=0.15 c_depthMap=0.06 c_flames=0.6 c_flicker=0.1 c_torchRelief=1.6 c_clarity=0.15 c_hdrGlow=0.5 c_hdrBright=1.5 c_mapShade=0.3 c_soot=0.6 c_worn=0.5 c_wallChips=0.5 c_fireMirror=0.7"},
        {"Steady", "The full look with the air, light and picture held still, for anyone that movement tires or sickens.",
            "c_shimmer=0 c_flicker=0 c_motion=0 c_focus=0 c_waves=0.008 c_drips=0 c_embers=0.5 c_dust=0.8"},
        {"Solid", "Solid monsters that sway as they step, in richer colour; shots knock more off the walls.",
            "c_solidMonsters=1 c_monsterTurn=12 c_monsterWobble=14 c_swaySteps=1 c_cubeBurst=1 c_wallChips=2 c_pop=0.35 c_rim=1"},
        {"Comic", "Monsters in ink lines, flat shade and printed dots, in strong colour.",
            "c_cel=1 c_halftone=0.6 c_pop=0.9 c_colour=1.35 c_film=0.35 c_clarity=0.45 c_focus=0 c_dust=0 c_mist=0 c_haze=0.01 c_night=0 c_corners=0.15 c_wallChips=2"},
        {"Papercraft", "Monsters are paper cut-outs standing on card.",
            "c_standee=1 c_pop=0.4 c_focus=1 c_film=0.5 c_lightColour=0.7 c_mist=0 c_dust=0.6 c_corners=0.4 c_night=0.1 c_place=0.2 c_relief=0.09"},
        {"Noir", "Nearly black and white: hard shadows, with figures edged in light.",
            "c_backlight=0.5 c_colour=0.5 c_lightColour=0.15 c_lightContrast=1.5 c_shadows=1 c_occlusion=4.5 c_mapShade=0.9 c_spread=0.1 c_corners=0.6 c_film=1 c_place=0 c_night=0 c_mist=0.22 c_haze=0.03 c_shafts=1 c_torchFacing=1 c_glow=1"},
        {"Flooded", "Water at its best: bright reflections of fire and magic, wet stone, drips, rings and spray.",
            "c_mirror=1.3 c_fireMirror=1.7 c_wet=0.75 c_damp=1 c_waves=0.014 c_bedLight=0.8 c_waterLight=1.7 c_rings=1.6 c_drips=2 c_torchGlint=1.6 c_churn=1.5 c_spray=1.6 c_shore=1.3 c_glint=0.8 c_ice=1.4 c_mist=0.2 c_colour=1.1"},
        {"Infernal", "Fire and lava at their fiercest: more glow, embers, soot and heat in the air.",
            "c_hdrBright=2.6 c_hdrGlow=1.3 c_flameGlow=1.8 c_glow=1 c_lavaLight=1.45 c_lavaRelief=1.5 c_bubbles=1.7 c_embers=2.4 c_shimmer=1.8 c_flicker=0.32 c_soot=1.5 c_torchFlames=1.3 c_spread=0.45 c_haze=0.035 c_fireMirror=1.4 c_lightContrast=1.25 c_mapShade=0.75"},
    };

    /** The presets the app comes with, as CHANGES has them: name, what it says, what it changes. */
    static String[][] presets() {
        String[][] copy = new String[CHANGES.length][];
        for (int i = 0; i < CHANGES.length; i++) copy[i] = CHANGES[i].clone();
        return copy;
    }

    /** What the app says of one of its own presets. */
    static String says(String name) {
        for (String[] each : CHANGES) if (each[0].equalsIgnoreCase(name)) return each[1];
        return "";
    }

    /** Every setting's value under a preset the app comes with (low, medium and high are older names). */
    static Map<String, Double> preset(String name) throws IOException {
        String wanted = name.equalsIgnoreCase("low") ? "Performance" : name.equalsIgnoreCase("medium") ? "Balanced"
                : name.equalsIgnoreCase("high") ? "Full" : name;
        for (String[] each : CHANGES) {
            if (!each[0].equalsIgnoreCase(wanted)) continue;
            Map<String, Double> values = new LinkedHashMap<String, Double>();
            for (Setting setting : ALL) values.put(setting.name, shipped(setting));
            values.putAll(fromText(each[2]));
            return values;
        }
        throw new IOException("there is no preset called " + name);
    }

    // ---- Presets to keep and to share -------------------------------------------------------------

    /** Where presets saved from the app are kept: a folder of small text files in the user's own folder. */
    static File presetFolder() {
        return new File(System.getProperty("user.home"), "DelverHD presets");
    }

    static final String EXTENSION = ".hdpreset";

    /**
     * A set of values as text: "name=value" for each setting, one a line. The same text on one line with
     * spaces or semicolons between is read just as well, which is the form for pasting to someone.
     */
    static String toText(Map<String, Double> values, boolean oneLine) {
        StringBuilder text = new StringBuilder(oneLine ? "DelverHD:" : "# A DelverHD preset. Open it from the app's HD settings page.\n");
        for (Setting setting : ALL) {
            Double value = values.get(setting.name);
            if (value == null) continue;
            text.append(setting.name).append('=').append(number(value)).append(oneLine ? ";" : "\n");
        }
        return text.toString();
    }

    /** Reads what toText wrote, in either form. Names it doesn't know and values it can't read are left out. */
    static Map<String, Double> fromText(String text) {
        Map<String, Double> values = new LinkedHashMap<String, Double>();
        text = text.trim();
        if (text.startsWith("DelverHD:")) text = text.substring("DelverHD:".length());
        for (String part : text.split("[;\\s]+")) {
            int equals = part.indexOf('=');
            if (equals <= 0 || part.startsWith("#")) continue;
            Setting setting = named(part.substring(0, equals));
            if (setting == null) continue;
            try {
                values.put(setting.name, Math.max(setting.low, Math.min(setting.high, Double.parseDouble(part.substring(equals + 1)))));
            } catch (NumberFormatException skipped) {
                // Not a number; left out.
            }
        }
        return values;
    }

    static Map<String, Double> read(File file) throws IOException {
        Map<String, Double> values = fromText(Game.read(file).replaceAll("(?m)^#.*$", ""));
        if (values.isEmpty()) throw new IOException(file.getName() + " has no DelverHD settings in it");
        return values;
    }

    /** The setups saved from the app, by name, in name order. */
    static List<String> savedNames() {
        List<String> names = new ArrayList<String>();
        File[] files = presetFolder().listFiles();
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                if (name.endsWith(EXTENSION)) names.add(name.substring(0, name.length() - EXTENSION.length()));
            }
        }
        java.util.Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    static File savedFile(String name) {
        return new File(presetFolder(), name + EXTENSION);
    }

    /** A setup by name: one of the app's own, or one saved from it. */
    static Map<String, Double> setup(String name) throws IOException {
        if (builtIn(name)) return preset(name);
        File file = savedFile(name);
        if (!file.isFile()) throw new IOException("there is no setup called " + name);
        Map<String, Double> values = new LinkedHashMap<String, Double>();
        for (Setting setting : ALL) values.put(setting.name, shipped(setting));
        values.putAll(read(file));
        return values;
    }

    /** Every setup there is to choose: the app's own, then those saved from it. */
    static List<String> setupNames() {
        List<String> names = new ArrayList<String>();
        for (String[] own : CHANGES) if (builtIn(own[0])) names.add(own[0]);
        names.addAll(savedNames());
        return names;
    }

    /** Whether a name means one of the app's own setups. One saved before the app had that name keeps it. */
    static boolean builtIn(String name) {
        for (String[] own : CHANGES) if (own[0].equalsIgnoreCase(name)) return !savedFile(own[0]).isFile();
        return false;
    }

    static File save(String name, Map<String, Double> values) throws IOException {
        String safe = name.replaceAll("[^A-Za-z0-9 ._-]", "").trim();
        if (safe.isEmpty()) throw new IOException("the name has no usable characters");
        File folder = presetFolder();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("could not make " + folder);
        File file = new File(folder, safe + EXTENSION);
        Game.write(file, toText(values, false));
        return file;
    }

    /** What is in the installed mod now, for every setting it has. */
    static Map<String, Double> current(Game game) {
        Map<String, Double> values = new LinkedHashMap<String, Double>();
        for (Setting setting : ALL) {
            Double value = installed(game, setting);
            if (value != null) values.put(setting.name, value);
        }
        return values;
    }
}
