// Delver HD: walls, floors, ceilings and 3D models, lit per pixel with relief and shine.
// See hd-lighting.glsl.txt for how it works.
#ifdef GL_ES
#extension GL_OES_standard_derivatives : enable
precision mediump float;
#endif

uniform sampler2D u_texture;
uniform vec4 u_FogColor;
uniform float u_time;
// Set only for a magic item made solid (the hd-magic-item shaders): the colour of its glint; 0 otherwise.
uniform vec4 u_magic_color;
uniform mat4 u_projectionViewMatrix;

uniform vec4 u_LightColors[{{MAX_DYNAMIC_LIGHTS}}];
uniform vec3 u_LightPositions[{{MAX_DYNAMIC_LIGHTS}}];
uniform int u_UsedLights;

// From the mod's code half: where the nearest of the level's fixed lights are (torches, lamps), their
// colour, and in the colour's alpha their range. Without the code half the count stays 0.
uniform vec3 u_FixedAt[8];
uniform vec4 u_FixedColour[8];
uniform float u_FixedCount;

// Also from the code half, when a texture mod came with them (the Minecraft pack converter writes
// them from packs that have such maps): for the sheet being drawn, which way each texel tilts and
// how it shines. The normal map's alpha is 0 on a texture that has no maps of its own.
uniform sampler2D u_normalMap;
uniform sampler2D u_shineMap;
uniform float u_pbrOn;
// From the code half: 1 when the picture keeps light past full brightness (the HD filter tones it down), so it isn't rolled off here.
uniform float u_hdr;
// From the code half: the sheet being drawn from, in pixels across and up, and how wide one of its
// textures is; 0 when unknown, and the sheet is then sampled as the game samples it.
uniform vec3 u_sheetSize;
// From the code half: what lies near each tile round the eye, one texel a tile: red how near water is
// (1 on it, a quarter less each tile away), green how high that water's surface is (8 tiles down to 8 up),
// blue how near lava is, alpha 1 under open sky. u_fieldOrigin is the level place of its corner, and 1
// when there is one.
uniform sampler2D u_fieldMap;
uniform vec3 u_fieldOrigin;
// From the code half: the light lit stone throws back, spread through open tiles round the eye, one texel
// a tile, in half its strength; its alpha is how open each tile is (how far one sees from it, less under a
// low roof). u_spreadOrigin is the level place of its corner, and 1 when there is one.
uniform sampler2D u_spreadMap;
uniform vec3 u_spreadOrigin;
// The level's ambient light, which the game adds to every corner's light (the vertex shader's own uniform).
uniform vec4 u_AmbientColor;

// From the code half, for an enemy made solid (it is drawn with a copy of this shader of its own, hd-monster);
// all 0 for everything else. u_figure: 1 the enemy, 2 the ink line round it. u_figurePlace: from the model to
// the level. The looks are chosen in sprite.frag, with those of flat enemies, and handed on: backlight, cel
// shading, pop, comic dots; then light from the side, rim light, and 1 when it is on paper or card.
// u_figureSize: how many pixels across its picture is, how many of them make one of a 16-pixel picture's, and
// how many of those make a tile of the model.
uniform float u_figure;
uniform mat4 u_figurePlace;
uniform vec4 u_figureLook;
uniform vec3 u_figureLight;
uniform vec3 u_figureSize;

varying vec4 v_color;
varying vec2 v_texCoords;
varying float v_fogFactor;
varying float v_eyeDistance;
varying vec3 v_place;
varying float v_lightMask;
varying float v_hasUp;

const float c_epsilon = 1.0 / 256.0;

// ---- The strength of each effect. 0 switches one off. ----
// How much of a moving light a surface catches when turned away from it. Delver's own lighting ignores
// which way a surface faces, so this stays well above zero to keep rooms as bright as they were.
const float c_minFacing = 0.4;
// Relief: how deep the light and dark of a texture are taken to be, in tiles.
const float c_relief = 0.05;
// How strongly relief shows in the level's fixed light where nothing says which way it comes from.
const float c_fixedRelief = 0.6;
// The same where the code half says where the torches are, and how bright their highlights are
// beside a moving light's.
// With a pack's own maps: how strongly its relief shows, and how brightly its glowing parts glow.
// 1 uses the maps as drawn, as Minecraft's shader packs do; more makes every texel's tilt a light or
// dark square.
const float c_mapRelief = 1.0;
const float c_mapGlow = 0.7;
// How deep, in tiles, a texture whose maps carry depth is drawn, from its highest texel to a texel at
// the bottom of the depth scale; 0 draws it flat. Minecraft's shader packs use about a tenth of a block.
const float c_depthMap = 0.12;
// How dark the parts of such a texture are where its own raised parts stand between them and the
// torches and moving lights (bricks shading their mortar, cobbles their undersides).
const float c_depthShadow = 0.7;
const float c_torchRelief = 2.6;
const float c_torchShine = 1.0;
// How much a surface's brightness depends on whether it faces the torches: 0 leaves the game's flat
// light, 1 makes a surface turned away from every torch half as bright.
const float c_torchFacing = 0.8;
// Light added close to a torch, pixel by pixel, where the game's own light is smeared between corners.
const float c_torchGlow = 0.18;
// How much brighter a surface facing up is, and darker one facing down.
const float c_upLight = 0.10;
// Shine: how bright the highlight from a moving light is, and how tight (higher is smaller).
const float c_shine = 0.4;
const float c_gloss = 28.0;
// How big a flame is, in tiles, for the highlight it makes: a flame is not a point, so close to one the
// highlight on anything glossy is a patch its size, not a pinprick, and it tightens with distance. 0 takes
// every light as a point.
const float c_flameSize = 0.14;

// The level's own light (its lamps and torches, baked in). How much of its colour it keeps: 1 is the
// game's (orange torches, blue lamps), 0 makes it white. And its contrast: above 1, dim places grow
// darker while well-lit ones stay as bright, so light falls off faster and shade is deeper, as in
// daylight. Lights that move (a carried torch, fireballs, the glow of lava) keep their own colour.
const float c_lightColour = 1.0;
const float c_lightContrast = 1.0;
const float c_highlights = 1.0;   // how softly light past full brightness rolls off, so stone by a torch keeps its detail; 0 cuts it off as the game does
const float c_hdrBright = 2.0;   // with the HD filter's c_hdr: how many times brighter than its picture a thing that gives light is drawn, so it outshines a lit wall and glows by it; 1 leaves it as bright as its picture

// How smoothly a texture's pixels meet: 1 blends the line between two of them over one pixel of the
// screen, so slanted lines in a texture (mortar, cracks) are smooth instead of stepped and distant ones
// don't sparkle, while each texture pixel stays crisp inside; 0 is the game's hard pixels. Needs the
// code half, which lets the sheet be read smoothly.
const float c_texSmooth = 1.0;

// Light by texture pixel: 1 lights each pixel of a wall or floor texture as one, from its middle, so the
// light and its edges (round a torch, along a corner) fall in the art's own blocky steps and don't crawl
// across it as you move; 0 lights it smoothly, screen pixel by screen pixel. Needs the code half.
const float c_texelLight = 1.0;

// Stone beside water: 1 draws it wet (darker, richer, glossy, its hollows filled first) from the water's
// edge to about a tile away and a little way up the walls; 0 leaves it dry. Needs the code half.
const float c_damp = 1.0;
// The rippling light water throws on the walls and ceiling over it, as bright as the place is lit; 0 is
// none. Needs the code half.
const float c_waterLight = 1.0;
// Soot: how black a flame makes the wall over it and the ceiling above it. Needs the code half.
const float c_soot = 1.0;
// Worn stone: how much walls, floors and ceilings vary from patch to patch, a couple of tiles across, a
// little lighter and warmer here, darker and cooler there, so that one texture laid over a whole room
// looks less the same everywhere. 0 leaves every tile alike.
const float c_spread = 0.2;     // light passed on between surfaces across the level: lit stone lights what is round it, round corners but not through walls (needs the code half); 0 is none
const float c_mapShade = 0.5;   // shade in closed-in places from the level's map: corridors, alcoves, small rooms and under low roofs are darker, whatever is on screen (needs the code half); 0 is none
const float c_worn = 1.0;

// The step relief is measured over, in tiles: one texel of a 32-pixel texture.
const float c_step = 1.0 / 32.0;

// The light, with the colour and contrast chosen above.
// How light past full brightness is rolled off: unchanged up to 0.8, then easing towards 1.
vec3 rolledOff(vec3 c) {
    vec3 over = max(c - 0.8, 0.0);
    return min(c, 0.8) + 0.2 * (1.0 - exp(-over / 0.2));
}

vec3 graded(vec3 light) {
    float amount = dot(light, vec3(0.299, 0.587, 0.114));
    return mix(vec3(amount), light, c_lightColour) * pow(max(amount, 0.0001), c_lightContrast - 1.0);
}

// The sheet read at a place, smoothed as c_texSmooth says: inside a texture pixel the read lands on
// its middle and is that pixel's colour; only within a screen pixel of the line to the next does it
// slide across, blending the two. Kept inside the texture's own cell of the sheet, so nothing of the
// texture beside it bleeds in.
// How many tiles up one of the sheet's textures reaches (the sheet's rowScale: 2 for Doom Delver's walls,
// 1 for the game's own): its strip is that many textures tall to one across. 1 when the sheet is unknown.
float sheetRows() {
    return u_sheetSize.z > 0.0 ? u_sheetSize.y / u_sheetSize.z : 1.0;
}

vec4 sheetAt(vec2 at) {
    if (u_sheetSize.x <= 0.0) return texture2D(u_texture, at);
    vec2 texel = at * u_sheetSize.xy;
    vec2 seam = floor(texel + 0.5);
    // How much of the texture a screen pixel covers is taken from the surface, not from at: where it is drawn
    // with depth, at jumps from one pixel of the texture to another at every edge.
    vec2 across = max(fwidth(v_texCoords * u_sheetSize.xy) * c_texSmooth, vec2(0.0001));
    vec2 inside = seam + clamp((texel - seam) / across, -0.5, 0.5);
    float first = floor(texel.x / u_sheetSize.z) * u_sheetSize.z;
    inside.x = clamp(inside.x, first + 0.5, first + u_sheetSize.z - 0.5);
    return texture2D(u_texture, inside / u_sheetSize.xy);
}

float height(vec2 at) {
    return dot(texture2D(u_texture, at).rgb, vec3(0.299, 0.587, 0.114));
}

// Simplex noise, as the water's shader has it (Ian McEwan, Ashima Arts; MIT licence,
// https://github.com/ashima/webgl-noise): for the light off water, which is the light on its bed.
vec3 mod289(vec3 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
vec2 mod289(vec2 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
vec3 permute(vec3 x) { return mod289(((x * 34.0) + 1.0) * x); }
float snoise(vec2 v) {
    const vec4 C = vec4(0.211324865405187, 0.366025403784439, -0.577350269189626, 0.024390243902439);
    vec2 i = floor(v + dot(v, C.yy));
    vec2 x0 = v - i + dot(i, C.xx);
    vec2 i1 = (x0.x > x0.y) ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
    vec4 x12 = x0.xyxy + C.xxzz;
    x12.xy -= i1;
    i = mod289(i);
    vec3 p = permute(permute(i.y + vec3(0.0, i1.y, 1.0)) + i.x + vec3(0.0, i1.x, 1.0));
    vec3 m = max(0.5 - vec3(dot(x0, x0), dot(x12.xy, x12.xy), dot(x12.zw, x12.zw)), 0.0);
    m = m * m;
    m = m * m;
    vec3 x = 2.0 * fract(p * C.www) - 1.0;
    vec3 h = abs(x) - 0.5;
    vec3 ox = floor(x + 0.5);
    vec3 a0 = x - ox;
    m *= 1.79284291400159 - 0.85373472095314 * (a0 * a0 + h * h);
    vec3 g;
    g.x = a0.x * x0.x + h.x * x0.y;
    g.yz = a0.yz * x12.xz + h.yz * x12.yw;
    return 130.0 * dot(m, g);
}

// A place in the sheet kept inside one texture of its row of textures (cells across it; 0 when the
// sheet isn't laid out that way).
vec2 inCell(vec2 at, float cells, float cell) {
    if (cells > 0.0) at.x = (cell + fract(at.x * cells - cell)) / cells;
    return at;
}

// How deep one pixel of the sheet lies, by its maps: 0 at the surface, 1 at the bottom of the depth scale.
float layOf(vec2 texel, float cells, float cell) {
    return 1.0 - texture2D(u_shineMap, inCell((texel + 0.5) / u_sheetSize.xy, cells, cell)).a;
}

// How far, across the screen, the middle of the texture pixel being drawn is from here: anything that
// runs smoothly over the surface, moved by that much, is as it is at that middle. Nothing where the
// texture's pixels are smaller than a couple of the screen's, where it would only shimmer. away is how
// far off that middle is in the sheet's pixels (where the texture is drawn with depth, of the pixel met).
vec2 toTexelMiddle(vec2 away) {
    if (c_texelLight <= 0.0 || u_sheetSize.x <= 0.0) return vec2(0.0);
    vec2 tx = dFdx(v_texCoords * u_sheetSize.xy), ty = dFdy(v_texCoords * u_sheetSize.xy);
    float det = tx.x * ty.y - tx.y * ty.x;
    if (abs(det) < 1e-8) return vec2(0.0);
    float onScreen = 1.0 / max(length(tx), length(ty));   // screen pixels to a texture pixel
    float amount = c_texelLight * smoothstep(1.5, 3.0, onScreen);
    vec2 apart = away * amount;
    // The screen step that moves the texture by that much: the inverse of [tx ty].
    return vec2(ty.y * apart.x - ty.x * apart.y, -tx.y * apart.x + tx.x * apart.y) / det;
}

// A highlight's strength, from the way halfway between the light and the eye: as a point of light looks on
// a surface wide or tight (wide 0 to 1). Kept clear of pow(0, 0), which is NaN on graphics cards: a light
// right against a surface makes wide 1 (the power 0), and a surface turned from it makes the base 0. One
// NaN pixel was spread by the game's glow blur into a black rectangle once the picture kept half floats.
float glintOf(vec3 normal, vec3 halfway, float wide) {
    float long_ = length(halfway);
    float towards = long_ > 0.0001 ? max(dot(normal, halfway / long_), 0.0) : 0.0;
    return towards > 0.0 ? pow(towards, max(2.0 / (wide * wide) - 2.0, 0.0)) : 0.0;
}

// Whether a solid enemy's picture is solid at a pixel of it (from its top left). The picture is the upper
// half of its texture; the paper or card round it, marked by an alpha just short of full, doesn't count.
float figureAt(vec2 pixel) {
    if (pixel.x < 0.0 || pixel.y < 0.0 || pixel.x >= u_figureSize.x || pixel.y >= u_figureSize.x) return 0.0;
    return step(0.998, texture2D(u_texture, (floor(pixel) + 0.5) / vec2(u_figureSize.x, u_figureSize.x * 2.0)).a);
}

void main() {
    vec4 tex_Color = sheetAt(v_texCoords);
    if (tex_Color.a < c_epsilon) discard;
    if (u_figure > 1.5) {
        gl_FragColor = mix(u_FogColor, vec4(0.035, 0.025, 0.02, 1.0), v_fogFactor);
        return;
    }
    if (u_figure > 0.5) {
        if (u_figureLook.z > 0.0) {
            float grey = dot(tex_Color.rgb, vec3(0.299, 0.587, 0.114));
            vec3 rich = mix(vec3(grey), tex_Color.rgb, 1.0 + 0.45 * u_figureLook.z);
            tex_Color.rgb = clamp((rich - 0.45) * (1.0 + 0.2 * u_figureLook.z) + 0.45, 0.0, 1.0);
        }
        // Paper has a grain.
        if (u_figureLight.z > 0.5) tex_Color.rgb *= 0.96 + 0.08 * fract(sin(dot(floor(v_place.xy * u_figureSize.z * 3.0), vec2(127.1, 311.7))) * 43758.5453);
    }

    // The camera's matrix by rows. The game gives light positions multiplied by it (without the divide),
    // and the eye is the one place it sends to the middle of the screen at no distance.
    mat4 m = u_projectionViewMatrix;
    vec3 row0 = vec3(m[0][0], m[1][0], m[2][0]);
    vec3 row1 = vec3(m[0][1], m[1][1], m[2][1]);
    vec3 row2 = vec3(m[0][2], m[1][2], m[2][2]);
    vec3 row3 = vec3(m[0][3], m[1][3], m[2][3]);
    vec4 shift = m[3];

    vec3 cross13 = cross(row1, row3);
    float eyeScale = dot(row0, cross13);
    vec3 eye = (-shift.x * cross13 - shift.y * cross(row3, row0) - shift.w * cross(row0, row1)) / eyeScale;
    vec3 toEye = normalize(eye - v_place);

    // The surface's own normal, from how the position changes across the screen, turned to face the eye.
    vec3 acrossX = dFdx(v_place);
    vec3 acrossY = dFdy(v_place);
    vec3 face = cross(acrossX, acrossY);
    float faceSize = length(face);
    face = faceSize > 0.0 ? face / faceSize : toEye;
    if (dot(face, toEye) < 0.0) face = -face;

    // Relief. Which way the texture's two directions run along the surface comes from how the texture
    // position changes across the screen; the texture's brightness one step either side gives a slope.
    vec3 normal = face;
    float mapped = 0.0;     // 1 where the texture has maps of its own
    float openMap = 1.0;    // how open to light its map says this texel is
    vec3 r1 = cross(acrossY, face);
    vec3 r2 = cross(face, acrossX);
    float det = dot(acrossX, r1);
    float pixel = max(length(acrossX), length(acrossY));
    // Far away a texel is smaller than a pixel and relief would only shimmer.
    // Depth. A texture whose maps say how deep each texel lies (the shine map's alpha: 255 at the
    // surface, less further in) is drawn as if it had that depth: the line of sight is followed down
    // into the surface until it meets it, and the texture is read there. Bricks then stand proud of
    // their mortar, and slide over it a little as the eye moves. Each pixel of the texture is a square post
    // with a flat top: the line goes from one to the next and meets a top or a side exactly, so a side is one
    // solid face however near the eye is. (Going down in even steps instead left a side in thin layers.)
    vec2 uv = v_texCoords;
    vec2 toMiddle = floor(v_texCoords * u_sheetSize.xy) + 0.5 - v_texCoords * u_sheetSize.xy;
    float sunk = 0.0;
    // Kept for the shadows cast inside the surface, further down.
    float depthOn = 0.0;
    vec3 gradU = vec3(0.0), gradV = vec3(0.0);
    float cells = 0.0, cell = 0.0, depthFade = 0.0;
    vec2 met = vec2(0.0), post = vec2(0.0), open = vec2(0.0);   // in the sheet's pixels: where it was met, the post met, the one the line came from
    float onSide = 0.0;     // 1 on the side of a post that stands clear of the one before it
    float foot = 0.0;       // and how far down that side: 0 at its top, 1 at its foot
    vec3 sideFace = face;   // which way that side faces
    if (u_pbrOn > 0.5 && c_depthMap > 0.0 && v_hasUp > 0.5 && abs(det) > 1e-12 && pixel < 0.05 && u_sheetSize.x > 0.0
            && texture2D(u_normalMap, v_texCoords).a > 0.5) {
        vec2 ddx = dFdx(v_texCoords);
        vec2 ddy = dFdy(v_texCoords);
        gradU = (r1 * ddx.x + r2 * ddy.x) / det;
        gradV = (r1 * ddx.y + r2 * ddy.y) / det;
        float perU = length(gradU);
        // The sheet is one row of textures; a line of sight that leaves a texture's side comes back in
        // at its other side, as it would on a wall of them.
        cells = abs(length(gradV) * sheetRows() - 1.0) < 0.25 ? exp2(floor(log2(1.0 / max(perU, 1e-6)) + 0.5)) : 0.0;
        cell = floor(v_texCoords.x * cells);
        depthFade = 1.0 - smoothstep(0.025, 0.05, pixel);
        float straight = max(dot(toEye, face), 0.4);
        vec3 aside = (face * dot(toEye, face) - toEye) / straight * c_depthMap * depthFade;
        vec2 whole = vec2(dot(gradU, aside), dot(gradV, aside));
        vec2 from = v_texCoords * u_sheetSize.xy;
        vec2 run = whole * u_sheetSize.xy;                          // how far along the line has gone by the bottom of the scale
        vec2 way = vec2(run.x < 0.0 ? -1.0 : 1.0, run.y < 0.0 ? -1.0 : 1.0);
        vec2 each = 1.0 / max(abs(run), vec2(0.00001));             // how far down it goes from one post to the next, each way
        post = floor(from);
        vec2 next = (way * (post - from) + max(way, 0.0)) * each;   // how far down it is when it leaves this one, each way
        vec2 turn = vec2(0.0);
        float down = 0.0, lay = layOf(post, cells, cell), lastLay = lay;
        for (int i = 0; i < 96; i++) {
            float leaves = min(next.x, next.y);
            if (lay <= leaves) break;       // it meets this post: its side on the way in, or its top before it is past
            turn = next.x < next.y ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
            down = leaves;
            next += turn * each;
            post += turn * way;
            lastLay = lay;
            lay = layOf(post, cells, cell);
        }
        sunk = max(down, lay);
        open = down > lay ? post - turn * way : post;
        met = from + run * sunk;
        // On a side, exactly on it: a hair to either way and the side would shade itself here and there.
        if (down > lay) met = mix(met, post + max(-way, 0.0), turn);
        // Whether it stands clear of the post before it: where heights run smoothly from pixel to pixel (a
        // detailed pack's) there are no sides to speak of, only a slope.
        float clear = smoothstep(0.02, 0.08, lastLay - lay);
        onSide = down > lay ? clear : 0.0;
        foot = clamp((down - lay) / max(lastLay - lay, 0.001), 0.0, 1.0);
        sideFace = turn.x > 0.5 ? -way.x * gradU / max(perU, 0.00001) : -way.y * gradV / max(length(gradV), 0.00001);
        // Its colour. A side is all its own post's, and so is the edge where side and top meet.
        vec2 inside = clamp(met, post + 0.001, post + 0.999);
        vec2 middle = post + 0.5;
        inside = mix(inside, middle + way * max(way * (inside - middle), 0.0), turn * clear);
        uv = inCell(inside / u_sheetSize.xy, cells, cell);
        depthOn = 1.0;
        tex_Color = sheetAt(uv);
        // Its top and its side are lit as one, as they are at the middle of its top.
        toMiddle = middle - (from + run * lay);
    }

    // The game's light, the place and the way to the eye, as they are at the middle of the texture pixel
    // drawn here.
    vec2 snap = toTexelMiddle(toMiddle);
    vec3 place = v_place + dFdx(v_place) * snap.x + dFdy(v_place) * snap.y;
    vec3 baked = max(v_color.rgb + dFdx(v_color.rgb) * snap.x + dFdy(v_color.rgb) * snap.y, 0.0);
    toEye = normalize(eye - place);

    // Water near by. Stone beside it is wet: from the water's edge to about a tile away, and a little way
    // up the walls that stand in it; the dark hollows of a texture (mortar, cracks) fill first, so the
    // edge of the wet follows the stones. And over the water its light plays on walls and ceilings: the
    // bright lines on its bed, thrown up. Both are worked out at the middle of each texture pixel.
    float damp = 0.0;
    float lapped = 0.0;
    if (u_fieldOrigin.z > 0.5 && v_hasUp > 0.5 && (c_damp > 0.0 || c_waterLight > 0.0)) {
        // A little out from the surface, so a wall reads the open tile in front of it.
        vec2 onMap = (place.xz + face.xz * 0.1 - u_fieldOrigin.xy) / 64.0;
        vec4 field = (onMap.x > 0.0 && onMap.y > 0.0 && onMap.x < 1.0 && onMap.y < 1.0) ? texture2D(u_fieldMap, onMap) : vec4(0.0);
        if (field.r > 0.3) {
            float above = place.y - (field.g * 16.0 - 8.0);
            float hollow = 0.5 - dot(tex_Color.rgb, vec3(0.299, 0.587, 0.114));
            // Its edge wanders, as a wet patch's does, rather than running straight along the tiles.
            float wander = snoise(place.xz * 1.7) * 0.07 + snoise(place.xz * 5.3 + 3.1) * 0.03;
            damp = smoothstep(0.66, 0.9, field.r + hollow * 0.35 + wander) * (1.0 - smoothstep(0.1, 0.5, above))
                 * smoothstep(-0.9, -0.5, above) * min(c_damp, 1.0) * tex_Color.a;
            // Not on floors (the light comes from below), and not so far off that it would only sparkle.
            float reach = smoothstep(0.45, 0.8, field.r) * smoothstep(0.0, 0.12, above) * (1.0 - smoothstep(1.2, 2.6, above))
                        * (1.0 - smoothstep(0.35, 0.8, face.y)) * (1.0 - smoothstep(0.03, 0.08, pixel));
            if (reach > 0.0 && c_waterLight > 0.0) {
                vec2 q = abs(face.y) > 0.5 ? place.xz : vec2(place.x * face.z - place.z * face.x, place.y);
                float t = u_time * 62.0;
                float lineA = abs(snoise(q * 2.6 + vec2(t * 0.0021, -t * 0.0013)));
                float lineB = abs(snoise(q * 3.7 - vec2(t * 0.0017, t * 0.0024) + 7.3));
                lapped = pow(1.0 - min(lineA + lineB * 0.7, 1.0), 4.0) * reach * c_waterLight;
            }
        }
    }
    if (damp > 0.0) {
        float grey = dot(tex_Color.rgb, vec3(0.299, 0.587, 0.114));
        tex_Color.rgb = mix(tex_Color.rgb, max(mix(vec3(grey), tex_Color.rgb, 1.2), 0.0) * 0.74, damp);
    }
    float soot = 0.0;
    if (v_hasUp > 0.5 && (c_worn > 0.0 || c_soot > 0.0)) {
        // Where this is on its own surface: along a wall and up it, or across a floor.
        vec2 onFace = abs(face.y) > 0.5 ? place.xz : vec2(place.x * face.z - place.z * face.x, place.y);
        if (c_worn > 0.0) {
            float patchy = snoise(onFace * 0.6 + face.xz * 7.0 + face.y * 3.0) * 0.7 + snoise(onFace * 1.7 - face.xz * 5.0) * 0.3;
            tex_Color.rgb *= 1.0 + c_worn * patchy * vec3(0.14, 0.12, 0.085);
        }
        // Soot from the flames the shader is told of: the eight nearest lights, so only near the eye.
        float nearEye = 1.0 - smoothstep(8.0, 11.0, distance(place, eye));
        if (c_soot > 0.0 && u_FixedCount > 0.5 && nearEye > 0.0) {
            for (int i = 0; i < 8; i++) {
                if (float(i) < u_FixedCount) {
                    vec3 from = place - u_FixedAt[i];
                    float aside = length(from.xz);
                    if (from.y > 0.0 && from.y < 2.4 && aside < 1.0) {
                        // A lamp of magic burns nothing: only warm lights.
                        float warm = smoothstep(1.2, 1.8, u_FixedColour[i].r / max(u_FixedColour[i].b, 0.05));
                        // Up a wall, a tongue that widens as it rises and thins out, wider than the flame's own picture
                        // in front of it; on a ceiling, a round smudge.
                        float width = 0.3 + 0.22 * from.y;
                        float tongue = (1.0 - smoothstep(width * 0.3, width, aside)) * smoothstep(0.1, 0.45, from.y) * (1.0 - smoothstep(1.0, 2.2, from.y));
                        float smudge = (1.0 - smoothstep(0.15, 0.8, aside)) * (1.0 - smoothstep(0.9, 2.3, from.y));
                        soot = max(soot, warm * mix(tongue, smudge, smoothstep(0.4, 0.7, -face.y)) * (1.0 - smoothstep(0.3, 0.6, face.y)));
                    }
                }
            }
            // Taken off the lit colour at the end: so near a flame the stone is lit past full brightness,
            // and a darker stone would show no darker.
            if (soot > 0.0) soot = min(soot * (0.85 + 0.15 * snoise(onFace * 5.0)) * nearEye * min(c_soot, 1.5), 1.0);
        }
    }

    float relief = c_relief * v_lightMask * (1.0 - smoothstep(0.02, 0.06, pixel));
    if (relief > 0.0 && abs(det) > 1e-12) {
        vec2 dx = dFdx(v_texCoords);
        vec2 dy = dFdy(v_texCoords);
        vec3 alongU = (r1 * dx.x + r2 * dy.x) / det;
        vec3 alongV = (r1 * dx.y + r2 * dy.y) / det;
        float perTileU = length(alongU);
        float perTileV = length(alongV);
        if (perTileU > 0.0 && perTileV > 0.0) {
            float stepU = c_step * perTileU;
            float stepV = c_step * perTileV;
            float lowU = uv.x - stepU;
            float highU = uv.x + stepU;
            // The game puts a level's textures side by side in one row, one tile to a cell (a tall sheet's
            // cells reach up rowScale tiles), and a step past the edge of a cell would read the texture
            // next door. Models use other layouts.
            if (abs(perTileV * sheetRows() - 1.0) < 0.25) {
                float cells = exp2(floor(log2(1.0 / perTileU) + 0.5));
                float cell = floor(uv.x * cells);
                lowU = max(lowU, (cell + 0.002) / cells);
                highU = min(highU, (cell + 0.998) / cells);
            }
            float slopeU = height(vec2(highU, uv.y)) - height(vec2(lowU, uv.y));
            float slopeV = height(vec2(uv.x, uv.y + stepV))
                         - height(vec2(uv.x, uv.y - stepV));
            vec3 slope = (slopeU * alongU / perTileU + slopeV * alongV / perTileV) / (2.0 * c_step);
            vec4 shaped = u_pbrOn > 0.5 ? texture2D(u_normalMap, uv) : vec4(0.0);
            if (shaped.a > 0.5) {
                // The pack says which way this texel tilts: red across the texture, green up it.
                // Packs differ widely in how steep they make their maps: hand-made ones are gentle and are
                // strengthened here; machine-made ones can be near vertical, and no tilt is let past a limit.
                float nearby = relief / c_relief;
                vec2 tilt = (shaped.rg * 2.0 - 1.0) * c_mapRelief * nearby;
                tilt *= min(1.0, 0.55 / max(length(tilt), 0.0001));
                normal = normalize(face + alongU / perTileU * tilt.x - alongV / perTileV * tilt.y);
                mapped = 1.0;
                openMap = mix(1.0, shaped.b, 0.7 * nearby);
            } else {
                normal = normalize(face - relief * slope);
            }
        }
    }
    // The side of a raised pixel faces sideways, a little outwards so that it isn't lost in the dark.
    if (onSide > 0.0) normal = normalize(mix(normal, normalize(sideFace + face * 0.5), onSide * depthFade));

    // Water lying on a surface is level: where it is wet, relief counts for less.
    if (damp > 0.0) normal = normalize(mix(normal, face, 0.5 * damp));

    // How a texture with maps of its own shines, read as Minecraft's shader packs read the maps: red is
    // smoothness, from which comes the highlight's size; green is how much light the surface mirrors
    // straight on (stone about 4%), and from 230 up a metal, which mirrors its own colour. Rough stone
    // then has a faint, broad sheen and polished metal a small bright glint.
    vec4 shineMap = mapped > 0.5 ? texture2D(u_shineMap, uv) : vec4(0.0);
    // A texture with no maps (in practice the mod's own models: items lying about, Doom's round things, the
    // gun in the hand) guesses what it is made of from its colour: a bright grey with little colour is steel,
    // a warm yellow gold or brass; the rest (cloth, skin, wood, paint) is matte.
    float guessed = 0.0;
    if (mapped < 0.5) {
        vec3 c = tex_Color.rgb;
        float most = max(c.r, max(c.g, c.b)), least = min(c.r, min(c.g, c.b));
        float colourful = (most - least) / max(most, 0.001);
        float steel = smoothstep(0.42, 0.62, most) * (1.0 - smoothstep(0.08, 0.2, colourful));
        float gold = smoothstep(0.4, 0.6, c.r) * step(c.b, c.g * 0.7) * step(c.g, c.r) * smoothstep(0.3, 0.45, c.g);
        guessed = max(steel, gold);
    }
    float rough = (1.0 - shineMap.r) * (1.0 - shineMap.r);
    float spread = max(rough * rough, 0.001);
    float gloss = mix(mix(c_gloss * 0.5, c_gloss * 2.5, guessed), clamp(2.0 / spread - 2.0, 1.0, 2000.0), mapped);
    gloss = mix(gloss, max(gloss, 80.0), damp);
    // How rough that is, as the width of the highlight a point of light makes.
    float spreadOut = sqrt(2.0 / (gloss + 2.0));
    float metal = mapped * smoothstep(0.85, 0.92, shineMap.g) + (1.0 - mapped) * guessed;
    float mirrors = mix(max(shineMap.g, 0.02), 1.0, metal);
    mirrors += (1.0 - mirrors) * pow(1.0 - max(dot(normal, toEye), 0.0), 5.0) * shineMap.r * shineMap.r;
    float mapShine = mirrors * (gloss + 2.0) / 8.0 * 4.0;

    // The level's fixed light, baked into the corners by the game. That says how bright a place is
    // but not where the light comes from. Where the code half has said where the torches are, relief
    // and shine follow them; elsewhere relief is shaded as if lit from the eye.
    vec3 light = baked;
    // Light passed on from the lit stone round about, and shade where the place is closed in, read a little
    // out from a wall so it reads the open tile in front of it. Only on what the level's light reaches (not
    // what glows of its own). The shade falls on the level's ambient light in full and on the light straight
    // from lamps by half, so a torch still lights its corridor; not on what is passed on, which already
    // stops at walls.
    if (u_spreadOrigin.z > 0.5 && (c_spread > 0.0 || c_mapShade > 0.0)) {
        vec2 onSpread = (place.xz + face.xz * 0.45 - u_spreadOrigin.xy) / 64.0;
        if (onSpread.x > 0.0 && onSpread.y > 0.0 && onSpread.x < 1.0 && onSpread.y < 1.0) {
            vec4 spreadHere = texture2D(u_spreadMap, vec2(onSpread.x, onSpread.y * 0.5));
            float closed = 1.0 - spreadHere.a;
            float mapShade = 1.0 - c_mapShade * closed * closed * v_lightMask;
            vec3 ambient = min(u_AmbientColor.rgb, light);
            light = ambient * mapShade + (light - ambient) * mix(1.0, mapShade, 0.5)
                + spreadHere.rgb * 2.0 * c_spread * v_lightMask;
        }
    }
    float fromEye = c_fixedRelief * (dot(normal, toEye) - dot(face, toEye));
    float fromTorches = 0.0;
    float known = 0.0;
    vec3 shine = vec3(0.0);
    // Where the light here mostly comes from, for the shadows cast inside the surface.
    vec3 aim = vec3(0.0);
    float aimed = 0.0;
    if (u_FixedCount > 0.5 && v_hasUp > 0.5) {
        float total = 0.0;
        float reach = 0.0;
        float turned = 0.0;
        vec3 glow = vec3(0.0);
        for (int i = 0; i < 8; i++) {
            if (float(i) < u_FixedCount) {
                vec3 toTorch = u_FixedAt[i] - place;
                float span = length(toTorch);
                vec3 direction = toTorch / max(span, 0.0001);
                // Roughly this torch's share of the light here: nearer and brighter count for more.
                float near = max(1.0 - span / u_FixedColour[i].a, 0.0);
                float strength = near * near * dot(u_FixedColour[i].rgb, vec3(0.3333));
                float facesIt = dot(face, direction);
                // For relief and shine a torch behind the surface counts for nothing, but one that
                // skims along it counts in full: that is where relief shows most.
                float share = strength * smoothstep(-0.15, 0.05, facesIt);
                reach += strength;
                turned += strength * min(facesIt, 0.0) * 0.5;
                total += share;
                aim += direction * share;
                aimed += share;
                float catches = max(dot(normal, direction), 0.0);
                fromTorches += share * (catches - max(facesIt, 0.0));
                float wide = min(spreadOut + c_flameSize * 0.5 / max(span, 0.3), 1.0);
                float glint = glintOf(normal, direction + toEye, wide);
                shine += u_FixedColour[i].rgb * share * glint * catches;
                // The pool is two tiles across whatever the light's range, and no brighter for a brighter light.
                float close = max(1.0 - span / min(u_FixedColour[i].a, 2.0), 0.0);
                glow += min(u_FixedColour[i].rgb, vec3(1.0)) * close * close * close * clamp(dot(normal, direction) * 0.7 + 0.3, 0.0, 1.0);
            }
        }
        known = clamp(total * 6.0, 0.0, 1.0);
        fromTorches = c_torchRelief * fromTorches / max(total, 0.02);
        // The code half can't tell what a wall hides; the baked light can, so these only show where
        // the game has lit the place.
        float lit = min(dot(baked, vec3(0.3333)) * 2.5, 1.0) * v_lightMask;
        shine *= c_torchShine * lit;
        // Surfaces turned away from the torches lose up to half their light; none gain any.
        float towards = turned / max(reach, 0.02);
        light *= mix(1.0, 1.0 + towards, c_torchFacing * clamp(reach * 6.0, 0.0, 1.0) * v_lightMask);
        light += min(glow, vec3(1.0)) * c_torchGlow * lit;
    }
    // A pack's maps say outright how a surface tilts, so they need less help than relief worked out from a picture.
    float shaping = c_upLight * normal.y * v_hasUp + mix(fromEye, fromTorches, known) * mix(1.0, 0.45, mapped);
    light *= max(1.0 + shaping * v_lightMask, 0.4) * openMap * (1.0 - 0.9 * sunk);

    light = graded(light);

    // The lights that move.
    if (u_UsedLights != 0) {
        vec3 cross12 = cross(row1, row2);
        vec3 cross20 = cross(row2, row0);
        vec3 cross01 = cross(row0, row1);
        float scale = dot(row0, cross12);
        for (int i = 0; i < {{MAX_DYNAMIC_LIGHTS}}; i++) {
            float range = u_LightColors[i].a;
            if (range != 0.0) {
                vec3 given = u_LightPositions[i] - shift.xyz;
                vec3 toLight = (given.x * cross12 + given.y * cross20 + given.z * cross01) / scale - place;
                // The game measures a light's reach in its own stretched space; keep its ranges.
                float reach = length(vec3(dot(row0, toLight), dot(row1, toLight), dot(row2, toLight))) / range;
                float falloff = v_lightMask / (1.0 + reach * reach);
                float span = length(toLight);
                vec3 direction = span > 0.0 ? toLight / span : normal;
                float facing = max(dot(normal, direction), 0.0);
                light += u_LightColors[i].rgb * falloff * mix(c_minFacing, 1.0, facing);
                float wide = min(spreadOut + c_flameSize * 0.5 / max(span, 0.3), 1.0);
                float glint = glintOf(normal, direction + toEye, wide);
                shine += u_LightColors[i].rgb * falloff * glint * facing;
                float bright = falloff * dot(u_LightColors[i].rgb, vec3(0.3333));
                aim += direction * bright;
                aimed += bright;
            }
        }
    }

    // The water's light: it gathers what light there is into bright lines, so it shows as the place is lit.
    light *= 1.0 + lapped * vec3(0.9, 1.05, 1.2) * 1.2;

    // Less light gets to a side than to a top, and least to its foot: what tells the two apart whatever lights them.
    float dimmed = onSide * depthFade * (0.18 + 0.32 * foot);

    // Shadows inside the surface. From where the line of sight met the surface, a line is followed
    // towards the light until it reaches the texture's top; where a raised part of the texture is in
    // the way, this texel is in its shadow.
    if (depthOn > 0.5 && c_depthShadow > 0.0 && aimed > 0.0 && sunk > 0.0) {
        vec3 towards = normalize(aim);
        float rise = dot(towards, face);
        if (rise > 0.02) {
            vec3 along = (towards - face * rise) / max(rise, 0.2) * c_depthMap * depthFade;
            vec2 slide = vec2(dot(gradU, along), dot(gradV, along));
            // A side turned from the light is in its own post's shadow, and one it only skims partly so. Not as
            // dark as a shadow cast on it: which way it faces has darkened it already.
            float skims = dot(sideFace, towards);
            float blocked = 0.75 * onSide * (1.0 - smoothstep(0.0, 0.15, skims));
            bool turnedAway = onSide > 0.0 && skims <= 0.0;
            // From post to post again, so that a shadow's edge is as clean as the sides are. One only a hair
            // higher (0.02) casts none: a gentle slope would be all thin dark lines.
            vec2 run = slide * sunk * u_sheetSize.xy;
            vec2 way = vec2(run.x < 0.0 ? -1.0 : 1.0, run.y < 0.0 ? -1.0 : 1.0);
            vec2 each = 1.0 / max(abs(run), vec2(0.00001));
            vec2 next = max(way * (open - met) + max(way, 0.0), 0.0) * each;
            for (int i = 0; i < 40; i++) {
                float leaves = min(next.x, next.y);
                if (turnedAway || leaves >= 1.0 || blocked >= 1.0) break;
                vec2 turn = next.x < next.y ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
                next += turn * each;
                open += turn * way;
                blocked = max(blocked, clamp((sunk * (1.0 - leaves) - layOf(open, cells, cell) - 0.02) * 30.0, 0.0, 1.0));
            }
            float strength = c_depthShadow * clamp(aimed * 6.0, 0.0, 1.0) * v_lightMask;
            dimmed = max(dimmed, blocked * strength);
            shine *= 1.0 - blocked;
        }
    }
    light *= 1.0 - dimmed;
    // A side has next to no highlight: one that faced a light would be a bright thread across a dark wall.
    shine *= 1.0 - 0.9 * onSide;

    // An enemy made solid: shaped by the torches, and given the looks chosen, as sprite.frag does for flat ones
    // (which says more of each). Its blocks are lit one by one, as a lump that curves away at its outline.
    vec3 evenLight = light;
    vec3 edged = vec3(0.0);
    float shade = 1.0;
    if (u_figure > 0.5) {
        vec2 at = v_texCoords * vec2(u_figureSize.x, u_figureSize.x * 2.0);
        if (at.y >= u_figureSize.x) at.y -= u_figureSize.x;
        vec2 lump = vec2(0.0), edge = vec2(0.0);
        for (int k = 1; k <= 3; k++) {
            float r = float(k) * u_figureSize.y;
            vec2 d = vec2(figureAt(at + vec2(r, 0.0)) - figureAt(at - vec2(r, 0.0)), figureAt(at - vec2(0.0, r)) - figureAt(at + vec2(0.0, r)));
            lump += d / 3.0;
            if (k == 1) edge = d;
        }
        // Directions from here on are as the eye sees them: to its right, up, and towards it. Its picture's
        // right is the eye's, near enough, however it stands turned, unless it is seen from behind.
        if (eye.z < 0.0) {
            lump.x = -lump.x;
            edge.x = -edge.x;
        }
        vec3 near_ = normalize(vec3(eye.x, 0.0, eye.z) + vec3(0.0, 0.0, 0.00001));
        vec3 right = vec3(near_.z, 0.0, -near_.x);
        vec3 rounded = normalize(vec3(-lump * 1.3, 0.0) + mix(vec3(0.0, 0.0, 1.0), vec3(dot(face, right), face.y, dot(face, near_)), 0.6));
        // Its outline, but not its feet, nor the paper beside it.
        float outline = figureAt(at) * clamp(length(edge) * 1.5, 0.0, 1.0) * smoothstep(-0.9, -0.2, -edge.y / max(length(edge), 0.0001));
        vec2 outward = normalize(-edge + vec2(0.0001));

        vec3 there = (u_figurePlace * vec4(place, 1.0)).xyz;
        mat3 turned = mat3(u_figurePlace[0].xyz, u_figurePlace[1].xyz, u_figurePlace[2].xyz);
        float total = 0.0, shaped = 0.0;
        vec3 key = vec3(0.0), tint = vec3(0.0), rim = vec3(0.0);
        vec2 back = vec2(0.0);
        for (int i = 0; i < 8; i++) {
            if (float(i) < u_FixedCount) {
                vec3 toTorch = u_FixedAt[i] - there;
                float span = length(toTorch);
                vec3 inModel = normalize(toTorch * turned + vec3(0.0, 0.00001, 0.0));
                vec3 direction = vec3(dot(inModel, right), inModel.y, dot(inModel, near_));
                float near = max(1.0 - span / u_FixedColour[i].a, 0.0);
                float share = near * near * dot(u_FixedColour[i].rgb, vec3(0.3333));
                total += share;
                key += direction * share;
                back += direction.xy * share * (direction.z < 0.0 ? 1.0 : -1.0);
                tint += min(u_FixedColour[i].rgb, vec3(1.0)) * share;
                shaped += share * (max(dot(rounded, direction), 0.0) - max(direction.z, 0.0));
                float aside = length(direction.xy);
                float towards = mix(1.0, max(dot(outward, direction.xy / max(aside, 0.0001)), 0.0), smoothstep(0.15, 0.7, aside));
                rim += min(u_FixedColour[i].rgb, vec3(1.0)) * share * smoothstep(0.25, -0.35, direction.z) * towards * outline;
            }
        }
        // With no light known, from the upper left, a little in front.
        vec3 from = total > 0.001 ? key / total : vec3(-0.6, 0.5, 0.62);
        from = normalize(vec3(from.xy, max(from.z, 0.35 * length(from))) + vec3(0.0, 0.0, 0.0001));
        float catches = dot(rounded, from);
        tint = total > 0.001 ? tint / total : vec3(1.0, 0.8, 0.55);
        float lit = min(dot(evenLight, vec3(0.3333)) * 2.5, 1.0);

        vec3 sideLight = vec3(max(1.0 + u_figureLight.x * clamp(total * 6.0, 0.0, 1.0) * shaped / max(total, 0.02), 0.45));
        shade = min(sideLight.r, mix(0.6, 1.1, smoothstep(-0.15, 0.75, catches)));
        if (u_figureLook.y > 0.0) {
            vec3 band = mix(vec3(0.5, 0.55, 0.72), vec3(0.95), step(0.35, catches));
            band = mix(band, vec3(1.25), step(0.72, catches));
            sideLight = mix(sideLight, band, min(u_figureLook.y, 1.0));
        }
        light *= sideLight;
        if (u_figureLook.x > 0.0) {
            vec2 away = length(back) > 0.001 ? normalize(back) : vec2(0.8, 0.6);
            float facingAway = smoothstep(0.05, 0.6, dot(outward, away));
            if (u_figureLook.y > 0.0) facingAway = step(0.35, facingAway);
            light *= 1.0 - 0.4 * min(u_figureLook.x, 1.0);
            edged += mix(tex_Color.rgb, vec3(1.0), 0.6) * tint * outline * facingAway * u_figureLook.x * 1.2 * max(lit, 0.35);
        }
        edged += mix(tex_Color.rgb, vec3(1.0), 0.5) * min(rim / max(total, 0.25), vec3(1.0)) * u_figureLight.y * lit;
    }

    // Alpha channel drives emissive/fullbrite
    vec4 fullbrite = tex_Color / (tex_Color.a);
    vec4 color = mix(fullbrite, tex_Color * vec4(light, 1.0), tex_Color.a);

    if (u_figure > 0.5) {
        if (u_figureLook.w > 0.0) {
            // Comic dots, two to a pixel of a 16-pixel picture, lying on whichever face of the block this is.
            vec2 grid = (abs(face.z) > 0.5 ? v_place.xy : abs(face.x) > 0.5 ? v_place.zy : v_place.xz) * u_figureSize.z * 2.0;
            grid = vec2(grid.x + grid.y, grid.x - grid.y) * 0.7071;
            float d = length(fract(grid) - 0.5);
            float r = sqrt(clamp((1.05 - shade) / 0.6, 0.0, 1.0) / 3.14159);
            float soft = max(length(vec2(dFdx(grid.x), dFdy(grid.x))), 0.01);
            float dotHere = 1.0 - smoothstep(r - soft, r + soft, d);
            color.rgb = mix(color.rgb, tex_Color.rgb * evenLight * mix(1.0, 0.3, dotHere), min(u_figureLook.w, 1.0));
        }
        color.rgb += edged;
    }

    // Bright and colourful surfaces (gold, wet stone, metal) shine most, in something of their own colour.
    float lum = dot(tex_Color.rgb, vec3(0.299, 0.587, 0.114));
    float shines = max(mix(mix(0.15 + 0.3 * lum, 1.6, guessed), mapShine, mapped), damp * 1.2);
    color.rgb += shine * c_shine * shines * mix(vec3(1.0), tex_Color.rgb, mix(0.5, 1.0, metal)) * tex_Color.a;
    // Parts the pack marks as giving light of their own.
    color.rgb += tex_Color.rgb * shineMap.b * mapped * c_mapGlow;

    // What gives light of its own (the part of a texel the alpha marks as not lit by the room) is drawn
    // brighter than its picture where the picture can keep it, so it outshines the stone it lights.
    float ownLight = (1.0 - tex_Color.a) * smoothstep(0.3, 0.8, dot(color.rgb, vec3(0.299, 0.587, 0.114)));
    color.rgb *= 1.0 + (c_hdrBright - 1.0) * u_hdr * ownLight;
    // Light past full brightness rolls off instead of being cut off at the top: right by a torch the
    // stone keeps its detail rather than going flat yellow. Where the picture keeps such light, the HD
    // filter rolls it off at the end instead, after the glow has seen how bright it is.
    color.rgb = mix(color.rgb, rolledOff(color.rgb), c_highlights * tex_Color.a * (1.0 - u_hdr));
    // From no more than full brightness: the roll-off above can leave stone by a flame brighter than that.
    color.rgb = mix(color.rgb, min(color.rgb, vec3(1.0)) * vec3(0.3, 0.28, 0.26), soot);
    // A magic item made solid glints as its picture does: pixels catching a shimmer that runs over it.
    if (u_magic_color.r + u_magic_color.g + u_magic_color.b > 0.0) {
        vec2 texel = floor(v_texCoords * 32.0);
        float run = 0.5 + 0.5 * sin(v_eyeDistance * 4.0 + u_time * 2.0 + texel.x * 0.7 + texel.y * 1.3);
        float sparkle = 0.5 + 0.5 * sin(u_time * 10.0 + texel.x * 3.0 + texel.y * 4.0);
        float glint = (pow(run, 4.0) * 0.8 + sparkle * 0.15) * (1.0 + cos(u_time + texel.x * 0.5));
        color.rgb += u_magic_color.rgb * glint * 1.6;
    }
    gl_FragColor = mix(u_FogColor, color, v_fogFactor);
}
