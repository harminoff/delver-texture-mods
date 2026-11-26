// HD Delver: walls, floors, ceilings and 3D models, lit per pixel with relief and shine.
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
const float c_shine = 0.55;
const float c_gloss = 28.0;

// The step relief is measured over, in tiles: one texel of a 32-pixel texture.
const float c_step = 1.0 / 32.0;

float height(vec2 at) {
    return dot(texture2D(u_texture, at).rgb, vec3(0.299, 0.587, 0.114));
}

void main() {
    vec4 tex_Color = texture2D(u_texture, v_texCoords);
    if (tex_Color.a < c_epsilon) discard;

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
    vec3 r1 = cross(acrossY, face);
    vec3 r2 = cross(face, acrossX);
    float det = dot(acrossX, r1);
    float pixel = max(length(acrossX), length(acrossY));
    // Far away a texel is smaller than a pixel and relief would only shimmer.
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
            float lowU = v_texCoords.x - stepU;
            float highU = v_texCoords.x + stepU;
            // The game puts a level's textures side by side in one row, one tile to a cell, and a step
            // past the edge of a cell would read the texture next door. Models use other layouts.
            if (abs(perTileV - 1.0) < 0.25) {
                float cells = exp2(floor(log2(1.0 / perTileU) + 0.5));
                float cell = floor(v_texCoords.x * cells);
                lowU = max(lowU, (cell + 0.002) / cells);
                highU = min(highU, (cell + 0.998) / cells);
            }
            float slopeU = height(vec2(highU, v_texCoords.y)) - height(vec2(lowU, v_texCoords.y));
            float slopeV = height(vec2(v_texCoords.x, v_texCoords.y + stepV))
                         - height(vec2(v_texCoords.x, v_texCoords.y - stepV));
            vec3 slope = (slopeU * alongU / perTileU + slopeV * alongV / perTileV) / (2.0 * c_step);
            normal = normalize(face - relief * slope);
        }
    }

    // The level's fixed light, baked into the corners by the game. That says how bright a place is
    // but not where the light comes from. Where the code half has said where the torches are, relief
    // and shine follow them; elsewhere relief is shaded as if lit from the eye.
    vec3 light = v_color.rgb;
    float fromEye = c_fixedRelief * (dot(normal, toEye) - dot(face, toEye));
    float fromTorches = 0.0;
    float known = 0.0;
    vec3 shine = vec3(0.0);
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
                float catches = max(dot(normal, direction), 0.0);
                fromTorches += share * (catches - max(facesIt, 0.0));
                float glint = pow(max(dot(normal, normalize(direction + toEye)), 0.0), c_gloss);
                shine += u_FixedColour[i].rgb * share * glint;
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
    float shaping = c_upLight * normal.y * v_hasUp + mix(fromEye, fromTorches, known);
    light *= max(1.0 + shaping * v_lightMask, 0.4);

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
                float glint = pow(max(dot(normal, normalize(direction + toEye)), 0.0), c_gloss);
                shine += u_LightColors[i].rgb * falloff * glint * facing;
            }
        }
    }

    // Alpha channel drives emissive/fullbrite
    vec4 fullbrite = tex_Color / (tex_Color.a);
    vec4 color = mix(fullbrite, tex_Color * vec4(light, 1.0), tex_Color.a);

    // Bright and colourful surfaces (gold, wet stone, metal) shine most, in something of their own colour.
    float lum = dot(tex_Color.rgb, vec3(0.299, 0.587, 0.114));
    color.rgb += shine * c_shine * (0.25 + 0.75 * lum) * mix(vec3(1.0), tex_Color.rgb, 0.5) * tex_Color.a;

    gl_FragColor = mix(u_FogColor, color, v_fogFactor);
}
