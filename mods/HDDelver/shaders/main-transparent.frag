// Delver HD: see-through surfaces, lit per pixel with relief and shine. The lighting is the same as
// main.frag's; only the last step differs, as it does in Delver's own pair of shaders.
// See hd-lighting.glsl.txt for how it works.
#ifdef GL_ES
#extension GL_OES_standard_derivatives : enable
precision mediump float;
#endif

uniform sampler2D u_texture;
uniform vec4 u_FogColor;
uniform float u_time;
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

varying vec4 v_color;
varying vec2 v_texCoords;
varying float v_fogFactor;
varying float v_eyeDistance;
varying vec3 v_place;
varying float v_lightMask;
varying float v_hasUp;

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
// How many tiles up one of the sheet's textures reaches (its rowScale); 1 when the sheet is unknown.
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

// A highlight's strength, from the way halfway between the light and the eye: as a point of light looks on
// a surface wide or tight (wide 0 to 1). Kept clear of pow(0, 0), which is NaN on graphics cards: a light
// right against a surface makes wide 1 (the power 0), and a surface turned from it makes the base 0. One
// NaN pixel was spread by the game's glow blur into a black rectangle once the picture kept half floats.
float glintOf(vec3 normal, vec3 halfway, float wide) {
    float long_ = length(halfway);
    float towards = long_ > 0.0001 ? max(dot(normal, halfway / long_), 0.0) : 0.0;
    return towards > 0.0 ? pow(towards, max(2.0 / (wide * wide) - 2.0, 0.0)) : 0.0;
}

void main() {
    vec4 tex_Color = sheetAt(v_texCoords);
    if (tex_Color.a < 0.1) discard;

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
            // The game puts a level's textures side by side in one row, one tile to a cell, and a step
            // past the edge of a cell would read the texture next door. Models use other layouts.
            if (abs(perTileV * sheetRows() - 1.0) < 0.25) {   // a tall sheet's textures reach up rowScale tiles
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

    // How a texture with maps of its own shines, read as Minecraft's shader packs read the maps: red is
    // smoothness, from which comes the highlight's size; green is how much light the surface mirrors
    // straight on (stone about 4%), and from 230 up a metal, which mirrors its own colour. Rough stone
    // then has a faint, broad sheen and polished metal a small bright glint.
    vec4 shineMap = mapped > 0.5 ? texture2D(u_shineMap, uv) : vec4(0.0);
    float rough = (1.0 - shineMap.r) * (1.0 - shineMap.r);
    float spread = max(rough * rough, 0.001);
    float gloss = mix(c_gloss, clamp(2.0 / spread - 2.0, 1.0, 2000.0), mapped);
    // How rough that is, as the width of the highlight a point of light makes.
    float spreadOut = sqrt(2.0 / (gloss + 2.0));
    float metal = mapped * smoothstep(0.85, 0.92, shineMap.g);
    float mirrors = mix(max(shineMap.g, 0.02), 1.0, metal);
    mirrors += (1.0 - mirrors) * pow(1.0 - max(dot(normal, toEye), 0.0), 5.0) * shineMap.r * shineMap.r;
    float mapShine = mirrors * (gloss + 2.0) / 8.0 * 4.0;

    // The level's fixed light, baked into the corners by the game. That says how bright a place is
    // but not where the light comes from. Where the code half has said where the torches are, relief
    // and shine follow them; elsewhere relief is shaded as if lit from the eye.
    vec3 light = v_color.rgb;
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
                vec3 toTorch = u_FixedAt[i] - v_place;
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
        float lit = min(dot(v_color.rgb, vec3(0.3333)) * 2.5, 1.0) * v_lightMask;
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
                vec3 toLight = (given.x * cross12 + given.y * cross20 + given.z * cross01) / scale - v_place;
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

    vec4 color = vec4(light, 1.0) * tex_Color;
    float lum = dot(tex_Color.rgb, vec3(0.299, 0.587, 0.114));
    float shines = mix(0.25 + 0.75 * lum, mapShine, mapped);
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
    gl_FragColor = mix(u_FogColor, color, v_fogFactor);
}
