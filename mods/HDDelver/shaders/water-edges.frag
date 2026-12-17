// Delver HD: the edges of water and lava, where they meet the floor and walls.
//
// The game draws these from a small strip of pixel art (a pale wavy band for water, a dark one for
// lava), pushed about by noise. Its hard steps and the noise's big jumps show as jagged white teeth
// along the shore. With the code half running, the strip is drawn instead as a soft line of foam lapping
// at the shore: smooth at the screen's own resolution, rising and falling slowly, with a fainter line
// of the last wave running back, in the colour of the game's band. Without the code half it is drawn as
// the game draws it.
#ifdef GL_ES
precision mediump float;
#endif

uniform sampler2D u_texture;
uniform vec4 u_FogColor;
uniform float u_time;
uniform float u_noise_mod;

// From the code half: the sheet being drawn from (pixels across and up, and one texture's width), and 1
// when it is running. Without it both stay 0.
uniform vec3 u_sheetSize;
uniform float u_edgesOn;
// Also from the code half: the floors round the eye (see water.frag), to find where a bank turns a corner.
uniform sampler2D u_gridMap;
uniform vec3 u_gridOrigin;
const float GRID_SUB = 4.0;

varying vec4 v_position;
varying vec4 v_color;
varying vec2 v_texCoords;
varying vec2 v_baseTex;   // from water-edges.vert: where in the sheet this is, before the game's wobble
varying float v_fogFactor;
varying float v_eyeDistance;

const float c_shore = 1.0;   // how wide the soft foam at the edges of water is; 0 draws the edges as the game does
const float c_lavaRim = 1.0; // how wide the rim of chilled dark crust is where lava meets rock; 0 gives lava the water's foam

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

// The game's own way: its strip of art, pushed about by noise.
vec4 asTheGameDoes() {
  vec2 noisePoint = v_position.xz * 0.06;
  noisePoint.x += (u_time * 0.000055 * u_noise_mod);
  noisePoint.y += (u_time * 0.00015 * u_noise_mod) + v_position.y * 0.02;
  float nc = snoise(noisePoint * 30.0);
  float offset = 0.03 * u_noise_mod * 0.6;
  vec4 tex_Color = texture2D(u_texture, vec2(v_texCoords.x, v_texCoords.y - (nc * offset) - offset));
  tex_Color.rgb += nc * 0.1;
  if (tex_Color.a < 0.1) discard;
  return mix(u_FogColor, v_color * tex_Color, v_fogFactor);
}

// How low a tile goes, read at two places: a thing standing in the water raises the map where it stands.
float lowest(vec2 tile) {
  vec2 at = ((tile - u_gridOrigin.xy) * GRID_SUB + 0.5) / (64.0 * GRID_SUB);
  if (at.x < 0.0 || at.y < 0.0 || at.x >= 1.0 || at.y >= 1.0) return 64.0;
  vec4 one = texture2D(u_gridMap, at) * 255.0;
  vec4 two = texture2D(u_gridMap, at + (GRID_SUB - 1.0) / (64.0 * GRID_SUB)) * 255.0;
  return min(one.r * 256.0 + one.g, two.r * 256.0 + two.g) / 512.0 - 64.0;
}

// The game lays a strip along each side of a tile of water that has a bank, as long as the tile. Where the bank turns
// away from the water, the strip stops there, and its foam with it, cut off square. This is how much of the foam's
// width is left here: 1, and less and less, as round as a coin's edge, over the last bit before such a corner.
float beforeCorner(float out_) {
  if (u_gridOrigin.z <= 0.0 || u_noise_mod > 2.0) return 1.0;
  // Which way the strip runs: the way out from the shore is the one the place changes in as out_ does.
  vec2 slope = vec2(dFdx(out_), dFdy(out_));
  vec2 x = vec2(dFdx(v_position.x), dFdy(v_position.x)), z = vec2(dFdx(v_position.z), dFdy(v_position.z));
  float east = length(slope - x), west = length(slope + x), south = length(slope - z), north = length(slope + z);
  bool acrossX = min(east, west) < min(south, north);
  vec2 out2 = acrossX ? vec2(east < west ? 1.0 : -1.0, 0.0) : vec2(0.0, south < north ? 1.0 : -1.0);
  // A step towards the middle, so that a point on the tile's very side counts to this tile.
  vec2 tile = floor(v_position.xz + out2 * (0.5 - out_));
  float along = clamp((acrossX ? v_position.z : v_position.x) - (acrossX ? tile.y : tile.x), 0.0, 1.0);
  float left = min(along, 1.0 - along);
  const float turn = 0.28;
  if (left >= turn) return 1.0;
  vec2 on = (acrossX ? vec2(0.0, 1.0) : vec2(1.0, 0.0)) * (along > 0.5 ? 1.0 : -1.0);
  // It turns away if the tile past the end and the one beside that, behind the bank, are both open at this height
  // (the map has water 0.4 lower than its surface, so a floor level with it is that much higher).
  float here = lowest(tile), next = lowest(tile + on) - here, behind = lowest(tile + on - out2) - here;
  if (next < -0.15 || next > 0.55 || behind < -0.15 || behind > 0.55) return 1.0;
  float gone = 1.0 - left / turn;
  return sqrt(max(1.0 - gone * gone, 0.0));
}

void main() {
  if (u_edgesOn < 0.5 || c_shore <= 0.0 || u_sheetSize.x <= 0.0) {
    gl_FragColor = asTheGameDoes();
    return;
  }

  // Where in the edge's own texture this is: its band lies along the bottom, at the shore.
  vec2 texel = v_baseTex * u_sheetSize.xy;
  float cell = u_sheetSize.z;
  vec2 corner = floor(texel / cell) * cell;
  float out_ = 1.0 - (texel.y - corner.y) / cell;   // 0 at the shore, 1 at the far side of the strip
  float whole = beforeCorner(out_);
  vec3 tint = texture2D(u_texture, (corner + vec2(cell * 0.5, cell - 0.5)) / u_sheetSize.xy).rgb;

  // Lava (its band is a strong red to orange: red far above blue) has no foam. Where it meets rock it is chilled into a rim of
  // dark crust, with a thin line glowing along its inner edge where the liquid begins. On its falls the
  // fall itself is drawn, so nothing is. Blood is red too, but with hardly any green (as water.vert tells
  // them apart): it laps at its shore as water does, in its own dark red, and never glows.
  if (tint.r - tint.b > 0.35 && tint.g < tint.r * 0.85 && tint.g > tint.r * 0.26 && c_lavaRim > 0.0) {
    if (u_noise_mod > 2.0) discard;
    float along_ = v_position.x + v_position.z;
    float seconds = u_time / 62.0;
    float rim = (0.16 + 0.06 * snoise(vec2(along_ * 3.0, seconds * 0.03))) * c_lavaRim * whole;
    float soft_ = max(fwidth(out_) * 1.2, 0.004);
    float crust = 1.0 - smoothstep(rim - soft_, rim + soft_, out_);
    float glow = (1.0 - smoothstep(0.0, 0.05 + soft_, abs(out_ - rim))) * (0.6 + 0.4 * snoise(vec2(along_ * 7.0, seconds * 0.2)));
    // The crust hides the liquid under it altogether: the liquid is so bright that a little of it showing
    // through would turn the rim a sickly yellow.
    float amount_ = max(crust, glow) * smoothstep(0.0, 0.3, whole);
    if (amount_ < 0.01) discard;
    // The same grey rock as the plates out on the lava (water.frag), rough, lit by the room and, towards its
    // inner edge, by the liquid beside it, where it is also hot enough to glow a dull red itself.
    float inRim = max(rim - out_, 0.0);
    vec3 lit = max(mix(v_color.rgb, vec3(dot(v_color.rgb, vec3(0.3333))), 0.55), vec3(0.15));
    vec3 stone = vec3(0.092, 0.094, 0.104) * (0.85 + 0.5 * snoise(v_position.xz * 9.0) + 0.25 * snoise(v_position.xz * 27.0 + 5.0));
    vec3 rock = stone * lit + stone * vec3(7.0, 3.0, 0.6) * 0.6 * exp(-inRim / 0.05) + vec3(0.45, 0.07, 0.006) * exp(-inRim / 0.025);
    vec3 hot = vec3(1.0, 0.42, 0.06) * 1.4;
    vec3 colour_ = mix(rock, hot, glow);
    gl_FragColor = vec4(mix(u_FogColor.rgb, colour_, v_fogFactor), amount_);
    return;
  }

  // Lapping: the line of foam reaches out and draws back slowly, unevenly along the shore. The edge of a
  // fall (u_noise_mod 4) is its lip, where the water goes over smooth and whole: only a thin, broken line
  // of white there, or a band of foam would lie across the top of the fall like a lid.
  float along = v_position.x + v_position.z;
  float t = u_time * 0.02;
  float churn = u_noise_mod > 2.0 ? 1.0 : 0.0;
  float swell = sin(t * 0.8 + along * 1.3);
  float wobble = snoise(vec2(along * 2.5, t * 0.2)) * 0.6 + snoise(vec2(along * 6.0 + 5.0, -t * 0.35)) * 0.4;
  float reach = (0.13 + 0.05 * wobble + 0.035 * swell) * (1.0 - 0.65 * churn) * c_shore * whole;
  float soft = max(fwidth(out_) * 1.2, 0.004);
  float band = 1.0 - smoothstep(reach - soft, reach + soft, out_);
  // Thickest at the shore and thinning towards its edge, broken into bubbles.
  float bubbles = snoise(v_position.xz * 22.0 + vec2(t * 0.3, -t * 0.2)) * 0.5 + 0.5;
  float foam = band * (0.5 + 0.5 * (1.0 - smoothstep(0.0, reach, out_))) * (0.7 + 0.3 * bubbles);
  // The last wave, running back out: a fainter, thinner line just beyond.
  float back = reach + (0.06 + 0.04 * sin(t * 0.8 + along * 1.3 + 1.8)) * whole;
  float trail = (1.0 - smoothstep(0.0, soft + 0.012, abs(out_ - back))) * 0.35 * (0.6 + 0.4 * bubbles);
  float amount = clamp(max(foam, trail * (1.0 - churn)), 0.0, 1.0) * (0.9 - 0.35 * churn) * smoothstep(0.0, 0.3, whole);
  if (amount < 0.01) discard;

  // In the colour of the game's band (pale for water), which water lifts towards white.
  float pale = smoothstep(0.25, 0.45, dot(tint, vec3(0.3333)));
  vec3 colour = mix(tint, mix(vec3(0.82, 0.88, 0.92), tint, 0.3), pale);
  // White water scatters what light there is, so it shows even where the place is dim.
  colour *= mix(v_color.rgb, max(v_color.rgb, vec3(0.14)), pale);

  gl_FragColor = vec4(mix(u_FogColor.rgb, colour, v_fogFactor), amount);
}
