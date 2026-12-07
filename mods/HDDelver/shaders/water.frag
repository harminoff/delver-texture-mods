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
const float c_lava = 1.0;      // how molten lava looks: a flowing, glowing liquid with a dark skin; 0 leaves it as it was
const float c_hdrBright = 2.0;   // with the HD filter's c_hdr: how many times brighter than its picture a thing that gives light is drawn, so it outshines a lit wall and glows by it; 1 leaves it as bright as its picture
const float c_lavaScale = 1.0; // how fine its swirls and patches of skin are: more makes them smaller
const float c_lavaRelief = 1.0; // how much the plates of lava's crust stand out, shaded by the light and catching a dull sheen; 0 leaves them flat
const float c_lavaFlow = 1.0;  // how fast lava pours down falls and its crust drifts: 1 as thick lava does, more is runnier
const float c_bubbles = 1.0;   // how often bubbles swell and burst in lava; 0 switches them off
const float c_falls = 1.0;     // how much falling water looks like a rushing, foaming sheet; 0 leaves it as it was
const float c_rings = 1.0;     // how strong the rings are that spread where things move in water (needs the code half); 0 switches them off
const float c_churn = 1.0;     // how much the water churns and foams where a fall lands (needs the code half); 0 switches it off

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
// And the face each pours down: its middle across and along, 1 if it looks along x (0 along z), and the
// height of its top. With where the eye is, they let falls be seen in the water below them, which is
// drawn before them and so can't find them in its copy of the room.
uniform vec4 u_FallFace[8];
uniform vec3 u_FallLight[8];   // and the light half-way down it, which can be far from that on the water
uniform vec3 u_eyeAt;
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

// Falling water: a sheet of streaks rushing down, mostly white with the air in it, thinner and darker
// between the streaks, with glints running down it. White water scatters what light there is, so it
// shows pale even where the place is dim, and takes less of the light's colour than a wall would.
// foot is 1 where it strikes the pool, which is whitest.
vec3 whiteWater(vec2 place, vec3 light, float foot) {
  float drop = u_time * 0.02 * 2.4;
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
// reaches what mirrored() found: rgb its colour, a 1 where it does. Each fall is the upright face
// one tile wide between its foot and its top.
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
      float toward = alongX ? way.x : way.z;
      if (abs(toward) > 0.0001) {
        float t = ((alongX ? face.x : face.y) - (alongX ? start.x : start.z)) / toward;
        vec3 hit = start + way * t;
        float aside = alongX ? abs(hit.z - face.y) : abs(hit.x - face.x);
        if (t > 0.0 && t < nearest && aside < 0.5 && hit.y > u_FallAt[i].y && hit.y < face.w) {
          nearest = t;
          float foot = exp(-(hit.y - u_FallAt[i].y) * 5.0);
          seen = whiteWater(vec2(hit.x + hit.z, -hit.y), u_FallLight[i], foot);
          found = 1.0 - smoothstep(0.42, 0.5, aside);
        }
      }
    }
  }
  return vec4(seen, found);
}

// Lava's crust: a scatter of points, one to a square, that wander slowly. Gives the distance to the
// nearest and to the second nearest, and a number for the nearest (to vary each plate by); where the two
// distances are equal is the seam between two plates.
vec2 scatter(vec2 square) {
  square = vec2(dot(square, vec2(127.1, 311.7)), dot(square, vec2(269.5, 183.3)));
  return fract(sin(square) * 43758.5453);
}

vec3 plates(vec2 at, float wander) {
  vec2 square = floor(at);
  vec2 inside = fract(at);
  float nearest = 8.0, next = 8.0, which = 0.0;
  for (int j = -1; j <= 1; j++) {
    for (int i = -1; i <= 1; i++) {
      vec2 offset = vec2(float(i), float(j));
      vec2 seed = scatter(square + offset);
      vec2 point = offset + 0.5 + 0.38 * sin(wander + 6.2831 * seed);
      float d = length(point - inside);
      if (d < nearest) {
        next = nearest;
        nearest = d;
        which = seed.x;
      } else if (d < next) {
        next = d;
      }
    }
  }
  return vec3(nearest, next, which);
}

// ---- Lava ----
// Pools: a crust of cooled plates, near black, drifting slowly and all together (they don't turn), with
// the liquid glowing in the seams between them; where plates pull apart the seams open wide. Falls: the
// liquid pours, every part of it carried straight down at the speed it has reached, faster the further
// it has fallen, so it is drawn out into long hot ropes; nothing on a fall ever swirls or is set back.

// The distance to the nearest seam between plates (the edge of a scatter of cells, worked out exactly as
// Inigo Quilez does: the nearest cell, then the true distance to the border with each of its neighbours),
// and a number for the plate.
vec2 plateEdge(vec2 at) {
  vec2 square = floor(at);
  vec2 inside = fract(at);
  vec2 nearestCell = vec2(0.0), toNearest = vec2(0.0);
  float best = 8.0;
  for (int j = -1; j <= 1; j++) {
    for (int i = -1; i <= 1; i++) {
      vec2 cell = vec2(float(i), float(j));
      vec2 r = cell + 0.15 + 0.7 * scatter(square + cell) - inside;
      float d = dot(r, r);
      if (d < best) { best = d; toNearest = r; nearestCell = cell; }
    }
  }
  float edge = 8.0;
  for (int j = -2; j <= 2; j++) {
    for (int i = -2; i <= 2; i++) {
      vec2 cell = nearestCell + vec2(float(i), float(j));
      vec2 r = cell + 0.15 + 0.7 * scatter(square + cell) - inside;
      vec2 apart = r - toNearest;
      if (dot(apart, apart) > 0.00001) edge = min(edge, dot(0.5 * (toNearest + r), normalize(apart)));
    }
  }
  return vec2(edge, scatter(square + nearestCell).x);
}

// How rock looks at a heat from 0 (cold crust) to 1 (liquid fresh from deep down): as iron glows, black to
// dark red, orange, yellow and nearly white, and much brighter the hotter it is, so cooled crust stays dark
// and only the hot parts glow (the HD filter then makes them bloom).
vec3 heatColour(float hot) {
  vec3 c = mix(vec3(0.03, 0.012, 0.008), vec3(0.75, 0.08, 0.01), smoothstep(0.08, 0.4, hot));
  c = mix(c, vec3(1.0, 0.36, 0.04), smoothstep(0.38, 0.68, hot));
  c = mix(c, vec3(1.0, 0.72, 0.28), smoothstep(0.66, 0.9, hot));
  c = mix(c, vec3(1.0, 0.92, 0.7), smoothstep(0.9, 1.0, hot));
  return c * (0.25 + 2.2 * hot * hot * hot);
}

// The crust at a place in its own pattern (moved: where the crust is drawn from, carried as it flows).
// Gives the colour of liquid and crust as lit by their own heat, how high the crust stands there (for its
// relief), and how much of it is crust rather than liquid.
vec3 lavaCrust(vec2 moved, float seconds, float stir, out float height, out float rock) {
  // Plate edges are ragged, not straight: bent a little by noise that moves with the crust.
  vec2 ragged = moved + 0.22 * vec2(snoise(moved * 1.3), snoise(moved * 1.3 + 9.1));
  vec2 plate = plateEdge(ragged);
  // Where plates pull apart the seams are wide, where they press together thin; that changes slowly. Each
  // plate's seam also swells and settles a little in its own time.
  float apart = snoise(moved * 0.45 + vec2(seconds * 0.02, -seconds * 0.015)) * 0.5 + 0.5;
  float breathe = 0.5 + 0.5 * sin(seconds * 0.6 + plate.y * 40.0);
  float wide = mix(0.025, 0.13, apart * apart) * (0.8 + 0.4 * breathe) + min(stir, 1.2) * 0.12;
  float seam = 1.0 - smoothstep(0.0, wide, plate.x);
  // The liquid in a seam is hottest in its middle, and its heat wavers.
  float flicker = snoise(moved * 3.0 + vec2(0.0, seconds * 0.3)) * 0.5 + 0.5;
  float liquid = mix(0.62, 1.0, seam * seam) * (0.88 + 0.12 * flicker);
  // The crust: cool and dark in the middle of a plate, warmer and glowing faintly towards its edge where
  // it is thin, with fine hairline cracks, each plate a little different.
  float hairline = plateEdge(ragged * 3.1 + 5.0).x;
  float cracks = (1.0 - smoothstep(0.0, 0.03, hairline)) * smoothstep(0.08, 0.3, plate.x);
  float crustHeat = 0.12 + 0.18 * exp(-plate.x / 0.08) + 0.06 * plate.y + 0.28 * cracks + min(stir, 1.2) * 0.2;
  float hot = mix(crustHeat, liquid, seam);
  // Each plate is domed, standing highest in its middle, sunk at its cracks, and rough.
  float rough = snoise(moved * 9.0) * 0.5 + 0.5;
  height = smoothstep(0.0, 0.22, plate.x) * 0.75 + rough * 0.25 - cracks * 0.3;
  rock = 1.0 - seam;
  return heatColour(clamp(hot, 0.0, 1.0));
}

// A pool or channel of lava. seconds: the game's clock in seconds. stir: how much a fall landing here
// breaks the crust up and heats it.
vec3 lavaPool(vec2 place, float seconds, float stir, vec3 lightHere) {
  vec2 at = place * 1.5 * c_lavaScale;
  // Where nothing carries it, the whole crust creeps one way, slowly, without ever being set back.
  vec2 moved = at - vec2(0.031, 0.019) * seconds;
  vec2 runsX = moved, runsZ = moved;   // drawn for a run along x, and for one along z
  float turning = 0.0;                 // how far it runs along z rather than x
  // Where the lava runs to a lip (the code half's map says), the crust is carried along the run towards
  // the lip, quickening and drawn out as it nears it: how far along is the distance to the lip, and only it
  // moves, so nothing is ever set back. Across the run is simply where it is across the level: runs follow
  // the tiles, and the crust is drawn once for a run along x and once for one along z, and blended by how
  // much it runs each way, so where a run turns nothing shears (only there are both drawn).
  if (u_lavaOrigin.z > 0.5) {
    vec4 flow = texture2D(u_lavaMap, (place - u_lavaOrigin.xy) / 64.0);
    vec2 way = flow.rg * 2.0 - 1.0;
    float runs = (1.0 - smoothstep(0.96, 0.99, flow.a)) * smoothstep(0.25, 0.5, length(way));
    if (runs > 0.0) {
      float toLip = flow.a * 16.0;
      float along = (toLip + 0.55 * exp(-toLip / 0.7) + 0.12 * seconds) * 1.5 * c_lavaScale;
      runsX = mix(moved, vec2(place.y * 1.5 * c_lavaScale, along), runs);
      runsZ = mix(moved, vec2(place.x * 1.5 * c_lavaScale, along), runs);
      turning = smoothstep(0.3, 0.7, way.y * way.y / max(dot(way, way), 0.0001));
      // Sheared near the lip, the crust thins and tears.
      stir += 0.6 * exp(-toLip / 0.8) * runs;
    }
    // Hot where a fall lands, cooling as it spreads.
    stir += flow.b * 0.9;
  }
  float height = 0.0, rock = 0.0;
  vec3 colour;
  if (turning < 0.01) {
    colour = lavaCrust(runsX, seconds, stir, height, rock);
  } else if (turning > 0.99) {
    colour = lavaCrust(runsZ, seconds, stir, height, rock);
  } else {
    float heightZ, rockZ;
    colour = mix(lavaCrust(runsX, seconds, stir, height, rock), lavaCrust(runsZ, seconds, stir, heightZ, rockZ), turning);
    height = mix(height, heightZ, turning);
    rock = mix(rock, rockZ, turning);
  }
  // The crust is rock, lit by what lights the room: its relief, from how its height changes across the
  // screen, turns it towards or away from the light, and its smooth tops catch a dull sheen.
  vec3 dx = dFdx(v_position.xyz), dy = dFdy(v_position.xyz);
  vec3 up = vec3(0.0, 1.0, 0.0);
  vec3 r1 = cross(dy, up), r2 = cross(up, dx);
  float det = dot(dx, r1);
  vec3 tilt = abs(det) > 1e-8 ? (dFdx(height) * r1 + dFdy(height) * r2) / det : vec3(0.0);
  vec3 facing = normalize(up - tilt * 0.035 * c_lavaRelief);
  float lit = clamp(dot(facing, normalize(vec3(0.35, 1.0, 0.25))) * 1.15, 0.3, 1.2);
  vec3 toEye = normalize(u_eyeAt - v_position.xyz);
  float sheen = pow(max(dot(facing, normalize(toEye + up)), 0.0), 28.0) * smoothstep(0.4, 0.8, height);
  colour += rock * lightHere * vec3(0.10, 0.075, 0.065) * (0.4 + 0.8 * height) * lit;
  colour += rock * (lightHere * 0.5 + vec3(0.35, 0.12, 0.04)) * sheen * 0.22 * c_lavaRelief;
  return colour;
}

// A fall of lava. across: along the face; below: how far under its lip; total: how far it falls.
vec3 lavaFall(float across, float below, float total, float seconds, vec3 lightHere) {
  // Every part of it has been falling for a while, and is carried down at the speed it has reached: a
  // slow pour over the lip, faster further down (v = sqrt(v0^2 + 2 g d)). Drawn at how long it took to
  // get here, less the time, each feature moves at exactly its speed and is drawn out the faster it goes.
  float v0 = 0.8;    // tiles a second over the lip: lava is thick
  float g = 1.5;
  float fallen = (sqrt(v0 * v0 + 2.0 * g * max(below, 0.0)) - v0) / g;
  float along = (fallen - seconds) * v0;            // in tiles, as at the lip
  // Ropes of hot liquid side by side, drawn out down the fall; a slower, finer set over them. The sheet
  // only sways from side to side: bending it up and down is what makes lava seem to swirl.
  float sway = 0.06 * snoise(vec2(along * 0.7, seconds * 0.05 + across));
  float x = (across + sway) * c_lavaScale;
  float ropes = snoise(vec2(x * 5.0, along * 2.2)) * 0.65 + snoise(vec2(x * 11.0 + 3.1, along * 3.6 - seconds * 0.1)) * 0.35;
  float ridge = 1.0 - abs(ropes);
  // Between the ropes the sheet has cooled a little: dark orange and red, the ropes yellow.
  float hot = 0.4 + 0.56 * ridge * ridge;
  // Pieces of crust carried down with it: small dark plates, drawn out the same way, few of them (the
  // crust breaks up going over the lip).
  vec2 piece = plateEdge(vec2(x * 2.2, along * 1.3) + 3.0);
  float dark = smoothstep(0.08, 0.2, piece.x) * step(0.72, piece.y);
  hot = mix(hot, 0.16 + 0.1 * piece.y, dark * 0.85);
  // Over the lip the pool's crust pours with it: plates carried over the edge that tear apart as the
  // lava quickens, their seams widening into the ropes, gone a little way down.
  float lip = exp(-below * 3.5);
  if (lip > 0.02) {
    vec2 plate = plateEdge(vec2(x * 1.5, along * 1.5) + 11.0);
    float tear = 0.04 + below * 0.9;
    float crust = smoothstep(tear * 0.6, tear, plate.x) * lip;
    hot = mix(hot, 0.14 + 0.18 * exp(-plate.x / 0.08) + 0.05 * plate.y, crust);
    dark = max(dark, crust);
  }
  // Hottest over the lip, where the crust tears open, and glowing where it lands.
  hot += 0.08 * exp(-below * 8.0) + 0.1 * exp(-max(total - below, 0.0) * 6.0);
  vec3 colour = heatColour(clamp(hot, 0.0, 1.0));
  colour += dark * lightHere * vec3(0.10, 0.075, 0.065);
  return colour;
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
    vec3 sheet = whiteWater(place, v_color.rgb, foot);
    // Slime and blood fall in their own colour, not white.
    float thick = v_liquid > 0.5 ? c_ooze : 0.0;
    sheet = mix(sheet, sheet * body * 1.8, thick);
    colour = mix(colour, sheet, c_falls);
  }

  // Foam where a fall churns the pool, broken up and drifting.
  if (churn > 0.0 && isLava < 0.5) {
    float stir = u_time * 0.02;
    float froth = snoise(place * 5.0 + vec2(stir * 0.4, -stir * 0.3)) * 0.6 + snoise(place * 11.0 - stir * 0.7) * 0.4;
    float foam = smoothstep(0.2, 0.7, froth * 0.5 + 0.25 + churn * 0.35) * churn;
    colour = mix(colour, vec3(0.8, 0.86, 0.92) * max(v_color.rgb, vec3(0.15)), foam * 0.8);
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

  // Lava: water.vert says which tiles are lava. It is drawn as a thick, glowing liquid. How hot each
  // part is comes from swirling noise, carried along by a slow current that turns over the pool, and
  // down the channel where lava flows. The hottest parts glow yellow, cooler ones orange and red, and
  // where it has cooled most a dark skin forms, wrinkled into ropes by the pull of the current and lit
  // at its torn edges by the liquid under it. It gives its own light, so the level's isn't applied.
  float molten = isLava * c_lava;
  if (molten > 0.0) {
    float seconds = u_time / 62.0;   // the game hands water and lava its clock 62 times over
    vec3 lightHere = max(v_color.rgb, vec3(0.15));
    vec3 lava;
    if (falling) {
      // Which fall this is, from the code half: how far under its lip this point is, and how far it falls.
      float below = 0.0, total = 1.0;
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
            known = true;
          }
        }
      }
      // Without it, the fall is taken to start at the tile line above.
      if (!known) below = fract(-v_position.y);
      lava = lavaFall(place.x, below, total, seconds * c_lavaFlow, lightHere);
    } else {
      lava = lavaPool(place, seconds * c_lavaFlow, churn, lightHere);
    }
    // Bubbles, here and there in pools: each swells slowly, then bursts and shows the hot liquid under it.
    if (!falling && c_bubbles > 0.0) {
      float beat = u_time * 0.02;
      vec3 spot = plates(place * 2.2 - vec2(0.031, 0.019) * seconds * 1.5 + 17.0, 0.0);
      float life = fract(beat * 0.11 + spot.z * 7.0);
      float some = step(spot.z, 0.12 * c_bubbles);
      float size = 0.06 + 0.2 * life;
      float inside = 1.0 - smoothstep(size - 0.05, size, spot.x);
      float bursting = smoothstep(0.88, 0.95, life) * (1.0 - smoothstep(0.95, 1.0, life));
      lava = mix(lava, heatColour(0.55 + 0.2 * life + 0.4 * bursting), some * inside * (0.35 + 0.65 * bursting));
    }
    // The glowing liquid is brighter than full where the picture can keep it; the dark crust is not.
    lava *= 1.0 + (c_hdrBright - 1.0) * u_hdr * smoothstep(0.3, 0.8, dot(lava, vec3(0.299, 0.587, 0.114)));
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
    if (c_mirror > 0.0 && c_falls > 0.0 && u_FallCount > 0.0) {
      vec4 fall = fallMirrored(here + level * 0.02, reflect(look, facing), mirror.a > 0.0 ? mirrorReach : 1000.0);
      mirror = vec4(mix(mirror.rgb, fall.rgb, fall.a), max(mirror.a, fall.a));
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
    float mirroring = min(glance * 1.35, 1.0) * mirror.a * c_mirror * (1.0 - solid);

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

  gl_FragColor = mix(u_FogColor, vec4(colour, surface.a), v_fogFactor);
}
