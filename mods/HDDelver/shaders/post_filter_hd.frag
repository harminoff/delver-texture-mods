// Delver HD: the "HD" full-screen filter. Shade in corners and crevices, shadows and hazy air in
// torchlight, soft distance when you look at something near, dust drifting in it, sparks rising from flames, air wavering over flames and lava, mist lying on the floor, light passed on between surfaces, floors that mirror the room, glow round bright things,
// clearer detail, a film-like response to light, a little more colour, darker corners.
//
// The game hands a filter the finished picture (u_texture), three blurred quarter-size copies of it
// (u_texture1 widest, u_texture3 narrowest) and how bright it is where the player stands
// (u_eyeAdaptation, 0 in the dark to about 1 in full light). It gives no depth; the mod's code half
// (src/hddelver, run by a code mod loader) adds it. Without a loader u_depthOn stays 0 and the corner
// shading is skipped.
#ifdef GL_ES
precision mediump float;
#endif

varying vec4 v_color;
varying vec2 v_texCoords;

uniform sampler2D u_texture;
uniform sampler2D u_texture1;
uniform sampler2D u_texture2;
uniform sampler2D u_texture3;

uniform vec2 u_resolution;
// From the code half: the window's size in pixels, for drawing a smaller picture up to it.
uniform vec2 u_window;
uniform float u_eyeAdaptation;
// From the code half: 1 when the picture (and the game's blurred copies of it) keep light brighter than
// full, as c_hdr asks. The world's shaders then leave that light as it is and it is rolled off here.
uniform float u_hdr;
// From the code half: how much of the light where the eye is comes from the open sky, on the game's measure
// for u_eyeAdaptation (0 under a roof; about 0.8 on Delver: Expeditions' land), eased in as that is.
uniform float u_skyLight;

// From the mod's code half. u_lens is the camera's near and far distances and the tangent of half
// its view angle across and up; u_fogReach is where the level's fog becomes solid.
uniform sampler2D u_depth;
uniform float u_depthOn;
uniform vec4 u_lens;
uniform float u_fogReach;
// 0 with the game's own lens. More when the eye is far from what it shows and looks through a long lens
// (Delver 2D's view from above, 20 to 50 tiles off): how much narrower the lens is than an ordinary one.
uniform float u_longLens;

// The distance to size a margin by. Lines walked across the picture start a little off the surface and
// allow a little slack, more the further away, since a pixel covers more of the level there. Through a
// long lens a pixel covers less at the same distance: taken as it stands, 40 tiles off would lift shadows
// near half a tile from the floor they fall on.
float marginAt(float away) {
    return u_longLens > 0.0 ? away * u_longLens : away;
}
// Also from the code half: where the level's nearest fixed lights (torches, lamps) are as the eye sees
// them (across, up, away), nearest first, their colour, and in the colour's alpha their range.
uniform vec3 u_TorchAt[8];
uniform vec4 u_TorchColour[8];
uniform float u_TorchCount;
// From the code half: the nearest figures (monsters, plants, items), as the eye sees them: the middle of
// each one's foot (across, up, away) and how wide it is; and how tall, and how solid (1 a body, less a
// plant). Without the code half the count stays 0.
uniform vec4 u_FigureAt[16];
uniform vec3 u_FigureTall[16];   // how tall; how solid (faded); how far it is one of the figures (faded)
uniform float u_FigureCount;
// From the code half: the tops of the nearest solid torches' sticks, as the eye sees them, and how big
// each one's flame is. Without the code half the count stays 0.
uniform vec4 u_FlameAt[32];
uniform float u_FlameCount;
// From the code half: the nearest glowing bolts of magic, whose flat pictures it hides while the frame is
// drawn: where each is as the eye sees it (w: how big), the way it flies (as far as a few frames take it),
// and its colour.
uniform vec4 u_BoltAt[8];
uniform vec3 u_BoltWay[8];
uniform vec3 u_BoltColour[8];
uniform float u_BoltCount;
// Also the nearest glowing sparks (their flat pictures hidden): where, how big, the way they move, and
// their colour as bright as they still are; and bursts where bolts have hit: where, how far through (w,
// 0 to 1), and colour.
uniform vec4 u_SparkAt[32];
uniform vec3 u_SparkWay[32];
uniform vec3 u_SparkColour[32];
uniform float u_SparkCount;
uniform vec4 u_BurstAt[4];
uniform vec3 u_BurstColour[4];
uniform float u_BurstCount;
// Explosions as the eye sees them (w: how far through, 0 to 1); and each one's size, a number of its own, its colour.
uniform vec4 u_BlastAt[4];
uniform vec3 u_BlastLook[4];
uniform float u_BlastCount;
uniform vec4 u_BeamAt[6];
uniform vec4 u_BeamTail[6];
uniform vec4 u_BeamColour[6];
uniform float u_BeamCount;
uniform vec4 u_PuffAt[24];
uniform vec4 u_PuffColour[24];
uniform vec2 u_PuffInfo[24];
uniform float u_PuffCount;
uniform float u_FlameKind[32];   // each flame's colour: 0 a fire's, 1 blue, 2 green, 3 purple, 4 teal; up to 0.4 more as a loose one cools; and 8 more for a blaze (blazeLight)
uniform vec2 u_FlameBeat[32];   // how the game's halo round each flame is swelling (about -1 to 1), or half a blaze's width as a part of its height; its own time
// Which way is up in the level, as the eye sees it; all zero without the code half.
uniform vec3 u_up;
// From the code half: how rough the floors are, when a texture mod's maps say (1 for rough stone, which
// mirrors nothing); 0 when nothing says.
uniform float u_roughFloors;
uniform float u_grime;   // 1 in Doom's levels (Doom Delver's), 0 in Delver's own: how much of the grime grade below they get
// How high the eye is above where the mist lies (the lowest floor near by), in tiles, and the colour
// of the level's fog.
uniform float u_eyeHeight;
uniform vec3 u_fogTone;
// Where the eye is in the level, how to turn a direction seen from the eye into one in the level,
// and the game's clock in seconds: for things that stay put in the level as the eye moves.
uniform vec3 u_eyeAt;
// From the code half: a map of the tiles round the eye, one texel a tile: red where a floor is ice,
// green in cold places, blue the floor's height (2 tiles down to 4 up). u_iceOrigin is the level place of its corner, and 1 when there is one.
uniform sampler2D u_iceMap;
uniform vec3 u_iceOrigin;
uniform mat3 u_toWorld;
// From the code half: the tiles round the eye, 64 across, four texels a tile each way (models stand in them too): how low its floor goes (red and
// green, a 16-bit number) and how high its ceiling (blue and alpha), in 1/512 tiles from 64 down; a solid
// wall has its floor above its ceiling. u_gridOrigin is the level place of its corner, and 1 when there is one.
uniform sampler2D u_gridMap;
uniform vec3 u_gridOrigin;
// From the code half: the light lit stone throws back and how open each tile is (the upper half), and what
// each tile looks like from afar (the lower half), one texel a tile round the eye. u_spreadOrigin is the
// level place of its corner, and 1 when there is one.
uniform sampler2D u_spreadMap;
uniform vec3 u_spreadOrigin;
// From the code half: what lies near each tile round the eye, one texel a tile: red how near water is
// (1 on it, a quarter less each tile away), green how high that water's surface is (8 tiles down to 8 up).
// u_fieldOrigin is the level place of its corner, and 1 when there is one. main.frag reads it too.
uniform sampler2D u_fieldMap;
uniform vec3 u_fieldOrigin;
uniform float u_clock;
// Shade kept from frame to frame (the code half's ShadeHistory): in the shading pass (u_pass 1) last
// frame's is u_history; in the filter proper this frame's, blended, is u_shade. u_jitter turns the
// samples a little differently each frame, so that blended they are finer than any one frame.
uniform float u_pass;
uniform sampler2D u_history;
uniform float u_historyOn;
// The picture kept from frame to frame (the code half's ColourHistory): in the colour pass (u_pass 2) last
// frame's finished picture, which this frame's is blended with; 1 in u_colourOn when there is one.
uniform sampler2D u_colourHistory;
uniform float u_colourOn;
uniform sampler2D u_shade;
uniform float u_shadeOn;
uniform vec2 u_shadeSize;   // its size in pixels: half the screen's each way
// The soft light worked out at half the screen's size each way (the code half's HalfLight), a quarter of the
// work: in u_pass 3 the haze round torches, and how far away each pixel is; in u_pass 4 the light passed on
// between surfaces, and the mist. The filter proper reads them back following the depth (u_lightOn 1).
uniform sampler2D u_lightA;
uniform sampler2D u_lightB;
uniform vec2 u_lightSize;
uniform float u_lightOn;
uniform vec2 u_jitter;
// How far away the middle of the view is, eased over time: where the eye is taken to be focused.
uniform float u_focus;
// Where the eye was a frame ago, and how to turn a direction in the level into one seen from there.
uniform vec3 u_prevEye;
uniform mat3 u_prevToView;
// The nearest flames and lava as the eye sees them (across, up, away), and in w how wide each is.
uniform vec4 u_HeatAt[8];
uniform float u_HeatCount;
// From the code half: where the nearest waterfalls land, as the eye sees them (across, up, away).
uniform vec4 u_SprayAt[8];
uniform float u_SprayCount;
uniform vec3 u_SprayLight[8];   // the light on each of those falls, which its spray takes

// The strength of each effect. 0 switches one off.
const float c_clarity = 0.30;     // local contrast: the picture against its narrow blur
const float c_glow = 0.85;        // light spilling from bright things
const float c_glowFrom = 0.42;    // how bright something must be to glow
const float c_film = 0.65;        // how much of the film-like curve to apply
const float c_exposure = 1.45;    // brightness going into that curve
const float c_skyEase = 1.0;      // under an open sky lit as day, how far that brightness eases back to the picture's own (needs the code half); 0 keeps it the same everywhere
const float c_colour = 1.14;      // 1 leaves colour as it is
const float c_place = 0.5;        // the place's own tone: the hue of the level's fog in the shade, a little of its opposite in the light (needs the code half)
const float c_night = 0.35;       // the eye in the dark: where there is little light about you, the darkest parts lose their colour and lean blue
const float c_corners = 0.30;     // how much darker the corners get
const float c_lift = 0.0;         // brighter darks, for a dim screen or tired eyes: the darkest half of the picture is lifted and the light left as it is; 0 is off
const float c_colourAid = 0.0;    // for eyes that tell some colours apart poorly: 0 off, 1 red-weak (protan), 2 green-weak (deutan), 3 blue-weak (tritan); the differences those eyes miss are moved into colours they see
const float c_grime = 1.0;        // Doom's levels (with Doom Delver): darkness that shows dirt rather than black, olive-brown shadows and worn colour; 0 grades them as Delver's own
const float c_occlusion = 3.2;    // shade where surfaces meet (needs the code half)
const float c_occlusionReach = 0.9;
const float c_temporal = 1.0;     // 1 keeps shade and shadow from frame to frame and blends them, so they are smoother and steadier; 0 works them out afresh each frame; read by the code half
const float c_taa = 1.0;          // 1 smooths the edges of everything by moving the picture a fraction of a pixel each frame and blending each frame with the last ones (needs the code half and OpenGL 4.1); 0 leaves each frame as it is; read by the code half
const float c_taaBlend = 0.1;     // how much of the picture each new frame counts for: lower is smoother and steadier, higher follows what moves more closely
const float c_temporalBlend = 0.15;   // how much of the shade each new frame counts for (lower is smoother but slower to follow what moves)
const float c_horizonAO = 1.0;    // 1 works out that shade from how high the surroundings rise round each point (GTAO): exact creases, no dark rims; 0 the older count of nearby surfaces   // how far, in tiles, a surface shades its neighbours
const float c_haze = 0.020;       // glow in the air round torches (needs the code half); 0 switches it off
const float c_shafts = 0.6;       // how far things standing in front of a torch cut into that glow
const float c_shadows = 0.5;      // how dark the shadows are that things cast in torchlight; 0 switches them off
const float c_wet = 0.18;         // how strongly floors mirror the room (needs the code half); 0 switches it off
const float c_mapMirror = 1.0;   // how much a reflection that leaves the screen is drawn from the level's map instead, in the colour of the wall or ceiling it meets (needs the code half); 0 lets it fade out
const float c_wetReach = 7.0;     // how far away, in tiles, something can be and still show in a floor
const float c_fireMirror = 1.0;   // how brightly flames, bolts and beams of magic show in wet floors and ice (and, in water.frag, in water; keep the two the same); needs the code half; 0 leaves them out
const float c_damp = 1.0;         // 1 makes the floor beside water wet, mirroring the room clearly (main.frag darkens it and makes it shine); 0 leaves it dry
const float c_halfLight = 1.0;    // haze, mist and the light passed on between surfaces worked out at half the screen's size each way, a quarter of the work, and filled out again along the depth (needs the code half); 0 works them out for every pixel
const float c_bounce = 1.0;       // how much light and colour a surface picks up from lit ones beside it; 0 switches it off
const float c_bounceReach = 1.8;  // how far, in tiles, that light carries
const float c_mist = 0.15;        // how thick the mist lying on the floor is (needs the code half); 0 switches it off
const float c_mistHeight = 0.35;  // how high above the floor, in tiles, the mist thins to about a third
const float c_dust = 1.6;         // how bright the dust drifting in torchlight is (needs the code half); 0 switches it off
const float c_shimmer = 1.0;      // how much the air wavers above flames and lava (needs the code half); 0 switches it off
const float c_focus = 0.6;        // how much things well beyond what you look at go soft (needs the code half); 0 switches it off
const float c_motion = 0.0;       // how much the picture streaks as the view turns (needs the code half); 0 is off
const float c_upscale = 1.0;      // with c_canvas below 1, 1 draws the smaller picture up to the window with AMD's FSR 1 (edges kept sharp and clean), 0 simply stretches it (needs the code half)
const float c_upSharp = 0.8;      // how much FSR sharpens the picture it has drawn up; 0 not at all
const float c_smooth = 1.0;       // how much the edges of things are smoothed (needs the code half); 0 leaves them stepped
const float c_ice = 1.0;          // how clearly ice floors mirror the room (needs the code half); 0 switches it off
const float c_torchFlames = 1.0;  // how bright the living flames on solid torches and fires burn (and, in water.frag, their reflections; keep the two the same): less is dimmer and a deeper orange; 0 leaves the picture's few flame pixels; read by the code half too
const float c_solidItems = 1.0;   // 1 makes items lying about small solid models, turning slowly; 0 leaves them flat pictures; read by the code half
const float c_solidHeld = 1.0;    // 1 makes what is held in the hand a solid model; 0 leaves it a flat picture; read by the code half
const float c_solidPots = 1.0;    // 1 makes pots, urns and eggs round solid shapes wrapped in their own picture; 0 leaves them flat pictures; read by the code half
const float c_solidPlants = 1.0;  // 1 makes grass, weeds and hanging plants near the eye two crossed solid layers of their picture, the same from every side; 0 leaves them flat pictures; read by the code half
const float c_fireFlames = 1.0;   // whatever burns (monsters, the player, fires, doors, crates, braziers, camp fires) gets sheets of living fire in place of the game's flat puffs, and an enchanted weapon's hit a flare; 0 leaves the pictures; read by the code half
const float c_looseFlames = 1.0;  // how big the licks of flame that tear off torches now and then are (the game's flat red puffs, drawn as living flames; needs c_torchFlames and c_solidTorches); 0 leaves them out; read by the code half
const float c_gameHalos = 0.0;     // 1 keeps the game's halos round its lights (the round glow with a hard edge, shown with its Shadows option on); 0 hides them, leaving its Shadows option as it is; read by the code half
const float c_canvas = 0.0;        // how big the picture the game draws into is, in windows: 0 is the game's own size (the next powers of two above the window, often over twice its pixels: smoothest and slowest), 1 is the window's exactly, less is quicker and softer; read by the code half
const float c_hdr = 1.0;           // 1 keeps light brighter than full in the picture the game draws into, so a flame or lava outshines a lit wall and glows by how bright it really is; 0 cuts it off at full as the game does; read by the code half
const float c_hdrGlow = 1.0;       // how much more glow there is from light brighter than full (with c_hdr): 0 glows no more than a full white
const float c_hdrBright = 2.0;     // with c_hdr: how many times brighter than its colours the living flames are taken to be for the glow; keep it the same as in main.frag
const float c_drips = 1.0;         // how often a drop falls from the roof into water near you and rings it; 0 is never; read by the code half
const float c_blasts = 1.0;        // 1 draws explosions (bombs, fire wands) as balls of fire that flash, swell, cool and go to soot; 0 leaves the game's flat picture; read by the code half
const float c_puffs = 1.0;         // 1 draws puffs of dust and smoke as soft lumpy balls of smoke, thinning out where they meet a wall or the floor; 0 leaves the game's flat puffs; read by the code half
const float c_pieces = 1.0;        // 1 makes the bits that fly off broken barrels, crates, pots and snapped arrows solid: they tumble as they fly and lie flat where they land; 0 leaves the game's flat pictures; read by the code half
const float c_solidMonsters = 1.0; // 1 makes monsters solid figures built from their pictures, as the held weapon is: rounded, turned to the eye a little late and leaning as they walk; 0 leaves the game's flat pictures; read by the code half
const float c_monsterTurn = 30.0;  // how far solid monsters stand turned from facing the eye, in degrees, so a side shows; 0 faces them straight on; read by the code half
const float c_monsterRight = 0.0;  // 1 turns solid monsters' right side forward; 0 their left (the weapon arm, in most pictures); read by the code half
const float c_monsterWobble = 0.0; // how far solid monsters sway to either side and back, slowly, in degrees, so each edge shows in turn; 0 is still; read by the code half
const float c_swaySpeed = 2.0;     // how fast solid monsters sway: 1 is once each way in about four seconds, 2 twice as fast; read by the code half
const float c_swaySteps = 1.0;     // 1 makes solid monsters sway in time with their walking steps, and only while they walk (the sway speed is then not used); 0 sways them by the clock; read by the code half
const float c_cubeBurst = 1.0;     // 1 makes a solid monster burst into the blocks it is made of as it dies (its body is not left); 0 leaves the game's death; read by the code half
const float c_monsterDepth = 1.5;  // how deep solid monsters are: 1 is a rounded body, 2 twice as deep; read by the code half
const float c_wallChips = 1.0;     // how many chips shots, bolts, blasts and arrows knock off the walls, floors and ceilings they hit, in the surface's own colours; 0 none; read by the code half
const float c_burst = 1.0;         // 1 bursts a monster the game gives no death (it would only vanish) into chunks of its own picture, and a ghost into a drift of glowing motes; 0 leaves them vanishing; read by the code half
const float c_projectiles = 1.0;   // 1 makes arrows and thrown things solid, pointing the way they fly, and bolts of magic glowing cores with streaks behind them; 0 leaves them flat pictures; read by the code half too
const float c_solidTorches = 1.0; // 1 makes torches solid little models with depth, lit like the walls; 0 leaves them flat pictures; read by the code half
const float c_slide = 0.8;        // how slippery ice is to walk on, 0 not at all; read by the code half, which sets it
const float c_frost = 1.0;        // how much frost grows on walls in cold places (needs the code half); 0 switches it off
const float c_spray = 1.0;        // how much spray rises where waterfalls land (a ragged crown of splash along the foot, mist round it, drops flung out in arcs), and how bright the gobs thrown up where a fall of lava lands (needs the code half); 0 switches them off
const float c_embers = 1.0;       // how bright the sparks rising from flames and lava are (needs the code half); 0 switches them off
const float c_lavaLight = 1.0;    // how brightly lava lights what is round it; read by the code half, which gives the light
const float c_flicker = 0.18;     // how much torchlight wavers; read by the code half, which does the wavering
const float c_shadowReach = 2.5;
const float c_contact = 1.0;      // 1 works out what the screen adds to torch shadows as short, soft contact shadows walked pixel by pixel; 0 the older longer march
const float c_contactReach = 1.2; // how far, in tiles, those contact shadows reach (with the level map on; without it they reach c_shadowReach)
const float c_surfaceGap = 0.3;   // how near a surface (in tiles) what is in the map stops shading it: what it is part of or set against
const float c_gridModels = 1.0;    // fixed models (columns, arches) in the level map too, so they shade from it wherever they are: darker, truer niches; 0 leaves them to the screen
const float c_torchGap = 0.15;    // how near a torch (in tiles) things stop shading it: what it hangs on or is set in is not in the way
const float c_gridShadows = 1.0;  // torch shadows from the level's own walls, floors and ceilings, followed tile by tile: they stay put wherever you look from; 0 works them out from the screen alone
const float c_keepsLit = 0.9;     // how bright a pixel is (0 to 1) before it starts to keep its light against shade and shadow: flames should, torchlit walls should not
const float c_thick = 0.45;      // how thick a thing on screen is taken to be when it is in the way of torchlight, in tiles
const float c_flame = 0.12;      // how wide a torch's flame is, in tiles: wider makes shadows softer the further they fall from what casts them

// Nearer the eye than this, in tiles, is what is held in the hand. It is drawn into the same picture as
// the room, but it casts no shadow there, isn't mirrored in the floor, and isn't shaded by the room.
const float c_hand = 0.6;  // how far, in tiles, from a surface something can be and still shade it

// Light above a threshold, squared so that it comes in gently. Brighter than full (only with c_hdr) it
// glows more again, up to c_hdrGlow more, easing off so a blinding flash doesn't wash out the screen.
vec3 bright(vec3 colour) {
    vec3 over = max(colour - c_glowFrom, 0.0) / (1.0 - c_glowFrom);
    vec3 up = min(over, 1.0);
    vec3 beyond = max(over - 1.0, 0.0);
    return up * up + c_hdrGlow * beyond / (1.0 + beyond);
}

// Light past full brightness rolled off towards full, as the world's shaders do when the picture can't
// keep it: below 0.8 nothing changes.
vec3 rolledOff(vec3 c) {
    vec3 over = max(c - 0.8, 0.0);
    return min(c, 0.8) + 0.2 * (1.0 - exp(-over / 0.2));
}

// The ACES film curve as fitted by Krzysztof Narkowicz: soft shoulder, firm toe.
// For eyes weak in one kind of cone. The colour is taken to what the three kinds of cone catch, the
// weak kind is filled in from the other two as such an eye does (Vienot, Brettel and Mollon's figures),
// and what was lost on the way is put into the colours that eye still tells apart (Fidaner's daltonize).
vec3 aided(vec3 c) {
    vec3 cones = vec3(dot(c, vec3(17.8824, 43.5161, 4.11935)), dot(c, vec3(3.45565, 27.1554, 3.86714)), dot(c, vec3(0.0299566, 0.184309, 1.46709)));
    if (c_colourAid < 1.5) cones.x = 2.02344 * cones.y - 2.52581 * cones.z;
    else if (c_colourAid < 2.5) cones.y = 0.494207 * cones.x + 1.24827 * cones.z;
    else cones.z = -0.395913 * cones.x + 0.801109 * cones.y;
    vec3 seen = vec3(dot(cones, vec3(0.0809444479, -0.130504409, 0.116721066)), dot(cones, vec3(-0.0102485335, 0.0540193266, -0.113614708)),
                     dot(cones, vec3(-0.000365296938, -0.00412161469, 0.693511405)));
    vec3 lost = c - seen;
    if (c_colourAid < 2.5) return c + vec3(0.0, 0.7 * lost.r + lost.g, 0.7 * lost.r + lost.b);
    return c + vec3(lost.r + 0.7 * lost.b, lost.g + 0.7 * lost.b, 0.0);
}

vec3 film(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

// A fixed fine pattern, one value per pixel, used to break up bands in dark gradients.
float pattern(vec2 pixel) {
    return fract(sin(dot(pixel, vec2(12.9898, 78.233))) * 43758.5453);
}

// How far from the eye the surface at a point on the screen is, in tiles.
float distanceAt(vec2 at) {
    float depth = texture2D(u_depth, at).r * 2.0 - 1.0;
    return 2.0 * u_lens.x * u_lens.y / (u_lens.y + u_lens.x - depth * (u_lens.y - u_lens.x));
}

// Anti-aliasing on the edges of things only. Delver draws every outline (a pillar against the wall
// behind it, a ledge, a monster) and every crease (where a wall meets the floor) as a hard staircase of
// pixels. Those are where the depth of the picture jumps or bends; inside a surface it doesn't, so the
// pixel-sharp detail of the textures is left as it is. Measured in one over the distance, which runs
// evenly across any flat surface however steeply it is seen. At an edge the picture is blended along
// the edge's own direction, as the FXAA method does.
// Drawing a picture smaller than the window up to the window's size (c_canvas below 1): AMD's FidelityFX
// Super Resolution 1, its edge-adaptive upscale (EASU) as it is, then a sharpen after its RCAS.
//
// Ported from ffx_fsr1.h (FidelityFX Super Resolution 1.0), without the faster paths that need newer GLSL.
// Copyright (c) 2021 Advanced Micro Devices, Inc. All rights reserved.
// Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
// associated documentation files (the "Software"), to deal in the Software without restriction, including
// without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
// copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the
// following conditions: The above copyright notice and this permission notice shall be included in all
// copies or substantial portions of the Software.
// THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT
// LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO
// EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER
// IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE
// USE OR OTHER DEALINGS IN THE SOFTWARE.

vec3 easuTexel(vec2 cell) {
    return texture2D(u_texture, (cell + 0.5) / u_resolution).rgb;
}

float easuLuma(vec3 c) {
    return c.r * 0.5 + c.g + c.b * 0.5;
}

// One of the four bilinear corners round the point: which way the edge runs there and how sharp it is.
void easuSet(inout vec2 dir, inout float len, float w, float lA, float lB, float lC, float lD, float lE) {
    float dc = lD - lC, cb = lC - lB;
    float lenX = max(abs(dc), abs(cb));
    lenX = lenX > 0.0 ? 1.0 / lenX : 0.0;
    float dirX = lD - lB;
    dir.x += dirX * w;
    lenX = clamp(abs(dirX) * lenX, 0.0, 1.0);
    len += lenX * lenX * w;
    float ec = lE - lC, ca = lC - lA;
    float lenY = max(abs(ec), abs(ca));
    lenY = lenY > 0.0 ? 1.0 / lenY : 0.0;
    float dirY = lE - lA;
    dir.y += dirY * w;
    lenY = clamp(abs(dirY) * lenY, 0.0, 1.0);
    len += lenY * lenY * w;
}

// One of the twelve texels, weighed by a lobe stretched along the edge.
void easuTap(inout vec3 sum, inout float weight, vec2 off, vec2 dir, vec2 len2, float lob, float clp, vec3 c) {
    vec2 v = vec2(off.x * dir.x + off.y * dir.y, off.x * -dir.y + off.y * dir.x) * len2;
    float d2 = min(dot(v, v), clp);
    float wB = 2.0 / 5.0 * d2 - 1.0;
    float wA = lob * d2 - 1.0;
    wB *= wB;
    wA *= wA;
    wB = 25.0 / 16.0 * wB - (25.0 / 16.0 - 1.0);
    float w = wB * wA;
    sum += c * w;
    weight += w;
}

vec3 easu(vec2 at) {
    vec2 pp = at * u_resolution - 0.5;
    vec2 fp = floor(pp);
    pp -= fp;
    //    b c
    //  e f g h
    //  i j k l
    //    n o
    vec3 b = easuTexel(fp + vec2(0.0, -1.0)), c = easuTexel(fp + vec2(1.0, -1.0));
    vec3 e = easuTexel(fp + vec2(-1.0, 0.0)), f = easuTexel(fp), g = easuTexel(fp + vec2(1.0, 0.0)), h = easuTexel(fp + vec2(2.0, 0.0));
    vec3 i = easuTexel(fp + vec2(-1.0, 1.0)), j = easuTexel(fp + vec2(0.0, 1.0)), k = easuTexel(fp + vec2(1.0, 1.0)), l = easuTexel(fp + vec2(2.0, 1.0));
    vec3 n = easuTexel(fp + vec2(0.0, 2.0)), o = easuTexel(fp + vec2(1.0, 2.0));
    float bL = easuLuma(b), cL = easuLuma(c), eL = easuLuma(e), fL = easuLuma(f), gL = easuLuma(g), hL = easuLuma(h);
    float iL = easuLuma(i), jL = easuLuma(j), kL = easuLuma(k), lL = easuLuma(l), nL = easuLuma(n), oL = easuLuma(o);

    vec2 dir = vec2(0.0);
    float len = 0.0;
    easuSet(dir, len, (1.0 - pp.x) * (1.0 - pp.y), bL, eL, fL, gL, jL);
    easuSet(dir, len, pp.x * (1.0 - pp.y), cL, fL, gL, hL, kL);
    easuSet(dir, len, (1.0 - pp.x) * pp.y, fL, iL, jL, kL, nL);
    easuSet(dir, len, pp.x * pp.y, gL, jL, kL, lL, oL);

    vec2 dir2 = dir * dir;
    float dirR = dir2.x + dir2.y;
    bool zero = dirR < 1.0 / 32768.0;
    dirR = zero ? 1.0 : inversesqrt(dirR);
    dir.x = zero ? 1.0 : dir.x;
    dir *= dirR;
    len = len * 0.5;
    len *= len;
    float stretch = dot(dir, dir) / max(abs(dir.x), abs(dir.y));
    vec2 len2 = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);
    float lob = 0.5 + ((1.0 / 4.0 - 0.04) - 0.5) * len;
    float clp = 1.0 / lob;

    vec3 sum = vec3(0.0);
    float weight = 0.0;
    easuTap(sum, weight, vec2(0.0, -1.0) - pp, dir, len2, lob, clp, b);
    easuTap(sum, weight, vec2(1.0, -1.0) - pp, dir, len2, lob, clp, c);
    easuTap(sum, weight, vec2(-1.0, 1.0) - pp, dir, len2, lob, clp, i);
    easuTap(sum, weight, vec2(0.0, 1.0) - pp, dir, len2, lob, clp, j);
    easuTap(sum, weight, vec2(0.0, 0.0) - pp, dir, len2, lob, clp, f);
    easuTap(sum, weight, vec2(-1.0, 0.0) - pp, dir, len2, lob, clp, e);
    easuTap(sum, weight, vec2(1.0, 1.0) - pp, dir, len2, lob, clp, k);
    easuTap(sum, weight, vec2(2.0, 1.0) - pp, dir, len2, lob, clp, l);
    easuTap(sum, weight, vec2(2.0, 0.0) - pp, dir, len2, lob, clp, h);
    easuTap(sum, weight, vec2(1.0, 0.0) - pp, dir, len2, lob, clp, g);
    easuTap(sum, weight, vec2(1.0, 2.0) - pp, dir, len2, lob, clp, o);
    easuTap(sum, weight, vec2(0.0, 2.0) - pp, dir, len2, lob, clp, n);
    // Held between the four nearest, so the lobes' dips can't ring.
    vec3 least = min(min(f, g), min(j, k)), most = max(max(f, g), max(j, k));
    return clamp(sum / max(weight, 0.0001), least, most);
}

// The upscaled picture at a point of the window, sharpened after RCAS: each pixel is pushed away from the
// four round it by as much as can be without going past their range. RCAS reads the four from the upscaled
// picture; here they are read from the picture itself, a window's pixel away, which is close at these sizes
// and saves four more upscales.
vec3 upscaledAt(vec2 at) {
    vec3 middle = easu(at);
    if (c_upSharp <= 0.0) return middle;
    vec2 pixel = 1.0 / u_window;
    vec3 up = texture2D(u_texture, at + vec2(0.0, pixel.y)).rgb, down = texture2D(u_texture, at - vec2(0.0, pixel.y)).rgb;
    vec3 left = texture2D(u_texture, at - vec2(pixel.x, 0.0)).rgb, right = texture2D(u_texture, at + vec2(pixel.x, 0.0)).rgb;
    // The limits are found on colours held to full, as RCAS expects; the sharpen is applied to the real ones.
    vec3 lo = clamp(min(min(up, down), min(left, right)), 0.0, 1.0);
    vec3 hi = clamp(max(max(up, down), max(left, right)), 0.0, 1.0);
    vec3 hitMin = lo / (4.0 * hi + 0.0001);
    vec3 hitMax = (1.0 - hi) / min(4.0 * lo - 4.0, vec3(-0.0001));   // never 0 / 0 where all four are at full
    vec3 lobeRGB = max(-hitMin, hitMax);
    float lobe = max(-(0.25 - 1.0 / 16.0), min(max(lobeRGB.r, max(lobeRGB.g, lobeRGB.b)), 0.0)) * c_upSharp;
    return max((lobe * (up + down + left + right) + middle) / (4.0 * lobe + 1.0), 0.0);
}

vec3 smoothedAt(vec2 at) {
    // A picture smaller than the window is drawn up to it with FSR, which keeps edges clean itself.
    if (c_upscale > 0.0 && u_window.x > u_resolution.x * 1.01) return upscaledAt(at);
    vec3 middle = texture2D(u_texture, at).rgb;
    if (c_smooth <= 0.0 || u_depthOn < 0.5) return middle;
    vec2 px = 1.0 / u_resolution;
    float here = 1.0 / distanceAt(at);
    float left = 1.0 / distanceAt(at - vec2(px.x, 0.0)), right = 1.0 / distanceAt(at + vec2(px.x, 0.0));
    float below = 1.0 / distanceAt(at - vec2(0.0, px.y)), above = 1.0 / distanceAt(at + vec2(0.0, px.y));
    float bend = max(abs(left + right - 2.0 * here), abs(above + below - 2.0 * here)) / here;
    float edge = min(smoothstep(0.01, 0.05, bend) * c_smooth, 1.0);
    if (edge <= 0.0) return middle;

    vec3 nw = texture2D(u_texture, at + vec2(-px.x, px.y)).rgb;
    vec3 ne = texture2D(u_texture, at + vec2(px.x, px.y)).rgb;
    vec3 sw = texture2D(u_texture, at + vec2(-px.x, -px.y)).rgb;
    vec3 se = texture2D(u_texture, at + vec2(px.x, -px.y)).rgb;
    vec3 weigh = vec3(0.299, 0.587, 0.114);
    float lnw = dot(nw, weigh), lne = dot(ne, weigh), lsw = dot(sw, weigh), lse = dot(se, weigh), lm = dot(middle, weigh);
    float least = min(lm, min(min(lnw, lne), min(lsw, lse)));
    float most = max(lm, max(max(lnw, lne), max(lsw, lse)));
    // Which way the edge runs: across the change in brightness.
    vec2 along = vec2(-((lnw + lne) - (lsw + lse)), (lnw + lsw) - (lne + lse));
    float soften = max((lnw + lne + lsw + lse) * 0.25 / 8.0, 1.0 / 128.0);
    along = clamp(along / (min(abs(along.x), abs(along.y)) + soften), vec2(-8.0), vec2(8.0)) * px;
    vec3 near = 0.5 * (texture2D(u_texture, at + along * (1.0 / 3.0 - 0.5)).rgb
                     + texture2D(u_texture, at + along * (2.0 / 3.0 - 0.5)).rgb);
    vec3 wide = near * 0.5 + 0.25 * (texture2D(u_texture, at - along * 0.5).rgb + texture2D(u_texture, at + along * 0.5).rgb);
    float lw = dot(wide, weigh);
    vec3 smoothed = (lw < least || lw > most) ? near : wide;
    return mix(middle, smoothed, edge);
}

// Where that surface is, with the eye at the origin looking along z.
vec3 placeAt(vec2 at) {
    float away = distanceAt(at);
    return vec3((at * 2.0 - 1.0) * u_lens.zw * away, away);
}

// A fixed value between 0 and 1 for each pixel, used to stagger samples so that steps don't show.
// Samples are placed the same way at every pixel. Turning them differently at each pixel hides the
// small number of them, but shows as a grid of fine lines when still and as static when moved, both
// worse than the faint banding of leaving them alone; more samples are taken to keep that banding down.
float grain(vec2 at) {
    return 0.5;
}

// Where on the screen a place in front of the eye is seen.
vec2 screenOf(vec3 place) {
    return place.xy / (place.z * u_lens.zw) * 0.5 + 0.5;
}

// Which way the surface at a point faces, from its neighbours; of each pair the one on the same surface.
vec3 facingAt(vec2 at, vec3 here) {
    vec2 texel = 1.0 / u_resolution;
    vec3 left = here - placeAt(at - vec2(texel.x, 0.0));
    vec3 right = placeAt(at + vec2(texel.x, 0.0)) - here;
    vec3 below = here - placeAt(at - vec2(0.0, texel.y));
    vec3 above = placeAt(at + vec2(0.0, texel.y)) - here;
    vec3 across = abs(left.z) < abs(right.z) ? left : right;
    vec3 up = abs(below.z) < abs(above.z) ? below : above;
    vec3 normal = normalize(cross(across, up));
    return dot(normal, here) > 0.0 ? -normal : normal;
}

// Whether a place (as the eye sees it) is on the surface of water, from the map of what lies near each tile.
bool onWaterAt(vec3 here) {
    if (u_fieldOrigin.z < 0.5 || dot(u_up, u_up) < 0.5) return false;
    vec3 world = u_eyeAt + u_toWorld * here;
    vec2 onMap = (world.xz - u_fieldOrigin.xy) / 64.0;
    if (onMap.x < 0.0 || onMap.y < 0.0 || onMap.x > 1.0 || onMap.y > 1.0) return false;
    // The middle of a tile says whether that tile is water itself.
    vec2 field = texture2D(u_fieldMap, (floor(world.xz - u_fieldOrigin.xy) + 0.5) / 64.0).rg;
    return field.r > 0.95 && abs(world.y - (field.g * 16.0 - 8.0)) < 0.15;
}

// Which way a surface faces, for shading it. Water is drawn as two big triangles to a tile, tipped by the swell:
// shaded by those, every one of them shows as a pane of its own. It is level.
vec3 shadedFacing(vec2 at, vec3 here, bool onWater) {
    vec3 facing = facingAt(at, here);
    return onWater && dot(facing, u_up) > 0.9 ? u_up : facing;
}

// Up in the level, as the eye sees it, for figures standing upright.
vec3 levelUp() {
    return dot(u_up, u_up) > 0.25 ? u_up : vec3(0.0, 1.0, 0.0);
}

// Whether a place (as the eye sees it) is on one of the figures. Their flat pictures, turned to the
// eye, cast no shadow from what is on screen: that would be their outline seen from the eye, stretched
// and ragged. They cast one from their shape instead (figureShade). Not just yes or no: the furthest of
// those listed are fading out of the list, and their pictures fade back in as things that cast shadows,
// so nothing changes at a stroke as you walk.
float onFigure(vec3 place, vec3 up) {
    float most = 0.0;
    for (int i = 0; i < 16; i++) {
        if (float(i) < u_FigureCount) {
            vec3 d = place - u_FigureAt[i].xyz;
            float along = dot(d, up);
            // The picture is as wide as it is tall, whatever the body in it: all of it counts.
            // A width below 0 is a torch or a fire: thin, and only its picture.
            float w = u_FigureAt[i].w;
            float aside = w < 0.0 ? -w * 1.5 + 0.03 : max(w * 1.8, u_FigureTall[i].x * 0.85) + 0.08;
            float lowest = w < 0.0 ? 0.2 : -0.06;   // and it hangs above the floor
            if (along > lowest && along < u_FigureTall[i].x * 1.7 + 0.06 && length(d - up * along) < aside) most = max(most, u_FigureTall[i].z);
        }
    }
    return most;
}

// How much of the sky over a point its surroundings hide, as the GTAO method works it out: along four
// lines across the screen, both ways, the highest the surroundings rise is found, and what lies under
// those two horizons and above the surface is the shade. Exact for the crease where a wall meets a floor
// (a quarter of the sky gone, no more), which counting nearby surfaces gets wrong. Things further than
// c_occlusionReach away fade out of it. Pale surfaces get some light back from what shades them. 1 open.
const float AO_PI = 3.14159265;
float horizonOpenness(vec2 at, vec3 here, vec3 normal, bool figures, vec3 up) {
    vec3 view = normalize(-here);
    vec2 reach = min(c_occlusionReach / (here.z * 2.0 * u_lens.zw), vec2(0.12));
    vec2 px = 1.0 / u_resolution;
    float seen = 0.0;
    // In the shading pass, whose result is blended with the frames before it and turned a little each
    // frame, two ways round are enough: over a few frames they come to as many as four did each frame.
    float ways = u_pass > 0.5 && u_historyOn > 0.5 ? 2.0 : 4.0;
    for (int k = 0; k < 4; k++) {
        if (float(k) >= ways) break;
        float angle = (float(k) + 0.5 + u_jitter.x) * AO_PI / ways;
        vec2 d = vec2(cos(angle), sin(angle));
        vec3 dir = vec3(d * u_lens.zw, 0.0);
        dir = normalize(dir - view * dot(dir, view));
        vec3 axis = normalize(cross(dir, view));
        vec3 projected = normal - axis * dot(normal, axis);
        float size = length(projected);
        float n = sign(dot(projected, dir)) * acos(clamp(dot(projected, view) / max(size, 0.0001), -1.0, 1.0));
        float low1 = cos(n - AO_PI * 0.5), low2 = cos(n + AO_PI * 0.5);   // the surface itself, each way: back (1) and on (2)
        float h1 = low1, h2 = low2;
        for (int j = 0; j < 4; j++) {
            float f = (float(j) + 1.0 + u_jitter.y * 0.8) / 4.0;
            vec2 off = d * reach * f * f + d * px * 1.5;
            for (int side = 0; side < 2; side++) {
                vec2 on = side == 0 ? at - off : at + off;
                if (on.x < 0.0 || on.x > 1.0 || on.y < 0.0 || on.y > 1.0) continue;
                vec3 there = placeAt(on);
                if (there.z < c_hand) continue;
                if (figures && onFigure(there, up) > 0.5) continue;
                vec3 to = there - here;
                float span = length(to);
                float c = dot(to / max(span, 0.0001), view);
                float near_ = 1.0 - smoothstep(0.5 * c_occlusionReach, c_occlusionReach, span);
                if (side == 0) h1 = max(h1, mix(low1, c, near_));
                else h2 = max(h2, mix(low2, c, near_));
            }
        }
        float a1 = n + max(-acos(clamp(h1, -1.0, 1.0)) - n, -AO_PI * 0.5);
        float a2 = n + min(acos(clamp(h2, -1.0, 1.0)) - n, AO_PI * 0.5);
        float arc = 0.25 * (-cos(2.0 * a1 - n) + cos(n) + 2.0 * a1 * sin(n))
                  + 0.25 * (-cos(2.0 * a2 - n) + cos(n) + 2.0 * a2 * sin(n));
        seen += size * arc;
    }
    float open = clamp(seen / ways, 0.0, 1.0);
    // As strong as c_occlusion asks; then pale surfaces lit by what is round them (Jimenez's fit).
    open = pow(open, c_occlusion * 0.4);
    // From the softened copy of the picture: the surface's own colour, not its texture's detail, which
    // would print the pattern of the stone (pale faces, dark mortar) into the shade.
    vec3 albedo = texture2D(u_texture2, at).rgb;
    float pale = clamp(dot(albedo, vec3(0.3333)) * 1.6, 0.0, 1.0);
    float a = 2.0404 * pale - 0.3324, b = -4.7951 * pale + 0.6417, c = 2.7552 * pale + 0.6903;
    return max(open, ((open * a + b) * open + c) * open);
}

// 1 in the open, less where nearby surfaces close in: the foot of a wall, a corner, a doorway.
float openness(vec2 at, vec3 here, vec3 normal) {
    // Look round in a spiral, turned differently at each pixel so the pattern doesn't show.
    vec2 reach = min(c_occlusionReach / (here.z * 2.0 * u_lens.zw), vec2(0.12));
    float turn = grain(at) * 6.2831853;
    float closed = 0.0;
    // Figures (monsters, plants, items) are flat pictures turned to the eye: they are not corners, so they
    // neither take this shade nor give it, which would put a dark band across the bottom of each and
    // blocky ghosts of it on what is behind. Each gives a little shade at its foot instead.
    // Only where one is near, so most of the picture pays nothing for them.
    bool figures = false;
    for (int i = 0; i < 16; i++) {
        // Near on screen, at this point's distance: what is looked at round it may be in front of it.
        vec3 middle = u_FigureAt[i].xyz + levelUp() * u_FigureTall[i].x * 0.6;
        if (float(i) < u_FigureCount && middle.z > 0.05
            && length(here.xy - middle.xy * (here.z / middle.z)) < (c_occlusionReach + u_FigureTall[i].x * 1.2 + 0.3) * max(here.z / middle.z, 1.0)) figures = true;
    }
    vec3 up = levelUp();
    float itself = figures ? onFigure(here, up) : 0.0;
    if (itself > 0.99) return 1.0;
    float open = 1.0;
    if (c_horizonAO > 0.0) open = mix(horizonOpenness(at, here, normal, figures, up), 1.0, itself);
    else {
    for (int i = 0; i < 20; i++) {
        float part = (float(i) + 0.5) / 20.0;
        float angle = turn + float(i) * 2.3999632;
        vec3 there = placeAt(at + vec2(cos(angle), sin(angle)) * sqrt(part) * reach);
        float figure = figures ? onFigure(there, up) : 0.0;
        if (figure > 0.99) continue;
        vec3 to = there - here;
        float span = length(to);
        float facing = max(dot(normal, to) / max(span, 0.0001) - 0.12, 0.0);
        closed += (1.0 - figure) * facing * (1.0 - smoothstep(0.35 * c_occlusionReach, c_occlusionReach, span));
    }
    open = mix(clamp(1.0 - c_occlusion * closed / 20.0, 0.0, 1.0), 1.0, itself);
    }
    if (figures) {
        for (int i = 0; i < 16; i++) {
            if (float(i) < u_FigureCount) {
                vec3 d = here - u_FigureAt[i].xyz;
                float along = dot(d, up);
                float aside = length(d - up * along);
                float wide = abs(u_FigureAt[i].w);
                open *= 1.0 - 0.4 * u_FigureTall[i].y * (1.0 - smoothstep(wide * 0.5, wide * 2.0, aside))
                                * (1.0 - smoothstep(0.03, 0.18, abs(along)));
            }
        }
    }
    return open;
}

// Light passed on by nearby surfaces: a wall beside a lit floor picks up some of the floor's light
// and colour, a corner by lava glows red. The surfaces round a point that it faces are looked up in
// the picture (a softened copy, so single texels don't sparkle) and what they show is gathered.
vec3 bounced(vec2 at, vec3 here, vec3 normal) {
    vec2 reach = min(c_bounceReach / (here.z * 2.0 * u_lens.zw), vec2(0.2));
    float turn = grain(at + 0.53) * 6.2831853;
    vec3 gathered = vec3(0.0);
    for (int i = 0; i < 16; i++) {
        float part = (float(i) + 0.5) / 16.0;
        float angle = turn + float(i) * 2.3999632;
        vec2 on = at + vec2(cos(angle), sin(angle)) * sqrt(part) * reach;
        vec3 there = placeAt(on);
        vec3 to = there - here;
        float span = length(to);
        float facing = max(dot(normal, to) / max(span, 0.0001), 0.0);
        // What is held in the hand passes no light on to the room.
        float carries = facing * (1.0 - smoothstep(0.3 * c_bounceReach, c_bounceReach, span)) * step(c_hand, there.z);
        // The widest blur of the picture is read: with the same few places looked at from every pixel, a
        // sharper one would stamp a faint copy of every bright thing at each of them.
        gathered += texture2D(u_texture1, on).rgb * carries;
    }
    return gathered / 16.0;
}

// How much of a point is veiled by mist lying on the floor: 0 none, 1 hidden. The mist is thickest at
// the floor and thins upwards; how much of it a line of sight passes through has an exact sum.
float veiled(vec3 here, float reachOfSight) {
    float fall = 1.0 / c_mistHeight;
    float climb = dot(normalize(here), u_up) * reachOfSight;   // how far the point is above the eye
    // Pits and lava beds lie far below the floor; the mist stops at the floor all the same.
    if (climb < -(u_eyeHeight + 0.3)) {
        reachOfSight *= (u_eyeHeight + 0.3) / -climb;
        climb = -(u_eyeHeight + 0.3);
    }
    float through = fall * climb;
    // The sum, as the mist's thickness at the eye less its thickness at the point: the same as the eye's
    // times (1 - exp(-through)) / through, but with no huge number times a tiny one when the eye is far
    // above the floor (from 30 tiles up those two leave what a float can hold).
    float atEye = exp(-fall * u_eyeHeight);
    float spread = abs(through) < 0.001 ? atEye : (atEye - exp(-fall * (u_eyeHeight + climb))) / through;
    float thickness = c_mist * reachOfSight * spread;
    return 1.0 - exp(-thickness);
}

float chance(vec3 seed) {
    return fract(sin(dot(seed, vec3(127.1, 311.7, 74.7))) * 43758.5453);
}

// Dust drifting in the air, seen only where torchlight catches it. The specks have fixed places in
// the level, so they stay put as the eye moves: the line of sight is met with a stack of sheets
// across whichever of the level's three directions it runs most along, and each sheet is ruled into
// cells, about a third of which hold one slowly wandering speck.
vec3 dust(vec2 at, float reachOfSight) {
    vec3 sight = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    vec3 d = u_toWorld * sight;
    vec3 e = u_eyeAt;
    vec3 size = abs(d);
    float which = 0.0;
    if (size.x >= size.y && size.x >= size.z) { d = d.yzx; e = e.yzx; which = 1.0; }
    else if (size.y >= size.z) { d = d.zxy; e = e.zxy; which = 2.0; }
    const float apart = 0.3;     // between sheets, in tiles
    const float cellSize = 0.2;  // a cell of a sheet, in tiles
    float way = d.z < 0.0 ? -1.0 : 1.0;
    float first = (way > 0.0 ? ceil(e.z / apart) : floor(e.z / apart)) * apart;
    vec3 sum = vec3(0.0);
    for (int k = 0; k < 10; k++) {
        float sheet = first + way * apart * float(k);
        float along = (sheet - e.z) / d.z;
        if (along > reachOfSight || along > 5.0) break;
        if (along < 0.25) continue;
        vec2 on = (e.xy + d.xy * along) / cellSize;
        vec2 cell = floor(on);
        vec3 id = vec3(cell, sheet * 13.0 + which * 57.0);
        float has = chance(id);
        if (has > 0.3) continue;
        vec2 centre = cell + 0.5 + 0.3 * vec2(sin(u_clock * (0.2 + 0.3 * chance(id + 1.0)) + has * 40.0),
                                               cos(u_clock * (0.15 + 0.25 * chance(id + 2.0)) + has * 17.0));
        float off = length(on - centre) * cellSize;
        // A speck is never drawn smaller than about a pixel; one made bigger to be seen is made fainter.
        float real = 0.004 + 0.006 * chance(id + 3.0);
        float shown = max(real, along * u_lens.w / 700.0);
        float speck = (1.0 - smoothstep(shown * 0.4, shown, off)) * min(real * real / (shown * shown) * 6.0, 1.0);
        if (speck <= 0.0) continue;
        vec3 place = sight * along;
        vec3 light = vec3(0.0);
        for (int i = 0; i < 4; i++) {
            if (float(i) < u_TorchCount) {
                float near = max(1.0 - length(u_TorchAt[i] - place) / (u_TorchColour[i].a * 0.55), 0.0);
                light += min(u_TorchColour[i].rgb, vec3(1.0)) * near * near;
            }
        }
        sum += light * speck * (0.6 + 0.4 * sin(u_clock * 1.7 + has * 90.0));
    }
    return sum;
}

// A smooth noise from the same hash: for frost, which needs patches rather than single specks.
float patchy(vec3 at) {
    vec3 corner = floor(at);
    vec3 inside = fract(at);
    inside = inside * inside * (3.0 - 2.0 * inside);
    float a = mix(chance(corner), chance(corner + vec3(1.0, 0.0, 0.0)), inside.x);
    float b = mix(chance(corner + vec3(0.0, 1.0, 0.0)), chance(corner + vec3(1.0, 1.0, 0.0)), inside.x);
    float c = mix(chance(corner + vec3(0.0, 0.0, 1.0)), chance(corner + vec3(1.0, 0.0, 1.0)), inside.x);
    float d = mix(chance(corner + vec3(0.0, 1.0, 1.0)), chance(corner + vec3(1.0, 1.0, 1.0)), inside.x);
    return mix(mix(a, b, inside.y), mix(c, d, inside.y), inside.z);
}

// Spray where a fall lands. Like sparks, it has its place in the level and stays put as the eye moves. The
// fourth number of a fall's place says what it is and which way it faces (see the code half), so everything
// here is thrown from along the foot of its face and out from it, not back through it.
// Water: a crown of splash standing along the foot, ragged along its top and never still, which hides the
// line where the fall meets the pool; a billow of mist round it, rising and thinning; and drops flung out in
// arcs, each drawn out along its way. All of it is white with the air in it, and lit as the fall is or as
// what is seen behind it (seen), whichever is brighter.
// rgb is the light to add, a how much of the picture behind it the spray hides.
// Lava (2 and more) has no mist: it is gobs of the lava itself, fewer and slower, thrown less far, yellow as
// they leave and orange, then red, before they are back. They glow, so they show against the walls and the
// fall's dark crust, not against the bright pool.
vec4 spray(vec2 at, float reachOfSight, vec3 seen) {
    vec3 sight = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    vec3 east = vec3(u_toWorld[0].x, u_toWorld[1].x, u_toWorld[2].x);
    vec3 south = vec3(u_toWorld[0].z, u_toWorld[1].z, u_toWorld[2].z);
    vec4 sum = vec4(0.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) < u_SprayCount) {
            vec3 source = u_SprayAt[i].xyz;
            float along = dot(source, sight);
            if (along < 0.2 || length(source) > reachOfSight + 0.9) continue;
            vec3 from = sight * along - source;
            float rise = dot(from, u_up);
            float aside = length(from - u_up * rise);
            if (rise < -0.3 || rise > 1.0 || aside > 1.3) continue;
            float kind = u_SprayAt[i].w;
            bool lava = kind > 1.0;
            float way = floor((kind - (lava ? 2.0 : 0.0)) * 5.0);
            vec3 outward = way < 0.5 ? east : (way < 1.5 ? -east : (way < 2.5 ? south : -south));
            vec3 wide = way < 1.5 ? south : east;
            if (lava) {
                // A glow hangs over the place, where water has its mist.
                sum.rgb += vec3(1.0, 0.36, 0.06) * 0.06 * exp(-aside * aside * 7.0) * exp(-max(rise, 0.0) * 4.0);
                for (int j = 0; j < 9; j++) {
                    float id = float(i) * 17.0 + float(j) + 300.0;
                    float size = chance(vec3(id, 7.0, 8.0));
                    float turn = u_clock * (0.4 + 0.3 * chance(vec3(id, 1.0, 2.0))) + chance(vec3(id, 3.0, 4.0));
                    float count = floor(turn), life = turn - count;
                    // Thrown up and out, and back down into the pool: the big ones not so far.
                    float thrown = 1.5 + 0.9 * chance(vec3(id, 5.0, 6.0)) - 0.6 * size;
                    float up = life * thrown - life * life * 2.3;
                    if (up < 0.0) continue;
                    float angle = (chance(vec3(id, count, 9.0)) - 0.5) * 2.8;
                    vec3 out_ = (outward * cos(angle) + wide * sin(angle)) * (0.4 - 0.15 * size);
                    vec3 gob = source + wide * (chance(vec3(id, count, 10.0)) - 0.5) * 0.8 - outward * 0.08
                             + u_up * up * 0.5 + out_ * (0.1 + life);
                    float away = length(gob);
                    if (away > reachOfSight + 0.05) continue;
                    // Where it was a moment ago: it is drawn from there to here.
                    vec3 tail = (u_up * (thrown - 4.6 * life) * 0.5 + out_) * 0.05;
                    vec3 off = gob - sight * dot(gob, sight);
                    vec3 across = tail - sight * dot(tail, sight);
                    off -= across * clamp(dot(off, across) / max(dot(across, across), 0.000001), 0.0, 1.0);
                    float shown = max(0.007 + 0.013 * size, away * u_lens.w / 650.0);
                    float seen = (1.0 - smoothstep(shown * 0.3, shown, length(off))) * smoothstep(0.0, 0.04, life);
                    // The small ones cool sooner.
                    float cooled = clamp(life * (2.2 - 1.2 * size), 0.0, 1.0);
                    sum.rgb += mix(vec3(2.0, 1.4, 0.45), vec3(0.9, 0.2, 0.03), cooled * (2.0 - cooled)) * seen;
                }
                continue;
            }
            // White water scatters what light there is, so it shows pale even where the place is dim.
            vec3 light = u_SprayLight[i];
            float amount = dot(light, vec3(0.3333));
            vec3 white = vec3(0.85, 0.9, 0.95)
                       * min(max(mix(vec3(max(amount * 1.6, 0.18)), light * 1.6, 0.35), mix(vec3(dot(seen, vec3(0.299, 0.587, 0.114))), seen, 0.3) * 2.0 + 0.12), vec3(1.15));
            float fog = 0.0;

            // The mist, at the place on the line of sight nearest the foot (or where the line ends, if sooner).
            vec3 in_ = sight * min(along, reachOfSight - 0.03) - source;
            float up = dot(in_, u_up), beside = max(abs(dot(in_, wide)) - 0.4, 0.0), before = dot(in_, outward) + 0.08;
            float billow = patchy(vec3(dot(in_, wide) * 5.0, up * 5.0 - u_clock * 1.1, before * 5.0) + float(i) * 9.0);
            fog += exp(-(beside * beside + before * before) * 9.0) * exp(-max(up, 0.0) * (6.5 - 4.0 * billow))
                 * smoothstep(-0.1, 0.0, up) * (0.25 + 0.75 * billow) * 0.8;

            // The crown: an upright sheet of splash along the foot, just in front of where the water lands
            // (which, thrown clear of the rock, stands between that place and the rock). Where the line of
            // sight goes through it.
            vec3 middle = source + outward * 0.03;
            float facing = dot(sight, outward);
            if (abs(facing) > 0.03) {
                float t = dot(middle, outward) / facing;
                vec3 hit = sight * t - middle;
                float high = dot(hit, u_up), across = dot(hit, wide);
                if (t > 0.0 && t < reachOfSight + 0.03 && abs(across) < 0.56 && high > -0.06 && high < 0.4) {
                    float jag = patchy(vec3(across * 8.0 + float(i) * 5.0, u_clock * 2.6, 1.0));
                    float top = (0.07 + 0.5 * jag * jag * jag + 0.08 * patchy(vec3(across * 23.0, u_clock * 5.0, 7.0)))
                              * (1.0 - smoothstep(0.36, 0.55, abs(across)));
                    float strands = patchy(vec3(across * 38.0, high * 7.0 - u_clock * 5.0, 3.0));
                    fog += (1.0 - smoothstep(top * 0.3, top, high)) * smoothstep(-0.01, 0.03, high) * (0.5 + 0.5 * strands)
                         * 0.85 * smoothstep(0.03, 0.2, abs(facing));
                }
            }            fog = min(fog, 0.8);
            sum.rgb += white * fog;
            sum.a = 1.0 - (1.0 - sum.a) * (1.0 - fog);

            // Drops flung out in arcs.
            for (int j = 0; j < 16; j++) {
                float id = float(i) * 17.0 + float(j);
                float turn = u_clock * (0.9 + 0.6 * chance(vec3(id, 1.0, 2.0))) + chance(vec3(id, 3.0, 4.0));
                float count = floor(turn), life = turn - count;
                float thrown = 0.9 + 1.0 * chance(vec3(id, count, 6.0));
                float high = life * thrown - life * life * 1.9;
                if (high < 0.0) continue;
                float angle = (chance(vec3(id, count, 7.0)) - 0.5) * 2.6;
                vec3 go = (outward * cos(angle) + wide * sin(angle)) * (0.2 + 0.4 * chance(vec3(id, count, 9.0)));
                vec3 drop = source + wide * (chance(vec3(id, count, 8.0)) - 0.5) * 0.9 - outward * 0.08
                          + u_up * high * 0.5 + go * life;
                float away = length(drop);
                if (away > reachOfSight + 0.05) continue;
                // Where it was a moment ago: it is drawn from there to here.
                vec3 tail = (u_up * (thrown - 3.8 * life) * 0.5 + go) * 0.03;
                vec3 off = drop - sight * dot(drop, sight);
                vec3 across = tail - sight * dot(tail, sight);
                off -= across * clamp(dot(off, across) / max(dot(across, across), 0.000001), 0.0, 1.0);
                float shown = max(0.006, away * u_lens.w / 650.0);
                sum.rgb += white * (1.0 - smoothstep(shown * 0.35, shown, length(off))) * smoothstep(0.0, 0.05, life) * 0.9;
            }
        }
    }
    return sum;
}

// Sparks rising from flames and lava. Each source of heat sends up a few, one after another: a spark
// climbs, circling outward a little, and fades as it goes. They have their places in the level, so
// they stay put as the eye moves.
vec3 embers(vec2 at, float reachOfSight) {
    vec3 sight = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    // Two level directions across the floor, as the eye sees them.
    vec3 east = vec3(u_toWorld[0].x, u_toWorld[1].x, u_toWorld[2].x);
    vec3 south = vec3(u_toWorld[0].z, u_toWorld[1].z, u_toWorld[2].z);
    vec3 sum = vec3(0.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) < u_HeatCount) {
            vec3 source = u_HeatAt[i].xyz;
            float wide = u_HeatAt[i].w;
            float along = dot(source, sight);
            if (along < 0.2) continue;
            // Nowhere near this source's column of sparks: nothing to work out.
            vec3 from = sight * along - source;
            float rise = dot(from, u_up);
            if (rise < -0.2 || rise > 2.3 || length(from - u_up * rise) > wide + 0.6) continue;
            for (int j = 0; j < 5; j++) {
                float id = float(i) * 7.0 + float(j);
                float life = fract(u_clock * (0.2 + 0.12 * chance(vec3(id, 1.0, 2.0))) + chance(vec3(id, 3.0, 4.0)));
                float turn = id * 2.4 + life * 3.0;
                vec3 spark = source + u_up * life * (1.2 + 0.8 * chance(vec3(id, 5.0, 6.0)))
                           + (east * cos(turn) + south * sin(turn)) * (wide * 0.5 + 0.25 * life);
                float away = length(spark);
                if (away > reachOfSight + 0.05) continue;
                float shown = max(0.012, away * u_lens.w / 600.0);
                float glow = (1.0 - smoothstep(shown * 0.4, shown, length(cross(sight, spark))))
                           * (1.0 - life) * (1.0 - life) * smoothstep(0.0, 0.08, life);
                sum += mix(vec3(1.0, 0.35, 0.08), vec3(1.0, 0.75, 0.3), 1.0 - life) * glow;
            }
        }
    }
    return sum;
}

// The colour a living flame throws round it, by its kind: a fire's, blue, green, purple, teal.
vec3 flameTint(float colour) {
    return colour < 0.5 ? vec3(1.0, 0.45, 0.12) : colour < 1.5 ? vec3(0.2, 0.45, 1.0) : colour < 2.5 ? vec3(0.3, 1.0, 0.25)
         : colour < 3.5 ? vec3(0.65, 0.2, 1.0) : vec3(0.15, 1.0, 0.65);
}

// The living flames are drawn here, after the game has blurred the picture for the glow, so they would
// give none. With c_hdr each gets a glow of its own: a patch of flame its size on screen, spread near, further
// and far, as the three blurred copies spread the rest of the picture. It is kept apart from the rest of the glow, which is cut off below
// a brightness colour by colour: fire has far more red than green, so cut that way it came out as a red
// disc with an edge. Here it keeps the fire's colour and fades to nothing. The nearer the flame the more
// of the screen its glow covers, so it thins as it spreads, and many flames together ease off towards a
// limit. One hidden at its heart (behind a pillar, round a corner) gives none.
const float c_flameGlow = 1.0;    // with c_hdr: how strong the glow round living flames (torches, fires) is; 0 none
vec3 flamesGlow(vec2 at) {
    vec3 sum = vec3(0.0);
    vec3 up = levelUp();
    float aspect = u_lens.z / u_lens.w;
    for (int i = 0; i < 32; i++) {
        if (float(i) < u_FlameCount) {
            float size = u_FlameAt[i].w;
            vec3 heart = u_FlameAt[i].xyz + up * size * 0.45;
            if (heart.z > 0.1) {
                vec2 on = 0.5 + 0.5 * heart.xy / (heart.z * u_lens.zw);
                vec2 apart = (at - on) * vec2(aspect, 1.0);
                float d2 = dot(apart, apart);
                // How big the flame is on screen, in heights of the screen: about a third of it wide and its full height.
                float s = 0.35 * size / (heart.z * u_lens.w) * 0.5;
                if (d2 < 0.09 + 9.0 * s * s) {
                    float shown = smoothstep(-0.02, 0.02, min(min(on.x, on.y), min(1.0 - on.x, 1.0 - on.y)));
                    if (shown > 0.0) shown *= step(heart.z - 0.15, distanceAt(clamp(on, 0.001, 0.999)));
                    float kind = u_FlameKind[i], beat = u_FlameBeat[i].x;
                    if (kind > 7.5) {
                        kind -= 8.0;
                        beat = 0.0;
                    }
                    float colour = floor(kind + 0.01), cooled = max(kind - colour, 0.0) * 2.5;
                    vec3 fire = colour < 0.5 ? vec3(1.0, 0.55, 0.15) : flameTint(colour);
                    vec3 sigma = vec3(0.08, 0.035, 0.012);
                    vec3 spread = sigma * sigma + 0.5 * s * s;
                    vec3 caught = 1.0 - exp(-s * s / (2.0 * sigma * sigma));
                    float light = dot(caught * exp(-d2 / (2.0 * spread)), vec3(0.55, 0.30, 0.15));
                    sum += fire * light * c_hdrBright * (1.0 + 0.3 * beat) * shown * 0.05 / (0.05 + s) * (1.0 - cooled);
                }
            }
        }
    }
    sum *= c_torchFlames;
    return sum / (1.0 + max(sum.r, max(sum.g, sum.b))) * c_flameGlow;
}

// A fire's colours turned round for blue, green, purple and teal flames, white at the heart.
vec3 flameColoured(vec3 fire, float colour) {
    if (colour > 3.5) return vec3(fire.b * 0.8, fire.r * 0.95, fire.g * 0.7 + fire.r * 0.25);
    if (colour > 2.5) return vec3(0.38 * fire.r + 0.48 * fire.g, 0.7 * fire.b + 0.3 * fire.g * fire.g, 0.95 * fire.r + 0.1 * fire.g);
    if (colour > 1.5) return vec3(fire.g * 0.45, fire.r, fire.b * 0.5 + fire.g * 0.2);
    if (colour > 0.5) return fire.bgr * vec3(0.55, 0.85, 1.1);
    return fire;
}

// Smooth flat noise, 0 to 1, for the licks of a blaze.
float licks(vec2 p) {
    vec2 cell = floor(p), f = p - cell;
    f = f * f * (3.0 - 2.0 * f);
    vec4 k = mod(vec4(cell.x, cell.x + 1.0, cell.x, cell.x + 1.0) * 37.0 + vec4(cell.y, cell.y, cell.y + 1.0, cell.y + 1.0) * 71.0, 289.0);
    k = fract(mod((k * 34.0 + 1.0) * k, 289.0) * 0.0243902439);
    return mix(mix(k.x, k.y, f.x), mix(k.z, k.w, f.x), f.y);
}

// The colour of fire by how hot it is: red where it goes out, then orange, yellow, and near white past 1.
vec3 fireAt(float heat) {
    vec3 fire = mix(vec3(0.75, 0.12, 0.01), vec3(1.0, 0.42, 0.06), smoothstep(0.35, 0.75, heat));
    fire = mix(fire, vec3(1.0, 0.72, 0.22), smoothstep(0.75, 1.1, heat));
    return mix(fire, vec3(1.0, 0.93, 0.7), smoothstep(1.1, 1.5, heat));
}

// How far out a blast's ball of fire has swelled, for its size and how far through it is.
float blastReach(float size, float age) {
    float left = 1.0 - min(age * 1.4, 1.0);
    return size * (0.16 + 0.34 * (1.0 - left * left * left));
}

// The light of a blaze, what stands all over something burning: a sheet of fire, hottest low in its middle, torn
// into licks that rise and part as they go. wide is half its width, as a part of its height; own is its own time.
vec3 blazeLight(float x, float y, float wide, float own, float colour, float soft) {
    float clock = u_clock + own;
    float bend = licks(vec2(x * 2.3 + own * 3.1, y * 1.7 - clock * 1.7)) - 0.5;
    vec2 p = vec2(x * 7.0 + own * 7.3 + bend * 2.2 * y, y * 2.6 - clock * 3.0);
    float n = mix(licks(p) * 0.62 + licks(p * 2.1 + vec2(3.7, -clock * 1.3)) * 0.38, 0.5, 0.6 * min(soft, 1.0));
    float edge = abs(x + bend * 0.12) / (wide * (1.0 - 0.35 * clamp(y, 0.0, 1.0)));
    float heat = (1.15 - 0.9 * y - 1.5 * max(y - 0.95, 0.0) - 0.75 * edge * edge * edge + (n - 0.5) * (0.9 + 1.4 * clamp(y, 0.0, 1.0))) * smoothstep(-0.12, 0.12, y);
    float body = smoothstep(0.3 - 0.2 * soft, 0.46 + 0.3 * soft, heat);
    float past = max(abs(x) - wide * 0.6, 0.0);
    float halo = exp(-(past * past * 4.0 + (y - 0.35) * (y - 0.35) * 2.5)) * 0.16;
    return flameColoured(fireAt(heat), colour) * body * 1.15 + flameTint(colour) * halo;
}

// The light of a living flame where a line passes it: x aside and y up from its foot, as parts of its size.
// soft is 0 for the flame itself; more blurs it, as a rippled or rough surface shows it.
vec3 flameLight(float x, float y, vec2 beats, float kind, float soft) {
    // Turned down, a flame burns cooler, deeper in colour, rather than going grey at its heart.
    if (kind > 7.5) {
        vec3 blaze = blazeLight(x, y, beats.x, beats.y, floor(kind - 7.99), soft);
        return blaze * pow(max(blaze / max(max(blaze.r, max(blaze.g, blaze.b)), 0.001), 0.001), vec3(1.2 * max(1.0 - c_torchFlames, 0.0))) * c_torchFlames;
    }
    float clock = u_clock + beats.y;
    float beat = beats.x;
    float sway = (sin(y * 6.0 - clock * 7.0) * 0.6 + sin(y * 11.0 - clock * 11.3 + 1.7) * 0.4)
               * 0.09 * clamp(y, 0.0, 1.2);
    float across = abs(x - sway);
    // It rises and sinks with the halo the game swells round it, so flame, ring and light keep time.
    float tall = 1.0 + 0.45 * beat + 0.04 * sin(clock * 15.7 + 2.0);
    float h = y / tall;
    float width = 0.3 * pow(clamp(1.0 - h, 0.0, 1.0), 0.75) * smoothstep(-0.25, 0.12, h);
    // A loose flame, torn off a torch: a soft drop of fire, round below, which cools as it rises (no white
    // heart, deeper in colour) and is gone.
    float colour = floor(kind + 0.01);
    float cooled = max(kind - colour, 0.0) * 2.5;
    if (cooled > 0.0) {
        width = 0.26 * pow(clamp(1.0 - h, 0.0, 1.0), 0.9) * sqrt(clamp((h + 0.25) * 1.8, 0.0, 1.0));
        soft = max(soft, 0.35);
    }
    float body = (1.0 - smoothstep(width * 0.55 * (1.0 - 0.8 * soft), width + 0.02 + 0.2 * soft, across)) * smoothstep(-0.25, -0.1 + 0.2 * soft, h)
               * (1.0 - smoothstep(0.85 - 0.5 * soft, 1.0 + 0.2 * soft, h));
    float heart = (1.0 - smoothstep(0.0, width * 0.6 + 0.001, across)) * (1.0 - smoothstep(0.1, 0.6, h))
                * smoothstep(-0.2, 0.05, h) * max(1.0 - 2.2 * soft, 0.0);
    vec3 fire = mix(vec3(1.0, 0.62, 0.16), vec3(0.9, 0.22, 0.03), smoothstep(0.2, 0.75, h + 0.7 * cooled));
    fire = mix(fire, vec3(1.0, 0.93, 0.72), heart * max(1.0 - 2.0 * cooled, 0.0));
    float halo = exp(-(x * x * 3.0 + (y - 0.35) * (y - 0.35) * 2.0)) * 0.22 * (1.0 + 0.4 * beat);
    fire = flameColoured(fire, colour);
    vec3 glow = flameTint(colour);
    vec3 light = (fire * body * 1.3 + glow * halo) * (1.0 - cooled * cooled);
    float most = max(light.r, max(light.g, light.b));
    return light * pow(max(light / max(most, 0.001), 0.001), vec3(1.2 * max(1.0 - c_torchFlames, 0.0))) * c_torchFlames;
}

// Living flames on the tops of solid torches. Each is a tongue of fire standing on its stick, turned to
// the eye: widest low down and narrowing to a tip, swaying more the higher it goes, its height
// flickering, white-hot at its heart and yellow, orange and red towards its edges and tip, with a soft
// glow round it. What stands in front of it hides it. behind is how far ahead the surface seen there is.
// In alpha, how much of what is behind it the flame hides: laid on a torchlit wall and hiding nothing, all
// of it would come out white.
vec4 torchFlames(vec2 at, float behind) {
    vec3 ray = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    vec3 up = levelUp();
    vec3 sum = vec3(0.0);
    for (int i = 0; i < 32; i++) {
        if (float(i) < u_FlameCount) {
            vec3 base = u_FlameAt[i].xyz;
            float size = u_FlameAt[i].w;
            // A flame whose whole box (below) is well off this line of sight is passed over at once: the
            // box reaches less than this far from its middle.
            vec3 middle = base + up * size * 0.5;
            float tm = dot(middle, ray);
            float within = size * ((u_FlameKind[i] > 7.5 ? max(u_FlameBeat[i].x + 1.0, 1.5) : 1.5) + 1.9);
            if (dot(middle, middle) - tm * tm > within * within) continue;
            float t = dot(base + up * size * 0.45, ray);
            if (t > 0.05) {
                vec3 off = ray * t - base;
                vec3 rise = normalize(up - ray * dot(up, ray));
                vec3 side = normalize(cross(rise, ray));
                float x = dot(off, side) / size, y = dot(off, rise) / size;
                if (abs(x) < (u_FlameKind[i] > 7.5 ? u_FlameBeat[i].x + 1.0 : 1.5) && y > -0.8 && y < 1.8) {
                    float seen = 1.0 - smoothstep(-0.03, 0.06, t * ray.z - behind);
                    sum += flameLight(x, y, u_FlameBeat[i], u_FlameKind[i], 0.0) * seen;
                }
            }
        }
    }
    float most = max(sum.r, max(sum.g, sum.b)) / max(c_torchFlames, 0.01);   // as bright as it would be at 1
    // A fire is many flames, one behind another: they keep their colour rather than adding up to white.
    sum /= max(1.0, most / 1.5);
    return vec4(sum, 0.8 * smoothstep(0.25, 1.1, most) * min(2.0 * c_torchFlames, 1.0));
}

// Bolts of magic, drawn in place of their flat pictures: a core so hot it is nearly white, a glow of its
// colour round it, and a streak left behind it along its flight, fading as it goes. What stands in front
// of a bolt hides it. behind is how far ahead the surface seen here is.
vec3 bolts(vec2 at, float behind) {
    vec3 ray = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    vec3 sum = vec3(0.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) < u_BoltCount) {
            vec3 head = u_BoltAt[i].xyz;
            float size = u_BoltAt[i].w;
            vec3 trail = -u_BoltWay[i];
            float long_ = length(trail);
            // The nearest the line of sight comes to the streak, from the head back along it.
            vec3 along = long_ > 0.0001 ? trail / long_ : vec3(0.0, 0.0, 1.0);
            // Only in front of the eye: a bolt just loosed from the hand trails back past it, and a line that
            // close is drawn out across the whole screen. The streak stops short of the eye, and the bolt
            // comes in as it leaves the hand.
            if (head.z < 0.3) continue;
            if (along.z < 0.0) long_ = min(long_, (head.z - 0.3) / -along.z);
            float near_ = smoothstep(0.3, 0.8, head.z);
            float facing = dot(ray, along);
            float t0 = dot(head, ray);
            float s = 0.0;
            if (long_ > 0.0001) {
                float denominator = 1.0 - facing * facing;
                s = denominator > 0.0001 ? (facing * t0 - dot(head, along)) / denominator : 0.0;
                s = clamp(s, 0.0, long_);
            }
            vec3 point = head + along * s;
            float t = dot(point, ray);
            if (t > 0.05) {
                float miss = length(ray * t - point);
                float seen = 1.0 - smoothstep(-0.05, 0.08, t * ray.z - behind);
                float fade = long_ > 0.0001 ? 1.0 - s / long_ : 1.0;
                // Thinner and fainter towards the tail.
                float width = size * mix(0.35, 1.0, fade);
                float core = exp(-pow(miss / (width * 0.45), 2.0)) * fade * fade;
                float glow = exp(-miss / (width * 1.6)) * (0.35 + 0.65 * fade);
                vec3 tint = max(u_BoltColour[i], vec3(0.05));
                sum += (mix(tint, vec3(1.0), 0.55) * core * 1.5 + tint * glow * 0.55) * seen * near_;
            }
        }
    }
    return sum * c_projectiles;
}

// Sparks, drawn in place of their flat pictures: each a hot point drawn out along the way it moves, with a
// glow round it. What stands in front of one hides it.
vec3 sparks(vec2 at, float behind) {
    vec3 ray = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    vec3 sum = vec3(0.0);
    for (int i = 0; i < 32; i++) {
        if (float(i) < u_SparkCount) {
            vec3 head = u_SparkAt[i].xyz;
            float size = u_SparkAt[i].w;
            vec3 trail = -u_SparkWay[i];
            float long_ = length(trail);
            vec3 along = long_ > 0.0001 ? trail / long_ : vec3(0.0, 0.0, 1.0);
            // Only in front of the eye: a bolt just loosed from the hand trails back past it, and a line that
            // close is drawn out across the whole screen. The streak stops short of the eye, and the bolt
            // comes in as it leaves the hand.
            if (head.z < 0.3) continue;
            if (along.z < 0.0) long_ = min(long_, (head.z - 0.3) / -along.z);
            float near_ = smoothstep(0.3, 0.8, head.z);
            float facing = dot(ray, along);
            float s = 0.0;
            if (long_ > 0.0001) {
                float denominator = 1.0 - facing * facing;
                s = denominator > 0.0001 ? clamp((facing * dot(head, ray) - dot(head, along)) / denominator, 0.0, long_) : 0.0;
            }
            vec3 point = head + along * s;
            float t = dot(point, ray);
            if (t > 0.05) {
                float miss = length(ray * t - point);
                float seen = 1.0 - smoothstep(-0.03, 0.06, t * ray.z - behind);
                float fade = long_ > 0.0001 ? 1.0 - 0.7 * s / long_ : 1.0;
                // Never thinner than about a pixel, so far sparks still show and don't flicker.
                float width = max(size, t * 1.5 * u_lens.w / u_resolution.y * 2.0);
                float core = exp(-pow(miss / width, 2.0)) * fade;
                float glow = exp(-miss / (width * 3.0)) * fade * 0.25;
                sum += (mix(u_SparkColour[i], vec3(dot(u_SparkColour[i], vec3(0.5))), 0.3) * core * 1.1 + u_SparkColour[i] * glow * 0.6) * seen * near_;
            }
        }
    }
    return sum * c_projectiles;
}

// How far a beam's line is pushed aside, a distance s along it: lightning jumps to a new jagged path many
// times a second. seed is the beam's own number, strand which line of it (its main path or a fork).
float lightningAside(float s, float seed, float step, float strand) {
    float sum = 0.0;
    float scale = 2.6;
    float weight = 1.0;
    for (int o = 0; o < 3; o++) {
        float x = s * scale;
        float cell = floor(x);
        float f = x - cell;
        float a = chance(vec3(cell, seed + strand * 17.0, step)) * 2.0 - 1.0;
        float b = chance(vec3(cell + 1.0, seed + strand * 17.0, step)) * 2.0 - 1.0;
        // Straight between the kinks: lightning's sharp corners, not a soft wave.
        sum += mix(a, b, f) * weight;
        scale *= 2.3;
        weight *= 0.45;
    }
    return sum;
}

// Beams of magic, drawn whole in place of their flat strips: lightning a white-hot crooked line that jumps
// to a new path many times a second with a thinner fork beside it, other beams a rippling core; both inside
// a glow of their colour. It runs from where it was cast to its head, dims after it hits, and what stands in
// front of it hides it. behind is how far ahead the surface seen here is.
vec3 beams(vec2 at, float behind) {
    vec3 ray = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    vec3 sum = vec3(0.0);
    const float nearest = 0.35;
    float jump = floor(u_clock * 18.0);
    for (int i = 0; i < 6; i++) {
        if (float(i) < u_BeamCount) {
            vec3 head = u_BeamAt[i].xyz;
            vec3 tail = u_BeamTail[i].xyz;
            float fade = u_BeamTail[i].w;
            float lightning = mod(u_BeamColour[i].w, 2.0) > 0.5 ? 1.0 : 0.0;
            float seed = floor(u_BeamColour[i].w * 0.5);
            // Only in front of the eye: a beam loosed from the hand starts just at the eye, so what is nearer
            // than a little way off is left out, and it comes in softly from there.
            if (head.z < nearest && tail.z < nearest) continue;
            if (tail.z < nearest) tail = mix(tail, head, (nearest - tail.z) / (head.z - tail.z));
            if (head.z < nearest) head = mix(head, tail, (nearest - head.z) / (tail.z - head.z));
            vec3 run = tail - head;
            float long_ = length(run);
            vec3 along = long_ > 0.0001 ? run / long_ : vec3(0.0, 0.0, 1.0);
            float facing = dot(ray, along);
            float s = 0.0;
            if (long_ > 0.0001) {
                float denominator = 1.0 - facing * facing;
                s = denominator > 0.0001 ? clamp((facing * dot(head, ray) - dot(head, along)) / denominator, 0.0, long_) : 0.0;
            }
            vec3 point = head + along * s;
            float t = dot(point, ray);
            if (t > 0.05) {
                vec3 miss = ray * t - point;
                // Pushed aside across the line of sight, so the crooks show from wherever it is seen.
                vec3 aside = cross(along, ray);
                float asideLength = length(aside);
                aside = asideLength > 0.0001 ? aside / asideLength : vec3(1.0, 0.0, 0.0);
                float width = u_BeamAt[i].w * mix(0.45, 1.0, fade);
                // Its ends are held still: at the hand and where it strikes.
                float held = smoothstep(0.0, 0.35, s) * smoothstep(0.0, 0.35, long_ - s);
                float push = 0.0;
                float fork = 0.0;
                float forkOn = 0.0;
                if (lightning > 0.5) {
                    push = lightningAside(s, seed, jump, 0.0) * 0.07 * held;
                    fork = lightningAside(s, seed, jump, 1.0) * 0.16 * held;
                    forkOn = step(0.45, chance(vec3(seed, jump, 3.0)));
                } else {
                    push = (sin(s * 7.0 - u_clock * 18.0 + seed) * 0.6 + sin(s * 13.0 + u_clock * 11.0) * 0.4) * 0.02 * held;
                }
                float missMain = length(miss - aside * push);
                float missFork = length(miss - aside * fork);
                float seen = 1.0 - smoothstep(-0.05, 0.08, t * ray.z - behind);
                float near_ = smoothstep(nearest, nearest + 0.4, t * ray.z);
                // Never thinner than about a pixel, so a far beam still shows whole.
                float pixel = t * 1.5 * u_lens.w / u_resolution.y * 2.0;
                float coreWidth = max(width * 0.28, pixel);
                float flicker = lightning > 0.5 ? 0.75 + 0.25 * chance(vec3(seed, jump, 7.0)) : 0.9 + 0.1 * sin(u_clock * 31.0 + seed);
                float core = exp(-pow(missMain / coreWidth, 2.0));
                float glow = exp(-missMain / (width * 1.8));
                float forked = exp(-pow(missFork / max(coreWidth * 0.6, pixel), 2.0)) * forkOn * 0.6
                             * smoothstep(0.1, 0.6, s / max(long_, 0.001));
                vec3 tint = max(u_BeamColour[i].rgb, vec3(0.05));
                // White lightning is given the faint blue of a real spark in its glow.
                float white = smoothstep(0.75, 0.95, min(tint.r, min(tint.g, tint.b)));
                vec3 glowTint = mix(tint, vec3(0.55, 0.7, 1.0), white * lightning);
                float bright = flicker * pow(fade, 1.5);
                sum += (mix(glowTint, vec3(1.0), 0.6) * (core + forked) * 1.6 + glowTint * glow * 0.5) * bright * seen * near_;
                // A hot spot where it strikes.
                if (u_BeamAt[i].z > nearest) {
                    vec3 tip = u_BeamAt[i].xyz;
                    float struck = length(ray * dot(tip, ray) - tip);
                    float spot = exp(-struck / (width * 1.5)) * 0.5 + exp(-pow(struck / (width * 0.6), 2.0));
                    float spotSeen = 1.0 - smoothstep(-0.05, 0.08, tip.z - behind - 0.05);
                    sum += mix(glowTint, vec3(1.0), 0.5) * spot * bright * spotSeen * 0.8;
                }
            }
        }
    }
    return sum * c_projectiles;
}

// Smooth lumps for smoke: a value noise in three directions, from 0 to 1.
float lumps(vec3 p) {
    vec3 cell = floor(p);
    vec3 f = p - cell;
    f = f * f * (3.0 - 2.0 * f);
    float a = mix(chance(cell), chance(cell + vec3(1.0, 0.0, 0.0)), f.x);
    float b = mix(chance(cell + vec3(0.0, 1.0, 0.0)), chance(cell + vec3(1.0, 1.0, 0.0)), f.x);
    float c = mix(chance(cell + vec3(0.0, 0.0, 1.0)), chance(cell + vec3(1.0, 0.0, 1.0)), f.x);
    float d = mix(chance(cell + vec3(0.0, 1.0, 1.0)), chance(cell + vec3(1.0, 1.0, 1.0)), f.x);
    return mix(mix(a, b, f.y), mix(c, d, f.y), f.z);
}

// Puffs of dust and smoke, drawn in place of their flat pictures: each a lumpy ball of smoke, lit as the
// place it is in and paler on top, which wears away from the inside as the game fades it (as its picture
// does) and thins out where it meets a wall or the floor. The line of sight through each is followed a
// few steps. Returns the smoke's light (already weighed by how much it hides) and how much it hides.
// behind is how far ahead the surface seen here is.
vec4 puffs(vec2 at, float behind) {
    vec3 ray = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    float sceneT = behind / max(ray.z, 0.001);
    vec3 light = vec3(0.0);
    float hides = 0.0;
    for (int i = 0; i < 24; i++) {
        if (float(i) < u_PuffCount) {
            vec3 middle = u_PuffAt[i].xyz;
            float r = u_PuffAt[i].w;
            float t0 = dot(middle, ray);
            float apart2 = dot(middle, middle) - t0 * t0;
            if (t0 > 0.05 && apart2 < r * r) {
                float half_ = sqrt(r * r - apart2);
                float tIn = max(t0 - half_, 0.05);
                float tOut = min(t0 + half_, sceneT);
                if (tOut > tIn) {
                    float seed = u_PuffInfo[i].x;
                    float age = u_PuffInfo[i].y;
                    float left = u_PuffColour[i].a;
                    float thick = 0.0;
                    float up = 0.0;
                    float face = -1.0;
                    for (int k = 0; k < 3; k++) {
                        float t = mix(tIn, tOut, (float(k) + 0.5) / 3.0);
                        vec3 q = (ray * t - middle) / r;
                        // Lumps that roll slowly upward as the puff lives, its own for each puff.
                        vec3 l = q * 2.2 + vec3(seed * 1.37, seed * 0.71 - age * 1.5, seed * 2.13);
                        float lumpy = lumps(l) * 0.65 + lumps(l * 2.3 + 7.1) * 0.35;
                        // A ball with a lumpy edge, not a smooth one.
                        float body = clamp(1.0 - dot(q, q) + (lumpy - 0.5) * 0.7, 0.0, 1.0);
                        // Worn away as it fades, as the game's picture is: its thickest parts go first (the
                        // middle, then the lumps), so it thins to a ragged ring before it is gone.
                        float dense = body * 0.75 + lumpy * 0.45;
                        float stays = 1.0 - smoothstep(left * 1.2 - 0.06, left * 1.2 + 0.02, dense);
                        float here_ = smoothstep(0.0, 0.12, body) * stays;
                        thick += here_ * 1.4;
                        up += q.y;
                        // The swirl of the picture, light and dark, on the nearest part seen.
                        if (face < 0.0 && here_ > 0.5) face = lumpy;
                    }
                    // How much it hides: by how much smoke the line of sight passes, over the depth it goes.
                    float through = (tOut - tIn) / r;
                    float a = 1.0 - exp(-thick / 3.0 * through * 10.0);
                    // Paler on top and darker beneath, as the picture is drawn.
                    float shade = (0.75 + 0.4 * clamp(up / 3.0 * 0.6 + 0.5, 0.0, 1.0)) * (0.82 + 0.3 * max(face, 0.5));
                    // Dust is pale: it takes the light's tint only in part.
                    vec3 own = mix(u_PuffColour[i].rgb, vec3(dot(u_PuffColour[i].rgb, vec3(0.299, 0.587, 0.114))), 0.4) * shade;
                    light += (1.0 - hides) * own * a;
                    hides += (1.0 - hides) * a;
                }
            }
        }
    }
    return vec4(light, hides) * c_puffs;
}

// Explosions, drawn in place of their flat picture: each a flash, then a ball of fire that swells fast and then
// slowly, its lumps rolling outward. It cools as it goes, its hollows first, from near white to red and to soot, which
// wears away. The line of sight through it is followed a few steps, so what stands in it hides only what is behind
// that. Returns its light (already weighed by how much it hides) and how much it hides.
vec4 blasts(vec2 at, float behind) {
    vec3 ray = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    float sceneT = behind / max(ray.z, 0.001);
    vec3 up = levelUp();
    vec3 light = vec3(0.0), flash = vec3(0.0);
    float hides = 0.0;
    for (int i = 0; i < 4; i++) {
        if (float(i) < u_BlastCount) {
            float age = u_BlastAt[i].w, size = u_BlastLook[i].x, seed = u_BlastLook[i].y, colour = u_BlastLook[i].z;
            vec3 middle = u_BlastAt[i].xyz + up * size * 0.12 * age * age;
            float r = blastReach(size, age);
            float t0 = dot(middle, ray);
            float apart2 = max(dot(middle, middle) - t0 * t0, 0.0);
            if (t0 > 0.0 && apart2 < 9.0 * r * r) {
                // The flash as it goes off, and the light it throws in the air round it while it burns.
                float left = max(1.0 - age * 1.3, 0.0), start = max(1.0 - age * 6.0, 0.0);
                float shown = 1.0 - smoothstep(-0.1, 0.3, t0 - sceneT);
                flash += (mix(flameTint(colour), vec3(1.0), 0.7) * start * 1.6 * exp(-apart2 / (r * r) * 1.2)
                        + flameTint(colour) * left * left * 0.45 * exp(-apart2 / (r * r) * 0.7)) * shown;
            }
            if (apart2 < r * r && t0 + r > 0.05) {
                float half_ = sqrt(r * r - apart2);
                float tIn = max(t0 - half_, 0.05);
                float tOut = min(t0 + half_, sceneT);
                if (tOut > tIn) {
                    float stride = (tOut - tIn) / 7.0 / r;
                    // Soot is as dark or light as what is about it.
                    vec3 soot = texture2D(u_texture1, at).rgb * 0.35 + 0.015;
                    for (int k = 0; k < 7; k++) {
                        vec3 q = (ray * (tIn + (float(k) + 0.5) * stride * r) - middle) / r;
                        float out_ = dot(q, q);
                        vec3 l = q * (2.6 - 0.9 * age) + vec3(seed * 1.37, seed * 0.71, seed * 2.13) - up * age * 0.9;
                        float lumpy = lumps(l) * 0.6 + lumps(l * 2.4 + 7.1) * 0.4;
                        float body = 1.0 - 1.5 * out_ + (lumpy - 0.5) * 1.2;   // none of it reaches the ball's edge, to be cut off round
                        // It wears away, its hollows first, once it has burnt out.
                        float stays = smoothstep(age * 1.5 - 0.85, age * 1.5 - 0.5, lumpy) * (1.0 - smoothstep(0.75, 1.0, age));
                        float dense = smoothstep(0.1, 0.4, body) * stays;
                        if (dense > 0.0) {
                            float heat = 1.45 - 1.75 * age + (lumpy - 0.5) * 2.0 - 0.45 * out_;
                            vec3 own = mix(soot, flameColoured(fireAt(heat), colour) * 1.2, smoothstep(0.12, 0.45, heat));
                            float a = 1.0 - exp(-dense * stride * 7.0);
                            light += (1.0 - hides) * own * a;
                            hides += (1.0 - hides) * a;
                        }
                    }
                }
            }
        }
    }
    return vec4(light + flash, hides) * c_blasts;
}

// Bursts where a bolt hit something: a flash that swells and fades at once, and a shell of light that
// spreads out round it as a sphere does (brightest at its edge, where it is seen side on), fading as it
// goes. The front of it is hidden by what stands in front.
vec3 bursts(vec2 at, float behind) {
    vec3 ray = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    vec3 sum = vec3(0.0);
    for (int i = 0; i < 4; i++) {
        if (float(i) < u_BurstCount) {
            vec3 middle = u_BurstAt[i].xyz;
            float age = u_BurstAt[i].w;
            vec3 tint = max(u_BurstColour[i], vec3(0.05));
            float t = dot(middle, ray);
            if (t > 0.05) {
                float miss = length(ray * t - middle);
                // The flash.
                float flashSize = 0.12 + 0.25 * sqrt(age);
                float flashSeen = 1.0 - smoothstep(-0.05, 0.1, t * ray.z - behind);
                float flash = exp(-pow(miss / flashSize, 2.0)) * (1.0 - age) * (1.0 - age);
                sum += (mix(tint, vec3(1.0), 0.6) * flash * 2.2) * flashSeen;
                // The shell, seen where the line of sight passes through it.
                float radius = 0.08 + 0.55 * age;
                float width = 0.03 + 0.06 * age;
                if (miss < radius + width) {
                    float edge = exp(-pow((radius - miss) / width, 2.0));
                    float inside = miss < radius ? 0.12 : 0.0;
                    float front = t - sqrt(max(radius * radius - miss * miss, 0.0));
                    float shellSeen = 1.0 - smoothstep(-0.05, 0.1, front * ray.z - behind);
                    sum += tint * (edge + inside) * (1.0 - age) * (1.0 - age) * (1.0 - age) * 0.8 * shellSeen;
                }
            }
        }
    }
    return sum * c_projectiles;
}

// How much the figures block the line from a surface towards a torch: each is an upright post as wide
// and tall as it is. As with everything, the shadow softens the further it falls from what casts it.
float figureShade(vec3 from, vec3 direction, float span, vec3 up) {
    float most = 0.0;
    for (int i = 0; i < 16; i++) {
        if (float(i) < u_FigureCount) {
            vec3 foot = u_FigureAt[i].xyz;
            float wide = abs(u_FigureAt[i].w), tall = u_FigureTall[i].x;
            // Where the line and the post come closest.
            vec3 apart = from - foot;
            float tilt = dot(direction, up);
            float t = (tilt * dot(up, apart) - dot(direction, apart)) / max(1.0 - tilt * tilt, 0.0001);
            t = clamp(t, 0.0, span * 0.9);
            float h = clamp(dot(apart + direction * t, up), 0.0, tall);
            t = clamp(dot(foot + up * h - from, direction), 0.0, span * 0.9);
            float miss = length(from + direction * t - foot - up * h);
            // Its own picture, and the floor right at its foot (shaded where surfaces meet), aren't shadow:
            // the shadow comes in softly a little way out.
            float clear_ = smoothstep(wide * 0.6, wide * 1.6 + 0.12, t);
            if (clear_ > 0.0) {
                float soft = c_flame * t / max(span - t, 0.15);
                float edge = wide * 0.5 + soft * 1.5;
                float blocked = 1.0 - smoothstep(wide - edge * 0.5, wide + edge, miss);
                most = max(most, blocked * clear_ * u_FigureTall[i].y / (1.0 + soft / 0.09));
            }
        }
    }
    return most;
}

// ---- Shadows from the level's tiles ----

// A tile's floor (how low it goes) and ceiling (how high), in the level's heights; a solid wall has its
// floor above its ceiling. Beyond the map, nothing is in the way.
const float GRID_SUB = 4.0;   // parts of a tile each way in the map

vec2 gridHeights(vec2 cell) {
    vec2 at = (cell - u_gridOrigin.xy * GRID_SUB + 0.5) / (64.0 * GRID_SUB);
    if (at.x < 0.0 || at.y < 0.0 || at.x > 1.0 || at.y > 1.0) return vec2(-64.0, 64.0);
    vec4 t = texture2D(u_gridMap, at) * 255.0;
    return vec2(t.r * 256.0 + t.g, t.b * 256.0 + t.a) / 512.0 - 64.0;
}

// How much of a torch's flame can be seen from a place in the level (across, height, along), past the
// level's walls, floors and ceilings: the line between them is followed tile by tile, and in each tile it
// crosses its height is held against the tile's floor and ceiling. Where it only just clears or only just
// clips an edge, part of the flame (c_flame wide) shows: shadows are sharp where they start and soften
// further out. 1 all of it, 0 none.
float gridSeen(vec3 from, vec3 light) {
    vec2 p = from.xz * GRID_SUB;
    vec2 d = (light.xz - from.xz) * GRID_SUB;
    float flat_ = length(light.xz - from.xz);
    float span = length(light - from);
    // Stop short of the torch, which hangs at a wall and may be set in a niche of its own.
    float end = 1.0 - 0.3 / max(span, 0.3);
    vec2 cell = floor(p);
    vec2 way = vec2(d.x >= 0.0 ? 1.0 : -1.0, d.y >= 0.0 ? 1.0 : -1.0);
    vec2 across = 1.0 / max(abs(d), vec2(0.00001));
    vec2 next = (way * (cell - p) + max(way, 0.0)) * across;   // when the line leaves this tile, each way
    float t0 = 0.0;
    float seen = 1.0;
    for (int i = 0; i < 80; i++) {
        float t1 = min(min(next.x, next.y), end);
        // Close to the surface, what it is part of or set against (a trim, the arch it is on) is left to the
        // shadows worked out from the screen; the map is too coarse to tell it from what is in the way.
        float first = c_surfaceGap / max(span, 0.001);
        if (t1 <= first) {
            t0 = t1;
            if (next.x < next.y) { cell.x += way.x; next.x += across.x; }
            else { cell.y += way.y; next.y += across.y; }
            continue;
        }
        t0 = max(t0, first);
        vec2 h = gridHeights(cell);
        float lowest = min(mix(from.y, light.y, t0), mix(from.y, light.y, t1));
        float highest = max(mix(from.y, light.y, t0), mix(from.y, light.y, t1));
        // How far the line clears this tile's floor and ceiling; in a wall, how deep it cuts through it.
        float room = h.x > h.y ? -0.5 * (t1 - t0) * flat_ : min(lowest - h.x, h.y - highest);
        // The flame, seen from here past this tile, is as wide as its own width scaled to the distance.
        float gone = 0.5 * (t0 + t1) * span;
        float wide = max(c_flame * gone / max(span - gone, 0.15), 0.015);
        seen = min(seen, smoothstep(-wide, wide, room));
        if (seen <= 0.0 || t1 >= end) break;
        t0 = t1;
        if (next.x < next.y) { cell.x += way.x; next.x += across.x; }
        else { cell.y += way.y; next.y += across.y; }
    }
    // And near the torch, what it hangs on or is set in fades out of the way, rather than stopping at a
    // line (which shows as a ring round it).
    return mix(1.0, seen, smoothstep(c_torchGap, c_torchGap * 2.5, span));
}

// Whether a place seen on screen is part of the level's own walls, floors or ceilings (which the tiles
// account for), rather than something standing in it: a model, a figure, an item.
bool levelSurface(vec3 place) {
    vec3 w = u_eyeAt + u_toWorld * place;
    vec2 cell = floor(w.xz * GRID_SUB);
    vec2 h = gridHeights(cell);
    if (h.x > h.y || w.y < h.x + 0.04 || w.y > h.y - 0.04) return true;
    vec2 f = w.xz * GRID_SUB - cell;
    // At a tile's edge, the face of the next: a wall, or the step up or down to its floor or ceiling.
    vec2 n = vec2(0.0);
    const float near_ = 0.04 * GRID_SUB;
    if (f.x < near_) n = gridHeights(cell + vec2(-1.0, 0.0));
    else if (f.x > 1.0 - near_) n = gridHeights(cell + vec2(1.0, 0.0));
    if ((f.x < near_ || f.x > 1.0 - near_) && (n.x > n.y || n.x > w.y - 0.04 || n.y < w.y + 0.04)) return true;
    if (f.y < near_) n = gridHeights(cell + vec2(0.0, -1.0));
    else if (f.y > 1.0 - near_) n = gridHeights(cell + vec2(0.0, 1.0));
    if ((f.y < near_ || f.y > 1.0 - near_) && (n.x > n.y || n.x > w.y - 0.04 || n.y < w.y + 0.04)) return true;
    return false;
}

// How far the surface seen at a point on screen is, read between the two rows (or columns) of pixels
// nearest it across the way a line runs: a line slanting over a staircase edge then meets a slope, not
// steps, and its shadow has no teeth.
float distanceAcross(vec2 on, bool alongX) {
    vec2 px = on * u_resolution - 0.5;
    float m = alongX ? px.y : px.x;
    float a = floor(m);
    vec2 one = alongX ? vec2(on.x, (a + 0.5) / u_resolution.y) : vec2((a + 0.5) / u_resolution.x, on.y);
    vec2 two = alongX ? vec2(on.x, (a + 1.5) / u_resolution.y) : vec2((a + 1.5) / u_resolution.x, on.y);
    return mix(distanceAt(one), distanceAt(two), m - a);
}

// Short shadows where things touch, from what is seen on screen: the line towards a torch is walked in
// even steps across the screen (not across the level), so nothing a few pixels wide is stepped over, and
// each step shades by how far the line passes behind what is seen there, softly at both ends, never all
// or nothing. Long shadows are the level map's and the figures'. 0 none blocked, 1 all.
const int CONTACT_STEPS = 20;
float contactShade(vec3 from, vec3 direction, float span, float reach, bool byGrid, vec3 up) {
    reach = min(reach, span * 0.85);
    // Not past the eye's near edge.
    if (direction.z < 0.0) reach = min(reach, (from.z - u_lens.x * 2.0) / -direction.z);
    if (reach <= 0.02) return 0.0;
    vec3 to = from + direction * reach;
    vec2 s0 = screenOf(from), s1 = screenOf(to);
    vec2 run = (s1 - s0) * u_resolution;
    bool alongX = abs(run.x) > abs(run.y);
    float z0 = from.z, z1 = to.z;
    float thick = c_thick + 0.015 * marginAt(from.z);
    float slack = 0.02 + 0.012 * marginAt(from.z);
    float most = 0.0, mostAt = 0.0;
    for (int j = 0; j < CONTACT_STEPS; j++) {
        float f = (float(j) + 0.5 + u_jitter.y * 0.9) / float(CONTACT_STEPS);
        vec2 on = mix(s0, s1, f);
        if (on.x < 0.0 || on.x > 1.0 || on.y < 0.0 || on.y > 1.0) break;
        // Where along the line this step of the screen is, and how far the line is from the eye there.
        float t = f * z0 / (f * z0 + (1.0 - f) * z1);
        float rayZ = mix(z0, z1, t);
        float there = distanceAcross(on, alongX);
        if (there < c_hand) continue;
        float behind = rayZ - there;
        float occ = smoothstep(slack, slack * 2.0 + 0.03, behind) * (1.0 - smoothstep(thick * 0.6, thick, behind));
        // Fades out towards the end, so where the walk stops never shows as an edge.
        occ *= 1.0 - smoothstep(0.6, 1.0, f);
        if (occ > most) {
            vec3 place = from + direction * (t * reach);
            if (byGrid && levelSurface(placeAt(on))) continue;
            occ *= 1.0 - onFigure(place, up);
            if (occ > most) {
                most = occ;
                mostAt = t * reach;
            }
        }
    }
    // A flame is not a point: the further the shadow falls from what casts it, the softer and fainter.
    float soft = c_flame * mostAt / max(span - mostAt, 0.15);
    return most / (1.0 + soft / 0.09);
}

// How much of the torchlight falling on a surface is blocked by something on screen between it and
// the torch: 0 none, 1 all. A line is walked from the surface towards each of the nearest torches and
// counts as blocked where it passes behind what the eye sees there.
float shadowed(vec2 at, vec3 here, vec3 normal) {
    float jitter = grain(at + 0.37);
    float total = 0.12;   // a little light that no torch accounts for, so far-off torches shade faintly
    float dark = 0.0;
    vec3 from = here + normal * (0.03 + 0.01 * marginAt(here.z));
    float slack = 0.02 + 0.012 * marginAt(here.z);
    vec3 up = levelUp();
    // With the level's tiles to hand, its walls, floors and ceilings shade from them, wherever they are;
    // what is seen on screen then only adds the shadows of things standing in the level.
    bool byGrid = c_gridShadows > 0.0 && u_gridOrigin.z > 0.5;
    for (int i = 0; i < 8; i++) {
        if (float(i) < u_TorchCount) {
            vec3 toTorch = u_TorchAt[i] - from;
            float span = max(length(toTorch), 0.0001);
            vec3 direction = toTorch / span;
            float near = max(1.0 - span / u_TorchColour[i].a, 0.0);
            float share = near * near * dot(u_TorchColour[i].rgb, vec3(0.3333))
                        * smoothstep(-0.05, 0.15, dot(normal, direction));
            total += share;
            // Right beside a torch the only thing in the way is the torch's own picture, which
            // would put a dark blot on the wall it hangs on; shadows start a little way off.
            share *= smoothstep(0.5, 1.1, span);
            if (share > 0.01 && c_contact > 0.0) {
                float blocked = contactShade(from, direction, span, byGrid ? c_contactReach : c_shadowReach, byGrid, up);
                if (u_FigureCount > 0.5) blocked = max(blocked, figureShade(from, direction, span, up));
                if (byGrid) blocked = max(blocked, 1.0 - gridSeen(u_eyeAt + u_toWorld * from, u_eyeAt + u_toWorld * u_TorchAt[i]));
                dark += share * blocked;
            } else if (share > 0.01) {
                // Stop short of the torch itself, which sits in its own wall.
                float reach = min(span * 0.85, c_shadowReach);
                float blockedAt = -1.0, counts = 1.0;
                float wasBehind = -1.0, wasGone = 0.0;
                for (int j = 0; j < 14; j++) {
                    float gone = reach * (float(j) + jitter) / 14.0;
                    vec3 place = from + direction * gone;
                    if (place.z < u_lens.x * 2.0) break;
                    vec2 on = screenOf(place);
                    if (on.x < 0.0 || on.x > 1.0 || on.y < 0.0 || on.y > 1.0) break;
                    float there = distanceAt(on);
                    if (there < c_hand) continue;
                    float behind = place.z - there;
                    // Far behind means the line passed at the back of something, not through it. Flat
                    // pictures such as grass have no thickness, so little is allowed.
                    if (behind > slack && behind < c_thick && !(byGrid && levelSurface(placeAt(on)))) {
                        float figure = onFigure(place, up);
                        if (figure < 0.99) {
                            blockedAt = gone;
                            counts = 1.0 - figure;
                            break;
                        }
                    }
                    // A step is longer than a flat picture is thick, so one step can be in front of it and
                    // the next far behind, having jumped clean over it. Whether a point is shaded then
                    // depends on where its steps land, which shows as stripes and teeth. Where that
                    // happens the stretch between is looked at more closely.
                    if (behind >= c_thick && wasBehind <= slack) {
                        float near_ = wasGone, far_ = gone;
                        for (int k = 0; k < 5; k++) {
                            float mid = (near_ + far_) * 0.5;
                            vec3 between = from + direction * mid;
                            float midBehind = between.z - distanceAt(screenOf(between));
                            if (midBehind > slack && midBehind < c_thick && !(byGrid && levelSurface(placeAt(screenOf(between))))) {
                                float figure = onFigure(between, up);
                                if (figure < 0.99) {
                                    blockedAt = mid;
                                    counts = 1.0 - figure;
                                }
                                break;
                            }
                            if (midBehind >= c_thick) far_ = mid;
                            else near_ = mid;
                        }
                        if (blockedAt >= 0.0) break;
                    }
                    wasBehind = behind;
                    wasGone = gone;
                }
                float blocked = 0.0;
                if (blockedAt >= 0.0) {
                    // A flame is not a point: the further the shadow falls from what casts it, and the
                    // nearer that is to the torch, the wider its soft edge. Past a little way a thin thing
                    // (a blade of grass, a leg) is all soft edge and hardly darkens at all, so shadows
                    // are sharp where they touch and fade as they reach out.
                    float soft = c_flame * blockedAt / max(span - blockedAt, 0.15);
                    blocked = counts / (1.0 + soft / 0.09);
                }
                if (u_FigureCount > 0.5) blocked = max(blocked, figureShade(from, direction, span, up));
                if (byGrid) blocked = max(blocked, 1.0 - gridSeen(u_eyeAt + u_toWorld * from, u_eyeAt + u_toWorld * u_TorchAt[i]));
                dark += share * blocked;
            }
        }
    }
    return dark / total;
}

// What a reflected line meets in the level's map, for when it leaves the screen: the line is followed
// through the map of floors and ceilings part-tile by part-tile until it meets a wall, a ceiling or a
// floor, and the tile there gives its colour from afar (its wall's, or its ceiling's, in the light there).
// from and along are in the level (across, height, along); along is of length 1. rgb is the colour, a how
// far to trust it: 0 when it met nothing, met open sky, or the maps aren't there.
vec4 mapMirrored(vec3 from, vec3 along, float reach) {
    if (u_gridOrigin.z < 0.5 || u_spreadOrigin.z < 0.5 || c_mapMirror <= 0.0) return vec4(0.0);
    vec2 p = from.xz * GRID_SUB;
    vec2 d = along.xz * GRID_SUB;
    vec2 cell = floor(p);
    vec2 way = vec2(d.x >= 0.0 ? 1.0 : -1.0, d.y >= 0.0 ? 1.0 : -1.0);
    vec2 across = 1.0 / max(abs(d), vec2(0.00001));
    vec2 next = (way * (cell - p) + max(way, 0.0)) * across;   // when the line leaves this part, each way
    float t0 = 0.0;
    bool sideways = false;   // whether it came into this part across, rather than along
    for (int i = 0; i < 96; i++) {
        float t1 = min(min(next.x, next.y), reach);
        vec2 h = gridHeights(cell);
        float y0 = from.y + along.y * t0, y1 = from.y + along.y * t1;
        // A wall, or the line passing out through the ceiling or into the floor here.
        if (h.x > h.y || max(y0, y1) > h.y || (i > 0 && min(y0, y1) < h.x)) {
            // Each tile has one colour, so read plainly each would show as a pane with straight edges. The map is
            // read where the line met it, which blends from tile to tile: along a wall, whose own tile it keeps
            // to the other way, and every way across a ceiling or a floor.
            bool side = h.x > h.y || y0 > h.y || (i > 0 && y0 < h.x);
            float met = side || abs(along.y) < 0.00001 ? t0 : clamp(((along.y > 0.0 ? h.y : h.x) - from.y) / along.y, t0, t1);
            vec2 spot = from.xz + along.xz * met;
            if (side && sideways) spot.x = floor(cell.x / GRID_SUB) + 0.5;
            else if (side) spot.y = floor(cell.y / GRID_SUB) + 0.5;
            vec2 onMap = (spot - u_spreadOrigin.xy) / 64.0;
            if (onMap.x < 0.0 || onMap.y < 0.0 || onMap.x > 1.0 || onMap.y > 1.0) return vec4(0.0);
            vec4 look = texture2D(u_spreadMap, vec2(onMap.x, 0.5 + clamp(onMap.y, 0.01, 0.99) * 0.5));
            // A tile with nothing to see (rock all round it, open sky) has no say in the colour.
            return vec4(look.rgb * 2.0 / max(look.a, 0.01), min(look.a * 2.0, 1.0) * c_mapMirror * (1.0 - smoothstep(0.6 * reach, reach, t0)));
        }
        if (t1 >= reach) break;
        t0 = t1;
        sideways = next.x < next.y;
        if (sideways) { cell.x += way.x; next.x += across.x; }
        else { cell.y += way.y; next.y += across.y; }
    }
    return vec4(0.0);
}

// A direction as the eye sees it as one in the level.
vec3 toLevel(vec3 v) {
    return u_toWorld * v;
}

// ---- Fire in reflections ----
// From here to the end of fireMirrored is the same in water.frag (as are flameLight and lightningAside); keep it the same.

// Whether a mirrored line gets as far as a light: past what was met on the screen (reach away), and past the
// walls, floors and ceilings of the level's map, which also knows what is off the screen. It stops a little
// short: a torch hangs close to its wall.
float lineOpen(vec3 from, vec3 way, float far, float reach) {
    float seen = 1.0 - smoothstep(0.15, 0.35, far - reach);
    if (seen <= 0.0 || u_gridOrigin.z < 0.5) return seen;
    vec3 start = u_eyeAt + toLevel(from), along = toLevel(way);
    float end = far - 0.25;
    vec2 p = start.xz * GRID_SUB, d = along.xz * GRID_SUB;
    vec2 cell = floor(p);
    vec2 turn = vec2(d.x >= 0.0 ? 1.0 : -1.0, d.y >= 0.0 ? 1.0 : -1.0);
    vec2 across = 1.0 / max(abs(d), vec2(0.00001));
    vec2 next = (turn * (cell - p) + max(turn, 0.0)) * across;
    float t0 = 0.0;
    for (int i = 0; i < 80; i++) {
        if (t0 >= end) break;
        float t1 = min(min(next.x, next.y), end);
        vec2 h = gridHeights(cell);
        float y0 = start.y + along.y * t0, y1 = start.y + along.y * t1;
        if (i > 0 && (h.x > h.y || max(y0, y1) > h.y + 0.03 || min(y0, y1) < h.x - 0.03)) return 0.0;
        t0 = t1;
        if (next.x < next.y) { cell.x += turn.x; next.x += across.x; }
        else { cell.y += turn.y; next.y += across.y; }
    }
    return seen;
}

// Where a mirrored line passes nearest to a streak (from its head back along its tail): how far it misses it by,
// how far off that is along the line, and how far back along the streak.
vec3 passes(vec3 head, vec3 tail, vec3 way) {
    float long_ = length(tail);
    vec3 along = long_ > 0.0001 ? tail / long_ : vec3(0.0, 0.0, 1.0);
    float facing = dot(way, along);
    float square = 1.0 - facing * facing;
    float s = long_ > 0.0001 && square > 0.0001 ? clamp((facing * dot(head, way) - dot(head, along)) / square, 0.0, long_) : 0.0;
    vec3 point = head + along * s;
    float t = dot(point, way);
    return vec3(length(way * t - point), t, s);
}

// What gives light of its own, met by a mirrored line: living flames, and bolts, bursts and beams of magic. They
// are drawn last of all, so no reflection worked out from the picture can have them; the line is held against
// each of them instead. from and way are as the eye sees them, up is the level's up; soft is how blurred the
// surface shows them (0 a still mirror); reach is how far off the line met something on the screen.
vec3 fireMirrored(vec3 from, vec3 way, vec3 up, float soft, float reach) {
    vec3 sum = vec3(0.0);
    if (u_FlameCount > 0.5) {
        vec3 rise = normalize(up - way * dot(up, way) + vec3(0.0, 0.0001, 0.0));
        vec3 side = normalize(cross(rise, way));
        for (int i = 0; i < 32; i++) {
            if (float(i) < u_FlameCount) {
                vec3 base = u_FlameAt[i].xyz - from;
                float size = u_FlameAt[i].w;
                float t = dot(base + up * size * 0.45, way);
                vec3 off = way * t - base;
                float x = dot(off, side) / size, y = dot(off, rise) / size;
                // Drawn out towards the eye and away from it, as ripples and rough stone do.
                y = 0.35 + (y - 0.35) / (1.0 + soft);
                if (t > 0.05 && abs(x) < (u_FlameKind[i] > 7.5 ? u_FlameBeat[i].x + 1.0 : 1.5) && y > -0.8 && y < 1.8) {
                    vec3 light = flameLight(x, y, u_FlameBeat[i], u_FlameKind[i], soft);
                    if (light.r + light.g + light.b > 0.02) sum += light * lineOpen(from, way, t, reach);
                }
            }
        }
        // A fire is many flames, one behind another: they stay orange rather than adding up to white.
        sum /= max(1.0, max(sum.r, max(sum.g, sum.b)) / 1.8);
    }
    if (u_BoltCount > 0.5) {
        for (int i = 0; i < 8; i++) {
            if (float(i) < u_BoltCount) {
                vec3 tail = -u_BoltWay[i];
                vec3 pass = passes(u_BoltAt[i].xyz - from, tail, way);
                float fade = 1.0 - pass.z / max(length(tail), 0.0001);
                float width = u_BoltAt[i].w * mix(0.35, 1.0, fade) * (1.0 + 0.5 * soft);
                if (pass.y > 0.05 && pass.x < width * 8.0) {
                    float core = exp(-pow(pass.x / (width * 0.45), 2.0)) * fade * fade;
                    float glow = exp(-pass.x / (width * 1.6)) * (0.35 + 0.65 * fade);
                    vec3 tint = max(u_BoltColour[i], vec3(0.05));
                    sum += (mix(tint, vec3(1.0), 0.55) * core * 1.5 + tint * glow * 0.55) * lineOpen(from, way, pass.y, reach);
                }
            }
        }
    }
    if (u_BlastCount > 0.5) {
        for (int i = 0; i < 4; i++) {
            if (float(i) < u_BlastCount) {
                vec3 middle = u_BlastAt[i].xyz - from;
                float age = u_BlastAt[i].w;
                float r = blastReach(u_BlastLook[i].x, age) * (1.0 + 0.4 * soft);
                float t = dot(middle, way);
                float miss = length(way * t - middle) / r;
                if (t > 0.05 && miss < 2.0) {
                    sum += flameColoured(fireAt(1.45 - 1.4 * age), u_BlastLook[i].z) * exp(-miss * miss * 1.8) * 3.2 * (1.0 - smoothstep(0.3, 0.9, age))
                         * lineOpen(from, way, t, reach);
                }
            }
        }
    }
    if (u_BurstCount > 0.5) {
        for (int i = 0; i < 4; i++) {
            if (float(i) < u_BurstCount) {
                vec3 middle = u_BurstAt[i].xyz - from;
                float age = u_BurstAt[i].w;
                float t = dot(middle, way);
                float miss = length(way * t - middle);
                float flashSize = 0.12 + 0.25 * sqrt(age), radius = 0.08 + 0.55 * age, width = (0.03 + 0.06 * age) * (1.0 + soft);
                if (t > 0.05 && miss < max(flashSize * 2.5, radius + width * 2.0)) {
                    vec3 tint = max(u_BurstColour[i], vec3(0.05));
                    float left = (1.0 - age) * (1.0 - age);
                    float shell = exp(-pow((radius - miss) / width, 2.0)) + (miss < radius ? 0.12 : 0.0);
                    sum += (mix(tint, vec3(1.0), 0.6) * exp(-pow(miss / flashSize, 2.0)) * 2.2 + tint * shell * (1.0 - age) * 0.8)
                         * left * lineOpen(from, way, t, reach);
                }
            }
        }
    }
    if (u_BeamCount > 0.5) {
        float jump = floor(u_clock * 18.0);
        for (int i = 0; i < 6; i++) {
            if (float(i) < u_BeamCount) {
                vec3 head = u_BeamAt[i].xyz - from, tail = u_BeamTail[i].xyz - u_BeamAt[i].xyz;
                float fade = u_BeamTail[i].w;
                vec3 pass = passes(head, tail, way);
                float width = u_BeamAt[i].w * mix(0.45, 1.0, fade) * (1.0 + 0.5 * soft);
                if (pass.y > 0.05 && pass.x < width * 8.0 + 0.2) {
                    float lightning = mod(u_BeamColour[i].w, 2.0) > 0.5 ? 1.0 : 0.0;
                    float seed = floor(u_BeamColour[i].w * 0.5);
                    float long_ = length(tail);
                    vec3 along = tail / max(long_, 0.0001);
                    float held = smoothstep(0.0, 0.35, pass.z) * smoothstep(0.0, 0.35, long_ - pass.z);
                    float push = lightning > 0.5 ? lightningAside(pass.z, seed, jump, 0.0) * 0.07 * held
                               : (sin(pass.z * 7.0 - u_clock * 18.0 + seed) * 0.6 + sin(pass.z * 13.0 + u_clock * 11.0) * 0.4) * 0.02 * held;
                    vec3 aside = cross(along, way);
                    aside /= max(length(aside), 0.0001);
                    float miss = length(way * pass.y - (head + along * pass.z) - aside * push);
                    vec3 tint = max(u_BeamColour[i].rgb, vec3(0.05));
                    float white = smoothstep(0.75, 0.95, min(tint.r, min(tint.g, tint.b)));
                    tint = mix(tint, vec3(0.55, 0.7, 1.0), white * lightning);
                    float core = exp(-pow(miss / (width * 0.4), 2.0)), glow = exp(-miss / (width * 1.8));
                    sum += (mix(tint, vec3(1.0), 0.6) * core * 1.6 + tint * glow * 0.5) * pow(fade, 1.5) * lineOpen(from, way, pass.y, reach);
                }
            }
        }
    }
    return sum;
}

// How far off the last line mirroredInFloor followed met something; very far when it met nothing.
float floorReach = 1000.0;

// What a floor mirrors at a point: a line is sent off the floor, as a mirror would send it, and
// followed across the picture until it passes behind something. rgb is what it found there, a how far
// to trust it. Only what is on screen can be found.
vec4 mirroredInFloor(vec2 at, vec3 here, vec3 look) {
    vec3 along = reflect(look, u_up);
    vec3 place = here + u_up * (0.02 + 0.01 * marginAt(here.z));
    float stride = 0.07 * (0.6 + 0.8 * grain(at + 0.19));
    float gone = 0.0;
    floorReach = 1000.0;
    vec2 on = at;
    bool found = false;
    bool left = false;   // whether the line went off the screen, or past the eye, before meeting anything
    for (int i = 0; i < 20; i++) {
        place += along * stride;
        gone += stride;
        stride *= 1.22;
        if (gone > c_wetReach) break;
        if (place.z < u_lens.x * 2.0) { left = true; break; }
        on = screenOf(place);
        if (on.x < 0.0 || on.x > 1.0 || on.y < 0.0 || on.y > 1.0) { left = true; break; }
        if (texture2D(u_depth, on).r > 0.99999) continue;   // open sky is left out
        float there = distanceAt(on);
        if (there < c_hand) continue;
        float behind = place.z - there;
        if (behind > 0.0) {
            // Far behind means the line passed at the back of something, not into it.
            found = behind < stride * 1.2 + 0.1;
            if (found) {
                // The step overshot; halve back and forth to where the line really meets the surface.
                float back = stride / 1.22;
                for (int j = 0; j < 4; j++) {
                    back *= 0.5;
                    place -= along * back * sign(place.z - distanceAt(screenOf(place)));
                }
                on = screenOf(place);
                floorReach = length(place - here);
            }
            break;
        }
    }
    // Off the screen, or found near its edge: the level's map stands in for what can't be seen.
    vec2 edge = found ? smoothstep(vec2(0.0), vec2(0.08), on) * (1.0 - smoothstep(vec2(0.92), vec2(1.0), on)) : vec2(0.0);
    float onScreen = edge.x * edge.y;
    vec4 far = vec4(0.0);
    if ((left || (found && onScreen < 1.0)) && c_mapMirror > 0.0)
        far = mapMirrored(u_eyeAt + u_toWorld * (here + u_up * 0.02), normalize(u_toWorld * along), c_wetReach);
    if (!found) return far;
    float fade = 1.0 - smoothstep(0.6 * c_wetReach, c_wetReach, gone);
    vec3 seen = texture2D(u_texture, on).rgb;
    return vec4(mix(far.rgb, seen, far.a > 0.0 ? onScreen : 1.0), max(onScreen, far.a) * fade);
}

// The glow of torchlight in the air between the eye and what it sees at a point. For a light in
// evenly dusty air the light scattered along a line of sight has an exact sum, used here; the line
// stops at the first surface, so a torch round a corner glows less. For the nearest torches, things
// standing in front of the torch cut shafts into the glow.
vec3 haze(vec2 at, float reachOfSight) {
    vec3 sight = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    float jitter = grain(at + 0.71);
    vec3 sum = vec3(0.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) < u_TorchCount) {
            vec3 torch = u_TorchAt[i];
            float range = u_TorchColour[i].a;
            float along = dot(torch, sight);
            float aside = sqrt(max(dot(torch, torch) - along * along, 0.0));
            float gap = max(aside, 0.25);
            float amount = (atan((reachOfSight - along) / gap) + atan(along / gap)) / gap;
            float window = max(1.0 - aside / (range * 0.8), 0.0);
            // A light's range and brightness say how far it reaches, not how thick the air is,
            // so neither makes the glow stronger: only its colour is used.
            float glow = min(amount, 10.0) * window * window;
            if (c_shafts > 0.0 && glow > 0.02 && i < 4 && torch.z > 0.2) {
                vec2 lampOn = screenOf(torch);
                float open = 0.0;
                for (int j = 0; j < 20; j++) {
                    vec2 on = clamp(mix(at, lampOn, (float(j) + jitter) / 20.0), 0.0, 1.0);
                    float there = distanceAt(on);
                    open += there < c_hand ? 1.0 : smoothstep(torch.z - 0.6, torch.z - 0.1, there);
                }
                glow *= mix(1.0, open / 20.0, c_shafts);
            }
            vec3 tone = u_TorchColour[i].rgb;
            sum += tone / max(max(tone.r, max(tone.g, tone.b)), 0.25) * min(dot(tone, vec3(0.3333)) * 2.0, 1.0) * glow;
        }
    }
    return sum;
}

// How far, and which way, the picture is pushed at a point by hot air rising between it and the eye.
// Each source of heat has a column of air above it; where the line of sight passes through one, and
// what is seen lies behind it, the picture wavers.
vec2 shimmer(vec2 at) {
    vec3 sight = normalize(vec3((at * 2.0 - 1.0) * u_lens.zw, 1.0));
    float reachOfSight = texture2D(u_depth, at).r > 0.99999 ? 1000.0 : length(placeAt(at));
    vec2 push = vec2(0.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) < u_HeatCount) {
            vec3 source = u_HeatAt[i].xyz;
            float wide = u_HeatAt[i].w;
            float along = dot(source, sight);
            if (along < 0.2 || reachOfSight < along - wide) continue;
            vec3 from = sight * along - source;
            float rise = dot(from, u_up);
            float aside = length(from - u_up * rise);
            float tall = 0.6 + wide * 2.0;
            float strength = (1.0 - smoothstep(wide * 0.3, wide, aside)) * smoothstep(0.0, 0.12, rise)
                           * (1.0 - smoothstep(tall * 0.4, tall, rise));
            if (strength <= 0.0) continue;
            // Waves that climb, finer and fainter far away.
            float wave = rise * 26.0 - u_clock * 5.0 + float(i) * 1.7;
            vec2 waver = vec2(sin(wave + aside * 31.0) + 0.5 * sin(wave * 2.3 + 1.3), 0.6 * cos(wave * 1.7 + aside * 17.0));
            push += waver * strength / max(along, 0.6);
        }
    }
    return push * 0.0014 * c_shimmer;
}

// The shade where surfaces meet (x, 1 open) and the torch shadows (y, 1 dark) at a point.
vec2 shadeAt(vec2 at, vec3 here, vec3 normal, float fade) {
    float open = 1.0, shadow = 0.0;
    if (c_occlusion > 0.0) open = mix(1.0, openness(at, here, normal), fade);
    if (u_TorchCount > 0.5 && c_shadows > 0.0) shadow = shadowed(at, here, normal) * fade;
    return vec2(open, shadow);
}

// How much shade and shadow fade out: in fog, and close to the eye (what is held in the hand).
float shadeFade(vec3 here) {
    return (1.0 - smoothstep(0.5 * u_fogReach, u_fogReach, here.z)) * smoothstep(c_hand, c_hand + 1.0, here.z);
}

// The kept shade at a point of the screen, filled out from the half-size picture: of the four nearest of
// its pixels, those about as far away as this point count, so shade doesn't spill across the edge of a
// thing onto what is behind it.
vec2 keptShade(vec2 at, float away) {
    vec2 p = at * u_shadeSize - 0.5;
    vec2 base = floor(p);
    vec2 f = p - base;
    vec2 sum = vec2(0.0);
    float weight = 0.0;
    vec2 nearest = vec2(1.0, 0.0);
    float nearestGap = 1e9;
    for (int k = 0; k < 4; k++) {
        vec2 o = vec2(mod(float(k), 2.0), floor(float(k) / 2.0));
        vec4 t = texture2D(u_shade, (base + o + 0.5) / u_shadeSize);
        float gap = abs(t.b - away);
        float w = (o.x > 0.5 ? f.x : 1.0 - f.x) * (o.y > 0.5 ? f.y : 1.0 - f.y)
                * (1.0 - smoothstep(0.0, 0.02 + 0.04 * away, gap)) + 1e-4;
        sum += t.rg * w;
        weight += w;
        if (gap < nearestGap) { nearestGap = gap; nearest = t.rg; }
    }
    return weight > 0.01 ? sum / weight : nearest;
}

// The half-size light passes (u_pass 3 and 4). Each pixel is read a quarter of a picture's pixel aside,
// as in the shading pass, so its depth comes from one pixel of the four it stands for.
vec2 halfAt() {
    return v_texCoords + 0.25 / u_resolution;
}

// u_pass 3: the haze round torches, and how far away the pixel is (1000 for the sky).
vec4 hazePass() {
    vec2 at = halfAt();
    bool sky = texture2D(u_depth, at).r > 0.99999;
    vec3 here = placeAt(at);
    vec3 air = vec3(0.0);
    if (u_TorchCount > 0.5 && c_haze > 0.0) {
        air = haze(at, sky ? u_fogReach : min(length(here), u_fogReach)) * c_haze;
        air = air / (1.0 + max(air.r, max(air.g, air.b)) / 0.22);
    }
    return vec4(air, sky ? 1000.0 : here.z);
}

// u_pass 4: the light passed on between surfaces, faded with the fog, and the mist.
vec4 bouncePass() {
    vec2 at = halfAt();
    bool sky = texture2D(u_depth, at).r > 0.99999;
    vec3 here = placeAt(at);
    vec3 passedOn = vec3(0.0);
    if (!sky && c_bounce > 0.0) {
        float fade = shadeFade(here);
        if (fade > 0.0) passedOn = bounced(at, here, shadedFacing(at, here, onWaterAt(here))) * fade;
    }
    float veil = 0.0;
    if (c_mist > 0.0 && u_eyeHeight > 0.0) veil = veiled(here, sky ? u_fogReach : min(length(here), u_fogReach));
    return vec4(passedOn, veil);
}

// The half-size light at a pixel of the picture: the four nearest of its pixels, each as much as it is
// near, and only those as far away as this one, so haze and bounce don't spill over an edge onto what
// stands in front. Where none is (a thin thing before a wall), the nearest in distance.
void keptLight(vec2 at, float away, out vec4 a, out vec4 b) {
    vec2 p = at * u_lightSize - 0.5;
    vec2 base = floor(p);
    vec2 f = p - base;
    vec4 sumA = vec4(0.0), sumB = vec4(0.0);
    float weight = 0.0;
    float nearestGap = 1e9;
    vec4 nearA = vec4(0.0), nearB = vec4(0.0);
    for (int k = 0; k < 4; k++) {
        vec2 o = vec2(mod(float(k), 2.0), floor(float(k) / 2.0));
        vec2 on = (base + o + 0.5) / u_lightSize;
        vec4 ta = texture2D(u_lightA, on);
        vec4 tb = texture2D(u_lightB, on);
        float gap = abs(ta.a - away);
        float w = (o.x > 0.5 ? f.x : 1.0 - f.x) * (o.y > 0.5 ? f.y : 1.0 - f.y)
                * (1.0 - smoothstep(0.0, 0.02 + 0.04 * away, gap)) + 1e-4;
        sumA += ta * w;
        sumB += tb * w;
        weight += w;
        if (gap < nearestGap) { nearestGap = gap; nearA = ta; nearB = tb; }
    }
    if (weight > 0.01) {
        a = sumA / weight;
        b = sumB / weight;
    } else {
        a = nearA;
        b = nearB;
    }
}

// The shading pass: this frame's shade and shadow, blended with what was found for the same place in the
// level last frame, where that place was seen then and was the same surface (as far away from the eye as
// it should be). A new frame counts for c_temporalBlend of it. rgb: open, shadow, distance.
vec4 shadePass() {
    // A pixel of this pass is two of the picture's each way when the picture is the window's size, and its
    // middle is then the corner where four of them meet: read there, depth comes from now one and now
    // another of the four, in stripes. A quarter of a pixel aside is inside one.
    vec2 at = v_texCoords + 0.25 / u_resolution;
    if (u_depthOn < 0.5 || texture2D(u_depth, at).r > 0.99999) return vec4(1.0, 0.0, -1.0, 1.0);
    vec3 here = placeAt(at);
    float fade = shadeFade(here);
    if (fade <= 0.0) return vec4(1.0, 0.0, here.z, 1.0);
    vec2 now = shadeAt(at, here, shadedFacing(at, here, onWaterAt(here)), fade);
    if (u_historyOn > 0.5) {
        vec3 before = u_prevToView * (u_eyeAt + u_toWorld * here - u_prevEye);
        if (before.z > 0.05) {
            vec2 then = screenOf(before);
            if (then.x > 0.0 && then.x < 1.0 && then.y > 0.0 && then.y < 1.0) {
                vec4 kept = texture2D(u_history, then);
                float same = 1.0 - smoothstep(0.01 + 0.015 * before.z, 0.03 + 0.04 * before.z, abs(kept.b - before.z));
                now = mix(now, kept.rg, (1.0 - c_temporalBlend) * same * step(0.0, kept.b));
            }
        }
    }
    return vec4(now, here.z, 1.0);
}

// YCoCg: brightness and two colour differences, in which the colours round a pixel make a tighter box.
vec3 toYCoCg(vec3 c) {
    return vec3(dot(c, vec3(0.25, 0.5, 0.25)), dot(c, vec3(0.5, 0.0, -0.5)), dot(c, vec3(-0.25, 0.5, -0.25)));
}
vec3 fromYCoCg(vec3 c) {
    return vec3(c.x + c.y - c.z, c.x + c.z, c.x - c.y - c.z);
}

// The colour pass: this frame's picture, drawn a fraction of a pixel aside from the last (the code half
// moves it each frame), blended with the picture kept from last frame where the same place in the level
// was seen then. Over a few frames each pixel gathers the colour of several points across it: edges come
// out smooth. What was kept is held inside the range of colours round the pixel now, so what moves, opens
// up or changes leaves no ghost behind it. Light past full counts for less in the blend, so one bright
// frame doesn't flash.
vec4 colourPass() {
    vec2 at = v_texCoords;
    vec4 drawn = texture2D(u_texture, at);
    if (u_colourOn < 0.5) return drawn;
    vec2 texel = 1.0 / u_resolution;
    vec3 now = toYCoCg(drawn.rgb);
    vec3 sum = vec3(0.0), squares = vec3(0.0);
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            vec3 c = toYCoCg(texture2D(u_texture, at + vec2(float(i), float(j)) * texel).rgb);
            sum += c;
            squares += c * c;
        }
    }
    vec3 mean = sum / 9.0;
    vec3 spread = sqrt(max(squares / 9.0 - mean * mean, 0.0));
    vec3 low = mean - spread, high = mean + spread;

    // Where this was last frame. What is held in the hand moves with the eye, so it was where it is now.
    vec2 then = at;
    if (u_depthOn > 0.5) {
        vec3 here = placeAt(at);
        if (here.z > c_hand) {
            vec3 before = u_prevToView * (u_eyeAt + u_toWorld * here - u_prevEye);
            if (before.z <= 0.05) return drawn;
            then = screenOf(before);
        }
    }
    if (then.x < 0.0 || then.x > 1.0 || then.y < 0.0 || then.y > 1.0) return drawn;
    vec3 kept = toYCoCg(texture2D(u_colourHistory, then).rgb);
    // Held to the box round the colours now, along the line to their middle.
    vec3 toKept = kept - mean;
    vec3 room = (high - low) * 0.5 + 0.0001;
    vec3 over = abs(toKept) / room;
    float most = max(over.x, max(over.y, over.z));
    if (most > 1.0) kept = mean + toKept / most;

    // What changes by much of its brightness from one frame to the next (a bolt of lightning taking a new
    // shape, a flash) follows the new frame, or the old one lingers beside it.
    float change = abs(now.x - kept.x) / max(max(now.x, kept.x), 0.05);
    float fresh = mix(c_taaBlend, 1.0, smoothstep(0.5, 0.9, change));
    float weightNow = fresh / (1.0 + max(now.x, 0.0));
    float weightKept = (1.0 - fresh) / (1.0 + max(kept.x, 0.0));
    vec3 blended = (now * weightNow + kept * weightKept) / (weightNow + weightKept);
    return vec4(max(fromYCoCg(blended), 0.0), drawn.a);
}

void main() {
    if (u_pass > 3.5) {
        gl_FragColor = bouncePass();
        return;
    }
    if (u_pass > 2.5) {
        gl_FragColor = hazePass();
        return;
    }
    if (u_pass > 1.5) {
        gl_FragColor = colourPass();
        return;
    }
    if (u_pass > 0.5) {
        gl_FragColor = shadePass();
        return;
    }
    vec2 seenAt = v_texCoords;
    if (u_depthOn > 0.5 && u_HeatCount > 0.5 && c_shimmer > 0.0) seenAt += shimmer(v_texCoords);
    vec3 colour = smoothedAt(seenAt);
    vec3 air = vec3(0.0);
    vec3 motes = vec3(0.0);
    float sprayHides = 0.0;
    vec3 flames = vec3(0.0);
    float hidden = 0.0;   // how much of the picture living flames hide
    vec4 smoke = vec4(0.0);
    float veil = 0.0;
    if (u_depthOn > 0.5) {
        bool sky = texture2D(u_depth, v_texCoords).r > 0.99999;
        vec3 here = placeAt(v_texCoords);
        vec4 halfA = vec4(0.0), halfB = vec4(0.0);
        if (u_lightOn > 0.5) keptLight(v_texCoords, sky ? 1000.0 : here.z, halfA, halfB);
        // Turning the view streaks the picture: each point is drawn smeared back towards where it was
        // seen a frame ago. Whatever is held in the hand moves with the eye and is left sharp.
        if (c_motion > 0.0 && u_focus > 0.0 && here.z > 0.7) {
            vec3 before = u_prevToView * (u_eyeAt + u_toWorld * here - u_prevEye);
            if (before.z > 0.05) {
                vec2 moved = (v_texCoords - screenOf(before)) * c_motion;
                moved *= min(1.0, 0.03 / max(length(moved), 0.00001));
                // Under half a pixel of streak is none; drawn anyway, it put the raw picture back over the
                // smoothed edges of a still view.
                if (length(moved * u_resolution) > 0.5) {
                    vec3 streak = colour;
                    for (int i = 1; i < 6; i++) streak += texture2D(u_texture, seenAt - moved * float(i) / 5.0).rgb;
                    colour = streak / 6.0;
                }
            }
        }
        // Depth of field: the eye is focused on what is in the middle of the view, and things well
        // beyond that go soft. Nearer things stay sharp, so the hand and what it holds always are.
        float soft = 0.0;
        if (c_focus > 0.0 && u_focus > 0.0) {
            float reach = length(here);
            // What is in the middle of the view: read here from the depth, a few points about the middle
            // averaged so the focus doesn't jump at an edge. (Read back by the code half, it made the game
            // wait for the card each time.)
            float middle = (distanceAt(vec2(0.5, 0.5)) + distanceAt(vec2(0.47, 0.5)) + distanceAt(vec2(0.53, 0.5))
                          + distanceAt(vec2(0.5, 0.46)) + distanceAt(vec2(0.5, 0.54))) * 0.2;
            float focusOn = clamp(middle, 0.5, 30.0);
            soft = c_focus * smoothstep(0.35, 0.9, max(reach - focusOn, 0.0) / max(reach, 0.001));
            // The blur is made here from what lies about as far away or further. The game's own blurred
            // copies of the picture can't be used: they smear near things, a plant or what is held in
            // the hand, over what is behind them, which shows as a ghost round them.
            if (soft > 0.02) {
                // Many samples close together: a few spread wide show a thin bright thing (a candelabra's arms) as
                // two or three offset copies of it rather than soft.
                vec2 spread = soft * 4.5 / u_resolution;
                vec3 sum = colour;
                float count = 1.0;
                for (int i = 0; i < 24; i++) {
                    float angle = float(i) * 2.3999632;
                    vec2 on = v_texCoords + vec2(cos(angle), sin(angle)) * sqrt((float(i) + 0.5) / 24.0) * spread;
                    float counts = step(here.z * 0.8, distanceAt(on));
                    sum += texture2D(u_texture, on).rgb * counts;
                    count += counts;
                }
                colour = sum / count;
            }
        }
        // Nothing shows through fog, so shade and shadow fade out with it.
        float fade = shadeFade(here);
        float open = 1.0;
        float shadow = 0.0;
        vec4 mirror = vec4(0.0);
        vec3 passedOn = vec3(0.0);
        vec3 fire = vec3(0.0);   // flames and the like, mirrored in the floor
        // What is held in the hand gets none of these, and they come in gradually over the next tile: a
        // sudden start shows as a square drawn round the view in a tunnel.
        if (!sky && fade > 0.0) {
            bool onWater = onWaterAt(here);
            vec3 normal = shadedFacing(v_texCoords, here, onWater);
            if (u_shadeOn > 0.5) {
                vec2 kept = keptShade(v_texCoords, here.z);
                open = kept.x;
                shadow = kept.y;
            } else {
                vec2 worked = shadeAt(v_texCoords, here, normal, fade);
                open = worked.x;
                shadow = worked.y;
            }
            if (c_bounce > 0.0) passedOn = u_lightOn > 0.5 ? halfB.rgb : bounced(v_texCoords, here, normal) * fade;
            float fireShown = 0.0, fireSoft = 1.0;
            vec3 fireTint = vec3(1.0);
            // Floors: the surfaces that face up. They mirror the room a little, more at a low
            // angle, and less in the dark lines of a texture (cracks, mortar) than on its faces. Water has mirrored
            // it already, in its ripples (water.frag): mirrored again here, flat, it showed twice, with the hard
            // edges of what a floor's reflection can't see.
            if (c_wet > 0.0 && !onWater && dot(u_up, u_up) > 0.5 && dot(normal, u_up) > 0.92) {
                vec3 look = normalize(here);
                mirror = mirroredInFloor(v_texCoords, here, look);
                float square = 1.0 - max(dot(-look, u_up), 0.0);
                float glance = 0.10 + 0.90 * square * square;
                float own = dot(colour, vec3(0.299, 0.587, 0.114));
                float round_ = dot(texture2D(u_texture3, v_texCoords).rgb, vec3(0.299, 0.587, 0.114));
                float smooth_ = clamp(0.65 + (own - round_) * 5.0, 0.2, 1.0);
                // Beside water the floor is wet (see main.frag): it mirrors clearly, cracks and all, whatever it is made of.
                float damp = 0.0;
                if (u_fieldOrigin.z > 0.5) {
                    vec3 world = u_eyeAt + u_toWorld * here;
                    vec2 onMap = (world.xz - u_fieldOrigin.xy) / 64.0;
                    if (onMap.x > 0.0 && onMap.y > 0.0 && onMap.x < 1.0 && onMap.y < 1.0) {
                        vec4 field = texture2D(u_fieldMap, onMap);
                        float above = world.y - (field.g * 16.0 - 8.0);
                        damp = smoothstep(0.66, 0.9, field.r) * (1.0 - smoothstep(0.1, 0.5, above)) * clamp(c_damp, 0.0, 1.0);
                    }
                }
                fireShown = glance * mix(smooth_, 1.0, damp) * mix(c_wet * (1.0 - u_roughFloors), max(c_wet, 0.42), damp) * fade;
                fireSoft = mix(1.0, 0.6, damp);
                mirror.a *= fireShown;
            }
            // Ice and frost, where the code half's map of the tiles round the eye says.
            if (u_iceOrigin.z > 0.5 && (c_ice > 0.0 || c_frost > 0.0)) {
                vec3 world = u_eyeAt + u_toWorld * here;
                vec3 worldFacing = u_toWorld * normal;
                // A little out from the surface, so a wall reads the open tile in front of it.
                vec2 onMap = (world.xz + worldFacing.xz * 0.08 - u_iceOrigin.xy) / 64.0;
                vec4 kind = vec4(0.0);
                if (onMap.x > 0.0 && onMap.y > 0.0 && onMap.x < 1.0 && onMap.y < 1.0) kind = texture2D(u_iceMap, onMap);
                vec3 look = normalize(here);
                float own = dot(colour, vec3(0.299, 0.587, 0.114));
                // Ice floors mirror the room clearly, most at a low angle, in a cool tint; snow on
                // them (white, and pale) stays matte.
                if (kind.r > 0.5 && c_ice > 0.0 && dot(u_up, u_up) > 0.5 && dot(normal, u_up) > 0.92) {
                    vec4 seen = mirroredInFloor(v_texCoords, here, look);
                    float square = 1.0 - max(dot(-look, u_up), 0.0);
                    float glance = 0.4 + 0.6 * square * square * square;
                    float clear = 1.0 - smoothstep(0.5, 0.75, own);
                    float ice = min(seen.a * glance * clear * c_ice * fade, 0.9);
                    float iceShown = min(glance * clear * c_ice * fade, 0.9);
                    if (iceShown > fireShown) {
                        fireShown = iceShown;
                        fireSoft = 0.25;
                        fireTint = vec3(0.82, 0.92, 1.05);
                    }
                    if (ice > mirror.a) mirror = vec4(seen.rgb * vec3(0.82, 0.92, 1.05), ice);
                }
                // Frost on walls in cold places: rime gathered at their foot and in corners, broken
                // into patches, with specks of crystal that glint as the eye moves.
                if (kind.g > 0.5 && c_frost > 0.0 && abs(dot(normal, u_up)) < 0.35) {
                    float patches = patchy(world * 6.0) * 0.65 + patchy(world * 17.0) * 0.35;
                    float aboveFloor = world.y - (kind.b * 6.0 - 2.0);
                    float gathered = 0.55 + 0.9 * (1.0 - open) + 0.7 * smoothstep(0.7, 0.0, aboveFloor);
                    float rime = smoothstep(0.25, 0.55, patches * gathered) * c_frost * fade;
                    vec3 white = vec3(own * 2.2 + 0.03) * vec3(0.88, 0.95, 1.06);
                    colour = mix(colour, white, min(rime * 0.75, 0.85));
                    float speck = chance(floor(world * 48.0));
                    float glint = step(0.985, fract(speck * 7.0 + dot(look, vec3(3.1, 1.7, 2.3)) * 3.0));
                    colour += vec3(0.9, 0.95, 1.0) * glint * min(rime, 1.0) * (own * 2.0 + 0.05);
                }
            }
            // Flames and magic are drawn over the finished picture, further down, so a floor can't find them in it.
            if (fireShown > 0.004 && c_fireMirror > 0.0 && u_FlameCount + u_BoltCount + u_BurstCount + u_BeamCount + u_BlastCount > 0.5) {
                fire = fireMirrored(here + u_up * 0.02, reflect(normalize(here), u_up), u_up, fireSoft, floorReach) * c_fireMirror;
                // A flame hides what is mirrored behind it, or a bright wall there would wash it out.
                mirror.a *= 1.0 - 0.85 * min(max(fire.r, max(fire.g, fire.b)), 1.0);
                fire *= fireTint * fireShown;
            }
        }
        if (u_TorchCount > 0.5 && c_haze > 0.0) {
            if (u_lightOn > 0.5) {
                air = halfA.rgb;
            } else {
                air = haze(v_texCoords, sky ? u_fogReach : min(length(here), u_fogReach)) * c_haze;
                // Never enough to wash a wall out, however many torches line up.
                air = air / (1.0 + max(air.r, max(air.g, air.b)) / 0.22);
            }
        }
        if (u_TorchCount > 0.5 && c_dust > 0.0 && u_clock > 0.0) {
            motes = dust(v_texCoords, sky ? u_fogReach : min(length(here), u_fogReach)) * c_dust;
        }
        if (u_SprayCount > 0.5 && c_spray > 0.0 && u_clock > 0.0) {
            vec4 wet = spray(v_texCoords, sky ? u_fogReach : min(length(here), u_fogReach), colour) * c_spray;
            motes += wet.rgb;
            sprayHides = min(wet.a, 0.85);
        }
        if (u_HeatCount > 0.5 && c_embers > 0.0 && u_clock > 0.0) {
            motes += embers(v_texCoords, sky ? u_fogReach : min(length(here), u_fogReach)) * c_embers;
        }
        if (u_BoltCount > 0.5 && c_projectiles > 0.0) flames += bolts(v_texCoords, sky ? 1000.0 : here.z);
        if (u_SparkCount > 0.5 && c_projectiles > 0.0) flames += sparks(v_texCoords, sky ? 1000.0 : here.z);
        if (u_BurstCount > 0.5 && c_projectiles > 0.0) flames += bursts(v_texCoords, sky ? 1000.0 : here.z);
        if (u_BeamCount > 0.5 && c_projectiles > 0.0) flames += beams(v_texCoords, sky ? 1000.0 : here.z);
        if (u_PuffCount > 0.5 && c_puffs > 0.0) {
            // Smoke hides what is behind it, and is shaded with the room as the game's own puff would be.
            smoke = puffs(v_texCoords, sky ? 1000.0 : here.z);
            colour = colour * (1.0 - smoke.a) + smoke.rgb;
        }
        if (u_FlameCount > 0.5 && c_torchFlames > 0.0) {
            vec4 tongues = torchFlames(v_texCoords, sky ? 1000.0 : here.z);
            flames += tongues.rgb;
            hidden = tongues.a;
        }
        if (u_BlastCount > 0.5 && c_blasts > 0.0) {
            vec4 ball = blasts(v_texCoords, sky ? 1000.0 : here.z);
            flames = flames * (1.0 - 0.8 * ball.a) + ball.rgb;
            hidden = 1.0 - (1.0 - hidden) * (1.0 - ball.a);
        }
        if (c_mist > 0.0 && u_eyeHeight > 0.0) {
            veil = u_lightOn > 0.5 ? halfB.a : veiled(here, sky ? u_fogReach : min(length(here), u_fogReach));
        }
        if (u_depthOn > 1.5) {   // the code half's way of showing one part alone, for checking
            vec3 part = u_depthOn < 2.5 ? vec3(open) : (u_depthOn < 3.5 ? vec3(1.0 - shadow)
                      : (u_depthOn < 4.5 ? air : (u_depthOn < 5.5 ? mirror.rgb * mirror.a + fire : (u_depthOn < 6.5 ? passedOn * 3.0 : (u_depthOn < 7.5 ? vec3(veil) : (u_depthOn < 8.5 ? motes : vec3(soft)))))));
            gl_FragColor = vec4(part, 1.0);
            return;
        }
        // Flames and other things that give light keep theirs.
        float lit = max(colour.r, max(colour.g, colour.b));
        colour *= mix(open * (1.0 - c_shadows * shadow), 1.0, smoothstep(c_keepsLit, 1.0, lit));
        // What a surface passes on is tinted by its own colour, as paint tints the light it reflects.
        vec3 own = mix(vec3(1.0), colour / max(max(colour.r, max(colour.g, colour.b)), 0.04), 0.6);
        colour += passedOn * own * c_bounce * (1.0 - smoothstep(0.5, 0.9, lit));
        // A wet floor keeps most of its own colour under what it mirrors.
        colour = colour * (1.0 - 0.45 * mirror.a) + mirror.rgb * mirror.a + fire;
    }
    vec3 wide = texture2D(u_texture1, v_texCoords).rgb;
    vec3 mid = texture2D(u_texture2, v_texCoords).rgb;
    vec3 narrow = texture2D(u_texture3, v_texCoords).rgb;

    // Clarity. Held back where the picture is already bright, so torches don't get dark rings.
    vec3 detail = colour - narrow;
    float headroom = max(1.0 - max(colour.r, max(colour.g, colour.b)), 0.0);
    colour = max(colour + detail * c_clarity * headroom, 0.0);

    // Glow. The eye is wide open in the dark, so lights glow more there.
    vec3 glow = bright(wide) * 0.55 + bright(mid) * 0.30 + bright(narrow) * 0.15;
    if (u_hdr > 0.5 && u_depthOn > 0.5 && u_FlameCount > 0.5 && c_torchFlames > 0.0 && c_flameGlow > 0.0) {
        glow += flamesGlow(v_texCoords);
    }
    colour += glow * c_glow * (1.25 - 0.6 * clamp(u_eyeAdaptation, 0.0, 1.0));

    // Mist takes its light from what is round it: the picture blurred wide, the level's fog, and the
    // glow of torches in the air.
    if (veil > 0.0) {
        // Paler and greyer than the place itself, as mist is, and never darker than it.
        // From the place itself, not a blurred copy of the picture, which would carry ghosts of near things.
        float brightness = dot(colour, vec3(0.299, 0.587, 0.114));
        vec3 mistLight = mix(colour, vec3(brightness), 0.45) * 1.2 + 0.03 + u_fogTone * 0.1 + air * 2.0;
        colour = mix(colour, mistLight, veil);
    }
    colour = colour * (1.0 - hidden) * (1.0 - sprayHides) + air + motes + flames;

    // Grime, in Doom's levels: their dark is lifted to show what is in it, the shadows go olive-brown as old
    // oil and soot, the light keeps a dirty warmth, and the colour is worn a little. Delver's own levels
    // are left as they are.
    float grime = c_grime * u_grime;
    if (grime > 0.0) {
        float before = dot(colour, vec3(0.299, 0.587, 0.114));
        colour = pow(max(colour, 0.0), vec3(1.0 - 0.1 * grime)) + vec3(0.012, 0.010, 0.006) * grime;
        float lum = dot(colour, vec3(0.299, 0.587, 0.114));
        float shade = 1.0 - smoothstep(0.05, 0.45, lum);
        colour *= mix(vec3(1.0), mix(vec3(1.02, 0.98, 0.9), vec3(0.95, 0.95, 0.82), shade), grime);
        colour = mix(colour, vec3(lum), 0.14 * grime);
        // Nothing that was bright gets brighter: the lift is for the dark.
        colour *= mix(1.0, min(1.0, (before + 0.06) / max(lum, 1e-3)), smoothstep(0.35, 0.8, before) * grime);
    }

    // The film curve works on light itself, not on the screen's values.
    // Light brighter than full, kept with c_hdr, is rolled off here rather than in the world's shaders,
    // after the glow and the shadows have had it at its true brightness.
    // The lift in brightness was made for torchlit halls; under a sky lit as day the land was washed out by it.
    float exposure = mix(c_exposure, 1.0, c_skyEase * smoothstep(0.1, 0.6, u_skyLight));
    vec3 light = pow(max(colour, 0.0), vec3(2.2)) * exposure;
    vec3 filmed = pow(film(light), vec3(1.0 / 2.2));
    colour = mix(u_hdr > 0.5 ? rolledOff(colour) : colour, filmed, c_film);

    float grey = dot(colour, vec3(0.299, 0.587, 0.114));
    colour = max(mix(vec3(grey), colour, c_colour), 0.0);

    // The place's tone, as a film is graded: the shade leans to the hue of the level's own fog (red in the
    // dungeon, green in the caves, teal in the sewers, violet among the undead, blue in the cold) and the
    // light a little to its opposite, each at the brightness it had. Fog with no hue leaves it alone, and
    // Doom's levels have their own grade.
    float hueOfPlace = max(u_fogTone.r, max(u_fogTone.g, u_fogTone.b)) - min(u_fogTone.r, min(u_fogTone.g, u_fogTone.b));
    float placed = c_place * smoothstep(0.02, 0.15, hueOfPlace) * (1.0 - grime);
    if (placed > 0.0) {
        vec3 weights = vec3(0.299, 0.587, 0.114);
        vec3 hue = max(u_fogTone / max(u_fogTone.r, max(u_fogTone.g, u_fogTone.b)), 0.1);
        vec3 opposite = 1.0 / hue;
        hue /= dot(hue, weights);
        opposite /= dot(opposite, weights);
        grey = dot(colour, weights);
        colour *= mix(vec3(1.0), hue, 0.2 * placed * (1.0 - smoothstep(0.08, 0.55, grey)));
        colour *= mix(vec3(1.0), opposite, 0.07 * placed * smoothstep(0.45, 0.9, grey));
    }

    // The eye in the dark sees by its rods: little colour, and what there is leans blue. Only the darkest
    // parts, and only while there is little light where you stand.
    float night = c_night * (1.0 - smoothstep(0.25, 0.8, u_eyeAdaptation)) * (1.0 - grime);
    if (night > 0.0) {
        grey = dot(colour, vec3(0.299, 0.587, 0.114));
        colour = mix(colour, grey * vec3(0.84, 0.98, 1.22), 0.7 * night * (1.0 - smoothstep(0.03, 0.3, grey)));
    }

    if (c_lift > 0.0) {
        grey = dot(colour, vec3(0.299, 0.587, 0.114));
        colour = mix(colour, pow(max(colour, 0.0), vec3(0.72)), min(c_lift, 1.0) * (1.0 - smoothstep(0.0, 0.55, grey)));
    }

    vec2 fromCentre = v_texCoords - 0.5;
    colour *= 1.0 - (c_corners + 0.12 * grime) * smoothstep(0.35, 0.85, length(fromCentre) * 1.15);

    if (c_colourAid > 0.5) colour = aided(clamp(colour, 0.0, 1.0));

    colour += (pattern(v_texCoords * u_resolution) - 0.5) / 255.0;

    gl_FragColor = vec4(clamp(colour, 0.0, 1.0), 1.0);
}
