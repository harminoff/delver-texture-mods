# Delver HD

A shader mod for Delver: the game's art and levels are untouched, and the way they are drawn changes.

## What it does

- **Per-pixel lighting.** Lights that move (a torch in the hand, a fireball, a lantern you carry) light every
  pixel instead of each corner of a tile, and a surface facing the light is lit more than one turned away.
  This is always on, as are the next three.
- **Relief.** Delver has no bump maps, so the light and dark of each texture are read as height: mortar lines,
  cracks and plank gaps catch a moving light on one side and fall into shade on the other.
- **More lights.** With the code half, up to 12 moving lights shine at once instead of the game's 4, so a
  fight full of fireballs no longer has lights popping in and out. (`LIGHTS` in `src/hddelver/Main.java`.)
- **Normal and shine maps from texture mods.** With the code half, a texture mod can bring its own maps: beside
  a sheet such as `textures.png`, a `textures_n.png` (red, green: which way each texel tilts across and up the
  texture; blue: how open it is to light; alpha 0 where a texture has no maps) and a `textures_s.png` (red:
  smoothness; green: mirror-likeness; blue: glow; alpha: depth). Where a texture has them they replace the relief and shine
  worked out from the picture. The Minecraft pack converter writes them from packs that follow the LabPBR standard.
- **Depth in surfaces** (parallax). Where a texture's maps say how deep each texel lies (the shine sheet's
  alpha: 255 at the surface, less further in), it is drawn with that depth: bricks stand proud of their mortar
  and cobbles bulge, shifting a little as you move, and torches and moving lights cast short shadows across
  them, from the bricks onto the mortar. Each pixel of the texture stands out as a small block with a solid
  top and solid sides, in its own colour and a little darker towards the foot, however close you get. Needs the
  code half and maps (`c_depthMap`, `c_depthShadow`).
- **Shine.** A highlight from each moving light that slides across a surface as you walk. Bright surfaces such
  as gold shine most.
- **Up and down.** Floors are lit a little more than ceilings.
- **The light's colour and contrast.** The level's own light can be made whiter, from the game's orange
  torches towards white (`c_lightColour`; moving lights and lava keep their colour on walls and floors), and given more contrast, so dim places grow darker while lit ones stay bright
  (`c_lightContrast`). Off as the mod comes; the Natural preset uses both, for a look closer
  to Minecraft's shader packs with a converted pack. Walls, floors, monsters and items alike; no code needed.
- **The "HD" filter.** Glow round torches, lava and anything bright; clearer detail; a film-like response to
  light; a little more colour; darker corners. You switch this on yourself (below).
- **The tone of each place.** The shade of a place leans to the colour of its own fog, and the light a little
  to the opposite, as a film is graded: red in the dungeon, green in the caves, teal in the sewers, violet
  among the undead, blue in the cold. Taken from the level, so levels from other mods get theirs; a level
  whose fog has no colour is left alone (`c_place`, needs the code half). And where there is little light
  about you, the darkest parts of the picture lose their colour and lean blue, as eyes do in the dark
  (`c_night`). Both are part of the HD filter.
- **Under an open sky.** The filter lifts the light going into its film curve (`c_exposure`, 1.45), which suits
  torchlit halls. Under a sky lit as day, as on the outdoor land of Delver: Expeditions, that washed the land out,
  so there the lift eases back to none, by how much of the light where you stand comes from the sky
  (`c_skyEase`, 1 as the mod comes; 0 lifts it everywhere alike; needs the code half). Roofed places, every
  dungeon of the game's own among them, are left as they were. On the Expeditions town it brought the picture
  from 132 levels in 255 on average to 112, beside the game's own 113.
- **For comfort.** Brighter darks for a dim screen (`c_lift`), and an aid for eyes that tell some colours
  apart poorly (`c_colourAid`: 1 red-weak, 2 green-weak, 3 blue-weak), both off as the mod comes; the
  Steady preset holds still what moves of its own accord (wavering air and light, streaking, soft
  distance). Part of the HD filter.
- **A smaller picture for weak graphics cards.** The game draws each frame into a picture as big as the next
  powers of two above the window (4096 by 2048 for a window 2752 by 1152), over twice the pixels the window
  has. `c_canvas` 1 makes it exactly the window's size, and less than 1 smaller still; 0 leaves the game's.
  Smaller than the window, the HD filter draws it up to the window with AMD's FidelityFX Super Resolution 1
  (`c_upscale`): its edge-adaptive upscale, then a sharpen after its RCAS (`c_upSharp`, 0.8). Edges stay
  clean and close to what the window's own size gives, where a plain stretch blurs them. In the test room at
  0.67, edges came out as crisp as at full size; the sharpen makes them a touch crisper still.
  In a dungeon room at that window size, drawing the world took the graphics card about 3.0 ms a frame at the
  game's size, 1.4 ms at 1 and 1.0 ms at 0.75 (an RTX 3080; the filter's own time does not change). Needs the
  code half. The Balanced and Performance presets use 1, Handheld 0.75.
- **Soft light at half size.** The haze round torches, the mist and the light passed on between surfaces
  (`c_bounce`) are soft, so the filter works them out on a picture half the screen's size each way, a quarter
  of the work, and fills them out again along the depth, so none spills over an edge onto what stands in
  front (`c_halfLight`, on as the mod comes; 0 works them out for every pixel). The shade where surfaces meet
  and the torch shadows were already worked out so, with `c_temporal`. At a window of 2752 by 1152 on an
  RTX 3080 it took 0.3 to 0.9 ms a frame off the filter's 3.5 to 7.6 ms, 2 to 4 frames a second, in dungeons
  and on the outdoor land of Delver: Expeditions; the pictures differ by under half a level in 255 on
  average. Needs the code half, and a graphics card that reads 21 textures at once.
- **The filter at the window's size.** With the game's smoothing of edges (FXAA, in its options) on, the
  game hands the filter a picture as big as the next powers of two above the window, 4096 by 2048 for a
  window of 2752 by 1152, and the filter was stretched over all of it: 2.6 times the window's pixels, then
  shrunk back. The code half gives the game one the window's size instead, with the same look. On an RTX
  3080 the filter went from 3.2 to 1.3 ms and the smoothing from 1.25 to 0.8 ms, 68 to 81 frames a second
  on the outdoor land of Delver: Expeditions. Corner shade also looks two ways round each frame rather than
  four when `c_temporal` blends the frames, as it turns a little each frame (2.3 to 1.7 ms).
- **Light brighter than full.** The game draws each frame into a picture of eight bits a colour, so any
  light brighter than full white is cut off there: a torch's flame, lava and stone right beside a torch all
  end up the same white or yellow, and the glow round them can't tell them apart. With the code half and the
  HD filter, that picture (and the game's blurred copies of it, which the glow is made from) keeps half
  floats instead, so light past full is kept as it is. The world's shaders then leave it alone, the glow grows
  with how bright a thing really is (`c_hdrGlow` sets how much more), and the filter rolls it down to the
  screen at the very end. What gives light of its own (lava, the game's flames and fires, glowing parts of
  textures) is drawn brighter than its picture (`c_hdrBright`, twice as the mod comes), so lava's seams throw
  a glow over the crust round them. The living flames on torches and fires, which the filter draws after the
  game has blurred the picture, get a soft glow of their own in the fire's colour (`c_flameGlow`), which thins
  as you come near and it spreads over more of the screen; one hidden at its heart gives none. `c_hdr` 0 cuts it off as the game does; another filter, or a graphics card that
  refuses half floats, gets the game's picture. With it on, `c_highlights` has no effect: the filter does
  that roll-off instead.
- **Light carried across the level.** The game lights each spot only from the lamps that reach it straight;
  nothing bounces. With the code half, the light the game gives each open tile near you (less the level's
  ambient light and the sky's, which are everywhere alike), and lava's glow, is spread a few tiles through open tiles, round
  corners and down passages but never through a wall, and walls, floors, monsters and items take it as light
  thrown back (`c_spread`, 0.2 as the mod comes; 1 is as strong again as the light itself). Unlike
  `c_bounce`, which works from what is on screen, it comes from the level's map, so it is there when its
  source is behind you. Made on the processor in about 4 ms every few seconds or as you walk on, from a
  64-tile square round you, and read from texture unit 15: a graphics card that can't read 16 textures at
  once goes without.
- **Shade in closed-in places.** From the same map: each open tile near you is given how far one can see from
  it along eight ways (up to four tiles), less under a low roof. Corridors, alcoves, dead ends and small rooms
  are then darker than open halls (`c_mapShade`, 0.5 as the mod comes): the level's ambient light in full, the
  light straight from lamps by half, so a torch still lights its corridor. It works from the map, not the
  screen, so it holds as you turn and reaches further than the shade in corners (`c_occlusion`), which keeps
  the small detail. In the test room it darkens a picture by 2 to 7 levels in 255 on average.
- **Reflections from the map.** A reflection in water or a wet floor is found by following the mirrored line
  across the picture, so what is off the screen can't be found that way: water used to guess it from the
  room at the screen's edge (which smears when you look down into a pool), and wet floors let it fade. Now,
  with the code half, the line is followed on through the level's map of floors and ceilings (the one the
  level shadows use, so `c_gridShadows` must be on) to the wall or ceiling it meets, and that surface is
  drawn in its own colour: the mean of its texture, in the light where it is. The same map as the light
  spread holds those colours, in a second half below it, so it needs no texture unit of its own. The colours
  are the textures' means, not their pictures, so a far reflection shows the right colour and brightness
  but no detail; ripples hide the rest. `c_mapMirror` (1 as the mod comes) sets how much; 0 goes back to
  the guess. Reading each sheet of textures for its colours takes a few milliseconds once, as a level
  loads.
- **Water and lava.** Smooth ripples in place of blocky ones, a layer drifting underneath for depth, glints,
  and a brighter surface seen at a low angle. This is always on.
- **Reflections and a bed for the water.** With the code half and Post Processing on, still water mirrors what
  stands above it and is on screen (walls, torchlight, sky), more strongly at a low angle. Delver draws nothing
  under the surface, so a bed is imagined a little way down, with rippling light on it that slides behind the
  surface as you move. The game draws things after the water, so the solid ones that are not part of the level
  (torches, pots, items) are drawn into the water's copy of the room as well, up to 14 tiles off; a torch off the
  screen is mirrored as a plain stick in its own colours. Flat pictures (monsters, mostly) and plants are not mirrored;
  waterfalls and lava are left as they were.
- **What you hold in the water.** Whatever is in either hand, solid or flat, is mirrored in the water you stand in or
  beside, swings and all. The game draws the hands last, and the water shows the side of a thing that you can't see,
  so it is drawn once more before the water is, upside down below the surface. The two meet where it touches the
  water, which rolls. `c_mirror` sets how strongly it shows, as for the rest of the room.
- **Water without seams.** A pool is one sheet, where four things drew lines across it from tile to tile. The water's
  picture is read so that each tile runs on into the next (a smooth read took in a little of the texture beside it on
  the sheet). A step of under 0.15 of a tile between two tiles of water is part of the surface, not a thin white fall;
  the level's map tells the two apart. Reflections that leave the screen blend from tile to tile, and where the map
  has nothing for them (open sky) they are the room at the screen's edge, much blurred. And the HD filter no longer
  mirrors the room in water a second time, as it does in a wet floor.
- **Fire in reflections.** Torch flames, fires, and bolts, bursts and beams of magic show in water, in ice, and in
  the wet floor beside water (`c_fireMirror`, in `water.frag` and `post_filter_hd.frag`; needs the code half). Dry
  stone shows them faintly, if at all. They are drawn after everything else, so a reflection worked out from the
  picture can't have them. Instead each mirrored line is held against the flames themselves, so one off the screen is
  mirrored too. Walls hide them, by the level's map, and so do monsters that are on the screen. Water breaks a flame
  up with its ripples; a rough floor blurs it. A torch or fire shows only if it has a living flame (`c_torchFlames`,
  `c_fireFlames`), an explosion only as a ball of fire (`c_blasts`), and magic only if it is drawn by the filter
  (`c_projectiles`).
- **Torch-lit monsters and items.** With the code half, a figure beside a torch is brighter on the side
  towards it and darker on the side away, and a torch behind a figure gives it a rim of light. Monsters made
  solid (`c_solidMonsters`) are shaped block by block in the same way. Figures also cast the torch shadows
  described below.
- **Solid monsters.** With the code half, monsters are solid figures built from their own pictures, one for each step
  of a walk or attack: every pixel is a block, and the figure is thin at its outline and full in the middle. They
  stand turned 30 degrees from facing you (`c_monsterTurn`), so one side always shows, follow you a little late and
  lean as they walk. As one dies it bursts into its blocks, and no body is left (`c_cubeBurst`). They can sway as well
  (`c_monsterWobble`, 0 as the mod comes). `c_solidMonsters` at 0 goes back to the game's flat pictures.
- **Looks for enemies.** All off as the mod comes, and on enemies only, flat or solid; items and everything else
  keep their own look. Backlight (`c_backlight`), cel shading with an ink line (`c_cel`), comic dots
  (`c_halftone`), richer colour (`c_pop`), a paper cut-out (`c_paper`) and a card standee (`c_standee`). On a solid
  monster the paper is a thin sheet it stands out of, and the card a real piece of card that turns with it. Needs
  the code half, which draws enemies with shaders of their own (`hd-figure` and `hd-monster` in
  `data/shaders.dat`) so that nothing else is touched.
- **Light passed on between surfaces.** A surface picks up a little light and colour from lit ones beside it:
  the floor under a blue-lit wall turns bluish, a corner by lava glows red, and the foot of a wall is lifted by
  a bright floor. Part of the HD filter; needs the code half.
- **Dust in torchlight.** Small specks drift in the air and show only where a torch lights them. They have fixed
  places in the level, so they stay put as you walk past. Part of the HD filter; needs the code half.
- **Heat shimmer.** The air wavers above torch flames, fires and lava, bending what is seen through it. Part of
  the HD filter; needs the code half.
- **Depth of field.** The eye is taken to be focused on whatever is in the middle of the view, eased over time,
  and things well beyond that go soft. Nearer things stay sharp, so the hand and what it holds always are.
  Part of the HD filter; needs the code half.
- **Motion blur.** The picture streaks as the view turns. Off as the mod comes (`c_motion`); needs the code half.
- **Soft smoke and dust.** See-through pictures fade out where they meet a wall or the floor, where the game
  cuts them off in a hard line; on water, too, and the game's drifting fog as well (`fog.frag`). Needs the code half.
- **Fire.** Four things together. Flames sway and lick upward all the time, where the game swaps between a few
  still pictures (any yellow or orange part of a picture that gives its own light counts as flame; this one
  needs no code). The light round each torch wavers with its flame, each torch in its own time; only the light
  the mod adds wavers, over the level's steady baked light. Sparks rise from flames, fires and lava and fade.
  Lava lies still and flush with the floor (the game lifts and rolls it like water); see Lava, below.
- **Lava.** Pools and channels are crusted over: thick plates of cooled grey rock afloat on the glowing
  liquid. The crust has a shape, as the walls have from their depth maps. Each plate is a slab that stands to
  its own height and is tipped its own way, lumpy on top, with steep broken sides that go down to the liquid
  and glow at the foot; where two plates press together their edges are pushed up, here and there, into a
  lip, and the crack between them is only a shallow groove. The line of sight is followed down to that shape,
  so a plate that stands high hides the gap behind it and the foot of the next plate, and the whole crust
  shifts within itself as you move (`c_lavaDepth`; it needs the code half, which says where the eye is; 0
  lays it flat, still shaded). The plates drift slowly, all together, and never turn, and the cracks between
  them run straight a little way and then kink, as cracks in rock do. Where the lava runs hot the plates pull
  apart into wide rifts of
  liquid: nearly white along the middle, where it wells up, and cooling to orange and red towards the plates
  under a thin skin that tears. Where it runs cool they press together and only a hairline glows
  (`c_lavaHeat`: more opens the rifts, less crusts it over). Each plate is rock: rough and pitted, cracked in
  patches into smaller pieces, some wrinkled into ropes, shaded by which way each part of it faces, lit by
  the room with a dull silver sheen and, along its edges, by the liquid beside it (`c_lavaRelief`; 0 leaves
  them flat).
  Heat sets the colour as a camera sees it, from black through dull red, orange and yellow to nearly white,
  and the brightness climbs steeply with it, so the crust stays dark and only the liquid glows. Now and then
  liquid wells up under the crust, tears it open, swells into a bubble and bursts; a ring runs out from it
  and the hole skins over and crusts up again (`c_bubbles`). With the
  code half the lava follows the level: it maps the lava round you tile by tile, finds each lip it spills
  over and how far every tile is from one, and the crust is carried along the run towards its lip, quicker
  and torn wider as it nears the edge (only how far along it is moves, so it is never set back, however
  the run turns). Where a fall lands the crust breaks up and runs hottest, and it cools and closes over
  again the further it spreads from there. Lava that flows to no lip creeps slowly as before. Across a run
  the crust is drawn by where it lies across the level, once for runs along each axis and blended where a
  run turns, so it never shears at a bend.
- **Solid plants.** Grass, weeds and hanging plants (the game's Foliage: one flat picture turned to the
  eye) near you are two layers of their picture crossed at right angles, each solid pixel a little block,
  so a tuft is the same from every side and stands where it grows as you go round it. Each is turned its
  own way and sways a little from its root. Beyond 14 tiles the picture is kept. Nothing of it is saved
  with a game (`c_solidPlants`, needs the code half; 0 leaves them flat).
- **Living fires.** Whatever burns, the game draws as a stream of flat puffs. Instead the filter draws sheets of
  living fire, hottest low in the middle and torn into licks that rise and part as they go. A monster on fire has one
  behind it, so its whole shape stands against the flames, and a lower one over its legs. Fires on the floor, doors
  and crates alight, the temple's braziers and camps' fires (which were glowing logs with no flame) have a tall one
  and a lower one before it. When you are on fire yourself, licks come up into the foot of the view, and sink as you
  look down. Each is as big as the fire is now, so it dies down as it burns out, and is the fire's colour: the End's
  is purple. The flash where an enchanted weapon hits is a quick flare in the enchantment's colour. Only the flat
  pictures are hidden, while the frame is drawn; the light, embers and sound stay the game's. The filter draws up
  to 32 flames: the nearest 16 torches first, then fires, then loose licks (`c_fireFlames`, needs the code half and
  `c_torchFlames`; 0 leaves the pictures).
- **Explosions.** A bomb going off, or a bolt from a fire wand, was one flat picture played once. It is now a ball
  of fire: a flash, then flame that swells and rolls outward, cooling from near white through orange to red and soot,
  and wearing away. It is round, so it goes round what stands in it. Its light, smoke, sparks and scorch marks stay the
  game's (`c_blasts`, needs the code half; 0 leaves the picture).
- **Round pots.** Pots, urns and spider eggs (the game's breakables drawn as a flat picture turned to the
  eye; its barrels and crates are models already) are made round: the picture's outline, row by row, is
  spun about its middle into a solid shape, and the picture is wrapped round it, the front of it on the
  front and the same again behind. As big and as high as the game draws the picture, lit as the room is,
  and shaking when struck. A picture that isn't near enough the same on both sides (a bush) is left flat.
  Nothing of it is saved with a game (`c_solidPots`, needs the code half; 0 leaves them flat).
- **Things in flight.** Arrows, bolts and thrown things, which the game draws as two flat pictures crossed
  along the way they fly, are made solid from their own picture, every pixel a little block, as long and as
  tall as the game draws them. What is drawn in the picture (an arrow corner to corner, as item pictures
  have it) is turned straight, so arrows fly, stick in walls and lie on the floor point first, not tilted
  as the game has them. Bolts of magic, flat pictures turned to the eye, are hidden while the frame is
  drawn and the HD filter draws each in its place: a core so hot it is nearly white, a glow of its colour
  round it, and a streak left behind it along its flight; what stands in front of one hides it. Where a
  bolt hits, the game's flat flash and ring are hidden and the filter draws a burst instead: a flash that
  swells and fades at once, and a shell of light spreading round it as a sphere does, brightest at its
  edge. The glowing sparks thrown out (and any others near by, the nearest 32) are each drawn as a hot
  point streaked along the way it flies, fading as the spark dies. Beams (the Storm wand's lightning and the
  Demonhorn Staff's beam), which the game draws as a flat strip from the hand, are drawn whole by the filter
  from where they were cast to their head: lightning a white-hot crooked line that jumps to a new path many
  times a second, now and then with a fork beside it, the staff's beam a rippling core, each in a glow of its
  colour with a hot spot where it strikes; one cast by the player runs from the tip of the wand in the hand.
  A beam bursts where it hits and dims away after. Their light and
  halo stay the game's. Nothing of it is saved with a game (`c_projectiles`, needs the
  code half; 0 leaves them flat).
- **Lava falls** pour, and have a shape. The game draws a fall on a flat face, so it is given a shape as
  the walls are from their depth maps: every point of it stands some way back from the face, the line of
  sight is followed in until it meets that shape, and what it meets is shaded by which way it faces. The
  lava comes over a rounded lip, runs down in round ropes with creases between them, which slide past one
  another as you move, and piles up where it plunges into the pool (`c_lavaDepth` for how far it stands
  out, 0 lays it flat; `c_lavaRelief` for the shading). Each part of the fall is carried straight down at
  the speed it has reached, a slow pour over the lip that quickens as it falls and settles to a steady
  speed after a tile or two, held back by the rock (worked out from how long each part has been falling, so
  it never has to be set back). As it quickens the sheet thins, and lower
  down a tall fall parts into tongues with the dark rock it runs down showing between them, lit by the lava
  beside it. The liquid is yellow along the top of a rope and orange down its sides. In the air a skin
  forms on it, dark red, first in the creases, and wrinkles and tears in bows across each rope (its middle
  runs ahead of its sides), with the hot liquid bright in the tears. Rock can't be drawn out: over the lip
  each plate of the pool's crust breaks into scraps where it stood, and every scrap keeps its shape as it
  falls, standing a little proud of the liquid so that its glowing side shows, turning a little and
  melting slowly, the scraps drawing apart as they quicken. Further down a tall fall the skin sets into a
  crust of its own, dark plates riding down with hot gaps between them. With the code half each fall knows its lip and
  where it lands, and where the eye is gives the shape its depth; without it, the fall is taken to start
  at the tile above and is shaded but flat. None of the lava needs code otherwise (`c_lava`, `c_lavaScale`,
  `c_lavaHeat`, `c_lavaFlow` for how fast it pours and drifts, `c_bubbles`). With the HD filter keeping
  light brighter than full (`c_hdr`), only the hottest lava, yellow and whiter, is drawn brighter than full
  and the rest a little darker than without: the filter adds the glow of every bright thing on top, and a
  whole fall at full brightness washed out to one pale sheet and turned its dark crust red.
  The research behind it is in `docs/research/lava-research.md`.
- **Slime and blood.** A liquid's kind comes from its texture's colour: green well above red and blue is slime,
  red with hardly any green is blood (lava's green is about half its red). Slime is lit from within, swells and
  dims in patches and bubbles, as Doom's nukage does; blood lies dark and thick, mirroring darkly and glinting
  red. Falls of either take their colour (`c_ooze`; 0 draws them as water).
- **Ripples where things move.** With the code half, water answers what moves in it: a ring spreads where
  you, a monster, an item or something thrown goes in, smaller ones follow as it wades, and a faint one now
  and then while it stands still. The rings run outward, widen and die away; they bend the water, catch the
  light on their crests and stir the reflections. The game's own splash is kept. Lava, being thick, takes
  none (`c_rings`).
- **Waterfalls and lava falls.** Where a pool stands higher than the floor beside it, the game draws water or
  lava spilling down the face between. Falling water is now a rushing sheet of fine white streaks, thinner
  and darker between them, glinting, and whitest at its foot; it shows pale even in a dim place, as white
  water does (`c_falls`, no code needed). It has a shape too, as the lava fall has (`c_fallDepth`): the water comes
  over the lip as one smooth sheet, thins as it quickens and parts into strands that stand out from the dark wet
  rock behind them, each surge of it drawn out longer the further it has fallen, and 0 leaves
  it the flat sheet. With the code half the water is a real sheet of its own: it bends over the lip and falls
  clear of the rock in a curve, goes round outer corners, frays at its free ends, and the pool mirrors it
  (`FallSheets.java`, drawn by `hd-fall.vert` and `hd-fall.frag`); `c_fallSpeed` is how fast it all rushes down (slime
  and blood keep their flat faces). Only a thin broken line of foam
  lies along the lip now, where a band of it lay across the top of the fall like a lid. Lava falls are the lava described above, drawn out into long
  ropes with scraps of its crust carried down them. With the code half, a fall stirs the pool it lands in (`c_churn`), all along
  the foot of its face. Water piles up white there, wells back up a little way out in boils that push the foam
  aside, and carries the foam out across the pool as a raft of bubbles that opens into a lace, breaks into
  scraps and is gone, with wave after wave running out ahead of it. Lava is too thick to splash or foam: the
  sheet folds as it lands, and each fold is carried out as a glowing rope lying along the foot, white-hot
  there, its back darkening as it goes until the crust takes over, broken small at first. Over the place
  (`c_spray`, part of the HD filter) a ragged crown of splash stands along the foot of a waterfall and hides
  the line where it meets the pool, with mist round it and drops flung out in arcs; where a fall of lava
  lands it is gobs of the lava itself, glowing, thrown up and out and falling back. The pool mirrors the fall above it: the game draws falls after pools, so the pool's copy
  of the room has no falls in it, and the code half tells the water where each nearby fall is instead, and how well
  it is lit.
- **Soft edges to water.** Where water meets the floor and walls the game draws a strip of pixel art pushed
  about by noise, which shows as jagged white teeth. With the code half it is a soft line of foam lapping at
  the shore instead, smooth at the screen's own resolution, rising and falling slowly with a fainter line of
  the last wave running back (`c_shore` in `water-edges.frag`; 0 is the game's edge). Where a bank turns away from the
  water the foam narrows to nothing, where the game's strip ends square. Lava has no foam:
  where it meets rock it is chilled into a rim of crust, the same grey rock as its plates, with a thin line glowing along its inner edge
  where the liquid begins, and the edges of its falls are left to the fall (`c_lavaRim`; 0 gives lava the
  water's foam).
- **Torchlight on water.** With the code half, a carried torch, a fireball and other moving lights glint on
  water: a bright spot broken up by the ripples, with a soft sheen round it, as a torch shows on dark water
  (`c_torchGlint`). The level's own lamps are already in the room the water mirrors.
- **Light from lava.** With the code half, lava lights the walls, floor, ceiling and figures round it pixel
  by pixel, in its own orange, pulsing with its seams. The game gives lava no light of its own, so a room
  beside it was only as bright as its lamps. The nearest patches of lava take the places among the moving
  lights that the game's own (a carried torch, fireballs) leave free (`c_lavaLight`).
- **Mist on the floor.** A thin mist lies on the lowest floor you could walk to near by, so stairs take you down into it; it is
  thickest low down and in the distance, and takes its
  light from what is round it, so it glows faintly near torches. Part of the HD filter; needs the code half.
- **Wet-looking floors.** Floors mirror the room a little: pillars, walls, torches, monsters, more strongly at
  a low angle and less in the cracks of a texture than on its faces. Part of the HD filter; needs the code half.
- **Wet stone and light off water.** Stone at the edge of water is wet: darker, glossy, mirroring the room
  more than a dry floor does, most in its cracks, in a patch that wanders rather than following the tiles
  (`c_damp`). And water throws its rippling light on the walls and ceiling close over it (`c_waterLight`).
  Both need the code half, which tells the shaders where the water near you is. Under a roof, drops fall
  into water near you now and then and ring it (`c_drips`; the rings are `c_rings`).
- **Soot and worn stone.** A torch blackens the wall over its flame and the ceiling above it (`c_soot`, needs
  the code half; warm lights only, and near you). And walls, floors and ceilings vary a little from patch to
  patch, lighter and warmer here, darker and cooler there, so one texture laid over a whole room looks less
  the same everywhere (`c_worn`; no code needed).
- **Ice and frost.** In cold places (the Cold area's textures), ice floors mirror the room clearly, most at a
  low angle and in a cool tint, while snow on them stays matte (`c_ice`); and rime frosts the walls, gathered
  at their foot and in corners and broken into patches, with specks of crystal that glint as you move
  (`c_frost`). The game has no ice of its own: it is the ice in the Cold area's textures, so it shows
  wherever a level uses them. Part of the HD filter; needs the code half, which tells the filter where the
  ice is.
- **Slippery ice.** With the code half, that ice is slippery to walk on: you keep sliding when you stop and
  turn more slowly (`c_slide`, 0 for none). The game already moves the player by each floor's grip but gave
  its ice full grip; monsters don't feel grip in Delver. Nothing is saved with your game.
- **Solid torches.** The game draws a torch as a flat picture turned to the eye and lit by nothing, so beside
  lit stone it looked like paper. With the code half each torch becomes a small model built from its own
  picture (the pack's or Delver's): every solid pixel a little block, in two crossed layers so the stick is a
  square post as a Minecraft torch's is. It has sides and depth, its stick is lit as the walls are, its flame
  glows, and one by a wall leans out from it with its foot against it. Its light, sound, sparks, glow and
  flicker are the game's own (`c_solidTorches`, read by the code half; 0 is the flat picture).
  The top of the stick is charred with embers glowing in it, an iron band holds it, and on it burns a living
  flame drawn by the HD filter: a tongue of fire that licks and sways more the higher it goes, its height
  flickering, white-hot at its heart and yellow, orange and red towards its tip, with a soft glow round it,
  hidden by whatever stands in front of it and hiding most of what is behind it. It is about twice the size of
  the flame in the picture (sparks painted loose above that don't count), and smaller under a low ceiling, so
  its top isn't cut off. `c_torchFlames` is how bright it burns, with its glow and its reflections: lower is dimmer
  and a deeper orange, and 0 keeps the picture's few flame pixels.
  A flame is the colour of the picture's, so the cold torch burns teal. Not every torch is a stick: the temple's bowls
  and the sewer's lanterns are round and stand upright. A bowl has a sheet of fire over glowing coals; a lantern
  keeps the light behind its glass, and no flame stands on its lid.
  Every second or two the game sends up a puff of fire from a dungeon or cave torch: a small flat red picture, which
  stood beside the solid torch's flame. Instead a lick of living flame tears off the top of the torch's own, rises,
  cools to red and is gone. The puffs off anything burning are drawn the same way where the game has them
  (`c_looseFlames` is how big they are, 0 none; needs the code half, `c_solidTorches` and `c_torchFlames`).
- **The game's halos.** Delver lays a round glow with a hard edge round each torch and lamp (only with its own
  Shadows option on). They are hidden as the mod comes; `c_gameHalos` 1 brings them back. Hiding them leaves the game's Shadows option as it is; the small glow
  pictures on the lights stay (needs the code half).

- **Dust and smoke.** Puffs of dust and smoke (where something lands, falls, is struck or bursts, and the
  smoke a blast leaves), which the game draws as small round pictures turned to the eye, are drawn by the
  filter as lumpy balls of smoke, the nearest 24 within 14 tiles: round from every side, lit as the game
  lights its puffs (the room's light and the moving lights), paler on top, wearing away from the middle out
  into a ragged ring as the game fades them, as its pictures do, and thinning out softly where they meet a
  wall or the floor instead of being cut off flat (`c_puffs`, needs the code half; 0 leaves them flat).

- **Broken bits.** The splinters and shards the game throws out when a barrel, a crate or a pot breaks, when
  an arrow snaps or a door is broken down, are small pictures turned to the eye. With the code half each is
  solid, made from its own picture: it tumbles end over end as it flies and flops flat where it lands. They
  are still the game's own bits (it moves them and takes them away); only how they are drawn changes, and
  only while a frame is drawn, so nothing of it is saved (`c_pieces`; 0 leaves them flat). The few plain bits
  the game throws up where a sword or an arrow strikes, all one pale grey whatever was struck, are blocks in
  the colours of the ground, wall, door, barrel or monster they came off.

- **Vanishing monsters burst.** Most monsters fall as the game shows them and leave a body. One the game
  gives no death only vanishes, as does any monster hit so hard that no body is left. Such a monster comes
  apart into up to twenty-five solid chunks of its own picture as it stood, which fly out, fall and lie some
  seconds; a ghost, being light, goes up in a drift of glowing motes instead. The chunks and motes are the
  game's own particles, so a save holds nothing new (`c_burst`, needs the code half; 0 leaves them vanishing).

- **Chips off walls.** A shot, a magic bolt, a bomb or an arrow knocks small blocks out of the wall, floor,
  ceiling or fixed prop it hits, in that surface's own colours at that place: a few for an arrow, a handful for
  a gun, a shower from every side near a bomb. They bounce, lie some seconds and shrink away. The wall is not
  changed and the chips are no part of the level, so nothing is saved (`c_wallChips`, how many; needs the code
  half; 0 none). Water throws none, and a sword only the game's own few bits, in the same colours (`c_pieces`).

- **Solid items.** With the code half, items lying about are small solid models made from their own picture,
  every solid pixel a little block, lit as the room is, each turning slowly where it lies as dropped things do
  in Minecraft (`c_solidItems`). What you hold can be one too, posed exactly as the game poses its picture
  in the hand, swings included (`c_solidHeld`). Checked with every kind of thing
  that can be held, swung, drawn, cast, drunk, eaten, read or thrown: each is held, used and moves as the
  game's picture does. A magic item keeps its glint, as a shimmer over the model in the glint's colour; the
  moving lights reach the held model where they are (the game draws what is held with a view of its own).
  Items the game or another mod already gives a model are left to it.

  None of the solid models is ever saved with a game. The game saves each thing's drawing with it, so the
  models are only put in while a frame is being drawn and the game's own are put back before the game next
  runs, which is when it saves; a game saved with the mod off looks as it always did. Torches saved by an
  earlier build that kept its model in for good are given their own picture back when found.
- **Smoother monsters and items.** They are small pixel art drawn large, so their outlines are staircases of
  big square steps. Each pixel's corners are looked at as the Scale2x method does, and where a diagonal
  runs through, the corner is cut along it, drawn at the screen's own resolution: stepped outlines become
  clean slants and round off, while single pixels (an eye, a highlight) are kept, and pixels meet smoothly
  in straight lines. No code needed (`c_spriteSmooth`; 0 is the game's hard pixels).
- **Anti-aliasing.** Two parts, both needing the code half. The pixels of textures meet smoothly: each stays
  crisp inside, and only the line between two is blended over one pixel of the screen, so slanted lines in a
  texture (mortar, cracks, planks) are clean lines instead of staircases and distant textures don't sparkle
  (`c_texSmooth`; 0 is the game's hard pixels). And the outlines of things (pillars, ledges, monsters,
  items) and the creases where walls meet floors are smoothed in the HD filter, found by where the depth of
  the picture jumps or bends, so the detail inside textures is left as it is (`c_smooth`).
- **Smooth edges over frames.** With the code half and the HD filter, each frame is drawn a fraction of a
  pixel aside from the last (eight places spread over a pixel, in turn), by placing the picture's viewport
  between pixels, which moves everything the game draws, its own shaders' work included, without touching
  its camera. Before the filter, each new frame is blended with the one kept from before, read where the
  same place in the level was seen then (what is held in the hand is read where it is). Over a few frames
  each pixel gathers the colour of several points across it: edges, mortar lines and the fine detail of far
  floors stop stepping and crawling. What was kept is held inside the range of colours round each pixel now,
  and a pixel that changes by much of its brightness from one frame to the next (lightning, a flash) takes
  the new frame, so what moves leaves no ghost. Textures come out a little softer. `c_taa` (on as the mod
  comes) switches it; `c_taaBlend` (0.1) is how much each new frame counts for. It needs OpenGL 4.1, for a
  viewport between pixels; on an older driver it stays off. It works at the size of the game's picture, so
  `c_canvas` 1 makes it cheaper too.
- **Light by texture pixel.** Walls, floors and ceilings are lit one texture pixel at a time, from each pixel's
  middle: the game's own light, the torches' and moving lights' fall in the art's own blocky steps and don't
  crawl across it as you move. Where a texture is drawn with depth, the pixel seen is the one lit. Off where a
  texture's pixels are smaller than a few of the screen's (`c_texelLight`, needs the code half; 0 lights
  smoothly). Shading the HD filter adds afterwards (shadows, shade in corners) is still smooth.
- **Shadows in torchlight.** Things on screen that stand between a surface and a nearby torch shade it:
  pillars, ledges, props, plants, monsters. Part of the HD filter; needs the code half.
  A flame is not a point, so a shadow is sharp where it touches what casts it and softens as it reaches
  out; past a little way a thin thing such as a blade of grass hardly darkens at all (`c_flame`, the
  flame's width in tiles).
  Monsters, plants and items are flat pictures turned to the eye, so a shadow taken from the picture on
  screen would be their outline seen from the eye, stretched and ragged, and would come and go as they pass
  behind something or off the screen. The code half says where the nearest stand and how big they are, and
  each casts a soft shadow from that shape instead, which holds still as you move. Their pictures also
  don't count as corners in the shade where surfaces meet (no dark band across the bottom of each, no ghost
  of it on the wall behind); each has a little shade at its foot instead.
- **Soft highlights.** Right by a torch the light on a wall can pass full brightness, which the game cuts
  off flat; it now rolls off smoothly instead, so the stone keeps its detail (`c_highlights`, in the
  lighting of walls, models and figures).
- **Hazy air round torches.** A soft glow in the air near each torch, cut into shafts by whatever stands in
  front of it. Part of the HD filter; needs the code half.
- **Shade where surfaces meet** (ambient occlusion): the foot of a wall, corners, doorways, under ledges and
  round props. Part of the HD filter, and the one feature that needs code: see "The code half" below.
  It is worked out as the GTAO method does: along four lines across the screen, both ways, the highest
  the surroundings rise round a point is found, and the sky hidden under those horizons is the shade. The
  crease where a wall meets a floor loses a quarter of its sky and no more, so there are no dark rims, and
  pale surfaces get a little light back from what shades them (`c_horizonAO`; 0 is the older count of
  nearby surfaces). `c_occlusion` sets how strong it is, `c_occlusionReach` how far, in tiles, it looks.
- **Shade kept from frame to frame.** Before the game draws the HD filter, the code half runs it once more
  at half the screen's size, working out only the shade where surfaces meet and the torch shadows. Each
  pixel is blended with what was found for the same place in the level the frame before (where it was seen
  then and was the same surface), and the samples turn a little each frame, so the blend is smoother than
  any one frame. The filter proper fills it out to full size, following the depth so shade doesn't spill
  across edges. It is faster than working the shade out at full size every frame (`c_temporal`, needs the
  code half; `c_temporalBlend` is how much each new frame counts for: lower is smoother, slower to follow
  what moves).

## Switching the filter on

1. Copy this folder to `<Delver>\mods\HDDelver`.
2. In the game: **Options > Graphics**, turn **Post Processing** on and choose the filter **HD**.

Without step 2 you still get the lighting and the water.

## The code half

Delver itself only loads data and shader files from mods, and gives a filter the finished picture with no
depth. A code mod loader changes that: Harminoff's Mod Loader (a Workshop item of its own, which also brings Mod Tools,
the windows this mod's tools are made of), or the older loader inside `delver.jar` that `DelverHD.jar` and
`tools\install-loader.ps1` put in. With either in place the game runs the classes in this mod's `java` folder, built
from `src` by `tools\build-hd.ps1`. Once a frame they give the
game a canvas whose depth can be read and tell the filter where it is. Nothing in the game is replaced, and
if the code fails it switches itself off.

Without the loader everything else in the mod works as before; only the shade where surfaces meet is missing.
The game's console says `[Delver HD] depth is available to filters` when the code half is running, and
`modloader-log.txt` beside the game lists what the loader started.

## Changing strengths while the game runs

With the code half running, the mod looks at its own shader files a few times a second and rebuilds any shader
whose file has changed, so a number edited in a file (by hand, or by the window below) shows in the running game
within a second. A file that won't build is ignored and the shader stays as it was; the game's console says so.

## The settings window in the game

With the code half running, the game's main menu and its pause menu have a **Delver HD** button, and **Tab**
opens the same window from play. It is made of the game's own menu parts and changes every
strength, with the mouse, the keys or a controller, with the game showing behind it.

![The Delver HD window in a game, on its Fire and torches page, with a torch beside it](../../workshop/screenshots/11-game-settings-fire.jpg)

To change a setting and see it at once: in a game, press **Tab**, move a slider, press **Tab** again to go
back to play and look, and press **Tab** once more to change it again. The window opens where you left it.

- The first page has a tick box for the game's own look (what F8 does), a switch between Simple (the settings
  that matter most) and Expert (all of them), Presets, the Look, the list of pages
  (Fire and torches, Light, Shadow and so on) and, below them, the tools.
- With a controller, B goes back a page, and from the first page closes the window.
- On a page, an on-or-off setting is a tick box and the rest are sliders with their number. The foot of the
  window says what the setting pointed at does. A longer hint comes in pages marked (1/2), (2/2) and so on,
  which turn over every few seconds, or at a click on the hint, or with the controller's map button (Y on an
  Xbox pad) or shoulder buttons; once turned by hand, it waits. One that can do nothing as the others stand is
  greyed and says what it needs.
- A slider is written when it is let go (a controller's steps, a moment after the last), and a preset all at
  once, because each change rebuilds shaders. **Reset all**, on the first page, puts every setting on every page
  back as the mod ships (the Full preset). It asks **Sure?** first, and anything else pressed meanwhile keeps
  the settings; to keep yours, save them first with Presets, Save as.
- Rebuilding the shaders stops the game for about half a second, and a new Look for a little less. From the
  moment a change is written until it shows, the foot of the window says "Applying the change..." (or "Loading
  the new look...") in orange, so the stop isn't taken for a freeze. Closed with Tab before then, the game says
  it in the middle of the screen instead.
- **Tab** opens the window from play, from the pause menu or from the main menu, and closes it again; in a
  game it goes straight back to play, so a change can be looked at from anywhere and made again. The window
  opens where it was left: the same page, tab and place in the list. Where Tab is one of the player's own keys
  in the game's options, F7 does this instead. Tab does nothing while a preset's name is being typed.
- If Delver HD's filter is not chosen in the game's options, the window says so and offers to choose it.
- **Look** chooses the texture pack: Delver's own textures or a converted pack. In
  a game it shows at once; chosen from the main menu, it shows when a game is loaded. Only packs (and the maps
  for the game's own textures) are switched, never another mod.
- On the Presets page, **Save as** keeps the settings as they stand under a name (a free name is filled in, so
  a controller can save without typing), each preset of your own has a **Delete** that asks for a second press,
  **Copy to share** puts the settings on the clipboard as one line, and **Paste** takes such a line.

  ![The Presets page of the Delver HD window](../../workshop/screenshots/12-game-presets.jpg)
- The window fits the screen at every UI size the game's options allow: where it would be too big (a large UI
  size, or a squarer screen) it is drawn smaller. On the main menu the button sits with Mods and Options, or,
  where that row would run into the Discord button (with another mod's button in it too, such as Delver
  Multiplayer's), in the top left-hand corner.

It writes the numbers into the mod's shader files, the choices into `save\hd-settings.txt` (put back into the shader
files as the game starts, after a Workshop update has replaced them), the Look into `save\modslist.dat`, and saved
presets into `DelverHD presets` in the player's own folder. Simple or Expert, the preset that comes with each look and the preset last chosen are kept in
`save\hd-settings-window.txt`. The list of settings is read from `hd-settings-table.txt` in the mod's folder,
which the build writes from `tools\hd-settings\src\hdsettings\Settings.java`; without that file there is no button and
nothing else changes.

## The tools

Four windows made of Mod Tools' parts (`tools\modtools.json` lists them). They open from **Tools** in the Delver HD
window and from the main menu's **Mod Tools** button. Without Harminoff's Mod Loader they are left out: the log says so
once, and the Delver HD window says where to get it.

- **Minecraft texture packs** (`PacksWindow`): the pack, a second one that fills its gaps, a name and the size. The
  converter (`tools\mcpack2delver`, compiled into the mod's `java` folder) runs in a process of its own while the game
  goes on (`PackWork`). It writes into `hd-converting` in Delver's folder, and the pack is moved into `mods` once it is
  whole. Then its own page offers it as the Look. The packs made are listed, each to use or delete.
- **Maps for textures** (`MapsWindow`, `MapMaker`): maps worked out for Delver's own textures, in `mods\HD-Maps`, on
  only while no pack is the Look. Also for Doom Delver's imported textures.
- **Presets for looks** (`LooksWindow`): the preset chosen along with each Look, and presets that come as a file.
- **Other mods** (`ModsWindow`, `OtherMods`): each on or off, from the next start, and how it gets along: works with the
  others, shows over one where both change the same pictures, replaces shaders of Delver HD's, runs its own code.

## What it does by itself as the game starts

`Startup.java` does what the DelverHD app once did before the game:

- The player's settings are put back into the shader files, before the game builds them.
- On a Steam Deck (`SteamDeck=1` in the environment) where no settings have been chosen yet, the Handheld preset is.
- The HD filter is chosen the first time the mod runs. That is remembered (`filter.chosen` in
  `save\hd-settings-window.txt`), so a player who then chooses another keeps it.
- With two copies of Delver HD on, or two converted packs, all but one are switched off.
- Doom Delver's imported textures are looked at every few seconds, and maps are made for new ones in a process of its
  own (`DoomMaps`). The game shows them when they are ready.

## Comparing with the game as it comes (F8)

With the code half running, **F8** switches between Delver HD and the game as it comes, at once and without a
restart: for a before-and-after video, or to see what an effect does. Off, the game draws with its own shaders
from `delver.jar`, with its own 4 moving lights, its own crisp reading of textures and its "Off" filter (only
its edge smoothing, if chosen); the solid torches, items, plants and the like give the game's own pictures back,
the game's halos round lights show (with its Shadows option on), and ice is no longer slippery. F8 again puts
Delver HD back as it was. Texture packs stay as they are: only Delver HD is switched. The game's console says
`[Delver HD] F8: ...` each time. Changes made to the settings while the game's own look is on show once
F8 switches Delver HD back.

## The test room

For checking effects without playing, the code half can put a purpose-made room behind the menus: pillars, a
pool, a ledge, a low beam, lava, three torches and a blue lamp. Start the game from its folder with
`HDDELVER_ROOM=1` set, and `HDDELVER_VIEW` set to `hall`, `torch`, `pool`, `pillar`, `ledge`, `lamp`, `figures`, `backlit`, `lava`, `fire`, `waterfall`, `lavafall`, `ice`, `waterlight` or `all` (or six
numbers: the eye's x, y and height, then the same for where it looks). `HDDELVER_FOG=r,g,b` gives the room a place's fog. `HDDELVER_NOBEAMS=1` leaves out the two beams that cross in front of the waterfall. `HDDELVER_SHOT=<folder>` saves five
pictures there and closes the game; `HDDELVER_DEBUG=ao|shadow|haze|wet|bounce|mist|dust|focus` shows one effect alone. The room is
described at the top of `src/hddelver/TestRoom.java`. None of this does anything in normal play.

## What it can't do

There is no ray tracing. Shadows and reflections only come from what is already on screen, so a shadow can
vanish when the thing casting it leaves the picture, and only the eight nearest torches cast them. Water
can't be seen through to a real floor, because the game has none under it.

A level's fixed lights (torches, lamps) are baked in by the game with no direction. With the code half, the
shaders are told where the eight nearest are, so relief and shine follow them too: stones catch torchlight on
the side facing the torch, surfaces turned away from every torch are darker, and there is a pool of light
close to each torch drawn pixel by pixel. The rest of the brightness is still the game's, and the code can't tell what a wall
hides, so a torch on the far side of a thin wall can shape relief on the near side. Without the code half,
relief under fixed lights is only a faint shading and there is no shine. Relief fades out a few tiles away,
where it would only shimmer.

## Changing the look

Every strength is a named number at the top of its file:

| File | Numbers |
|---|---|
| `shaders/post_filter_hd.frag` | `c_gameHalos`, `c_puffs`, `c_blasts`, `c_pieces`, `c_burst`, `c_wallChips`, `c_fireMirror` (also in `water.frag`; keep them the same), `c_drips`, `c_canvas`, `c_hdr` (both read by the code half), `c_upscale`, `c_upSharp`, `c_hdrGlow`, `c_hdrBright`, `c_flameGlow`, `c_clarity`, `c_glow`, `c_glowFrom`, `c_film`, `c_exposure`, `c_skyEase`, `c_colour`, `c_place`, `c_night`, `c_lift`, `c_colourAid`, `c_corners`, `c_occlusion`, `c_occlusionReach`, `c_horizonAO`, `c_temporal`, `c_temporalBlend`, `c_taa` (read by the code half), `c_taaBlend`, `c_embers`, `c_spray`, `c_smooth`, `c_ice`, `c_frost`, `c_slide`, `c_solidTorches`, `c_torchFlames`, `c_looseFlames`, `c_fireFlames`, `c_solidPlants`, `c_projectiles`, `c_solidPots`, `c_solidItems`, `c_solidHeld`, `c_solidMonsters`, `c_monsterTurn`, `c_monsterRight`, `c_monsterWobble`, `c_swaySpeed`, `c_swaySteps`, `c_monsterDepth`, `c_cubeBurst` (read by the code half), `c_flicker`, `c_lavaLight` (these two are read by the code half), `c_mapMirror` (also in `water.frag`; keep them the same), `c_focus`, `c_motion`, `c_shimmer`, `c_dust`, `c_mist`, `c_mistHeight`, `c_bounce`, `c_bounceReach`, `c_wet`, `c_wetReach`, `c_damp`, `c_shadows`, `c_shadowReach`, `c_flame`, `c_haze`, `c_shafts`, `c_halfLight` |
| `shaders/main.frag`, `shaders/main-transparent.frag` | `c_relief`, `c_fixedRelief`, `c_mapRelief`, `c_mapGlow`, `c_depthMap`, `c_depthShadow`, `c_texSmooth`, `c_texelLight`, `c_lightColour`, `c_lightContrast`, `c_torchRelief`, `c_torchShine`, `c_torchFacing`, `c_torchGlow`, `c_shine`, `c_gloss`, `c_flameSize`, `c_upLight`, `c_minFacing`, `c_highlights`. Keep the two files the same. In `main.frag` alone: `c_spread`, `c_mapShade` (both also in `sprite.frag`; keep them the same), `c_damp`, `c_waterLight`, `c_soot`, `c_worn`. |
| `shaders/sprite-fullbrite.frag` | `c_flames`, `c_hdrBright` (also in `main.frag`, `main-transparent.frag`, `water.frag` and `post_filter_hd.frag`; keep them the same) |
| `shaders/water-edges.frag` | `c_shore`, `c_lavaRim` (need the code half) |
| `shaders/sprite.frag` | `c_side`, `c_rim`, `c_round`, `c_soft` (need the code half); `c_backlight`, `c_cel`, `c_paper`, `c_standee`, `c_pop`, `c_halftone` (enemies only, need the code half, which also hands them, `c_side` and `c_rim` to solid monsters); `c_spriteSmooth`, `c_highlights`, `c_spread`, `c_mapShade`; `c_lightColour`, `c_lightContrast` (keep them the same as in main.frag) |
| `shaders/water.frag` | `c_ripple`, `c_depth`, `c_glint`, `c_graze`, `c_ooze`, `c_lava`, `c_lavaScale`, `c_lavaHeat`, `c_lavaFlow`, `c_lavaRelief`, `c_bubbles`, `c_falls`, `c_fallDepth`, `c_fallSpeed` (also in `hd-fall.frag`; keep them the same); with the code half `c_lavaDepth`, `c_rings`, `c_churn`, `c_torchGlint`, `c_mirror`, `c_fireMirror`, `c_torchFlames` (keep it the same as in `post_filter_hd.frag`), `c_offScreen`, `c_mapMirror`, `c_waves`, `c_bed`, `c_bedLight`, `c_bedDark` |
| `shaders/hd-fall.frag` | `c_fallSpeed` (also in `water.frag`; keep them the same) |

After a change, run `tools\check-shaders.ps1` from the repo: a shader with a mistake in it makes the game draw
plain magenta, and the check finds the mistake first.

A Steam Deck's graphics drivers (Mesa) are stricter than Windows' ones. None of these files has a `#version` line, so
Mesa holds them to GLSL 1.10: no whole number where a fraction is wanted, no `1.0f`, no array constructors, no functions
of later versions. `tools\check-shaders.ps1 -Java <java.exe>` checks them with Mesa itself; the top of the script says how.

## Working with other mods

It replaces `main.vert`, `main-dynamic.vert`, `main.frag`, `main-transparent.frag`, `sprite.vert`, `sprite.frag`, `sprite-fullbrite.vert`, `sprite-fullbrite.frag`, `water.frag`, `water-edges.vert`, `water-edges.frag` and `fog.frag`. A mod that
replaces the same files conflicts with it, and a mod that pairs `main.frag` with a vertex shader of its own
needs the three extra outputs described in `shaders/hd-lighting.glsl.txt`. Texture mods, including the converted
Minecraft packs, work alongside it.

**Doom Delver.** Both stand alone; with both, Doom's maps get more of Delver HD:
- Held guns (Delver's Gun items, as Doom Delver and Guns! use) are solid, running back from the eye, since
  their art is drawn from behind.
- Doom's nukage and slime glow and bubble, and its blood is blood, not lava (`c_ooze`), down to its shore,
  which laps dark red rather than glowing as lava's crust does.
- Doom's torches, candles, candelabras, burning barrels and floor lamps burn with the living flames
  (`c_torchFlames`, `c_fireFlames`), blue and green for Doom's blue and green torches. The flames are found
  in the pictures themselves, named in Doom Delver's `data/doomdelver-art.txt` (`DoomFlames`).
  The pictures themselves stay still: Doom draws its lamps full-bright, and the full-bright shader's sway
  took a candelabra's gold or a candle's wax for fire, drawing a wavering second copy over the still one.
  The code half tells that shader Doom Delver's sheets (`u_stillSheets`), which it leaves alone; without
  the code half they sway as before.
- Doom's glowing things light what is round them in their own colour, as Delver's torches do: torches and
  burning barrels with a flicker, floor and tech lamps steadily, and the barrels of slime and the evil eye
  with a slow green pulse (`c_thingLight`). They share the moving lights lava gives, the nearest first.
- Delver HD builds on Doom Delver rather than beside it: Doom Delver lights its lamps (`hd-lamp`) and lava
  (`hd-lava`) itself, so that it is whole alone, and where Delver HD lights the same things its own way it
  takes those lights over. They are left out of the level's baked light (made again as the level starts)
  and out of what relief and shine follow; the lights themselves are untouched, so saves are as without it.
  Where the game's own moving lights would fill every slot (Doom Delver's flickering rooms), its furthest
  give way so that at least four are left for lava and Doom's glowing things.
- Doom's lamps, torches and barrels that Delver HD lights are among the lights pictures and walls follow, so
  a monster by a lamp is lit from that side and shadowed by it, as by a torch.
- A gun's shot is seen (`c_projectiles`): the game's guns hit at once with nothing in flight, hide their
  muzzle flash, and leave a puff too small to see across a room. A bright tracer races from the muzzle to
  where the shot hit, with a flash at the muzzle and hot sparks thrown back from the hit. (Dev only:
  `HDDELVER_SLOW_SHOTS=10` makes them last ten times longer, to photograph.)
- Monsters, pickups and the mod's own models shine by what they are made of, guessed from their colour:
  bright grey steel and warm gold or brass glint small and bright in their own colour where a light catches
  them; skin, cloth and wood stay nearly matte (`c_spriteShine` in `sprite.frag`).
- Doom's upright round things are solid (`c_solidPots`, as pots): columns, floor and tech lamps, torches,
  candles and burning barrels are spun round from their pictures. A lamp's light glows in it; a fire's flame
  is left out of the shape and burns on top of it as a living flame. Candelabras, trees and bodies stay flat.
- Doom's levels get a grimier grade than Delver's own (`c_grime`): their dark is lifted to show the dirt in
  it, shadows go olive-brown, colour is worn a little and the corners are darker. A level counts as Doom's when Doom Delver's pictures are about in it.
- Doom's own textures (with "Doom textures" chosen in Doom Delver's importer) get relief and shine maps,
  made by themselves a few seconds after an import adds textures. Their relief is built in blocks the size of
  Delver's pixels, so walls step out as Delver's do. Their lights glow: light strips, switches, exit signs,
  the ceilings' light panels and the readouts on computer screens. When Delver HD's rules for these maps change,
  they are made again (`data/delverhd-doom-maps.txt` holds the rules they were made by).
- A light whose id is `hd-fill` only fills: Doom Delver gives that id to the lights standing in for Doom's
  sector brightness. It is baked in as the game does, but shadows, relief and shine come from the nearest
  lights with a source (light panels, lamps, liquids, sky). Maps converted before Doom Delver set it need
  converting again (Doom Delver's importer: Update all).
- Doom's own wall and floor textures, as Doom Delver imports them into `mods\DoomDelver-MyMaps`, get relief and
  shine maps beside them, worked out on the player's PC from their own imported pictures (nothing of
  Doom's ships with Delver HD). Each tall 64x128 wall cell is worked as one texture, with no stretching, and a
  texture wider than a tile as a whole, so its strips meet without seams. Its name says what it is made of
  (metal, tech, stone, wood, liquid) and whether it glows: screens, lamps, switches, exit signs and liquids do,
  as the Brightmaps Plus pack marks them, but not the large ceiling-light flats. They are made again
  by themselves whenever an import has added textures, and by hand in the Maps for textures window. Without Delver HD the extra files do nothing.

`water.frag` includes the simplex noise function by Ian McEwan, Ashima Arts (MIT licence), as Delver's own does.
`post_filter_hd.frag` includes a port of AMD FidelityFX Super Resolution 1 (EASU, and a sharpen after RCAS),
Copyright (c) 2021 Advanced Micro Devices, Inc. (MIT licence; the notice is in the shader).

## Dev tools (for making the mod)

An MCP server lets an AI helper (or you) drive the running game while working on Delver HD: take pictures, move
the view, walk a line taking a picture each step, try a shader constant at several values, and see what the HD
filter was given (the figures casting shaped shadows, the torches it shades with).

- Switch it on by putting a file named `hddelver-dev-tools.txt` beside `delver.jar` and restarting Delver.
  Delete the file to switch it off. Players never need it.
- The game then listens on `127.0.0.1:47811`, only reachable from this computer.
- The MCP server is `tools/delver-mcp/server.py` (Python, no extra packages), registered in the repository's
  `.mcp.json` as `delver-dev`. Set `DELVER_DIR` if Delver is not in Steam's usual folder.
- Tools: `status`, `screenshot`, `look`, `walk`, `sweep`, `entities`, `figures`, `get_constants`,
  `set_constant`, `debug_view`, `log`, `resume`, `continue_game`, `save_check`. Moving the view moves the
  player there, keeping them as high above the floor as they were. `set_constant` and `sweep` change only
  the installed shaders. `log` shows the game's own recent messages (shader errors included).
  `continue_game` loads the most recent save, from the title screen only. `save_check` looks, from where
  menus are drawn, for any of this mod's models left in the level, which a save made then would keep.
- Not in the MCP server: `GET /vanilla?on=1` (or `on=0`, or neither to switch) does what F8 does.
  `GET /hdmenu?do=...` drives the settings window (`open`, `report`, `tab`, `set`, `setup`, `press`, `close`
  and more; the list is at the top of `DevTools.java`). To see it fits, `GET /window?w=&h=` sizes the game's
  window and `GET /uisize?v=` sets the game's UI size (0.5 to 1.5).

## Shadows from the level itself

Torch shadows from walls, floors and ceilings are worked out from the level, not the screen: the code half
hands the filter a map of the tiles round you (four parts to a tile each way: how low each floor goes, how
high each ceiling), and the filter follows the line from each surface to each torch across it. They don't
depend on where you stand or what is on screen, so they don't come and go as you walk.

- Fixed models (columns, arches across a way, beams) are put into the map too: what stands on the floor raises
  it, what hangs from the ceiling lowers it. Models set right against a wall (an arch round a doorway, trims,
  the pillar a torch hangs on) are left out, as the map is too coarse to keep the wall's face open past them;
  each torch's own spot is kept clear, so its light leaves its niche by the open side.
- What stands in the level (monsters, items, plants) still shades from the screen and from its shape.
- Settings: "Shadows from the level" (`c_gridShadows`) and "Models in level shadows" (`c_gridModels`).
  `c_surfaceGap` and `c_torchGap` set how near a surface and a torch the map stops shading.

### Contact shadows from the screen

What the map leaves out (shelves and trims on walls, what lies on them, the small parts of models) still
shades from the screen, as short contact shadows: the line towards each torch is walked in even steps across
the screen, about 20, so nothing a few pixels wide is stepped over. Each step shades by how far the line
passes behind what is seen there, softly at both ends, and the depth is read between the two nearest rows
of pixels, so the stepped outline of a model doesn't print teeth into its shadow. They reach about a tile
(`c_contactReach`); long shadows are the map's and the figures'.

- Setting: "Contact shadows" (`c_contact`, 0 brings back the older, longer march).
