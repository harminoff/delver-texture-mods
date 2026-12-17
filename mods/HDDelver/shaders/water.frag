// Delver HD: water and lava. Smooth ripples in place of Delver's blocky ones, a second layer that drifts
// underneath for depth, glints where ripples meet, and a brighter surface seen at a low angle.
//
// This pairs with the mod's water.vert, which is the game's own but for laying lava flat.
//
// With the mod's code half running (u_sceneOn above 0) the shader is also handed a copy of the room as
// drawn so far, its depth, and which way the eye is looking. From those it mirrors what stands above
// the water, and gives the water a bed: Delver draws nothing under the surface, so one is imagined a
// little way down, with rippling light on it that slides behind the surface as you move. Without the
// code half none of that is available and the water looks as it did.
#ifdef GL_ES
precision mediump float;
#endif

uniform sampler2D u_texture;
uniform vec4 u_FogColor;
uniform float u_time;
uniform float u_waterSpeed;
// From the code half: the sheet being drawn from, in pixels across and up, and one texture's width; 0 without it.
uniform vec3 u_sheetSize;

varying vec4 v_position;
varying vec4 v_color;
varying vec2 v_texCoords;
varying float v_fogFactor;
varying float v_eyeDistance;
varying float v_waveFactor;
varying float v_molten;   // from water.vert: 1 on lava, 0 on water, -1 when it couldn't tell
varying float v_liquid;   // from water.vert: 0 water or lava, 1 slime, 2 blood

const float c_ripple = 0.03;   // how far ripples bend the picture
const float c_depth = 0.35;    // how much of the layer underneath shows
const float c_glint = 0.5;     // how bright the glints are
const float c_graze = 0.22;    // how much brighter the surface is far away
const float c_lava = 1.0;      // how molten lava looks: plates of dark crust afloat on glowing liquid; 0 leaves it as it was
const float c_hdrBright = 2.0;   // with the HD filter's c_hdr: how many times brighter than its picture a thing that gives light is drawn, so it outshines a lit wall and glows by it; 1 leaves it as bright as its picture
const float c_lavaScale = 1.0; // how fine the plates of its crust are: more makes them smaller
const float c_lavaHeat = 1.0;  // how hot lava runs: more opens the gaps in its crust into wide rifts of liquid, less crusts it over to hairline cracks
const float c_lavaDepth = 1.0; // how thick its crust is: how far the plates stand up from the liquid, each to its own height and tipped its own way, hiding the gaps behind them as you move, and how far the ropes of a fall of lava stand out from its face (needs the code half); 0 lays it flat
const float c_lavaRelief = 1.0; // how much the plates of lava's crust, and the ropes of a fall of it, stand out, shaded by the light and catching a dull sheen; 0 leaves them flat
const float c_lavaFlow = 1.0;  // how fast lava pours down falls and its crust drifts: 1 as thick lava does, more is runnier
const float c_bubbles = 1.0;   // how often lava wells up, tears its crust open and bursts; 0 switches that off
const float c_falls = 1.0;     // how much falling water looks like a rushing, foaming sheet; 0 leaves it as it was
const float c_fallDepth = 1.0; // how far a waterfall falls clear of the rock behind it: the water bends over the lip, falls in a curve, and parts into strands with dark wet rock seen between them (with the code half it is a real sheet of water; without, its shape is only drawn on the face); 0 leaves it a flat sheet of streaks
const float c_fallSpeed = 1.0; // how fast waterfalls rush down (the same in water.frag and hd-fall.frag; keep the two the same); less is slower and dreamier, more is wilder
const float c_rings = 1.0;    // how strong the rings are that spread where things move in water (needs the code half); 0 switches them off
const float c_churn = 1.0;     // how much a fall stirs the pool it lands in: water piles up white at its foot, wells up in boils, and carries a lace of foam and waves out across the pool; lava folds into glowing ropes that are carried out, and its crust is broken up (needs the code half); 0 switches it off

// These need the code half.
const float c_mirror = 0.9;    // how strong reflections are; 0 switches them off
const float c_waves = 0.010;   // how much ripples disturb reflections
const float c_offScreen = 0.6; // how much water mirrors where what it would mirror is off the screen (looking down into it, say); 0 shows only the water there
const float c_mapMirror = 1.0; // how much what is off the screen is drawn from the level's map, in the colour of the wall or ceiling the reflection meets, rather than guessed from the screen's edge (needs the code half); 0 guesses
const float c_fireMirror = 1.0; // how brightly flames, bolts and beams of magic show in water (and, in post_filter_hd.frag, in wet floors and ice; keep the two the same); 0 leaves them out
const float c_torchFlames = 1.0; // how bright the living flames are, here for their reflections; keep it the same as in post_filter_hd.frag
const float c_bed = 0.4;       // how far down, in tiles, the imagined bed lies
const float c_bedLight = 0.55; // how bright the rippling light on the bed is; 0 switches it off
const float c_bedDark = 0.35;  // how much darker the water is where you look straight down into it
const float c_torchGlint = 1.0; // how brightly a carried torch and other moving lights glint on water; 0 switches it off
const float c_ooze = 1.0;      // how much green slime glows and bubbles and blood lies dark and glossy, told apart by their colour; 0 draws them as water

uniform sampler2D u_scene;
uniform sampler2D u_sceneDepth;
uniform sampler2D u_sceneSoft; // the picture again, a 256th of the size: blurred to broad patches of colour
uniform float u_sceneOn;       // 0 off, 1 on; 2 and 3 show the reflection and the bed alone
uniform sampler2D u_heldMirror; // what the player holds, upside down under the surface, as it is seen in the water
uniform sampler2D u_heldDepth;
uniform vec3 u_heldOn;         // 1 while there is something in that, the height of that water's tiles, and how far the eye is above it
uniform vec2 u_canvas;
uniform vec4 u_lens;           // near, far, and the tangent of half the view angle across and up
uniform mat3 u_toView;         // turns a direction in the level into across, up, away from the eye
// From the code half: where the nearest falls of water and lava land (across, up, along in the level;
// w is 1 for water, 2 for lava). Without the code half the count stays 0.
uniform vec4 u_FallAt[8];
uniform float u_FallCount;
// The falls further off than those eight: the middle of each one's face across and along (a face that looks along x
// has a whole number across), its top and its foot. Only so that a fall knows its lip; nothing else is done with them.
uniform vec4 u_FallFar[24];
uniform float u_FallFarCount;
// And the face each pours down: its middle across and along, 1 if it looks along x (0 along z), and the
// height of its top. With where the eye is, they let falls be seen in the water below them, which is
// drawn before them and so can't find them in its copy of the room.
uniform vec4 u_FallFace[8];
uniform vec3 u_FallLight[8];   // and the light half-way down it, which can be far from that on the water
uniform float u_fallSheets;    // 1 while the code half draws waterfalls as sheets of their own (hd-fall.frag): their faces here are then the rock behind
uniform vec3 u_eyeAt;
uniform float u_eyeGiven;      // 1 when the code half has said where the eye is, whether or not it copies the room
// Also from the code half: the floors and ceilings round the eye, a texel to a quarter tile (floor in red and
// green, ceiling in blue and alpha, 1/512 tiles from 64 down; a wall has its floor above its ceiling), and
// what each tile looks like from afar (the lower half of the spread map), for reflections that leave the screen.
uniform sampler2D u_gridMap;
uniform vec3 u_gridOrigin;
uniform sampler2D u_spreadMap;
uniform vec3 u_spreadOrigin;
const float GRID_SUB = 4.0;
// Also from the code half: the lights that move (a carried torch, a fireball), where they are in the level
// and how far each reaches, and their colours.
uniform vec4 u_GlintAt[8];
uniform vec3 u_GlintColour[8];
uniform float u_GlintCount;
// Also from the code half: the newest ripples, where something went into or moved through the water
// (across, up, along, and in w when it started), how big each is, and the time now on the same clock.
uniform vec4 u_RippleAt[16];
uniform float u_RippleSize[16];
uniform float u_RippleCount;
uniform float u_rippleClock;
// Also from the code half: the lava round the eye, a pixel to a tile (which way it flows in red and green,
// how hot it runs in blue, how far from the lip it flows over in alpha, a sixteenth of a tile to a step),
// and where the map starts (z 1 when there is one).
uniform sampler2D u_lavaMap;
uniform vec3 u_lavaOrigin;
// From the code half, as the HD filter has them (see there): the living flames, and the bolts, bursts and
// beams of magic, as the eye sees them (across, up, away), and the game's clock in seconds. They are drawn after
// the water, so the copy of the room has none of them.
uniform vec4 u_FlameAt[32];
uniform vec2 u_FlameBeat[32];
uniform float u_FlameKind[32];
uniform float u_FlameCount;
// The sticks (or bowls) under the first so many of those flames: where the foot of each is, and the colour of its
// upper and its lower half, in the light there, with half its width. Only for a torch that is off the screen: one on
// it is in the copy of the room.
uniform vec4 u_StickFoot[16];
uniform vec4 u_StickUpper[16];
uniform vec4 u_StickLower[16];
uniform float u_StickCount;
uniform vec4 u_BoltAt[8];
uniform vec3 u_BoltWay[8];
uniform vec3 u_BoltColour[8];
uniform float u_BoltCount;
uniform vec4 u_BurstAt[4];
uniform vec3 u_BurstColour[4];
uniform float u_BurstCount;
uniform vec4 u_BlastAt[4];
uniform vec3 u_BlastLook[4];
uniform float u_BlastCount;
uniform vec4 u_BeamAt[6];
uniform vec4 u_BeamTail[6];
uniform vec4 u_BeamColour[6];
uniform float u_BeamCount;
uniform float u_clock;
// From the code half: 1 when the picture keeps light past full brightness (the HD filter tones it down).
uniform float u_hdr;

//
// Description : Array and textureless GLSL 2D simplex noise function.
//      Author : Ian McEwan, Ashima Arts.
//  Maintainer : ijm
//     Lastmod : 20110822 (ijm)
//     License : Copyright (C) 2011 Ashima Arts. All rights reserved.
//               Distributed under the MIT License. See LICENSE file.
//               https://github.com/ashima/webgl-noise
//
vec3 mod289(vec3 x) {
  return x - floor(x * (1.0 / 289.0)) * 289.0;
}

vec2 mod289(vec2 x) {
  return x - floor(x * (1.0 / 289.0)) * 289.0;
}

vec3 permute(vec3 x) {
  return mod289(((x*34.0)+1.0)*x);
}

float snoise(vec2 v)
  {
  const vec4 C = vec4(0.211324865405187,  // (3.0-sqrt(3.0))/6.0
                      0.366025403784439,  // 0.5*(sqrt(3.0)-1.0)
                     -0.577350269189626,  // -1.0 + 2.0 * C.x
                      0.024390243902439); // 1.0 / 41.0
  vec2 i  = floor(v + dot(v, C.yy) );
  vec2 x0 = v -   i + dot(i, C.xx);
  vec2 i1;
  i1 = (x0.x > x0.y) ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
  vec4 x12 = x0.xyxy + C.xxzz;
  x12.xy -= i1;
  i = mod289(i);
  vec3 p = permute( permute( i.y + vec3(0.0, i1.y, 1.0 ))
		+ i.x + vec3(0.0, i1.x, 1.0 ));
  vec3 m = max(0.5 - vec3(dot(x0,x0), dot(x12.xy,x12.xy), dot(x12.zw,x12.zw)), 0.0);
  m = m*m ;
  m = m*m ;
  vec3 x = 2.0 * fract(p * C.www) - 1.0;
  vec3 h = abs(x) - 0.5;
  vec3 ox = floor(x + 0.5);
  vec3 a0 = x - ox;
  m *= 1.79284291400159 - 0.85373472095314 * ( a0*a0 + h*h );
  vec3 g;
  g.x  = a0.x  * x0.x  + h.x  * x0.y;
  g.yz = a0.yz * x12.xz + h.yz * x12.yw;
  return 130.0 * dot(m, g);
}

// How far from the eye, straight ahead, a depth value from the canvas is.
float aheadOf(float depth) {
  float d = depth * 2.0 - 1.0;
  return 2.0 * u_lens.x * u_lens.y / (u_lens.y + u_lens.x - d * (u_lens.y - u_lens.x));
}

// A slow, wide swell, for finding which way the surface tilts. The fine ripples that bend the
// texture are too sharp for this: a mirror tilted by them shows nothing but speckle.
float height(vec2 place, float flow) {
  return snoise(place * 0.8 + vec2(u_time * 0.0012, u_time * 0.002 + flow * 1.2))
       + snoise(place * 1.7 - vec2(u_time * 0.0026, u_time * 0.0015)) * 0.35;
}

vec2 gridHeights(vec2 cell) {
  vec2 at = (cell - u_gridOrigin.xy * GRID_SUB + 0.5) / (64.0 * GRID_SUB);
  if (at.x < 0.0 || at.y < 0.0 || at.x > 1.0 || at.y > 1.0) return vec2(-64.0, 64.0);
  vec4 t = texture2D(u_gridMap, at) * 255.0;
  return vec2(t.r * 256.0 + t.g, t.b * 256.0 + t.a) / 512.0 - 64.0;
}

// The game gives any step between two tiles of water a flowing face of its own, however small the step. Many a
// pool has corners a hair lower than the rest, and that face, drawn as falling water, is a thin white line across
// it. The level's map tells how big the step is: under 0.15 of a tile (where the game, too, stops calling it an
// edge) it is no fall but part of the surface. True where this is such a face.
bool onlyAStep() {
  if (u_gridOrigin.z <= 0.0) return false;
  vec2 whole = floor(v_position.xz + 0.5);
  vec2 off = abs(v_position.xz - whole);
  // The face stands on the line between two tiles: the one this point is nearest to.
  vec2 over = off.x < off.y ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
  vec2 here = mix(floor(v_position.xz), whole, over) * GRID_SUB;
  // The lowest of each tile, at two places: a thing standing in the water raises the map where it stands.
  vec2 on = here + (1.0 - over), back = here + (1.0 - over) * (GRID_SUB - 2.0);
  float one = min(gridHeights(on).x, gridHeights(back).x);
  float two = min(gridHeights(on - over).x, gridHeights(back - over).x);
  return one > -60.0 && abs(one - two) < 0.15;   // past the map's edge it can't be told
}

// The water's picture. The game lays all its textures side by side in one sheet, and a smooth read at a tile's side
// takes in a little of the texture beside it, which drew a line down the water between every two tiles. The two
// columns a point lies between are read apart instead, and past the last comes the first again: that is the column
// the next tile begins with, so the picture runs on from tile to tile.
vec4 pictureAt(vec2 at) {
  float wide = u_sheetSize.z;
  if (wide <= 0.0) return texture2D(u_texture, at);
  float across = at.x * u_sheetSize.x;
  float left = floor(across / wide) * wide;
  float column = across - left - 0.5;
  float first = floor(column);
  vec2 both = left + mod(vec2(first, first + 1.0), wide) + 0.5;
  return mix(texture2D(u_texture, vec2(both.x / u_sheetSize.x, at.y)),
             texture2D(u_texture, vec2(both.y / u_sheetSize.x, at.y)), column - first);
}

// A direction seen from the eye (across, up, away) as one in the level.
vec3 toLevel(vec3 v) {
  return vec3(dot(u_toView[0], v), dot(u_toView[1], v), dot(u_toView[2], v));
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

float lineOpen(vec3 from, vec3 way, float far, float reach);
vec3 passes(vec3 head, vec3 tail, vec3 way);

// What the room off the screen looks like along a mirrored ray: the colour the level's map has there (or another, if
// it has none), and the torches that stand before it.
vec4 withSticks(vec4 behind, vec3 from, vec3 along) {
  for (int i = 0; i < 16; i++) {
    if (float(i) < u_StickCount) {
      vec3 top = u_FlameAt[i].xyz - from;
      vec3 stick = u_StickFoot[i].xyz - u_FlameAt[i].xyz;
      vec3 pass = passes(top, stick, along);
      float low = smoothstep(0.4, 0.6, pass.z / max(length(stick), 0.001));
      vec4 look = mix(u_StickUpper[i], u_StickLower[i], low);
      if (pass.y > 0.05 && pass.x < look.w * 1.3) {
        float there = (1.0 - smoothstep(look.w * 0.8, look.w * 1.3, pass.x)) * lineOpen(from, along, pass.y, 1000.0);
        // Round, so darker towards its sides.
        behind = mix(behind, vec4(look.rgb * (1.1 - 0.5 * pass.x / max(look.w, 0.001)), 1.0), there);
      }
    }
  }
  return behind;
}

// What a ray that leaves the screen (at last, on its edge) would meet isn't in the copy of the room. Where the level's
// map knows, it is the wall or ceiling the ray would really meet. Elsewhere (under open sky, say) it is what is on the
// screen round where the ray left, the room carrying on out of sight, blurred: every ray that leaves by one spot reads
// the same, so anything sharp there would be drawn out into streaks. It is trusted less than what can be seen, so
// water seen from above still mirrors the room round it instead of going dark.
vec4 beyondScreen(vec2 last, vec3 from, vec3 along) {
  if (c_offScreen <= 0.0) return vec4(0.0);
  vec4 far = mapMirrored(u_eyeAt + toLevel(from), normalize(toLevel(along)), 12.0);
  if (far.a < 0.99) {
    vec2 step_ = 128.0 / u_canvas;   // half a pixel of the blurred copy: read four times, its pixels don't show
    vec3 round_ = texture2D(u_sceneSoft, last + step_).rgb + texture2D(u_sceneSoft, last - step_).rgb
                + texture2D(u_sceneSoft, last + vec2(step_.x, -step_.y)).rgb + texture2D(u_sceneSoft, last + vec2(-step_.x, step_.y)).rgb;
    far.rgb = mix(round_ * 0.25, far.rgb, far.a);
  }
  return withSticks(vec4(far.rgb, c_offScreen), from, along);
}

// How far the last ray mirrored() followed went before it met something; very far when it met nothing.
float mirrorReach = 1000.0;

// The same for what the player holds.
float heldReach = 1000.0;

// Where on the screen a place is, 0 to 1 each way, and whether it is on it at all.
vec2 screenAt(vec3 at) {
  return at.xy / (at.z * u_lens.zw) * 0.5 + 0.5;
}

bool onScreen(vec3 at) {
  if (at.z < u_lens.x * 2.0) return false;
  vec2 on = screenAt(at);
  return on.x >= 0.0 && on.x <= 1.0 && on.y >= 0.0 && on.y <= 1.0;
}

// What the player holds, as it is mirrored at a point of the water. It is in a picture of its own, upside down, below
// the surface where a still one would show it. Ripples bend the line of sight from the surface on, so first how far it
// is from there to the thing: where that touches the water, its image does too, however rough the water is.
vec4 heldMirrored(vec3 from, vec3 along) {
  vec3 level = u_toView * vec3(0.0, 1.0, 0.0);
  along -= 2.0 * dot(along, level) * level;
  float reach = 0.15;
  for (int i = 0; i < 4; i++) {
    vec2 on = screenAt(from + along * reach);
    float deep = texture2D(u_heldDepth, vec2(on.x, 1.0 - on.y)).r;
    reach *= 0.5;
    if (deep < 1.0) {
      // Kept there as how far below the surface it is, over twice how far it is from the eye.
      vec3 line = vec3((on * 2.0 - 1.0) * u_lens.zw, 1.0);
      float down = max(-dot(line, level), 0.001);
      reach = clamp(length(line) * u_heldOn.z * (1.0 / max(down - 2.0 * deep, 0.001) - 1.0 / down), 0.0, 1.0);
    }
  }
  vec2 on = screenAt(from + along * reach);
  heldReach = reach;
  return texture2D(u_heldMirror, vec2(on.x, 1.0 - on.y));
}

// What is mirrored in the water at a point: a ray is sent off the surface and followed across the
// copy of the room until it passes behind something. rgb is the colour, a how far to trust it.
vec4 mirrored(vec3 from, vec3 along) {
  mirrorReach = 1000.0;
  vec3 at = from;
  vec2 on = vec2(0.0);
  float stride = 0.12;
  bool found = false;
  bool sky = false;
  bool left = false;   // whether the ray went off the screen, or past the eye, before meeting anything
  bool passing = false;   // whether it is going by behind something nearer the eye
  vec2 last = from.xy / (from.z * u_lens.zw) * 0.5 + 0.5;
  for (int i = 0; i < 20; i++) {
    vec3 was = at;
    at += along * stride;
    stride *= 1.25;
    if (!onScreen(at)) {
      // The step went off the screen, but it may have gone through a wall before that: it is taken only as far as
      // the screen's edge, and looked at there. Given up at once, a wall's reflection stopped dead half-way up it.
      left = true;
      vec3 far = at;
      at = was;
      for (int j = 0; j < 7; j++) {
        vec3 half_ = (at + far) * 0.5;
        if (onScreen(half_)) at = half_;
        else far = half_;
      }
    }
    on = screenAt(at);
    last = on;
    float depth = texture2D(u_sceneDepth, on).r;
    float there = aheadOf(depth);
    if (depth > 0.99999) {
      sky = true;
      if (left) break;
      continue;
    }
    sky = false;
    float behind = at.z - there;
    if (behind > 0.0) {
      // Too far behind means the ray went past the back of something, not into it: it is followed on until it
      // comes out the other side. Given up there, everything near the eye left a hole of its shape in the mirror.
      if (!passing) found = behind < stride * 1.5 + 0.3;
      passing = !found;
      if (passing && left) break;
      if (passing) continue;
      {
        // The step overshot; halve back and forth to where the line really meets the surface.
        float back = length(at - was);
        for (int j = 0; j < 4; j++) {
          back *= 0.5;
          at -= along * back * sign(at.z - aheadOf(texture2D(u_sceneDepth, screenAt(at)).r));
        }
        on = screenAt(at);
        mirrorReach = length(at - from);
        // Halved back past the side of a gap with nothing in it, or to its very rim: it went in there.
        vec2 rim = 0.75 / u_canvas;
        if (max(max(texture2D(u_sceneDepth, on + rim).r, texture2D(u_sceneDepth, on - rim).r),
                max(texture2D(u_sceneDepth, on + vec2(rim.x, -rim.y)).r, texture2D(u_sceneDepth, on + vec2(-rim.x, rim.y)).r)) > 0.99999) {
          found = false;
          sky = true;
          mirrorReach = 1000.0;
        }
      }
      break;
    }
    passing = false;
    if (left) break;
  }
  if (!found && left) return beyondScreen(last, from, along);
  if (!found && !sky) {
    // Lost behind something: the level's map tells what it would meet, if not how it looks.
    vec4 far = mapMirrored(u_eyeAt + toLevel(from), normalize(toLevel(along)), 12.0);
    return withSticks(vec4(far.rgb, far.a * c_offScreen), from, along);
  }
  vec4 seen = vec4(texture2D(u_scene, on).rgb, 1.0);
  if (sky && u_gridOrigin.z > 0.5) {
    // Nothing is drawn there: open sky, or a gap that only a fall fills, which is drawn after the water, so that the
    // copy has the bare backdrop in it (bright green in some caves). The level's map tells one from the other.
    vec4 rock = mapMirrored(u_eyeAt + toLevel(from), normalize(toLevel(along)), 12.0);
    seen = mix(seen, vec4(rock.rgb, c_offScreen), smoothstep(0.55, 0.95, rock.a));
  }
  // Near the screen's edge it passes over into what is used beyond it, so there is no line between the two.
  vec2 edge = smoothstep(vec2(0.0), vec2(0.08), on) * (1.0 - smoothstep(vec2(0.92), vec2(1.0), on));
  float inside = edge.x * edge.y;
  return inside >= 1.0 ? seen : mix(beyondScreen(on, from, along), seen, inside);
}

float chance(vec3 seed) {
    return fract(sin(dot(seed, vec3(127.1, 311.7, 74.7))) * 43758.5453);
}

// ---- Fire in reflections ----
// From here to the end of fireMirrored is the same in post_filter_hd.frag; keep it the same.

// The colour a living flame throws round it, by its kind: a fire's, blue, green, purple, teal.
vec3 flameTint(float colour) {
    return colour < 0.5 ? vec3(1.0, 0.45, 0.12) : colour < 1.5 ? vec3(0.2, 0.45, 1.0) : colour < 2.5 ? vec3(0.3, 1.0, 0.25)
         : colour < 3.5 ? vec3(0.65, 0.2, 1.0) : vec3(0.15, 1.0, 0.65);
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

// The clock the water falls by, in seconds. The game hands water its clock 62 times over, and the models of its
// level plain seconds: so hd-fall.frag, which draws a model, has this without the 62.
float fallClock() {
  return u_time / 62.0 * c_fallSpeed;
}

// Falling water: a sheet of streaks rushing down, mostly white with the air in it, thinner and darker
// between the streaks, with glints running down it. White water scatters what light there is, so it
// shows pale even where the place is dim, and takes less of the light's colour than a wall would.
// foot is 1 where it strikes the pool, which is whitest.
vec3 whiteWater(vec2 place, vec3 light, float foot) {
  float drop = fallClock() * 2.976;
  float sheet = snoise(vec2(place.x * 14.0, place.y * 0.6 - drop));
  float fine = snoise(vec2(place.x * 32.0 + 3.1, place.y * 1.2 - drop * 1.35));
  float streaks = sheet * 0.6 + fine * 0.4;
  float foam = clamp(smoothstep(-0.3, 0.5, streaks) + foot * 0.6, 0.0, 1.0);
  float thin = (1.0 - smoothstep(-0.7, -0.4, streaks)) * (1.0 - foot);
  float amount = dot(light, vec3(0.3333));
  vec3 lit = mix(vec3(max(amount * 1.6, 0.18)), light * 1.6, 0.35);
  vec3 rushing = mix(vec3(0.22, 0.3, 0.36), vec3(0.85, 0.9, 0.95), foam * 0.85) * lit * (1.0 - 0.5 * thin);
  return rushing + lit * pow(max(fine, 0.0), 5.0) * 0.8;
}

// A fall of water seen along a mirrored ray (both as seen from the eye), if it meets one before it
// reaches what mirrored() found: rgb its colour, a how much of it is there. A fall drawn on its face is the
// upright face one tile wide between its foot and its top. One that is a sheet of its own stands out from
// that face in a curve, further out the further it has dropped, and the ray is met with that curve, so the
// fall in the pool starts where the fall itself lands. Either is the same water at the same places as the
// fall above it, and gives out towards an end that is free as that does.
vec4 fallLook(float across, float below, float seconds, vec3 light, float foot, float end, bool sheet);

vec4 fallMirrored(vec3 from, vec3 along, float reach) {
  vec3 start = u_eyeAt + from * u_toView;   // the same place and direction, in the level
  vec3 way = along * u_toView;
  float nearest = reach;
  vec3 seen = vec3(0.0);
  float found = 0.0;
  for (int i = 0; i < 8; i++) {
    if (float(i) < u_FallCount && u_FallAt[i].w < 1.5) {
      vec4 face = u_FallFace[i];
      bool alongX = face.z > 0.5;
      // How far out from the face the ray starts, and how fast it goes that way.
      float lands = alongX ? u_FallAt[i].x - face.x : u_FallAt[i].z - face.y;
      float outward = lands < 0.0 ? -1.0 : 1.0;
      float off = ((alongX ? start.x : start.z) - (alongX ? face.x : face.y)) * outward;
      float going = (alongX ? way.x : way.z) * outward;
      float total = max(face.w - u_FallAt[i].y, 0.1);
      // What the code half says of this fall with its kind: which of its ends are free, and whether it is a sheet.
      float marks = floor(fract(u_FallAt[i].w) * 20.0 + 0.5);
      bool sheet = u_fallSheets > 0.5 && marks > 3.5 && c_fallDepth > 0.0;
      float t = -1.0;
      if (sheet) {
        // It has dropped (how far out it is / how far out it lands) squared of its whole drop.
        float tight = total / max(lands * lands, 0.0004);
        float a = tight * going * going, b = 2.0 * tight * off * going + way.y, c = tight * off * off + start.y - face.w;
        if (a < 0.00001) {
          if (abs(b) > 0.0001) t = -c / b;
        } else {
          float inside = b * b - 4.0 * a * c;
          if (inside >= 0.0) {
            float root = sqrt(inside);
            float first = (-b - root) / (2.0 * a), second = (-b + root) / (2.0 * a);
            // The curve stands only out in front of the face.
            t = first > 0.0 && off + going * first >= 0.0 ? first : second;
            if (off + going * t < 0.0) t = -1.0;
          }
        }
      } else if (abs(going) > 0.0001) {
        t = -off / going;
      }
      vec3 hit = start + way * t;
      float across = alongX ? hit.z : hit.x;
      float aside = across - (alongX ? face.y : face.x);
      if (t > 0.0 && t < nearest && abs(aside) < 0.5 && hit.y > u_FallAt[i].y && hit.y < face.w) {
        nearest = t;
        float foot = exp(-(hit.y - u_FallAt[i].y) * 5.0);
        float end = min(mod(marks, 2.0) > 0.5 ? aside + 0.5 : 9.0, mod(floor(marks / 2.0), 2.0) > 0.5 ? 0.5 - aside : 9.0);
        if (c_fallDepth > 0.0) {
          // The level's light is all the code half knows of there. Lights that move (a torch in the hand) reach
          // the water here as they do the fall, so the fall is taken to be lit at least as this is.
          vec4 look = fallLook(across, face.w - hit.y, fallClock(), max(u_FallLight[i], v_color.rgb), foot, end, sheet);
          seen = look.rgb;
          found = look.a;
        } else {
          seen = whiteWater(vec2(hit.x + hit.z, -hit.y), u_FallLight[i], foot);
          found = smoothstep(0.0, 0.08, end);
        }
      }
    }
  }
  return vec4(seen, found);
}

// ---- Lava ----
// Pools: a crust of cooled rock broken into plates, near black, afloat on the glowing liquid. The crust has a
// shape (see "The crust's shape", below): each plate is a slab that stands to its own height, tipped its own
// way, with steep broken sides that glow at the foot, and the line of sight is followed down to that shape. So
// a plate that stands high hides the gap behind it, and all of it shifts within itself as the eye moves. The
// plates drift slowly and all together (they don't turn) and jostle. Where they pull apart the
// gaps open into rifts of liquid under a thin, torn skin; where they press together only a hairline glows.
// Each plate is rock: rough, cracked into smaller pieces, some wrinkled into ropes, lit by the room and, along
// its edges, by the liquid beside it. Here and there the liquid swells up under the crust, tears it open,
// bursts, and crusts over again. Falls: the same crust pours over the lip and is drawn out and torn apart as
// the liquid quickens, into long glowing ropes with scraps of crust carried down them. Nothing on a fall ever
// swirls or is set back.

// Two numbers from 0 to 1 for a square of a grid, and one.
vec2 scatter(vec2 square) {
  square = vec2(dot(square, vec2(127.1, 311.7)), dot(square, vec2(269.5, 183.3)));
  return fract(sin(square) * 43758.5453);
}

float chanceAt(vec2 square) {
  return fract(sin(dot(square, vec2(113.5, 271.9))) * 43758.5453);
}

// Smooth noise from 0 to 1 (z), and how steeply it rises across and along (xy).
vec3 grain(vec2 at) {
  vec2 square = floor(at), f = at - square;
  vec2 u = f * f * (3.0 - 2.0 * f), du = 6.0 * f * (1.0 - f);
  float a = chanceAt(square), b = chanceAt(square + vec2(1.0, 0.0)), c = chanceAt(square + vec2(0.0, 1.0)), d = chanceAt(square + vec2(1.0, 1.0));
  float k1 = b - a, k2 = c - a, k4 = a - b - c + d;
  return vec3(du * (vec2(k1, k2) + k4 * u.yx), a + k1 * u.x + k2 * u.y + k4 * u.x * u.y);
}

// Noise that runs straight between the corners of a grid and kinks there, from -0.5 to 0.5 each way. A line
// bent by it runs in short straight bits, as a crack in rock does, where smooth noise would make it wind.
vec2 kinked(vec2 at) {
  vec2 square = floor(at), f = at - square;
  return mix(mix(scatter(square), scatter(square + vec2(1.0, 0.0)), f.x),
             mix(scatter(square + vec2(0.0, 1.0)), scatter(square + vec2(1.0, 1.0)), f.x), f.y) - 0.5;
}

// Where in its square of the grid a plate's own point lies: scattered, and wandering a little round that in
// its own time, so the plates jostle and the gaps between them shift.
vec2 platePoint(vec2 square, float wander) {
  vec2 seed = scatter(square);
  return 0.16 + 0.68 * seed + 0.1 * sin(wander * (0.6 + 0.8 * seed.yx) + 6.2831 * seed.yx);
}

// The plates of a crust: the distance to the nearest gap between two of them (the edge of a scatter of cells,
// worked out exactly as Inigo Quilez does: the nearest cell, then the true distance to the border with each
// of its neighbours), a number for the plate, and in away the way that leads straight from that gap.
vec2 plateEdge(vec2 at, float wander, out vec2 away) {
  vec2 square = floor(at);
  vec2 inside = at - square;
  vec2 nearestCell = vec2(0.0), toNearest = vec2(0.0);
  float best = 8.0;
  for (int j = -1; j <= 1; j++) {
    for (int i = -1; i <= 1; i++) {
      vec2 cell = vec2(float(i), float(j));
      vec2 r = cell + platePoint(square + cell, wander) - inside;
      float d = dot(r, r);
      if (d < best) { best = d; toNearest = r; nearestCell = cell; }
    }
  }
  float edge = 8.0;
  away = vec2(0.0, 1.0);
  for (int j = -2; j <= 2; j++) {
    for (int i = -2; i <= 2; i++) {
      vec2 cell = nearestCell + vec2(float(i), float(j));
      vec2 r = cell + platePoint(square + cell, wander) - inside;
      vec2 apart = r - toNearest;
      float far = dot(apart, apart);
      if (far > 0.00001) {
        vec2 towards = apart * inversesqrt(far);
        float e = dot(0.5 * (toNearest + r), towards);
        if (e < edge) { edge = e; away = -towards; }
      }
    }
  }
  return vec2(edge, scatter(square + nearestCell + 0.37).x);
}

// How rock looks at a heat from 0 (cold crust) to 1 (liquid fresh from deep down), as a camera sees it: its
// light grows very fast with heat, and its red fills up first, then its green, then its blue, so it goes from
// black through dull red, cherry, orange and yellow to nearly white. Cooled crust stays dark and only the hot
// parts glow (the HD filter then makes them bloom).
vec3 heatColour(float hot) {
  hot = clamp(hot, 0.0, 1.25);
  float light = 15.0 * hot * hot * hot * (0.3 + 0.7 * hot);
  float warm = min(hot, 1.0);
  return 1.0 - exp(-light * vec3(1.0, mix(0.06, 0.25, warm), mix(0.003, 0.045, warm)));
}

// How runny the lava is here, from 0 (crusted right over) to 1 and past it (open liquid): slow, wide patches
// that drift, hotter where something stirs it. p: a place in the crust's own pattern.
float lavaHeat(vec2 p, float seconds, float stir, out float pulse) {
  float apart = snoise(p * 0.31 + vec2(seconds * 0.011, -seconds * 0.008)) * 0.5 + 0.5;
  pulse = snoise(p * 0.9 + vec2(-seconds * 0.05, seconds * 0.035) + 4.0) * 0.5 + 0.5;
  return clamp((0.15 + 0.85 * apart * apart + 0.12 * (pulse - 0.5)) * c_lavaHeat + min(stir, 1.2), 0.0, 1.5);
}

// How wide the gaps between plates stand open at a heat, as a distance from the middle of a gap.
float gapWidth(float heat, float plate, float seconds) {
  // Each plate's edge also gives and takes a little in its own time.
  float breathe = 0.5 + 0.5 * sin(seconds * 0.5 + plate * 40.0);
  return min(0.012 + 0.3 * heat * heat * heat, 0.5) * (0.85 + 0.3 * breathe);
}

// Blisters: now and then, somewhere new each time, liquid wells up under the crust. The crust over it thins and
// tears open from the middle, a dome of fresh liquid swells in the hole and bursts, a ring runs out from it, and
// the hole skins over and crusts up again from its edges. Gives how much wider the gaps are torn here (x), how
// the dome changes the liquid's heat (y), the flash and ring of its bursting (z), and how fresh the liquid in
// the hole is (w). q: a place in the crust's own pattern.
vec4 blisters(vec2 q, float seconds, float stir) {
  vec2 g = q * 0.75;
  vec2 square = floor(g);
  vec4 sum = vec4(0.0);
  for (int j = -1; j <= 1; j++) {
    for (int i = -1; i <= 1; i++) {
      vec2 cell = square + vec2(float(i), float(j));
      vec2 seed = scatter(cell + 31.0);
      float period = 8.0 + 9.0 * seed.x;
      float turn = seconds / period + seed.y * 9.0;
      float round_ = floor(turn), life = turn - round_;
      vec2 own = scatter(cell + round_ * 7.13 + 3.0);
      if (own.x < 0.28 * c_bubbles * (1.0 + 2.0 * min(stir, 1.0))) {
        vec2 spot = cell + 0.25 + 0.5 * scatter(cell - round_ * 3.71 + 11.0);
        float r = length(g - spot) / 0.75;
        float size = 0.16 + 0.15 * own.y;
        float swell = smoothstep(0.25, 0.6, life);
        float burst = (life - 0.6) * period;   // seconds since it burst (before that, below 0)
        float healed = 1.0 - smoothstep(0.62, 0.98, life);
        sum.x += 0.7 * swell * healed * (1.0 - smoothstep(size * 0.45, size * 1.2, r));
        float dome = size * 0.75 * smoothstep(0.38, 0.6, life);
        if (burst < 0.0) {
          // Its skin is stretched thin, so it is as bright as the liquid under it, a little duller round its
          // sides, with a dark line where its foot meets the pool.
          float out_ = r / max(dome, 0.001);
          float foot = (out_ - 1.0) / 0.14;
          sum.w = max(sum.w, 1.0 - smoothstep(0.95, 1.2, out_));
          sum.y += -0.34 * exp(-foot * foot) - 0.28 * smoothstep(0.2, 1.0, out_) * step(out_, 1.0);
        } else {
          // The hole it leaves is fresh liquid for a moment, then skins over.
          sum.w = max(sum.w, (1.0 - smoothstep(0.3, 2.5, burst)) * (1.0 - smoothstep(dome * 0.7, dome * 1.3, r)));
          sum.z += exp(-burst / 0.22) * (1.0 - smoothstep(dome * 0.6, dome * 1.5, r)) * 0.5;
          float off = (r - dome - burst * 0.22) / 0.022;
          sum.z += exp(-burst / 0.9) * exp(-off * off) * 0.3;
        }
      }
    }
  }
  return sum;
}

// ---- The crust's shape ----
// A crust is drawn on a flat face, and must not look it. So, as the walls are from their depth maps and a
// fall of lava is, it is given a shape: every point of it stands at some height, the line of sight is followed
// down from the height of the tallest plate until it meets that shape, and what it meets is shaded by which
// way it faces. So a plate that stands high hides the gap behind it and the foot of the next plate, and the
// whole crust shifts within itself as the eye moves.

// How far, in tiles, the top of the tallest plate stands above the liquid in an open rift, with plates of the
// usual size: a crust of smaller plates is as much thinner, so it keeps its shape.
const float CRUST_DEEP = 0.1;

// The four plates that matter round a place: the one it lies on, and the three whose borders with that one
// are nearest. For each: the way from the place to the plate's own point (xy) and a number for the plate (z).
// The line of sight is followed only a short way to either side of the place, and all along it the plates are
// told apart from these four alone: finding them afresh at every step would cost far too much.
void platesNear(vec2 at, float wander, out vec3 a, out vec3 b, out vec3 c, out vec3 d) {
  vec2 square = floor(at);
  vec2 inside = at - square;
  vec2 nearestCell = vec2(0.0), toNearest = vec2(0.0);
  float best = 8.0;
  for (int j = -1; j <= 1; j++) {
    for (int i = -1; i <= 1; i++) {
      vec2 cell = vec2(float(i), float(j));
      vec2 r = cell + platePoint(square + cell, wander) - inside;
      float dist = dot(r, r);
      if (dist < best) { best = dist; toNearest = r; nearestCell = cell; }
    }
  }
  float e1 = 8.0, e2 = 8.0, e3 = 8.0;
  vec4 n1 = vec4(0.0), n2 = vec4(0.0), n3 = vec4(0.0);
  for (int j = -2; j <= 2; j++) {
    for (int i = -2; i <= 2; i++) {
      vec2 cell = nearestCell + vec2(float(i), float(j));
      vec2 r = cell + platePoint(square + cell, wander) - inside;
      vec2 apart = r - toNearest;
      float far = dot(apart, apart);
      if (far > 0.00001) {
        float e = dot(0.5 * (toNearest + r), apart) * inversesqrt(far);
        if (e < e3) {
          vec4 n = vec4(r, cell);
          if (e < e1) { e3 = e2; n3 = n2; e2 = e1; n2 = n1; e1 = e; n1 = n; }
          else if (e < e2) { e3 = e2; n3 = n2; e2 = e; n2 = n; }
          else { e3 = e; n3 = n; }
        }
      }
    }
  }
  a = vec3(toNearest, scatter(square + nearestCell + 0.37).x);
  b = vec3(n1.xy, scatter(square + n1.zw + 0.37).x);
  c = vec3(n2.xy, scatter(square + n2.zw + 0.37).x);
  d = vec3(n3.xy, scatter(square + n3.zw + 0.37).x);
}

// Smooth noise from 0 to 1, as grain gives, without its slopes.
float grainOnly(vec2 at) {
  vec2 square = floor(at), f = at - square;
  vec2 u = f * f * (3.0 - 2.0 * f);
  return mix(mix(chanceAt(square), chanceAt(square + vec2(1.0, 0.0)), u.x),
             mix(chanceAt(square + vec2(0.0, 1.0)), chanceAt(square + vec2(1.0, 1.0)), u.x), u.y);
}

// How high the crust stands at a place: 0 at the liquid in an open rift, 1 at the top of the tallest plate.
// q: where the four plates round it (a to d) were found, and off: how far from there the place is. Each plate
// is a slab of rock with a top of its own: some stand higher than others, each is tipped its own way, each is
// lumpy, and some are wrinkled into ropes that follow their edges. A plate's edge is a rounded shoulder that
// goes down to the liquid in the gap beside it. In a wide rift that is the whole thickness of the crust; where
// two plates press together the liquid stands high in the crack between them, so a hairline is a shallow
// groove. on: how far in from the plate's edge the place is, below 0 in a gap (x); the plate's number (y); how
// far the place is from the middle of the nearest gap (z); how high it stands above the liquid beside the
// plate (w). away: the way that leads straight from that gap. whole: with its small lumps and its ropes too,
// which the steps down the line of sight do without (they are too slight to hide anything).
float crustHigh(vec2 off, vec2 q, vec3 a, vec3 b, vec3 c, vec3 d, float heat, float torn, float seconds, bool whole, out vec4 on, out vec2 away) {
  vec2 ra = a.xy - off, rb = b.xy - off, rc = c.xy - off, rd = d.xy - off;
  float da = dot(ra, ra), db = dot(rb, rb), dc = dot(rc, rc), dd = dot(rd, rd);
  vec2 own = ra;
  float od = da, plate = a.z;
  if (db < od) { own = rb; od = db; plate = b.z; }
  if (dc < od) { own = rc; od = dc; plate = c.z; }
  if (dd < od) { own = rd; od = dd; plate = d.z; }
  float edge = 8.0, e;
  away = vec2(0.0, 1.0);
  vec2 apart = ra - own;
  float far = dot(apart, apart);
  if (far > 0.00001) { far = inversesqrt(far); e = 0.5 * (da - od) * far; if (e < edge) { edge = e; away = -apart * far; } }
  apart = rb - own;
  far = dot(apart, apart);
  if (far > 0.00001) { far = inversesqrt(far); e = 0.5 * (db - od) * far; if (e < edge) { edge = e; away = -apart * far; } }
  apart = rc - own;
  far = dot(apart, apart);
  if (far > 0.00001) { far = inversesqrt(far); e = 0.5 * (dc - od) * far; if (e < edge) { edge = e; away = -apart * far; } }
  apart = rd - own;
  far = dot(apart, apart);
  if (far > 0.00001) { far = inversesqrt(far); e = 0.5 * (dd - od) * far; if (e < edge) { edge = e; away = -apart * far; } }

  float wide = gapWidth(heat, plate, seconds) + torn;
  float rim = edge - wide;
  float inEdge = max(rim, 0.0);
  vec2 at = q + off;
  float g0 = grainOnly(at * 1.3 + plate * 11.0);
  float open = smoothstep(0.015, 0.13, wide);
  float top = 0.38 + 0.22 * fract(plate * 13.71) - 0.8 * dot(vec2(fract(plate * 57.31), fract(plate * 91.37)) - 0.5, own)
            + 0.26 * (g0 - 0.5);
  if (whole) {
    top += 0.26 * (grainOnly(at * 6.0 + plate * 37.0) - 0.5)
         + 0.06 * smoothstep(0.3, 0.55, plate) * smoothstep(0.02, 0.12, inEdge) * sin(60.0 * (inEdge * 0.5 + 0.4 * g0));
  }
  // Where two plates press together their edges are pushed up, here and there, into a lip.
  top += 0.16 * (1.0 - open) * exp(-inEdge / 0.05) * smoothstep(0.35, 0.75, g0);
  // (Never quite as high as the line of sight comes in at.)
  top = top < 0.75 ? max(top, 0.1) : 1.0 - 0.25 * exp((0.75 - top) * 4.0);
  float foot = top * 0.6 * (1.0 - open);
  // The broken side of a slab is steep, and rounds over into its top.
  float s = 1.0 - clamp(rim / 0.04, 0.0, 1.0);
  float rise = (top - foot) * (1.0 - s * s * s);
  on = vec4(rim, plate, edge, rise);
  return foot + rise;
}

// The crust at a place in its own pattern (p: where the crust is drawn from, carried as it flows), as the eye
// sees it. jx and jz: how far p moves for a tile across the level and a tile along it, which carry slopes and
// the line of sight from the level into the pattern. look: how far across and along the line of sight goes
// for each tile it goes down. fine: how much of the pattern one pixel covers.
vec3 lavaCrust(vec2 p, vec2 jx, vec2 jz, vec2 look, vec3 toEye, float seconds, float stir, vec3 lightHere, float fine) {
  // How far across the pattern the line of sight goes on its way down from the height of the tallest plate to
  // the liquid: never more than half a plate, so that the four plates found below are all it can meet. Too far
  // off for that to be told, the crust is laid flat.
  vec2 reach = (jx * look.x + jz * look.y) * (CRUST_DEEP / max(c_lavaScale, 0.05)) * c_lavaDepth;
  float across = length(reach);
  reach *= min(1.0, 0.5 / max(across, 0.0001)) * clamp(across / max(fine, 0.0001) - 0.5, 0.0, 1.0);
  // What changes slowly is worked out once, half way down, and taken to hold all along the line of sight.
  vec2 mid = p + 0.5 * reach;
  // Cracks run straight a little way and then kink.
  vec2 q = mid + kinked(mid * 2.3) * 0.2 + kinked(mid * 6.1 + 3.7) * 0.07;
  vec3 pa, pb, pc, pd;
  platesNear(q, seconds * 0.1, pa, pb, pc, pd);
  float pulse;
  float heat = lavaHeat(mid, seconds, stir, pulse);
  vec4 pop = c_bubbles > 0.0 ? blisters(q, seconds, stir) : vec4(0.0);

  // Down the line of sight in even steps (fewer where it goes steeply down, and so not far across) until it is
  // under the crust, then to where it went under, taking the crust to run straight between the last two steps.
  vec4 skip;
  vec2 skipped;
  float t = 0.5;
  if (dot(reach, reach) > 0.0000001) {
    float before = 0.0, clear = 1.0;
    float steps = clamp(ceil(length(reach) / 0.03), 3.0, 8.0);
    t = 1.0;
    for (int i = 1; i <= 8; i++) {
      float now = float(i) / steps;
      float left = 1.0 - now - crustHigh(reach * (now - 0.5), q, pa, pb, pc, pd, heat, pop.x, seconds, false, skip, skipped);
      if (i == 1) clear = left + now;
      if (left <= 0.0) {
        t = before + (now - before) * clear / max(clear - left, 0.0001);
        break;
      }
      before = now;
      clear = left;
    }
  }
  vec2 off = reach * (t - 0.5);
  vec4 on;
  vec2 away;
  float high = crustHigh(off, q, pa, pb, pc, pd, heat, pop.x, seconds, true, on, away);
  vec2 at = q + off;                            // where in the pattern the line of sight ends
  float rim = on.x, plate = on.y, edge = on.z;
  float wide = edge - rim;

  float soft = fine * 0.8 + 0.002;
  float onTop = smoothstep(-soft, soft, rim);

  // A finer scatter of cells does two jobs. On a plate it is the cracks that break it into smaller pieces,
  // which keep to the plate. On the liquid it is the thin skin that forms on it, torn into pieces with the
  // hottest liquid showing between them, drifting by under the crust.
  bool liquid = rim < 0.0;
  float sharp = 1.0 - smoothstep(0.03, 0.09, fine);   // how much of the fine detail can still be told this far off
  vec2 fineAway = vec2(0.0, 1.0), small = vec2(1.0, 0.5);
  // (Too far off to tell, it is not worked out at all.)
  if (sharp > 0.0) small = plateEdge(liquid ? at * 3.1 + vec2(0.13, -0.08) * seconds + 5.0 : at * 3.1 + 5.0, liquid ? seconds * 0.4 : 0.0, fineAway);

  vec3 gap = vec3(0.0), top = vec3(0.0);
  if (onTop < 1.0) {
    // The liquid wells up along the middle of a gap, nearly white, and cools as it is carried out to the plates
    // on either side: a skin forms on it, orange, then red, thicker the further it has come, torn into pieces
    // with the hot liquid bright in the tears. So a hairline is all fresh liquid, and a wide rift has a bright
    // middle and darkening shores.
    float aged = smoothstep(0.02, 0.3, edge) * (1.0 - pop.w);
    vec3 drift = grain(at * 4.3 + vec2(0.3, -0.2) * seconds);
    float tears = (1.0 - smoothstep(0.0, 0.015 + 0.1 * drift.z * drift.z, small.x)) * sharp;
    float liquidHeat = mix(0.98, 0.66 - 0.1 * small.y * sharp - 0.2 * (1.0 - pulse) * (1.0 - pulse), aged) + (drift.z - 0.5) * 0.1 * aged
                     + tears * (0.1 + 0.3 * aged) + 0.06 * (pulse - 0.5) + pop.y + pop.z;
    gap = heatColour(liquidHeat);
  }
  if (onTop > 0.0) {
    // A plate: its top, or the shoulder that goes down from it to the liquid. Which way it faces comes from its
    // shape, a step across and a step along (wider steps far off, where a finer one would only glitter). On
    // top of that it is rough and pitted, and, in patches, cracked into small pieces, each tilted its own way.
    float inEdge = max(rim, 0.0);
    float span = max(0.012, fine);
    vec2 slope = vec2(crustHigh(off + vec2(span, 0.0), q, pa, pb, pc, pd, heat, pop.x, seconds, true, skip, skipped),
                      crustHigh(off + vec2(0.0, span), q, pa, pb, pc, pd, heat, pop.x, seconds, true, skip, skipped)) - high;
    slope *= CRUST_DEEP * 1.5 / span;
    float g0 = grainOnly(at * 1.3 + plate * 11.0), g1 = grainOnly(at * 6.0 + plate * 37.0);
    vec3 g2 = grain(at * 17.0 + 9.0);
    slope += g2.xy * 0.24 * sharp;
    if (sharp > 0.0) slope += grain(at * 41.0 + 3.0).xy * 0.16 * sharp * sharp;
    float cracked = smoothstep(0.35, 0.6, g0 + 0.3 * exp(-inEdge / 0.1) + 0.3 * heat - 0.12) * sharp;
    const float crackWide = 0.03;
    float ct = clamp(small.x / crackWide, 0.0, 1.0);
    float crack = (1.0 - ct * ct * (3.0 - 2.0 * ct)) * cracked;
    slope += fineAway * (6.0 * ct * (1.0 - ct) / crackWide * 0.0124) * cracked;
    slope += (vec2(small.y, fract(small.y * 57.31)) - 0.5) * 0.2 * cracked;
    vec2 tilt = vec2(dot(slope, jx), dot(slope, jz)) / (1.5 * c_lavaScale) * c_lavaRelief;
    vec3 facing = normalize(vec3(-tilt.x, 1.0, -tilt.y));

    // How hot it is: cold on top, and hotter the nearer the liquid, so a shoulder glows at its foot and the
    // walls of a crack glow all the way up. Its cracks are dark grooves where it is cold and glow where it is
    // hot: near its edge, and, on thin plates, in patches where the liquid runs hot beneath.
    float above = on.w;
    float underGlow = smoothstep(0.55, 0.9, pulse) * (0.3 + 0.7 * plate);
    float topHeat = 0.06 + 0.05 * plate + (0.56 + 0.2 * max(heat - 0.5, 0.0)) * exp(-above / 0.045) + 0.14 * underGlow + 0.22 * heat * exp(-inEdge / 0.2)
                  + crack * (0.04 + 0.36 * exp(-inEdge / 0.1) + 0.3 * max(heat - 0.3, 0.0) + 0.25 * underGlow) + pop.z * 0.5;

    // It is rock, grey against the glow, lit by what lights the room (less of that reaches down into a gap),
    // with the dull silver sheen cooled lava has when seen at a low angle, and along its edges by the liquid
    // beside it: that light comes from the gap and from below, so it catches the shoulder and whatever is
    // turned towards it.
    vec3 room = mix(lightHere, vec3(dot(lightHere, vec3(0.3333))), 0.55) * (0.45 + 0.55 * smoothstep(0.0, 0.3, above));
    vec3 stone = vec3(0.11, 0.112, 0.122) * (0.75 + 0.5 * small.y * cracked) * (0.55 + 0.9 * g1) * (0.8 + 0.4 * g2.z * sharp);
    vec3 sun = normalize(vec3(0.55, 0.75, 0.35));
    top = stone * room * (0.1 + 1.3 * max(dot(facing, sun), 0.0));
    float sheen = pow(max(dot(facing, normalize(toEye + sun)), 0.0), 18.0);
    float glance = 1.0 - max(dot(facing, toEye), 0.0);
    glance *= glance;
    top += room * (sheen * 0.3 + glance * glance * 0.09) * c_lavaRelief * (0.5 + 0.5 * plate);
    vec2 awayLevel = vec2(dot(away, jx), dot(away, jz));
    awayLevel /= max(length(awayLevel), 0.0001);
    float seamLit = max(dot(facing, normalize(vec3(-awayLevel.x, -0.25, -awayLevel.y))) + 0.3, 0.0) / 1.3;
    top += stone * vec3(7.0, 3.0, 0.6) * min(wide / 0.06, 1.5) * seamLit * exp(-inEdge / (0.22 + 0.5 * wide));
    top += heatColour(topHeat);
  }
  return mix(gap, top, onTop);
}

// What the code half's map says of the lava at a place: which way it runs (xy), how far it has still to run to
// the edge of the lip it pours over (z, in tiles), and how hot a fall landing near by keeps it (w). runs: how
// much it runs to a lip at all. The map has a pixel to a tile. Each of the four tiles round the place says how
// far it is from the lip at its middle and which way it runs, and so how far the place itself must be; the
// four are blended. Tiles that are not lava, and lava of another pool (beside it but higher or lower, so not
// one step nearer or further from the lip), have no say: so the distance runs on evenly to the very edge of
// the lip and to the wall at the top of the run, with no jump at either.
vec4 lavaRun(vec2 place, out float runs) {
  runs = 0.0;
  if (u_lavaOrigin.z < 0.5) return vec4(0.0);
  vec2 onMap = place - u_lavaOrigin.xy - 0.5;
  vec2 corner = floor(onMap), f = onMap - corner;
  if (corner.x < 0.0 || corner.y < 0.0 || corner.x > 62.0 || corner.y > 62.0) return vec4(0.0);
  vec2 mine = step(0.5, f);
  vec4 own = texture2D(u_lavaMap, (corner + mine + 0.5) / 64.0);
  if (own.r + own.g < 0.02) return vec4(0.0);
  float ownLip = own.a * 16.0;
  vec2 way = vec2(0.0);
  float lip = 0.0, heat = 0.0, total = 0.0;
  for (int j = 0; j < 2; j++) {
    for (int i = 0; i < 2; i++) {
      vec2 tap = vec2(float(i), float(j));
      vec4 t = texture2D(u_lavaMap, (corner + tap + 0.5) / 64.0);
      float tapLip = t.a * 16.0;
      vec2 off = abs(tap - mine);
      vec2 share = mix(1.0 - f, f, tap);
      float weight = share.x * share.y * step(0.02, t.r + t.g) * step(abs(tapLip - ownLip), 0.3 + off.x + off.y);
      vec2 tapWay = t.rg * 2.0 - 1.0;
      way += weight * tapWay;
      lip += weight * (tapLip + 0.5 - dot(place - (u_lavaOrigin.xy + corner + tap + 0.5), tapWay));
      heat += weight * t.b;
      total += weight;
    }
  }
  if (total <= 0.0) return vec4(0.0);
  way /= total;
  lip = max(lip / total, 0.0);
  if (ownLip < 15.9) runs = smoothstep(0.25, 0.5, length(way)) * (1.0 - smoothstep(9.0, 14.5, lip));
  return vec4(way, lip, heat / total);
}

// A pool or channel of lava. seconds: the game's clock in seconds. stir: how much a fall landing here
// breaks the crust up and heats it.
vec3 lavaPool(vec2 place, float seconds, float stir, vec3 lightHere) {
  float scale = 1.5 * c_lavaScale;
  vec2 at = place * scale;
  float fine = max(length(dFdx(at)), length(dFdy(at)));
  // Which way the eye looks down into it; without the code half, taken to look straight down.
  vec3 toEye = u_eyeGiven > 0.5 ? normalize(u_eyeAt - v_position.xyz) : vec3(0.0, 1.0, 0.0);
  vec2 look = -toEye.xz / max(toEye.y, 0.05);
  look *= min(1.0, 2.5 / max(length(look), 0.001));   // seen from very low, no deeper than this
  // Where nothing carries it, the whole crust creeps one way, slowly, without ever being set back.
  vec2 moved = at - vec2(0.031, 0.019) * seconds;
  float runs;
  vec4 run = lavaRun(place, runs);
  // Hot where a fall lands, cooling fast as it spreads: a tile or two on, the crust has formed again.
  stir += 0.8 * run.w * run.w * run.w;
  if (runs <= 0.0) return lavaCrust(moved, vec2(scale, 0.0), vec2(0.0, scale), look, toEye, seconds, stir, lightHere, fine);

  // Where the lava runs to a lip (the code half's map says), the crust is carried along the run towards the
  // lip, quickening and drawn out as it nears it: how far along is the distance to the lip, and only it moves,
  // so nothing is ever set back. Across the run is simply where it is across the level: runs follow the tiles,
  // and the crust is drawn once for a run along x and once for one along z, and blended by how much it runs
  // each way, so where a run turns nothing shears (only there are both drawn).
  float toLip = run.z;
  float eased = 0.55 * exp(-toLip / 0.7);
  float along = (toLip + eased + 0.12 * seconds) * scale;
  // How along changes for a tile across the level and a tile along it: it falls towards the lip, less steeply near it.
  vec2 down = -run.xy / max(length(run.xy), 0.001) * (1.0 - eased / 0.7) * scale;
  // Sheared near the lip, the crust thins and tears.
  stir += 0.3 * exp(-toLip / 0.6) * runs;
  float turning = smoothstep(0.3, 0.7, run.y * run.y / max(dot(run.xy, run.xy), 0.0001));
  vec3 colour = vec3(0.0);
  if (turning < 0.99) {
    colour = lavaCrust(mix(moved, vec2(place.y * scale, along), runs), mix(vec2(scale, 0.0), vec2(0.0, down.x), runs),
                       mix(vec2(0.0, scale), vec2(scale, down.y), runs), look, toEye, seconds, stir, lightHere, fine);
  }
  if (turning > 0.01) {
    vec3 other = lavaCrust(mix(moved, vec2(place.x * scale, along), runs), mix(vec2(scale, 0.0), vec2(scale, down.x), runs),
                           mix(vec2(0.0, scale), vec2(0.0, down.y), runs), look, toEye, seconds, stir, lightHere, fine);
    colour = turning < 0.99 ? mix(colour, other, turning) : other;
  }
  return colour;
}

// ---- Lava falls ----
// A fall is drawn on a flat face, and must not look it. So it is given a shape, as the walls are from their
// depth maps: every point of it stands some way back from the face, the line of sight is followed in from the
// face until it meets that shape, and what it meets is shaded by which way it faces. The lava comes over a
// rounded lip as a whole sheet. It quickens as it falls, up to the speed at which the rock holds it back as hard
// as its weight pulls (without that, ropes and crust on a tall fall were drawn out into long smooth lines, like
// the grain of wood), so the sheet thins (as much goes by each moment,
// faster) and parts into tongues and ropes that stand out, with the dark rock it runs down showing between
// them, and it piles up where it plunges into the pool. All of it is drawn from when each part came over the
// lip, so each part moves at exactly its speed and nothing is ever set back.
const float FALL_V0 = 0.56;     // tiles a second over the lip, as fast as the pool brings it there: lava is thick
const float FALL_VT = 1.7;      // the speed it settles to
const float FALL_K = 0.58;      // and how soon it does: it has nearly got there after two tiles
const float FALL_C = 0.3421;    // atanh(FALL_V0 / FALL_VT)
const float FALL_COSH = 1.0591; // and cosh of that
const float FALL_DEEP = 0.15;   // tiles from the thickest of a tongue back to the rock behind
const float FALL_LIP = 0.1;     // how far down the lip's rounding reaches, in tiles

// When the lava now this far under the lip came over it, and its speed now. Held back by the square of its
// speed, it runs at VT tanh(K VT t + C), and has come ln(cosh(K VT t + C) / cosh(C)) / K down.
float fallLeft(float below, float seconds, out float speed) {
  float grown = FALL_COSH * exp(min(FALL_K * below, 30.0));
  speed = FALL_VT * sqrt(max(1.0 - 1.0 / (grown * grown), 0.0));
  return seconds - (log(grown + sqrt(max(grown * grown - 1.0, 0.0))) - FALL_C) / (FALL_K * FALL_VT);
}

// And the other way about: how far down lava is that came over the lip this long ago.
float fallDepth(float age) {
  if (age <= 0.0) return FALL_V0 * age;
  float u = min(FALL_K * FALL_VT * age + FALL_C, 40.0);
  return log(0.5 * (exp(u) + exp(-u)) / FALL_COSH) / FALL_K;
}

// How far back from its face a fall's surface stands at a place on it: 0 at the thick middle of a rope, 1 at
// the rock behind, and more than that round the lip. thick: how thick the lava is there (x), below 0 where the
// sheet has parted, how far into the crease between two ropes the place is (y), and how much of a lump is
// passing (z).
float fallBack(float across, float below, float total, float seconds, out vec3 thick) {
  below = clamp(below, 0.0, total);
  float speed;
  float left = fallLeft(below, seconds, speed);
  float x = across * 1.5 * c_lavaScale;
  // Tongues as wide as a plate. On them ropes, side by side, each round, with a crease between it and the
  // next: they wander from side to side as they come, and split and join. A thick tongue is smooth and a thin
  // one all ropes. And lumps and folds, carried down.
  float wide = grain(vec2(x * 1.1, left * 0.33) + 3.0).z;
  float wander = grain(vec2(x * 0.9 + 7.0, left * 1.3)).z;
  float lumps = grain(vec2(x * 2.3 + 3.0 * wander, left * 3.1) + 19.0).z;
  float rope = x * 2.6 + 1.5 * wander + 0.7 * wide;
  float ropes = abs(sin(3.14159 * rope));
  float ropy = 1.15 - 0.8 * wide;
  float body = 0.42 * wide + (0.3 * ropes + 0.12 * abs(sin(3.14159 * (rope * 2.7 + 0.9 * wide)))) * ropy + 0.2 * lumps;
  // The sheet thins as it quickens.
  thick = vec3(body - mix(-0.3, 0.55, 1.0 - FALL_V0 / speed), (1.0 - ropes) * ropy, lumps);
  // Where it plunges into the pool it piles up in a welling mound, uneven and always shifting.
  float toPool = total - below;
  if (toPool < 0.2) {
    vec3 boil = grain(vec2(across * 5.0, seconds * 0.9));
    float pile = 1.0 - smoothstep(0.0, 0.07 + 0.11 * boil.z, toPool);
    thick.x = mix(thick.x, 0.6 + 0.25 * boil.z, pile * pile * (3.0 - 2.0 * pile));
    thick.y *= 1.0 - pile;
  }
  float t = clamp(thick.x / 0.85, 0.0, 1.0);
  float inLip = max(FALL_LIP - below, 0.0) / FALL_LIP;
  return 1.0 - t * (2.0 - t) + (1.0 - sqrt(max(1.0 - inLip * inLip, 0.0))) * (FALL_LIP / FALL_DEEP);
}

// The scraps of crust on a fall. Rock can't be drawn out as the liquid under it is: over the lip each plate of
// the pool's crust breaks into scraps, and every scrap keeps its shape as it falls. It turns a little, melts
// slowly from its edges, and the scraps draw apart as they quicken. Each is followed from when it left the
// lip to where it has got to by now. Gives how far outside the nearest scrap's edge a place is (x, below 0
// inside it), a number for that scrap (y), and where on the scrap (zw); away: the way straight out from its edge.
vec4 fallScraps(float across, float below, float seconds, out vec2 away) {
  float scale = 1.5 * c_lavaScale;
  float speed;
  float left = fallLeft(max(below, 0.0), seconds, speed);
  // The pool's crust as it was at the lip then: the very pattern the pool is drawn from there, so a plate comes
  // to the lip and goes over it where it was.
  vec2 p = vec2(across * scale, (0.55 + 0.12 * left) * scale);
  vec2 q = p + kinked(p * 2.3) * 0.2 + kinked(p * 6.1 + 3.7) * 0.07;
  vec2 fromGap;
  vec2 plate = plateEdge(q, seconds * 0.1, fromGap);
  float pulse;
  float wide = gapWidth(lavaHeat(p, seconds, 0.3, pulse), plate.y, seconds);

  float room = 0.2 / max(c_lavaScale, 0.05);   // tiles from one scrap to the next along the lip
  const float every = 0.3;          // seconds from one to the next over the lip
  vec2 square = floor(vec2(across / room, left / every));
  vec4 nearest = vec4(1.0, 0.0, 0.0, 0.0);
  away = vec2(0.0, 1.0);
  for (int j = -1; j <= 1; j++) {
    for (int i = -1; i <= 1; i++) {
      vec2 cell = square + vec2(float(i), float(j));
      vec2 seed = scatter(cell + 17.0), more = scatter(cell + 61.0);
      float went = (cell.y + 0.2 + 0.6 * seed.y) * every;
      float age = seconds - went;
      float depth = fallDepth(age);
      vec2 off = vec2(across - (cell.x + 0.2 + 0.6 * seed.x) * room, below - depth);
      // Was there crust at the lip there and then? Told from the plate here: how far that is from its edge.
      float crusted = abs(plate.x + dot(fromGap, vec2(-off.x * scale, (went - left) * 0.12 * scale))) - wide;
      float melt = clamp(age / (1.0 + 3.5 * more.y), 0.0, 1.0);
      float r = room * (0.17 + 0.41 * more.x * sqrt(more.x)) * smoothstep(-0.02, 0.05, crusted) * (1.0 - 0.9 * melt * melt);
      if (r > 0.006) {
        // Its shape: six sides, broken unevenly, no two scraps alike.
        float turn = 6.2831 * more.y + (seed.x - 0.5) * 1.4 * max(age, 0.0);
        vec2 d1 = vec2(cos(turn), sin(turn));
        float lean = 0.1 + 0.65 * seed.y;
        vec2 d2 = (d1 * lean + vec2(-d1.y, d1.x)) * inversesqrt(1.0 + lean * lean);
        float len3 = max(length(d1 - d2), 0.01);
        vec2 d3 = (d1 - d2) / len3;
        float r2 = r * (0.6 + 0.4 * more.x);
        vec3 on = vec3(dot(off, d1), dot(off, d2), dot(off, d3));
        vec3 past = abs(on) - vec3(r, r2, 0.72 * (r + r2) / len3);
        float d = max(max(past.x, past.y), past.z);
        vec2 side = past.x >= past.y && past.x >= past.z ? d1 * sign(on.x) : past.y >= past.z ? d2 * sign(on.y) : d3 * sign(on.z);
        d += (grain(on.xy / r * 1.7 + more * 31.0).z - 0.5) * 0.4 * r;
        if (d < nearest.x) { nearest = vec4(d, more.x, on.xy); away = side; }
      }
    }
  }
  return nearest;
}

// A fall of lava. at: where along the lip and how far under it; total: how far it falls. view: the way to the
// eye, as the face sees it (across it, down it, and out from it).
vec3 lavaFall(vec2 at, float total, vec3 view, float seconds, vec3 lightHere) {
  float scale = 1.5 * c_lavaScale;
  at.y = max(at.y, 0.0);
  float fine = max(length(dFdx(at)), length(dFdy(at)));
  float sharp = 1.0 - smoothstep(0.02, 0.07, fine);   // how much of the fine detail can still be told this far off
  float soft = fine * 0.8 + 0.002;

  // Follow the line of sight in from the face until it meets the fall's shape (see fallBack).
  float deep = FALL_DEEP * c_lavaDepth;
  vec2 slide = -view.xy / max(view.z, 0.25);
  slide *= min(1.0, 2.5 / max(length(slide), 0.001));
  vec3 thick;
  float back = fallBack(at.x, at.y, total, seconds, thick);
  float sunk = 0.0;
  if (deep > 0.0 && dot(slide, slide) > 0.0001) {
    const float reach = 1.0 + FALL_LIP / FALL_DEEP;   // the most it ever stands back
    float before = 0.0, backBefore = back;
    sunk = reach;
    for (int i = 1; i <= 9; i++) {
      float d = reach * float(i) / 9.0;
      float b = fallBack(at.x + slide.x * d * deep, at.y + slide.y * d * deep, total, seconds, thick);
      if (d >= b) {
        // Between the last step and this one: where the two cross, taken as straight between.
        float over = backBefore - before, gone = d - b;
        sunk = mix(before, d, over / max(over + gone, 0.0001));
        break;
      }
      before = d;
      backBefore = b;
    }
  }
  vec2 met = at + slide * sunk * deep;
  met.y = clamp(met.y, 0.0, total);
  back = fallBack(met.x, met.y, total, seconds, thick);
  // Which way the surface faces there, as the face sees it, from how its shape changes a little way on each way.
  const float step_ = 0.012;
  vec3 thickAcross, thickDown;
  vec2 slope = vec2(fallBack(met.x + step_, met.y, total, seconds, thickAcross) - back,
                    fallBack(met.x, met.y + step_, total, seconds, thickDown) - back) / step_ * FALL_DEEP * c_lavaRelief;
  vec3 facing = normalize(vec3(clamp(slope, -4.0, 4.0), 1.0));
  float towards = max(dot(facing, view), 0.0);
  // The room's light on it, greyed, and never more than a lit wall has: right over the pool the lava's own
  // light is far stronger than that, and a shine that strong on the skin showed as a pale pink patch.
  vec3 lit = min(mix(lightHere, vec3(dot(lightHere, vec3(0.3333))), 0.55), vec3(1.0));
  // What lights the room comes from above: up the face, and out from it.
  vec3 sun = normalize(vec3(0.15, -0.8, 0.58));
  float under = total - met.y;

  float speed;
  float left = fallLeft(met.y, seconds, speed);
  float fallen = seconds - left;
  float x = met.x * scale;
  float t = clamp(thick.x / 0.85, 0.0, 1.0);
  float out_ = t * (2.0 - t);   // how far the surface stands out here: 1 on top of a rope

  // The liquid: yellow along the top of a rope, where it is thick, orange down its sides and red in the creases
  // between ropes, cooling a little as it falls. It gives its own light, but a skin is always forming on it,
  // and seen edge on there is more skin in the way: so a rope is bright along its middle and duller down its
  // sides, which is what shows it is round.
  float hot = 0.44 + 0.3 * out_ * out_ - 0.05 * smoothstep(0.0, 1.5, fallen) + 0.08 * (thick.z - 0.5);
  float glance = 1.0 - towards;
  hot -= 0.25 * glance * glance * c_lavaRelief * smoothstep(0.0, FALL_LIP, met.y);
  // In the air the skin thickens: dark red, first in the creases, then in rafts on the ropes themselves. The
  // fall goes on drawing it out, so a raft tears across, again and again, and the liquid shows hot in the
  // tears.
  // The middle of a rope runs ahead of its sides, so the skin on it wrinkles and tears in bows, not straight
  // across: fold is the same along one such bow.
  vec3 streak = grain(vec2(x * 4.6, left * 0.55) + 31.0);
  float fold = left * 6.0 + 1.5 * (1.0 - thick.y) + 0.8 * thick.z;
  float bands = grain(vec2(x * 2.1 + 2.0 * streak.z, fold) + 47.0).z;
  float creased = smoothstep(0.5, 0.85, thick.y) * smoothstep(0.0, 0.45, fallen);
  float rafts = smoothstep(0.1, 0.9, fallen) * smoothstep(0.5, 0.6, 0.62 * streak.z + 0.3 * (1.0 - out_) + 0.22 * (thick.z - 0.5) + 0.14)
              * mix(0.6, smoothstep(0.38, 0.5, bands), sharp);
  // Further down a tall fall the skin has set into a crust again, and it goes on breaking: plates about as long
  // again as they are wide, dark, each riding down at the speed of the lava under it, with the liquid hot in the
  // gaps between them and melting their edges. Along the thick of a rope, where it runs hottest, few hold.
  float set_ = smoothstep(0.55, 1.5, fallen);
  float skinned = max(creased * 0.85, rafts) * (1.0 - 0.8 * set_);
  hot = mix(hot, 0.31 + 0.08 * streak.z - 0.08 * glance + 0.035 * sin(6.2832 * fold * 2.3) * sharp, skinned);
  float crust = 0.0;
  if (set_ > 0.0) {
    vec2 q = vec2(x * 3.1, left * FALL_VT * scale * 1.9 + 0.2 * (1.0 - thick.y));
    q += (grain(q * 0.6 + 5.0).z - 0.5) * vec2(1.3, 0.9) + kinked(q * 1.9 + 11.0) * 0.34 + kinked(q * 5.3 + 3.0) * 0.12 * sharp;
    vec2 gap;
    vec2 plate = plateEdge(q, 0.0, gap);
    // Some plates have gone under, and the gaps stand wider where the rope is thick and hot.
    float open = 0.07 + 0.16 * out_ * thick.z + 0.5 * smoothstep(0.6, 0.85, plate.y + 0.3 * (out_ - 0.5));
    float inPlate = plate.x - open;
    crust = smoothstep(-0.02 - fine * 2.0, 0.03 + fine * 2.0, inPlate) * set_;
    vec3 rough = grain(q * 4.7 + plate.y * 19.0);
    hot += set_ * (0.07 + 0.12 * (1.0 - smoothstep(0.0, 0.3, abs(inPlate))));
    hot = mix(hot, 0.1 + 0.08 * plate.y + 0.07 * rough.z * sharp + 0.3 * exp(-max(inPlate, 0.0) / 0.07), crust);
    // A plate stands up from the liquid, and its edge and its roughness catch the light.
    facing = normalize(facing + vec3(-gap * 0.9 * exp(-max(inPlate, 0.0) / 0.09) + rough.xy * 0.16 * sharp, 0.0) * crust * c_lavaRelief);
  }
  // Hottest over the lip, where the crust tears open, and where it plunges into the pool.
  hot += 0.2 * exp(-met.y * 11.0) + 0.1 * exp(-under * 7.0);
  vec3 colour = heatColour(hot);
  colour += vec3(0.092, 0.094, 0.104) * lit * (0.5 + 1.3 * max(dot(facing, sun), 0.0)) * crust;
  // The skin is glossy, and what it mirrors is mostly the lava round it: a warm shine, where the liquid
  // doesn't outshine it.
  float sheen = pow(max(dot(facing, normalize(sun + view)), 0.0), 26.0);
  colour += vec3(0.9, 0.5, 0.2) * (0.4 + 0.6 * dot(lit, vec3(0.3333))) * sheen * 0.3 * skinned * c_lavaRelief;

  // Where the sheet has parted, the rock behind: dark, rough, lit by the lava running down either side of it,
  // with dribbles left on it that still glow.
  float parted = 1.0 - smoothstep(0.0, 0.05, thick.x);
  if (parted > 0.0) {
    vec3 rough = grain(met * 13.0 + 7.0), finer = grain(met * 37.0);
    float beside = smoothstep(-0.3, 0.0, thick.x);
    float dribble = 1.0 - smoothstep(0.0, 0.1, abs(grain(vec2(met.x * 11.0, met.y * 1.3 - seconds * 0.05)).z - 0.5));
    vec3 stone = vec3(0.092, 0.094, 0.104) * (0.5 + 0.7 * rough.z + 0.3 * finer.z * sharp);
    vec3 behind = stone * lit * (0.35 + 0.5 * max(dot(normalize(vec3(rough.xy * 0.5, 1.0)), sun), 0.0))
                + stone * vec3(7.0, 3.0, 0.6) * (0.25 + 1.1 * beside * beside)
                + heatColour(0.16 + 0.2 * beside * beside + 0.34 * dribble * rough.z + 0.08 * exp(-under * 7.0));
    colour = mix(colour, behind, parted);
  }

  // The scraps of crust ride on the liquid and stand a little proud of it: the line of sight meets a scrap's
  // top before it gets down to the liquid, or its side, past the edge of its top.
  float proud = min(0.035 * c_lavaDepth, sunk * deep);
  vec2 ride = at + slide * (sunk * deep - proud);
  ride.y = max(ride.y, 0.0);
  vec2 away;
  vec4 scrap = fallScraps(ride.x, ride.y, seconds, away);
  // No scraps on bare rock: there they would only be more rock.
  float carried = 1.0 - parted;
  float onTop = (1.0 - smoothstep(-soft, soft, scrap.x)) * carried;
  float atFoot = scrap.x + dot(away, slide * proud);   // how far outside its edge the line of sight is, down at the liquid
  float onSide = (scrap.x > 0.0 && atFoot < 0.0 ? 1.0 : 0.0) * carried;
  // The liquid wells up hot against a scrap.
  colour += heatColour(0.55) * 0.5 * exp(-max(atFoot, 0.0) / 0.02) * carried;
  if (onTop > 0.0 || onSide > 0.0) {
    float inEdge = max(-scrap.x, 0.0);
    vec3 rough = grain(scrap.zw * 31.0 + scrap.y * 23.0);
    vec3 stone = vec3(0.092, 0.094, 0.104) * (0.55 + 0.9 * rough.z) * (0.75 + 0.5 * scrap.y);
    // Its top: rough, bevelled at its edge, lit from above, and round its edge by the liquid, where it melts.
    vec3 top = normalize(vec3(away * 1.2 * exp(-inEdge / 0.012) + rough.xy * 0.25 * c_lavaRelief, 1.0));
    vec3 rock = stone * lit * (0.35 + 1.1 * max(dot(top, sun), 0.0))
              + lit * pow(max(dot(top, normalize(sun + view)), 0.0), 30.0) * 0.12 * c_lavaRelief
              + stone * vec3(7.0, 3.0, 0.6) * exp(-inEdge / 0.03)
              + heatColour(0.08 + 0.06 * scrap.y + 0.4 * exp(-inEdge / 0.012) + 0.1 * exp(-under * 7.0));
    // Its side: rock too hot to be dark, hotter the nearer the liquid.
    float down = clamp(scrap.x / max(scrap.x - atFoot, 0.0001), 0.0, 1.0);
    vec3 side = stone * vec3(5.0, 2.0, 0.4) * (0.4 + 0.6 * down) + heatColour(0.3 + 0.36 * down * down);
    colour = mix(mix(colour, side, onSide), rock, onTop);
  }
  return colour;
}

// ---- A waterfall's shape ----
// A fall of water is drawn on a flat face, and must not look it. So it is given a shape, as the lava fall is:
// every point of it stands some way back from the face, the line of sight is followed in from the face until
// it meets that shape, and what it meets is shaded by which way it faces. The water comes over the lip as one
// smooth, glassy sheet, more of it in some places along the lip than in others. It falls free, so it quickens
// fast, and as much water spread over more of the fall is thinner: the sheet parts into strands that stand
// out, with the dark wet rock showing between them, and whitens with the air it takes in. It comes over in
// surges, which are drawn out longer the further they have fallen. All of it is drawn from when each part came
// over the lip, so each part moves at exactly its speed.
const float WFALL_V0 = 1.0;      // tiles a second over the lip, by fallClock
const float WFALL_G = 6.0;       // and how fast it quickens
const float WFALL_DEEP = 0.13;   // how far the thickest strand stands out from the rock behind, in tiles

// Where on a fall's face the point being drawn is: how far along the face and how far under its lip (at), and
// how far the fall drops in all (total), and what the code half says of it with its kind (marks: 1 and 2 for
// each end that is free, 4 if it can be a sheet of its own). The answer is the way to the eye as the face sees
// it: across it, down it, and out from it. The code half says which fall this is. Without it, the fall is taken to start at the
// tile line above, which way its face looks is told from how the place changes across the screen (a face keeps
// to one x or to one z), and the eye is taken to look straight at it.
vec3 onFall(out vec2 at, out float total, out float marks) {
  float below = fract(-v_position.y);
  total = 1.0;
  marks = 0.0;
  bool faceX = abs(dFdx(v_position.x)) + abs(dFdy(v_position.x)) < abs(dFdx(v_position.z)) + abs(dFdy(v_position.z));
  bool known = false;
  for (int i = 0; i < 8; i++) {
    if (float(i) < u_FallCount && !known) {
      vec4 face = u_FallFace[i];
      bool alongX = face.z > 0.5;
      float off = alongX ? abs(v_position.x - face.x) : abs(v_position.z - face.y);
      float aside = alongX ? abs(v_position.z - face.y) : abs(v_position.x - face.x);
      if (off < 0.3 && aside < 0.6 && v_position.y < face.w + 0.5 && v_position.y > u_FallAt[i].y - 0.5) {
        below = max(face.w - v_position.y, 0.0);
        total = max(face.w - u_FallAt[i].y, 0.1);
        faceX = alongX;
        marks = floor(fract(u_FallAt[i].w) * 20.0 + 0.5);
        known = true;
      }
    }
  }
  if (!known && u_FallFarCount > 0.0) {
    for (int i = 0; i < 24; i++) {
      if (float(i) < u_FallFarCount && !known) {
        vec4 far = u_FallFar[i];
        bool alongX = abs(fract(far.x) - 0.5) > 0.25;
        float off = alongX ? abs(v_position.x - far.x) : abs(v_position.z - far.y);
        float aside = alongX ? abs(v_position.z - far.y) : abs(v_position.x - far.x);
        if (off < 0.3 && aside < 0.6 && v_position.y < far.z + 0.5 && v_position.y > far.w - 0.5) {
          below = max(far.z - v_position.y, 0.0);
          total = max(far.z - far.w, 0.1);
          faceX = alongX;
          known = true;
        }
      }
    }
  }
  at = vec2(faceX ? v_position.z : v_position.x, below);
  vec3 toEye = normalize(u_eyeAt - v_position.xyz);
  return u_eyeGiven < 0.5 ? vec3(0.0, 0.0, 1.0)
       : faceX ? vec3(toEye.z, -toEye.y, abs(toEye.x)) : vec3(toEye.x, -toEye.y, abs(toEye.z));
}

// How far back from the front of the fall its surface stands at a place on its face: 0 at the thickest of a
// strand, 1 at the rock behind, where there is no water to speak of. what: how far it stands out (x), how
// white it is with air (y), and its fine grain (z). whole: with the fine grain, which is too slight to hide
// anything, so the steps along the line of sight leave it out.
float waterBack(float across, float below, float seconds, bool whole, out vec3 what) {
  below = max(below, 0.0);
  float speed = sqrt(WFALL_V0 * WFALL_V0 + 2.0 * WFALL_G * below);
  float left = seconds - (speed - WFALL_V0) / WFALL_G;   // when this water came over the lip
  float thin = WFALL_V0 / speed;
  // Where the lip lets more over and where less: the same places all the time.
  float notch = grainOnly(vec2(across * 4.3, 7.7));
  // And the surges it comes over in, wide ones and narrow.
  float big = grainOnly(vec2(across * 2.6 + 11.0, left * 1.5));
  float mid = grainOnly(vec2(across * 9.0 + 3.1, left * 3.2));
  float water = (0.45 + 0.5 * notch) * (0.55 + 0.9 * big) * (0.6 + 0.8 * mid);
  float grainy = 0.5;
  if (whole) {
    // Narrow strands within those, each a thin ridge, and the grain of the water itself.
    float strands = grainOnly(vec2(across * 23.0 + 5.0, left * 2.4));
    strands = 1.0 - abs(2.0 * strands - 1.0);
    grainy = grainOnly(vec2(across * 47.0, left * 9.0));
    // White gouts rushing down among them: what the eye follows, so it is by these that the fall looks fast.
    float gout = grainOnly(vec2(across * 12.0 + 21.0, left * 6.5));
    grainy = 0.4 * grainy + 0.6 * gout * gout * (3.0 - 2.0 * gout);
    water *= (0.6 + 0.7 * strands * strands) * (0.85 + 0.3 * grainy);
  }
  // Thinned by its speed, less than this is no more than a wet film on the rock.
  float none = 0.45 * (1.0 - thin) - 0.2;
  float out_ = clamp((water - none) / 0.75, 0.0, 1.0);
  out_ *= 2.0 - out_;
  what = vec3(out_, clamp(smoothstep(0.0, 0.18, below) * smoothstep(0.0, 0.35, out_) + 0.4 * (1.0 - thin), 0.0, 1.0), grainy);
  return 1.0 - out_;
}

// A fall of water. at: how far along its face, and how far under the lip. total: how far it drops in all.
// view: the way to the eye as the face sees it (across, down, out). foot: 1 where it strikes the pool.
vec3 waterFall(vec2 at, float total, vec3 view, float seconds, vec3 light, float foot) {
  at.y = max(at.y, 0.0);
  float fine = max(length(dFdx(at)), length(dFdy(at)));
  float sharp = 1.0 - smoothstep(0.02, 0.07, fine);   // how much of the fine detail can still be told this far off

  // Follow the line of sight in from the face until it meets the fall's shape.
  float deep = WFALL_DEEP * c_fallDepth;
  vec2 slide = -view.xy / max(view.z, 0.25);
  slide *= min(1.0, 2.5 / max(length(slide), 0.001));
  vec3 what;
  float back = waterBack(at.x, at.y, seconds, false, what);
  float sunk = 0.0;
  if (dot(slide, slide) > 0.0001) {
    float before = 0.0, backBefore = back;
    sunk = 1.0;
    for (int i = 1; i <= 8; i++) {
      float d = float(i) / 8.0;
      float b = waterBack(at.x + slide.x * d * deep, at.y + slide.y * d * deep, seconds, false, what);
      if (d >= b) {
        // Between the last step and this one: where the two cross, taken as straight between.
        float over = backBefore - before, gone = d - b;
        sunk = mix(before, d, over / max(over + gone, 0.0001));
        break;
      }
      before = d;
      backBefore = b;
    }
  }
  vec2 met = at + slide * sunk * deep;
  met.y = clamp(met.y, 0.0, total);
  back = waterBack(met.x, met.y, seconds, true, what);
  // Which way the surface faces there, from how its shape changes a little way on each way (further down
  // than across: it is drawn out downwards).
  vec3 spare;
  vec2 slope = vec2((waterBack(met.x + 0.012, met.y, seconds, true, spare) - back) / 0.012,
                    (waterBack(met.x, met.y + 0.04, seconds, true, spare) - back) / 0.04) * WFALL_DEEP * (0.35 + 0.65 * sharp);
  vec3 facing = normalize(vec3(clamp(slope * 2.2, -4.0, 4.0), 1.0));
  // It rounds over the lip.
  facing = normalize(facing + vec3(0.0, -1.0, 0.0) * exp(-met.y / 0.022));
  float towards = max(dot(facing, view), 0.0);
  // What lights the room comes from above: up the face, and out from it.
  vec3 sun = normalize(vec3(0.15, -0.8, 0.58));
  float lightOn = max(dot(facing, sun), 0.0);
  float shine = max(dot(facing, normalize(sun + view)), 0.0);
  shine *= shine; shine *= shine; shine *= shine; shine *= shine; shine *= shine;
  float glance = 1.0 - towards;
  glance *= glance * glance;

  // White water scatters what light there is, so it shows pale even where the place is dim.
  float amount = dot(light, vec3(0.3333));
  vec3 lit = mix(vec3(max(amount * 1.6, 0.18)), light * 1.6, 0.35);
  float stands = what.x, airy = what.y;
  // Where it is full of air it is white, brighter where it faces the light and where it stands out. Where
  // it is not, it is glass: dark, with the room's light glancing off it.
  vec3 white = vec3(0.85, 0.9, 0.95) * lit * (0.6 + 0.4 * lightOn) * (0.68 + 0.32 * stands) * (0.5 + what.z) + lit * shine * 0.3;
  vec3 glass = vec3(0.09, 0.16, 0.19) * lit * (0.5 + 0.5 * stands) + lit * (0.45 * glance + 1.3 * shine);
  vec3 rock = vec3(0.09, 0.115, 0.13) * lit * (0.6 + 0.8 * what.z) + lit * (0.12 * glance + 0.2 * shine);
  vec3 colour = mix(rock, mix(glass, white, airy), smoothstep(0.0, 0.12, stands));
  // Glints running down it.
  float glint = what.z * what.z;
  colour += lit * glint * glint * what.z * 0.7 * airy * sharp;
  // Whitest at its foot, where it strikes the pool and is all air.
  return mix(colour, vec3(0.85, 0.9, 0.95) * lit, foot * 0.6);
}

// The rock a waterfall has left. With the code half the water is a sheet of its own that falls clear of the
// rock (FallSheets, hd-fall.frag), and this face behind it is what it fell clear of: dark wet stone, rough and
// in courses, with a little water still running down it where the fall is thickest, and the room's light
// glancing off the wet. It shows between the strands of the sheet and past its ends.
vec3 fallRock(vec2 at, vec3 view, float seconds, vec3 light) {
  float lump = grainOnly(vec2(at.x * 3.1, at.y * 5.3 + 2.0));
  float rough = grainOnly(vec2(at.x * 17.0 + 4.0, at.y * 23.0));
  float course = grainOnly(vec2(at.x * 1.7 + 9.0, at.y * 11.0));
  vec3 what;
  waterBack(at.x, at.y, seconds, true, what);
  float runs = smoothstep(0.82, 1.0, what.x) * what.y;
  float glance = 1.0 - clamp(view.z, 0.0, 1.0);
  glance *= glance * glance;
  vec3 lit = light * 1.3 + 0.02;
  vec3 rock = vec3(0.075, 0.09, 0.1) * (0.4 + 0.65 * lump + 0.55 * rough * course) * lit;
  rock += lit * (0.1 * glance + 0.05 * rough * rough);
  return mix(rock, vec3(0.5, 0.56, 0.6) * lit, runs * 0.45);
}

// A waterfall as the pool's mirror shows it: the same water at the same places, without the working out of
// which way it faces. end: how far the place is from the nearest end of the fall that is free. sheet: it is a
// sheet of its own. The last number is how much of the fall is there.
vec4 fallLook(float across, float below, float seconds, vec3 light, float foot, float end, bool sheet) {
  vec3 what;
  waterBack(across, below, seconds, true, what);
  float amount = dot(light, vec3(0.3333));
  vec3 lit = mix(vec3(max(amount * 1.6, 0.18)), light * 1.6, 0.35);
  vec3 white = vec3(0.85, 0.9, 0.95) * lit * 0.8 * (0.68 + 0.32 * what.x) * (0.5 + what.z);
  vec3 glass = vec3(0.09, 0.16, 0.19) * lit * (0.5 + 0.5 * what.x) + lit * 0.12;
  vec3 rock = vec3(0.075, 0.09, 0.1) * lit * (0.6 + 0.8 * what.z);
  // A sheet parts into strands as it quickens, and its free end draws in (as hd-fall.frag has it).
  float thin = WFALL_V0 / sqrt(WFALL_V0 * WFALL_V0 + 2.0 * WFALL_G * max(below, 0.0));
  float cut = sheet ? 0.55 * (1.0 - thin) : 0.0;
  float stands = clamp((what.x - cut) / (1.0 - cut), 0.0, 1.0);
  vec3 colour = mix(rock, mix(glass, white, what.y), smoothstep(0.0, 0.12, stands));
  colour = mix(colour, vec3(0.85, 0.9, 0.95) * lit, foot * 0.6);
  float there = sheet ? smoothstep(0.0, 0.16, end - (0.012 + 0.1 * (1.0 - thin))) : smoothstep(0.0, 0.08, end);
  return vec4(colour, there);
}

// ---- Where a fall lands ----
// A fall lands along a line, the foot of its face, and what it does to the pool is set out from that line (the
// code half says where each fall's face is). Water does three things there, as at the foot of any weir. Right
// at the foot lies a pile of white water, full of air. A little way out the air comes back up: the boil line,
// where domes of clear water well up one after another, push the foam aside into a ring, spread and fade. Past
// that the water runs away from the fall, slowing as it goes, and carries the foam with it: a raft of bubbles
// that opens into a net, then breaks into scraps and is gone. Wave after wave runs out ahead of it.

// Where a place in a pool lies by a fall: how far out from the foot of its face (x), a measure along the foot
// and on round its ends (y), and the way that leads straight out from it (zw). The ends of the foot are
// rounded, so what a fall does spreads round its corners.
vec4 footOf(vec2 place, vec4 fall, vec4 face) {
  vec2 out_ = fall.xz - face.xy;
  out_ /= max(length(out_), 0.0001);
  vec2 side = vec2(-out_.y, out_.x);
  vec2 rel = place - face.xy;
  float along = dot(rel, side), off = dot(rel, out_);
  // (Behind the face is the far side of the tile it falls from: another fall's water, or none.)
  if (off < -0.02) return vec4(99.0, 0.0, out_);
  off = max(off, 0.0);
  float past = max(abs(along) - 0.5, 0.0);
  float far = length(vec2(past, off));
  vec2 lead = past > 0.0 ? vec2(sign(along) * past, off) / max(far, 0.0001) : vec2(0.0, 1.0);
  float round_ = past > 0.0 ? sign(along) * (0.5 + atan(past, max(off, 0.0001)) * 0.45) : along;
  return vec4(far, round_, side * lead.x + out_ * lead.y);
}

// Foam is a raft of bubbles. This is how far a place is from the middle of the nearest of them, in a scattered
// grid of them.
float bubbleFrom(vec2 at) {
  vec2 square = floor(at), f = at - square;
  float nearest = 8.0;
  for (int k = -1; k <= 1; k++) {
    for (int j = -1; j <= 1; j++) {
      vec2 cell = vec2(float(j), float(k));
      vec2 to = cell + 0.1 + 0.8 * scatter(square + cell) - f;
      nearest = min(nearest, dot(to, to));
    }
  }
  return sqrt(nearest);
}

// How much of a place foam covers, where there is so much of it (amount, 0 to 1), and how bright it is there
// (lump). Plenty is a white sheet. Less, and each bubble opens into a round hole, big ones with small ones
// between, and leaves a lace of the foam between them; less still, and only scraps are left where three
// bubbles met.
float froth(vec2 at, float amount, out float lump) {
  float big = bubbleFrom(at), small = bubbleFrom(at * 2.9 + 5.3);
  float hole = 0.98 * (1.0 - amount) - 0.1;
  float cover = smoothstep(hole - 0.12, hole + 0.04, big) * (0.5 + 0.5 * smoothstep(hole - 0.14, hole + 0.08, small * 1.15));
  lump = 0.4 + 0.6 * smoothstep(0.1, 0.6, small) * (0.7 + 0.3 * smoothstep(hole, hole + 0.3, big));
  return cover * smoothstep(0.0, 0.08, amount);
}
// What falls of water do to the pool at a place: how much of it is white (the answer), how bright that white is
// there, from 0 to 1 (lump.x), how pale the water itself is with the air beaten into it (lump.y), and the waves
// running out from the falls: their slope across and along the level, and their height (wave). much: c_churn.
// fine: how much of the level one pixel covers.
float waterLanding(vec3 pos, float much, float fine, out vec2 lump, out vec3 wave) {
  lump = vec2(0.5, 0.0);
  wave = vec3(0.0);
  float seconds = u_time / 62.0;
  // Each fall near by sends its waves; the foam is worked out once, for the fall that puts most of it here.
  float most = 0.0, pileOf = 0.0, dOf = 0.0, roundOf = 0.0, forceOf = 1.0, idOf = 0.0;
  for (int i = 0; i < 8; i++) {
    if (float(i) < u_FallCount && u_FallAt[i].w < 1.5 && abs(pos.y - u_FallAt[i].y) < 0.3) {
      vec4 foot = footOf(pos.xz, u_FallAt[i], u_FallFace[i]);
      float d = foot.x, round_ = foot.y;
      // A taller fall strikes harder: more foam, further out.
      float force = clamp(u_FallFace[i].w - u_FallAt[i].y, 0.4, 1.6) * min(much, 1.5);
      float reach = 1.45 * force;
      if (d > reach * 1.3) continue;
      float id = float(i) * 7.3;
      // It carries its foam further in some places than in others, and those places shift.
      reach *= 0.75 + 0.5 * (snoise(vec2(round_ * 1.6 + id, seconds * 0.12 - 4.0)) * 0.5 + 0.5);
      // The pile at the foot: its edge bulges and draws back. Past it there is less and less.
      float edge = (0.2 + 0.22 * (snoise(vec2(round_ * 2.6 + id, seconds * 0.7)) * 0.5 + 0.5)) * force;
      float pile = 1.0 - smoothstep(edge * 0.5, edge * 1.25, d);
      float left = 1.0 - smoothstep(0.0, reach, d);
      float amount = max(pile, 0.85 * left * sqrt(left));
      if (amount > most) { most = amount; pileOf = pile; dOf = d; roundOf = round_; forceOf = force; idOf = id; }

      // Waves running out, two trains of them, dying away with distance.
      float strong = force * smoothstep(0.02, 0.3, d) * exp(-d * 1.2);
      float a = d * 24.0 - seconds * 11.0 + id, b = d * 39.0 - seconds * 15.0 - id;
      wave.z += strong * (0.6 * sin(a) + 0.4 * sin(b));
      wave.xy += foot.zw * strong * (0.6 * cos(a) + 0.65 * cos(b));
    }
  }
  if (most <= 0.0) return 0.0;
  float amount = most;

  // The boil line: domes of clear water well up, each somewhere new, push the foam aside, spread and fade.
  float ring = 0.0;
  if (dOf < 0.95 * forceOf) {
    // (One to a square of a grid along the foot, small enough to stay inside its square.)
    vec2 on = vec2(roundOf, dOf);
    vec2 cell = floor(on / 0.3);
    vec2 seed = scatter(cell + idOf + 17.0);
    float turn = seconds / (1.1 + 1.3 * seed.x) + seed.y * 7.0;
    float count = floor(turn), life = turn - count;
    vec2 spot = (cell + 0.36 + 0.28 * scatter(cell + count * 3.17 + idOf)) * 0.3;
    float line = spot.y / max(forceOf, 0.01);
    float here = smoothstep(0.1, 0.25, line) * (1.0 - smoothstep(0.5, 0.75, line));
    if (here > 0.0) {
      float r = length(on - spot);
      float size = (0.02 + 0.085 * sqrt(life)) * (0.7 + 0.3 * seed.x);
      float fade = (1.0 - life) * smoothstep(0.0, 0.1, life) * here;
      float rim = (r - size) / 0.018;
      amount *= 1.0 - 0.85 * fade * (1.0 - smoothstep(size * 0.6, size, r));
      ring = fade * exp(-rim * rim);
    }
  }
  // The foam, carried out from the fall, slower the further it has gone, and drawn out along its way.
  float white = 0.0, bright = 0.5;
  if (amount > 0.0) {
    // (Too far off to tell the bubbles apart, as much white spread evenly, and nothing worked out.)
    float far = smoothstep(0.03, 0.09, fine);
    if (far < 1.0) {
      float run = dOf * (1.0 + 0.2 * dOf) - seconds * 0.4;
      vec2 at = vec2(roundOf * 7.5 + idOf, run * 4.4);
      at += 0.4 * vec2(snoise(at * 0.3 + 3.0), snoise(at * 0.3 - 7.0));
      white = froth(at, amount, bright);
    }
    white = mix(white, amount * amount, far);
  }
  white = max(white, ring * 0.9);
  lump = vec2(mix(bright, 0.75 + 0.25 * bright, max(pileOf, ring)), 0.55 * amount * amount);
  return white;
}
// Where a fall of lava lands in a pool. Lava is thick, so it neither splashes nor foams: the sheet that comes
// down folds as it lands, back and forth, and each fold is carried out across the pool as a rope lying along
// the foot, bowed where the middle runs ahead of the ends. The ropes crowd together as the lava slows, and
// cool as they go: white-hot at the foot, then yellow, then a skin darkening on the back of every rope with
// the glow left in the thin seams between them, until the crust takes over. Just out from the foot the
// lava the fall drives under wells back up in a bright swell, and it all brightens and dims as the fall
// comes down in surges. rgb: its colour; a: how much of it shows over the crust. stirred: how much the
// landing breaks up the crust round it, for a tile or so. fine: how much of the level one pixel covers.
vec4 lavaLanding(vec3 pos, float seconds, float fine, out float stirred) {
  stirred = 0.0;
  vec4 best = vec4(0.0);
  float sharp = 1.0 - smoothstep(0.03, 0.1, fine);
  for (int i = 0; i < 8; i++) {
    if (float(i) < u_FallCount && u_FallAt[i].w > 1.5 && abs(pos.y - u_FallAt[i].y) < 0.3) {
      vec4 foot = footOf(pos.xz, u_FallAt[i], u_FallFace[i]);
      float d = foot.x, round_ = foot.y;
      // A taller fall drives in harder.
      float force = clamp(u_FallFace[i].w - u_FallAt[i].y, 0.5, 1.4);
      float reach = 0.95 * force;
      if (d > reach * 1.7) continue;
      float id = float(i) * 7.3;
      stirred = max(stirred, 1.0 - smoothstep(0.0, reach * 1.7, d));
      float ragged = snoise(vec2(round_ * 2.3 + id, seconds * 0.08)) * 0.5 + 0.5;
      float shown = 1.0 - smoothstep(0.5 * reach, (0.8 + 0.4 * ragged) * reach, d);
      if (shown <= 0.0) continue;

      // How far the lava here has come from the foot, as the folds count it: it slows as it spreads, so they
      // crowd together, and the middle runs ahead of the ends, so they bow.
      float gone = d * (1.0 + 0.8 * d) + 0.3 * round_ * round_;
      gone += (grain(vec2(round_ * 3.0 + id, gone * 2.0 - seconds * 0.2)).z - 0.5) * 0.22;
      float phase = (gone - seconds * 0.1) * 5.0;
      float which = floor(phase), fold = phase - which;
      // Each fold is a rope: a broad rounded back, and a thin seam where it lies against the next. Some are
      // thick, some slight, and each changes along its length.
      float back = smoothstep(0.06, 0.45, sin(3.14159 * fold));
      float thick = 0.4 + 0.6 * grain(vec2(round_ * 2.6 + which * 7.1 + id, which * 3.3)).z;
      float cool = smoothstep(0.0, reach, d);
      float heat = 1.06 - 0.34 * cool;
      heat -= back * thick * (0.05 + 0.6 * cool) * sharp;
      // (Lit a little from one side, so the ropes stand up.)
      heat += 0.06 * cos(3.14159 * fold) * back * thick * cool * sharp;
      // The swell, and the surges.
      float out_ = (d - 0.14 * force) / (0.08 * force);
      heat += 0.1 * exp(-out_ * out_) + 0.045 * sin(seconds * 1.7 + round_ * 4.0 + id) * (1.0 - cool);
      if (shown > best.a) best = vec4(heatColour(heat), shown);
    }
  }
  return best;
}
void main() {
  // The game draws falls (the face below a raised pool, where it spills down) in a pass of their own,
  // flowing. A fall stands upright, so its place is taken across it and down it.
  bool falling = u_waterSpeed > 0.0 && !onlyAStep();
  float speed = falling ? u_waterSpeed : 0.0;
  vec2 place = falling ? vec2(v_position.x + v_position.z, -v_position.y) : v_position.xz;
  float flow = u_time * speed;

  // Where a fall lands, the pool under it churns.
  float churn = 0.0;
  if (!falling && c_churn > 0.0) {
    for (int i = 0; i < 8; i++) {
      if (float(i) < u_FallCount) {
        vec3 off = v_position.xyz - u_FallAt[i].xyz;
        churn += exp(-dot(off.xz, off.xz) * 2.2) * (1.0 - smoothstep(0.25, 0.5, abs(off.y)));
      }
    }
    churn = min(churn, 1.0) * c_churn;
  }
  // And it foams, and waves run out from the foot of the fall (see "Where a fall lands", above).
  float foam = 0.0;
  vec2 foamLump = vec2(0.5, 0.0);
  vec3 landWave = vec3(0.0);
  if (!falling && c_churn > 0.0 && u_FallCount > 0.0) {
    foam = waterLanding(v_position.xyz, c_churn, length(dFdx(v_position.xz)) + length(dFdy(v_position.xz)), foamLump, landWave);
    landWave *= c_churn;
  }

  // Rings spreading from where things went into or moved through the water: a few crests that run
  // outward, widen and die away. Their height bends the picture and their slope tilts the reflections.
  float rings = 0.0;
  vec2 ringSlope = vec2(0.0);
  if (!falling && c_rings > 0.0) {
    for (int i = 0; i < 16; i++) {
      if (float(i) < u_RippleCount) {
        vec3 off = v_position.xyz - u_RippleAt[i].xyz;
        float age = u_rippleClock - u_RippleAt[i].w;
        if (abs(off.y) < 0.3 && age > 0.0 && age < 3.0) {
          float d = length(off.xz);
          float front = 0.05 + age * 0.5;           // the leading crest, half a tile a second
          float behind = front - d;                 // how far inside the leading crest this is
          float train = smoothstep(-0.04, 0.0, behind) * (1.0 - smoothstep(0.12, 0.3, behind));
          float strength = u_RippleSize[i] * (1.0 - age / 3.0) * (1.0 - age / 3.0) / (1.0 + d * 1.5);
          float phase = behind * 40.0;
          rings += sin(phase) * train * strength;
          ringSlope += off.xz / max(d, 0.001) * cos(phase) * train * strength;
        }
      }
    }
    rings *= c_rings * 3.0;
    ringSlope *= c_rings * 3.0;
  }
  rings += landWave.z * 0.9;
  ringSlope += landWave.xy * 0.9;

  // Two sets of ripples moving across each other, the first carried along by flowing water.
  float slow = snoise(place * 1.8 + vec2(u_time * 0.0015, u_time * 0.003 + flow * 1.2 + v_position.y * 0.6));
  float fast = snoise(place * 4.3 - vec2(u_time * 0.004, u_time * 0.0023));

  // The game puts all its textures side by side in one row, so the picture may only be bent up and
  // down; bending it sideways would read the neighbouring texture.
  vec2 at = vec2(v_texCoords.x, v_texCoords.y + (slow * 0.7 + fast * 0.3) * c_ripple * (1.0 + 2.5 * churn) + rings * 0.05);
  vec4 surface = pictureAt(at);
  if (surface.a < 0.1) discard;

  vec2 below = vec2(v_texCoords.x, v_texCoords.y - slow * c_ripple + (0.002 - speed * 0.5) * u_time);
  vec3 body = mix(surface.rgb, pictureAt(below).rgb, c_depth);

  // v_eyeDistance comes from the game's vertex shader with its sign turned round.
  float away = clamp(-v_eyeDistance / 10.0, 0.0, 1.0);

  // Glints sit where the two sets of ripples peak together, and only show as far as the place is lit.
  float peaks = (slow * 0.5 + 0.5) * (fast * 0.5 + 0.5);
  float glint = smoothstep(0.55, 0.85, peaks);
  float lit = max(v_color.r, max(v_color.g, v_color.b));
  vec3 shine = (body * 0.6 + 0.4) * glint * c_glint * lit * (0.4 + 0.6 * away);

  vec3 colour = v_color.rgb * body * (1.0 + c_graze * away) + shine;
  // The crests of rings catch the light.
  colour += (v_color.rgb + 0.06) * (body * 0.5 + 0.5) * max(rings, 0.0) * 0.9;

  // water.vert says which tiles are lava.
  float isLava = v_molten >= 0.0 ? v_molten : smoothstep(0.25, 0.55, body.r - body.b);

  // Falling water: a sheet of streaks rushing down, mostly white with the air in it, thinner and
  // darker between the streaks, with glints running down it. Lava falls are drawn as lava, below.
  if (falling && c_falls > 0.0 && isLava < 0.5) {
    // Whitest at its foot, where it strikes the pool: the code half says where the falls land.
    float foot = 0.0;
    for (int i = 0; i < 8; i++) {
      if (float(i) < u_FallCount) {
        vec3 off = v_position.xyz - u_FallAt[i].xyz;
        foot = max(foot, exp(-max(off.y, 0.0) * 5.0) * (1.0 - smoothstep(0.6, 0.9, length(off.xz))));
      }
    }
    vec3 sheet;
    if (c_fallDepth > 0.0) {
      vec2 onFace;
      float drop, marks;
      vec3 view = onFall(onFace, drop, marks);
      // A fall that is a sheet of its own has left this face: it is the wet rock behind.
      sheet = u_fallSheets > 0.5 && marks > 3.5 ? fallRock(onFace, view, fallClock(), v_color.rgb)
            : waterFall(onFace, drop, view, fallClock(), v_color.rgb, foot);
    } else {
      sheet = whiteWater(place, v_color.rgb, foot);
    }
    // Slime and blood fall in their own colour, not white.
    float thick = v_liquid > 0.5 ? c_ooze : 0.0;
    sheet = mix(sheet, sheet * body * 1.8, thick);
    colour = mix(colour, sheet, c_falls);
  }


  // Slime and blood: water.vert says which they are, from their colour. Slime is thick, green and lit
  // from within, as Doom's nukage is: it swells and dims slowly in patches, and bubbles well up through
  // it and burst, paler. Blood lies dark and thick; what shine it has is a glossy dark red (below).
  float slime = v_liquid > 0.5 && v_liquid < 1.5 ? c_ooze : 0.0;
  float blood = v_liquid > 1.5 ? c_ooze : 0.0;
  if (slime > 0.0) {
    float seconds = u_time / 62.0;
    float swell = snoise(place * 0.9 + vec2(seconds * 0.11, -seconds * 0.07)) * 0.5 + 0.5;
    float patch = snoise(place * 2.7 - vec2(seconds * 0.05, seconds * 0.09)) * 0.5 + 0.5;
    // Bubbles: spots that rise, swell and fade, each where a fine pattern peaks for a while.
    vec2 cell = place * 7.0;
    float rise = snoise(cell + vec2(0.0, seconds * 0.6)) * 0.5 + 0.5;
    float life = fract(seconds * 0.35 + snoise(floor(cell) * 0.37) * 0.5);
    float bubble = smoothstep(0.78, 0.92, rise) * (1.0 - life) * life * 4.0;
    vec3 glow = body * (0.45 + 0.35 * swell) * (0.8 + 0.4 * patch);
    vec3 lit = body * v_color.rgb;
    vec3 green = max(lit, glow * 1.1) + vec3(0.55, 0.75, 0.25) * bubble * 0.6;
    colour = mix(colour, green, slime);
  }
  if (blood > 0.0) {
    // Darker and deeper red where it pools; the light on it is the room's.
    float pool = snoise(place * 1.3 + vec2(u_time * 0.0004, 0.0)) * 0.5 + 0.5;
    vec3 dark = body * v_color.rgb * (0.55 + 0.25 * pool) * vec3(1.0, 0.7, 0.7);
    colour = mix(colour, dark + shine * vec3(0.9, 0.35, 0.3), blood);
  }

  // Lava: water.vert says which tiles are lava. It is drawn as plates of dark crust afloat on glowing
  // liquid (see Lava, above). It gives its own light; the level's only lights its crust.
  float molten = isLava * c_lava;
  if (molten > 0.0) {
    float seconds = u_time / 62.0;   // the game hands water and lava its clock 62 times over
    vec3 lightHere = max(v_color.rgb, vec3(0.15));
    vec3 lava;
    if (falling) {
      // Where on its face this is, and the way to the eye from there (see onFall).
      vec2 onFace;
      float drop;
      float marks;
      vec3 view = onFall(onFace, drop, marks);
      lava = lavaFall(onFace, drop, view, seconds * c_lavaFlow, lightHere);
    } else {
      // Where a fall lands in it, it folds into ropes that are carried out across the pool, and the crust
      // round them is broken up (see "Where a fall lands").
      float landed = 0.0;
      vec4 landing = vec4(0.0);
      if (c_churn > 0.0 && u_FallCount > 0.0) {
        landing = lavaLanding(v_position.xyz, seconds * c_lavaFlow, length(dFdx(v_position.xz)) + length(dFdy(v_position.xz)), landed);
      }
      lava = lavaPool(place, seconds * c_lavaFlow, churn + 0.25 * landed * landed * c_churn, lightHere);
      lava = mix(lava, landing.rgb, landing.a * min(c_churn, 1.0));
    }
    // The glowing liquid is brighter than full where the picture can keep it; the dark crust is not. Only the
    // hottest of it, yellow and whiter. The rest is drawn a little darker than without: the HD filter adds the
    // glow of every bright thing on top, and from a whole fall or a wide rift at full brightness that glow
    // washed the picture out to one pale sheet and turned the dark crust on it red.
    float hottest = smoothstep(0.7, 1.0, dot(lava, vec3(0.299, 0.587, 0.114)));
    lava *= 1.0 + u_hdr * ((c_hdrBright - 1.0) * hottest - 0.24 * (1.0 - hottest));
    colour = mix(colour, lava, min(molten, 1.0));
  }

  // Falling water is left as it is: it faces the wrong way to mirror a room.
  if (u_sceneOn > 0.5 && !falling) {
    vec2 screen = gl_FragCoord.xy / u_canvas;
    float ahead = aheadOf(gl_FragCoord.z);
    vec3 here = vec3((screen * 2.0 - 1.0) * u_lens.zw * ahead, ahead);
    vec3 look = normalize(here);

    // Which way the rippled surface faces, as seen from the eye.
    float h = height(place, flow);
    float tiltX = (height(place + vec2(0.12, 0.0), flow) - h) / 0.12;
    float tiltZ = (height(place + vec2(0.0, 0.12), flow) - h) / 0.12;
    vec3 level = u_toView * vec3(0.0, 1.0, 0.0);
    // Seen at a low angle a small tilt throws a reflection a long way, so ripples count for less there.
    float steep = clamp(dot(-look, level) * 2.5, 0.25, 1.0);
    float waving = c_waves * (1.0 + 2.0 * churn);
    vec3 facing = normalize(u_toView * vec3(-tiltX * steep * waving - ringSlope.x * steep * 0.3, 1.0,
                                            -tiltZ * steep * waving - ringSlope.y * steep * 0.3));

    // Lava and the like glow and are not seen into: red well above blue marks them.
    float solid = isLava;
    // Slime is all but opaque, mirroring a little; blood mirrors half as much as water, darkly.
    solid = max(solid, max(slime * 0.75, blood * 0.5));

    // The bed. The line of sight carries on under the surface, bent a little towards straight down as
    // water bends it, and meets the bed further along the more level the look is.
    vec3 lookInLevel = look * u_toView;   // the same direction, in the level's own axes
    float down = max(-lookInLevel.y, 0.0);
    vec2 bedPlace = place + lookInLevel.xz * c_bed / (down * 1.33 + 0.35)
                  + vec2(tiltX, tiltZ) * 0.04;
    // Rippling light: bright lines where two drifting patterns cross zero together.
    float lineA = abs(snoise(bedPlace * 2.6 + vec2(u_time * 0.0021, -u_time * 0.0013)));
    float lineB = abs(snoise(bedPlace * 3.7 - vec2(u_time * 0.0017, u_time * 0.0024) + 7.3));
    float ripples = pow(1.0 - min(lineA + lineB * 0.7, 1.0), 4.0);
    float bedLight = ripples * c_bedLight * (0.3 + 0.7 * down) * (1.0 - solid);
    float bedDark = 1.0 - c_bedDark * down * (1.0 - solid);
    vec3 under = (colour - shine) * bedDark + v_color.rgb * (body * 0.5 + 0.5) * bedLight;

    // Mirror more at a low angle, as water does.
    float square = 1.0 - max(dot(-look, facing), 0.0);
    float glance = 0.15 + 0.85 * square * square;
    vec4 mirror = c_mirror > 0.0 ? mirrored(here + level * 0.02, reflect(look, facing)) : vec4(0.0);
    mirror.rgb = mix(mirror.rgb, mirror.rgb * mix(vec3(1.0), body * 2.0, 0.6), max(slime, blood));
    // Falls are drawn after the water, so they aren't in its copy of the room: each is looked for here.
    float white = 0.0;
    if (c_mirror > 0.0 && c_falls > 0.0 && u_FallCount > 0.0) {
      vec4 fall = fallMirrored(here + level * 0.02, reflect(look, facing), mirror.a > 0.0 ? mirrorReach : 1000.0);
      mirror = vec4(mix(mirror.rgb, fall.rgb, fall.a), max(mirror.a, fall.a));
      white = fall.a;
    }
    // What the player holds is drawn after the water too, and the water shows the underside of it.
    if (c_mirror > 0.0 && u_heldOn.x > 0.5 && abs(v_position.y - u_heldOn.y) < 0.05) {
      vec4 held = heldMirrored(here, reflect(look, facing));
      held.rgb *= mix(vec3(1.0), mix(vec3(1.0), body * 2.0, 0.6), max(slime, blood));
      mirror = vec4(mirror.rgb * (1.0 - held.a) + held.rgb, max(mirror.a, held.a));
      if (held.a > 0.5) mirrorReach = min(mirrorReach, heldReach);
    }
    // A third more than glance: the HD filter used to mirror the room in the water a second time, as in a wet
    // floor, and water that stopped at its own reflection looked dull beside what it had been.
    // White water is by far the brightest thing about in a dim place, and shows in the pool when little else does.
    float mirroring = min(glance * (1.35 + 1.0 * white), 1.0) * mirror.a * c_mirror * (1.0 - solid);

    // Set past 1 (c_mirror can be), the reflection is brighter, but takes no more from the water than all there is.
    colour = (under + shine) * (1.0 - min(mirroring, 1.0)) + mirror.rgb * mirroring;

    // Flames and magic, which the copy of the room has none of. Something so bright shows every small ripple the
    // dim room doesn't: they break it up and draw it out towards the eye.
    if (c_mirror > 0.0 && c_fireMirror > 0.0 && solid < 1.0 && u_FlameCount + u_BoltCount + u_BurstCount + u_BeamCount + u_BlastCount > 0.5) {
      vec2 chop = vec2(snoise(place * 7.0 + vec2(u_time * 0.006, 0.0)), snoise(place * 7.0 + vec2(5.2, -u_time * 0.005))) * c_waves * 1.2;
      vec3 rippled = normalize(u_toView * vec3(-tiltX * steep * waving - ringSlope.x * steep * 0.3 - chop.x, 1.0,
                                               -tiltZ * steep * waving - ringSlope.y * steep * 0.3 - chop.y));
      vec3 fire = fireMirrored(here + level * 0.02, reflect(look, rippled), level, 0.3, mirrorReach);
      fire *= mix(vec3(1.0), mix(vec3(1.0), body * 2.0, 0.6), max(slime, blood));
      // It hides what is mirrored behind it, or a bright wall there would wash it out.
      float hides = 0.85 * min(max(fire.r, max(fire.g, fire.b)) * c_fireMirror, 1.0);
      colour += fire * glance * c_mirror * c_fireMirror * (1.0 - solid) - mirror.rgb * mirroring * hides;
    }

    // Moving lights glint on the surface, as a torch does on dark water: a bright spot broken up by the
    // ripples, with a soft sheen round it. The level's own lamps are already in the room it mirrors.
    if (c_torchGlint > 0.0 && u_GlintCount > 0.0) {
      vec2 fine = vec2(snoise(place * 6.0 + vec2(u_time * 0.004, 0.0)), snoise(place * 6.0 + vec2(5.2, -u_time * 0.0035)));
      vec3 surface = normalize(vec3(-tiltX * 0.12 - fine.x * 0.06 - ringSlope.x * 0.3, 1.0, -tiltZ * 0.12 - fine.y * 0.06 - ringSlope.y * 0.3));
      vec3 toEye = normalize(u_eyeAt - v_position.xyz);
      vec3 glints = vec3(0.0);
      for (int i = 0; i < 8; i++) {
        if (float(i) < u_GlintCount) {
          vec3 toLight = u_GlintAt[i].xyz - v_position.xyz;
          float reach = length(toLight) / max(u_GlintAt[i].w, 0.01);
          float halfway = max(dot(surface, normalize(normalize(toLight) + toEye)), 0.0);
          float spot = pow(halfway, 400.0) * 3.0 + pow(halfway, 60.0) * 0.25;
          glints += u_GlintColour[i] * spot / (1.0 + reach * reach * 0.5);
        }
      }
      // Blood keeps its glints: it is glossy, however little it mirrors.
      colour += glints * c_torchGlint * (1.0 - solid + blood * 0.5) * mix(vec3(1.0), vec3(1.0, 0.45, 0.4), blood);
    }

    if (u_sceneOn > 1.5) {   // the code half's way of showing one part alone, for checking
      colour = u_sceneOn < 2.5 ? mirror.rgb * mirror.a : vec3(ripples);
      gl_FragColor = vec4(colour, 1.0);
      return;
    }
  }

  // Foam where a fall lands. It is white with the air in it, so it shows pale even where the place is dim, and
  // it hides the water under it and whatever that mirrors. Slime and blood foam in their own colour.
  if (foam + foamLump.y > 0.0 && isLava < 0.5) {
    float amount = dot(v_color.rgb, vec3(0.3333));
    vec3 lit = mix(vec3(max(amount * 1.6, 0.18)), v_color.rgb * 1.6, 0.35);
    vec3 white = vec3(0.85, 0.9, 0.95) * lit;
    white = mix(white, white * body * 1.8, v_liquid > 0.5 ? c_ooze : 0.0);
    // The water under it is pale too, near the foot, with the air beaten into it.
    colour = mix(colour, white * 0.5, foamLump.y);
    colour = mix(colour, white * (0.62 + 0.38 * foamLump.x), foam);
  }

  gl_FragColor = mix(u_FogColor, vec4(colour, surface.a), v_fogFactor);
}
