// Delver HD: a waterfall's own sheet of water (see hd-fall.vert). The sheet is real: it leaves the lip level
// with the pool, bends over and falls clear of the rock, so its outline is that of falling water and not of
// the flat face behind it. Where the water is too thin to be more than a film it is not drawn at all, and the
// wet rock shows through from behind (the game's face, which water.frag draws as rock while this is here).
// Towards an end of the fall that is free the sheet draws in as it drops and parts into loose strands.
//
// The water is drawn from when each part of it came over the lip, as water.frag's flat fall is, so the two
// agree: keep waterBack and the numbers over it the same in both files.
#ifdef GL_ES
precision mediump float;
#endif

uniform vec4 u_FogColor;
uniform float u_time;
uniform vec3 u_eyeAt;

varying vec3 v_at;
varying vec3 v_out;
varying vec2 v_fall;
varying vec2 v_ends;
varying vec3 v_drop;
varying vec4 v_round;
varying float v_otherWay;
varying vec3 v_light;
varying float v_fogFactor;

const float c_fallSpeed = 1.0; // how fast waterfalls rush down (the same in water.frag and hd-fall.frag; keep the two the same); less is slower and dreamier, more is wilder

const float WFALL_V0 = 1.0;      // tiles a second over the lip, by fallClock
const float WFALL_G = 6.0;       // and how fast it quickens
const float WFALL_DEEP = 0.13;   // how far the thickest strand stands out from the thinnest, in tiles

float chanceAt(vec2 square) {
  return fract(sin(dot(square, vec2(113.5, 271.9))) * 43758.5453);
}

// Smooth noise from 0 to 1.
float grainOnly(vec2 at) {
  vec2 square = floor(at), f = at - square;
  vec2 u = f * f * (3.0 - 2.0 * f);
  return mix(mix(chanceAt(square), chanceAt(square + vec2(1.0, 0.0)), u.x),
             mix(chanceAt(square + vec2(0.0, 1.0)), chanceAt(square + vec2(1.0, 1.0)), u.x), u.y);
}

// The clock the water falls by, in seconds. The game hands a model its clock in plain seconds, not 62 times over
// as it does water (so water.frag divides by that, and here it would make the water hang all but still).
float fallClock() {
  return u_time * c_fallSpeed;
}

// How far back from the front of the fall its surface stands at a place on it: 0 at the thickest of a strand,
// 1 where there is no water to speak of. what: how far it stands out (x), how white it is with air (y), and
// its fine grain (z).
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

// The same, a little further along the lip or down. Round an outer corner it goes over from the water of the
// one side to that of the next.
float sheetBack(float further, float below, float seconds, out vec3 what) {
  float back = waterBack(v_fall.x + further, below, seconds, true, what);
  if (v_round.y > 0.0) {
    vec3 next;
    float nextBack = waterBack(v_round.x + further * v_otherWay, below, seconds, true, next);
    back = mix(back, nextBack, v_round.y);
    what = mix(what, next, v_round.y);
  }
  return back;
}

void main() {
  float seconds = fallClock();
  float below = max(v_fall.y, 0.0);
  float total = max(v_drop.x, 0.1), reach = max(v_drop.y, 0.001), down = clamp(v_drop.z, 0.0, 1.0);

  vec3 what;
  float back = sheetBack(0.0, below, seconds, what);

  // As much water spread over more of the fall is thinner: one sheet at the lip, it parts as it quickens, and
  // where it is thinnest there is none. (The flat fall of water.frag keeps more of it: its gaps are painted,
  // and these are real, with the rock seen through them.)
  float thin = WFALL_V0 / sqrt(WFALL_V0 * WFALL_V0 + 2.0 * WFALL_G * below);
  float cut = 0.55 * (1.0 - thin);
  // Round a corner it has further to spread, and is thinner still.
  cut += v_round.y * (1.0 - v_round.y) * down * 0.9;
  float stands = clamp((what.x - cut) / (1.0 - cut), 0.0, 1.0);
  // A free end draws in as the water quickens, unevenly, and is the first to part into strands: the thinner
  // of them give out sooner than the thicker, so the end is ragged.
  float ragged = grainOnly(vec2(v_fall.x * 3.0 + 31.0, (seconds - (1.0 / thin - 1.0) * WFALL_V0 / WFALL_G) * 1.3));
  float end = min(v_ends.x, v_ends.y) - (0.012 + (0.06 + 0.1 * ragged) * (1.0 - thin));
  stands *= smoothstep(0.0, 0.2, end);
  // Falling water is no smooth cloth: it is full of drops and air, drawn out downwards, and the finest of that
  // tears small holes in it where it is thin. Left out where it is too far off to be told.
  float left = seconds - (1.0 / thin - 1.0) * WFALL_V0 / WFALL_G;
  float near = 1.0 - smoothstep(0.003, 0.01, length(vec2(dFdx(v_fall.x), dFdy(v_fall.x))));
  float drops = 0.6 * grainOnly(vec2(v_fall.x * 70.0, left * 30.0)) + 0.4 * grainOnly(vec2(v_fall.x * 150.0 + 9.0, left * 58.0));
  drops = mix(0.5, drops, near);
  stands -= (1.0 - thin) * 0.75 * (1.0 - smoothstep(0.2, 0.5, drops)) * (1.0 - 0.6 * stands);
  // Just short of the pool it is all spray: it breaks up a little before it lands.
  stands *= 1.0 - 0.45 * smoothstep(0.1, 0.0, total - below) * (1.0 - what.z);
  if (stands < 0.07) discard;

  // The sheet's own frame: out from the rock, along the lip (the way its measure runs), and up. It leaves the
  // lip level and steepens: at any point it runs down its curve, and faces squarely out of it.
  vec3 away = normalize(v_out);
  vec3 up = vec3(0.0, 1.0, 0.0);
  vec3 along = normalize(vec3(v_round.z, 0.0, v_round.w));
  vec3 run = normalize(away * reach - up * (2.0 * total * down));
  vec3 square = normalize(away * (2.0 * total * down) + up * reach);

  // Which way the water faces there: the sheet's own facing, turned by how the water's thickness changes a
  // little way on each way (further down than across: it is drawn out downwards).
  float fine = max(length(dFdx(v_fall)), length(dFdy(v_fall)));
  float sharp = 1.0 - smoothstep(0.02, 0.07, fine);   // how much of the fine detail can still be told this far off
  vec3 spare;
  vec2 slope = vec2((sheetBack(0.012, below, seconds, spare) - back) / 0.012,
                    (sheetBack(0.0, below + 0.04, seconds, spare) - back) / 0.04) * WFALL_DEEP * (0.35 + 0.65 * sharp);
  // Light goes into white water and comes out every way, so its shape shows less than that of clear water.
  slope = clamp(slope * mix(2.2, 0.8, what.y), -4.0, 4.0);
  vec3 facing = normalize(square + along * slope.x + run * slope.y);
  vec3 view = normalize(u_eyeAt - v_at);
  // Seen from behind (from between the sheet and the rock) it is lit as from in front.
  if (dot(square, view) < 0.0) facing = -facing;
  float towards = max(dot(facing, view), 0.0);
  // What lights the room comes from above: down onto the fall, and in at it from out in the room.
  vec3 sun = normalize(along * 0.15 + up * 0.8 + away * 0.58);
  float lightOn = max(dot(facing, sun), 0.0);
  float shine = max(dot(facing, normalize(sun + view)), 0.0);
  shine *= shine; shine *= shine; shine *= shine; shine *= shine; shine *= shine;
  float glance = 1.0 - towards;
  glance *= glance * glance;

  // White water scatters what light there is, so it shows pale even where the place is dim.
  float amount = dot(v_light, vec3(0.3333));
  vec3 lit = mix(vec3(max(amount * 1.6, 0.18)), v_light * 1.6, 0.35);
  float airy = what.y;
  // Where it is full of air it is white, brighter where it faces the light and where it is thick. Where it is
  // not, it is glass: dark, with the room's light glancing off it.
  vec3 white = vec3(0.85, 0.9, 0.95) * lit * (0.75 + 0.35 * lightOn) * (0.6 + 0.4 * stands) * (0.5 + what.z) * (0.5 + drops) + lit * shine * 0.12;
  vec3 glass = vec3(0.09, 0.16, 0.19) * lit * (0.5 + 0.5 * stands) + lit * (0.45 * glance + 1.3 * shine);
  vec3 colour = mix(glass, white, airy);
  // The rim of a strand is thin: clearer, and darker for it.
  colour = mix(mix(glass, colour, 0.55), colour, smoothstep(0.07, 0.22, stands));
  // Glints running down it.
  float glint = what.z * what.z;
  colour += lit * glint * glint * what.z * 0.7 * airy * sharp;
  // Whitest at its foot, where it strikes the pool and is all air.
  float foot = exp(-max(total - below, 0.0) * 5.0);
  colour = mix(colour, vec3(0.85, 0.9, 0.95) * lit, foot * 0.6);

  gl_FragColor = mix(u_FogColor, vec4(colour, 1.0), v_fogFactor);
}
