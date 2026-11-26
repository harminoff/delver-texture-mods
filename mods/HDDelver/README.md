# HD Delver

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
  and cobbles bulge, shifting a little as you move. Needs the code half and maps (`c_depthMap`).
- **Shine.** A highlight from each moving light that slides across a surface as you walk. Bright surfaces such
  as gold shine most.
- **Up and down.** Floors are lit a little more than ceilings.
- **The "HD" filter.** Glow round torches, lava and anything bright; clearer detail; a film-like response to
  light; a little more colour; darker corners. You switch this on yourself (below).
- **Water and lava.** Smooth ripples in place of blocky ones, a layer drifting underneath for depth, glints,
  and a brighter surface seen at a low angle. This is always on.
- **Reflections and a bed for the water.** With the code half and Post Processing on, still water mirrors what
  stands above it and is on screen (walls, torchlight, sky), more strongly at a low angle. Delver draws nothing
  under the surface, so a bed is imagined a little way down, with rippling light on it that slides behind the
  surface as you move. Monsters and items are drawn after the water and are not mirrored; waterfalls and lava
  are left as they were.
- **Torch-lit monsters and items.** With the code half, a figure beside a torch is brighter on the side
  towards it and darker on the side away, and a torch behind a figure gives it a rim of light. Figures also
  cast the torch shadows described below.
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
  cuts them off in a hard line. Needs the code half.
- **Fire.** Four things together. Flames sway and lick upward all the time, where the game swaps between a few
  still pictures (any yellow or orange part of a picture that gives its own light counts as flame; this one
  needs no code). The light round each torch wavers with its flame, each torch in its own time; only the light
  the mod adds wavers, over the level's steady baked light. Sparks rise from flames, fires and lava and fade.
  Lava lies still and flush with the floor (the game lifts and rolls it like water), with a dark crust that
  drifts, split by bright cracks that pulse (also without code).
- **Mist on the floor.** A thin mist lies on the lowest floor you could walk to near by, so stairs take you down into it; it is
  thickest low down and in the distance, and takes its
  light from what is round it, so it glows faintly near torches. Part of the HD filter; needs the code half.
- **Wet-looking floors.** Floors mirror the room a little: pillars, walls, torches, monsters, more strongly at
  a low angle and less in the cracks of a texture than on its faces. Part of the HD filter; needs the code half.
- **Shadows in torchlight.** Things on screen that stand between a surface and a nearby torch shade it:
  pillars, ledges, props, plants, monsters. Part of the HD filter; needs the code half.
- **Hazy air round torches.** A soft glow in the air near each torch, cut into shafts by whatever stands in
  front of it. Part of the HD filter; needs the code half.
- **Shade where surfaces meet** (ambient occlusion): the foot of a wall, corners, doorways, under ledges and
  round props. Part of the HD filter, and the one feature that needs code: see "The code half" below.

## Switching the filter on

1. Copy this folder to `<Delver>\mods\HDDelver`.
2. In the game: **Options > Graphics**, turn **Post Processing** on and choose the filter **HD**.

Without step 2 you still get the lighting and the water.

## The code half

Delver itself only loads data and shader files from mods, and gives a filter the finished picture with no
depth. `tools\install-loader.ps1` in this repo switches code mods on (it adds a small loader to `delver.jar`
and keeps the original as `delver.jar.original`; `-Uninstall` puts it back). With that in place the game runs
the classes in this mod's `java` folder, built from `src` by `toolsuild-hd.ps1`. Once a frame they give the
game a canvas whose depth can be read and tell the filter where it is. Nothing in the game is replaced, and
if the code fails it switches itself off.

Without the loader everything else in the mod works as before; only the shade where surfaces meet is missing.
The game's console says `[HD Delver] depth is available to filters` when the code half is running, and
`modloader-log.txt` beside the game lists what the loader started.

## Changing strengths while the game runs

With the code half running, the mod looks at its own shader files a few times a second and rebuilds any shader
whose file has changed, so a number edited in a file (by hand or by the DelverHD app) shows in the running game
within a second. A file that won't build is ignored and the shader stays as it was; the game's console says so.

## The test room

For checking effects without playing, the code half can put a purpose-made room behind the menus: pillars, a
pool, a ledge, a low beam, lava, three torches and a blue lamp. Start the game from its folder with
`HDDELVER_ROOM=1` set, and `HDDELVER_VIEW` set to `hall`, `torch`, `pool`, `pillar`, `ledge`, `lamp`, `figures`, `backlit`, `lava`, `fire` or `all` (or six
numbers: the eye's x, y and height, then the same for where it looks). `HDDELVER_SHOT=<folder>` saves five
pictures there and closes the game; `HDDELVER_DEBUG=ao|shadow|haze|wet|bounce|mist|dust|focus` shows one effect alone. The room is
described at the top of `src/hddelver/TestRoom.java`. None of this does anything in normal play.

## What it can't do

There is no ray tracing. Shadows and reflections only come from what is already on screen, so a shadow can
vanish when the thing casting it leaves the picture, and only the four nearest torches cast them. Water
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
| `shaders/post_filter_hd.frag` | `c_clarity`, `c_glow`, `c_glowFrom`, `c_film`, `c_exposure`, `c_colour`, `c_corners`, `c_occlusion`, `c_occlusionReach`, `c_embers`, `c_flicker`, `c_focus`, `c_motion`, `c_shimmer`, `c_dust`, `c_mist`, `c_mistHeight`, `c_bounce`, `c_bounceReach`, `c_wet`, `c_wetReach`, `c_shadows`, `c_shadowReach`, `c_haze`, `c_shafts` |
| `shaders/main.frag`, `shaders/main-transparent.frag` | `c_relief`, `c_fixedRelief`, `c_mapRelief`, `c_mapGlow`, `c_depthMap`, `c_torchRelief`, `c_torchShine`, `c_torchFacing`, `c_torchGlow`, `c_shine`, `c_gloss`, `c_upLight`, `c_minFacing`. Keep the two files the same. |
| `shaders/sprite-fullbrite.frag` | `c_flames` |
| `shaders/sprite.frag` | `c_side`, `c_rim`, `c_round`, `c_soft` (need the code half) |
| `shaders/water.frag` | `c_ripple`, `c_depth`, `c_glint`, `c_graze`, `c_lava`; with the code half `c_mirror`, `c_waves`, `c_bed`, `c_bedLight`, `c_bedDark` |

After a change, run `tools\check-shaders.ps1` from the repo: a shader with a mistake in it makes the game draw
plain magenta, and the check finds the mistake first.

## Working with other mods

It replaces `main.vert`, `main-dynamic.vert`, `main.frag`, `main-transparent.frag`, `sprite.vert`, `sprite.frag`, `sprite-fullbrite.vert`, `sprite-fullbrite.frag` and `water.frag`. A mod that
replaces the same files conflicts with it, and a mod that pairs `main.frag` with a vertex shader of its own
needs the three extra outputs described in `shaders/hd-lighting.glsl.txt`. Texture mods, including the converted
Minecraft packs, work alongside it.

`water.frag` includes the simplex noise function by Ian McEwan, Ashima Arts (MIT licence), as Delver's own does.
