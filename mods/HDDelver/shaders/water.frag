// HD Delver: water and lava. Smooth ripples in place of Delver's blocky ones, a second layer that drifts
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

varying vec4 v_position;
varying vec4 v_color;
varying vec2 v_texCoords;
varying float v_fogFactor;
varying float v_eyeDistance;
varying float v_waveFactor;

const float c_ripple = 0.03;   // how far ripples bend the picture
const float c_depth = 0.35;    // how much of the layer underneath shows
const float c_glint = 0.5;     // how bright the glints are
const float c_graze = 0.22;    // how much brighter the surface is far away
const float c_lava = 1.0;      // how molten lava looks: a dark crust with bright cracks that crawl and pulse; 0 leaves it as it was

// These need the code half.
const float c_mirror = 0.9;    // how strong reflections are; 0 switches them off
const float c_waves = 0.010;   // how much ripples disturb reflections
const float c_bed = 0.4;       // how far down, in tiles, the imagined bed lies
const float c_bedLight = 0.55; // how bright the rippling light on the bed is; 0 switches it off
const float c_bedDark = 0.35;  // how much darker the water is where you look straight down into it

uniform sampler2D u_scene;
uniform sampler2D u_sceneDepth;
uniform float u_sceneOn;       // 0 off, 1 on; 2 and 3 show the reflection and the bed alone
uniform vec2 u_canvas;
uniform vec4 u_lens;           // near, far, and the tangent of half the view angle across and up
uniform mat3 u_toView;         // turns a direction in the level into across, up, away from the eye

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

// What is mirrored in the water at a point: a ray is sent off the surface and followed across the
// copy of the room until it passes behind something. rgb is the colour, a how far to trust it.
vec4 mirrored(vec3 from, vec3 along) {
  vec3 at = from;
  vec2 on = vec2(0.0);
  float stride = 0.12;
  bool found = false;
  bool sky = false;
  for (int i = 0; i < 20; i++) {
    at += along * stride;
    stride *= 1.25;
    if (at.z < u_lens.x * 2.0) break;
    on = at.xy / (at.z * u_lens.zw) * 0.5 + 0.5;
    if (on.x < 0.0 || on.x > 1.0 || on.y < 0.0 || on.y > 1.0) break;
    float depth = texture2D(u_sceneDepth, on).r;
    float there = aheadOf(depth);
    if (depth > 0.99999) { sky = true; continue; }
    sky = false;
    float behind = at.z - there;
    if (behind > 0.0) {
      // Too far behind means the ray went past the back of something thin, not into it.
      found = behind < stride * 1.5 + 0.3;
      if (found) {
        // The step overshot; halve back and forth to where the line really meets the surface.
        float back = stride / 1.25;
        for (int j = 0; j < 4; j++) {
          back *= 0.5;
          vec2 spot = at.xy / (at.z * u_lens.zw) * 0.5 + 0.5;
          at -= along * back * sign(at.z - aheadOf(texture2D(u_sceneDepth, spot).r));
        }
        on = at.xy / (at.z * u_lens.zw) * 0.5 + 0.5;
      }
      break;
    }
  }
  if (!found && !sky) return vec4(0.0);
  vec2 edge = smoothstep(vec2(0.0), vec2(0.08), on) * (1.0 - smoothstep(vec2(0.92), vec2(1.0), on));
  return vec4(texture2D(u_scene, on).rgb, edge.x * edge.y);
}

void main() {
  vec2 place = v_position.xz;
  float flow = u_time * u_waterSpeed;

  // Two sets of ripples moving across each other, the first carried along by flowing water.
  float slow = snoise(place * 1.8 + vec2(u_time * 0.0015, u_time * 0.003 + flow * 1.2 + v_position.y * 0.6));
  float fast = snoise(place * 4.3 - vec2(u_time * 0.004, u_time * 0.0023));

  // The game puts all its textures side by side in one row, so the picture may only be bent up and
  // down; bending it sideways would read the neighbouring texture.
  vec2 at = vec2(v_texCoords.x, v_texCoords.y + (slow * 0.7 + fast * 0.3) * c_ripple);
  vec4 surface = texture2D(u_texture, at);
  if (surface.a < 0.1) discard;

  vec2 below = vec2(v_texCoords.x, v_texCoords.y - slow * c_ripple + (0.002 - u_waterSpeed * 0.5) * u_time);
  vec3 body = mix(surface.rgb, texture2D(u_texture, below).rgb, c_depth);

  // v_eyeDistance comes from the game's vertex shader with its sign turned round.
  float away = clamp(-v_eyeDistance / 10.0, 0.0, 1.0);

  // Glints sit where the two sets of ripples peak together, and only show as far as the place is lit.
  float peaks = (slow * 0.5 + 0.5) * (fast * 0.5 + 0.5);
  float glint = smoothstep(0.55, 0.85, peaks);
  float lit = max(v_color.r, max(v_color.g, v_color.b));
  vec3 shine = (body * 0.6 + 0.4) * glint * c_glint * lit * (0.4 + 0.6 * away);

  vec3 colour = v_color.rgb * body * (1.0 + c_graze * away) + shine;

  // Lava: red well above blue marks it. A dark crust drifts slowly over it, split by bright cracks
  // that pulse; it gives its own light, so the level's light isn't applied to it.
  float molten = smoothstep(0.25, 0.55, body.r - body.b) * c_lava;
  if (molten > 0.0) {
    float crawl = u_time * 0.0006;
    float grain = snoise(place * 1.3 + vec2(crawl, -crawl * 0.7)) + 0.5 * snoise(place * 3.1 - vec2(crawl * 1.3, crawl));
    float cracks = pow(1.0 - min(abs(grain), 1.0), 5.0);
    float pulse = 0.75 + 0.25 * sin(u_time * 0.02 + grain * 5.0);
    vec3 crust = body * 0.45;
    vec3 hot = vec3(1.0, 0.5, 0.12) * 1.5 + body * 0.6;
    colour = mix(colour, mix(crust, hot, clamp(cracks * pulse * 1.3, 0.0, 1.0)), min(molten, 1.0));
  }

  // Falling water is left as it is: it faces the wrong way to mirror a room.
  if (u_sceneOn > 0.5 && u_waterSpeed == 0.0) {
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
    vec3 facing = normalize(u_toView * vec3(-tiltX * steep * c_waves, 1.0, -tiltZ * steep * c_waves));

    // Lava and the like glow and are not seen into: red well above blue marks them.
    float solid = smoothstep(0.25, 0.55, body.r - body.b);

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
    float mirroring = glance * mirror.a * c_mirror * (1.0 - solid * 0.8);

    colour = mix(under, mirror.rgb, mirroring) + shine * (1.0 - mirroring);

    if (u_sceneOn > 1.5) {   // the code half's way of showing one part alone, for checking
      colour = u_sceneOn < 2.5 ? mirror.rgb * mirror.a : vec3(ripples);
      gl_FragColor = vec4(colour, 1.0);
      return;
    }
  }

  gl_FragColor = mix(u_FogColor, vec4(colour, surface.a), v_fogFactor);
}
