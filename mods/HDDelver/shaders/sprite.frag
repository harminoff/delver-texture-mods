// Delver HD: monsters, items and other flat pictures, shaped by torchlight.
//
// Delver lights a picture with one flat colour, so a monster beside a torch is as bright on its far
// side as on its near one. With the mod's code half running, the shader is told where the level's
// nearest fixed lights are. The picture is treated as slightly rounded (highest in the middle of its
// shape, falling away at its edges, with its light and dark as relief), which gives each pixel a way
// to face; the side towards a torch is then brighter and the side away darker, and a torch behind a
// figure puts a rim of light round it. Without the code half the count stays 0 and nothing changes.
#ifdef GL_ES
#extension GL_OES_standard_derivatives : enable
precision mediump float;
#endif

uniform sampler2D u_texture;
uniform vec4 u_FogColor;
uniform mat4 u_projectionViewMatrix;

uniform vec3 u_FixedAt[8];
uniform vec4 u_FixedColour[8];
uniform float u_FixedCount;

// Also from the code half: the depth of the room as drawn before these pictures, the size of the
// canvas it is drawn on, and the camera's near and far distances.
uniform sampler2D u_sceneDepth;
uniform vec2 u_canvas;
uniform vec4 u_lens;
uniform float u_softOn;

// From the game, for each sheet it draws from: one over the sheet's width and height in pixels, and
// how many pictures it has across.
uniform float u_tex_width;
uniform float u_tex_height;
uniform int u_sprite_columns;
// From the code half: 1 when the picture keeps light past full brightness (the HD filter tones it down), so it isn't rolled off here.
uniform float u_hdr;
// From the code half: the light lit stone throws back, spread through open tiles round the eye, one texel
// a tile, in half its strength; its alpha is how open each tile is (how far one sees from it, less under a
// low roof). u_spreadOrigin is the level place of its corner, and 1 when there is one.
uniform sampler2D u_spreadMap;
uniform vec3 u_spreadOrigin;
// The level's ambient light, which the game adds to every corner's light (the vertex shader's own uniform).
uniform vec4 u_AmbientColor;

varying vec4 v_color;
varying vec2 v_texCoords;
varying float v_fogFactor;
varying float v_eyeDistance;
varying vec3 v_place;

const float c_side = 0.9;      // how much brighter the side towards a torch is, and darker the side away
const float c_rim = 0.7;       // how bright the rim is that a torch behind a figure gives it
const float c_soft = 0.15;     // how far from a wall or floor, in tiles, see-through pictures (smoke, dust) start to fade; 0 is off
const float c_round = 1.6;     // how rounded a picture is taken to be
const float c_spriteSmooth = 1.0;  // how smooth monsters and items are: stepped diagonals rounded, pixels meeting smoothly; 0 is the game's hard pixels
// The level's own light (its lamps and torches, baked in). How much of its colour it keeps: 1 is the
// game's (orange torches, blue lamps), 0 makes it white. And its contrast: above 1, dim places grow
// darker while well-lit ones stay as bright, so light falls off faster and shade is deeper, as in
// daylight. The game hands a monster or item all its light as one colour, so here moving lights are
// graded with the rest (on walls and floors they keep their own colour).
const float c_lightColour = 1.0;
const float c_lightContrast = 1.0;
const float c_highlights = 1.0;
const float c_spriteShine = 0.8;  // how brightly metal on a monster or a picture (armour, guns, brass, steel) glints where a light catches it; skin and cloth a little; 0 is none   // how softly light past full brightness rolls off, so stone by a torch keeps its detail; 0 cuts it off as the game does
const float c_spread = 0.2;      // light passed on between surfaces across the level: monsters and items take the light the stone round them throws back, round corners but not through walls (needs the code half); 0 is none
const float c_mapShade = 0.5;    // shade in closed-in places from the level's map, as on walls and floors (needs the code half); 0 is none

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

// How far from the eye, straight ahead, a depth value is.
float aheadOf(float depth) {
    float d = depth * 2.0 - 1.0;
    return 2.0 * u_lens.x * u_lens.y / (u_lens.y + u_lens.x - d * (u_lens.y - u_lens.x));
}

// Smoother pictures. Monsters and items are small pixel art drawn large, so a diagonal outline is a
// staircase of big square steps. Each pixel's corner is looked at as Scale2x does: where the two pixels
// beside that corner match each other and not this one (and the line doesn't stop there), the corner
// is cut along the diagonal and takes their colour. Drawn at the screen's own resolution, staircases
// become clean slants and outlines round off, while single pixels (an eye, a highlight) are kept.
// Where two pixels meet in a straight line they are blended over one pixel of the screen. Colours are
// blended weighted by how solid they are, so an outline against nothing doesn't darken.
vec4 solidOf(vec4 c) { return vec4(c.rgb * c.a, c.a); }

bool alike(vec4 a, vec4 b) {
    vec4 d = abs(solidOf(a) - solidOf(b));
    return d.r + d.g + d.b + d.a * 1.5 < 0.2;
}

vec4 spriteAt(vec2 at) {
    vec4 plain = texture2D(u_texture, at);
    if (c_spriteSmooth <= 0.0 || u_tex_width <= 0.0 || u_tex_height <= 0.0) return plain;
    vec2 sheet = vec2(1.0 / u_tex_width, 1.0 / u_tex_height);
    vec2 texel = at * sheet;
    vec2 middle = floor(texel) + 0.5;
    vec2 off = texel - middle;   // -0.5 to 0.5 across this pixel
    // Only this picture's own pixels count: one beside it across the edge of its cell is another picture.
    float wide = u_sprite_columns > 0 ? sheet.x / float(u_sprite_columns) : sheet.x;
    float first = floor(texel.x / wide) * wide + 0.5, last = first + wide - 1.0;
    vec2 toward = vec2(off.x >= 0.0 ? 1.0 : -1.0, off.y >= 0.0 ? 1.0 : -1.0);
    vec2 sideAt = middle + vec2(toward.x, 0.0), backAt = middle - vec2(toward.x, 0.0);
    vec4 e = plain;
    vec4 a = (sideAt.x < first || sideAt.x > last) ? vec4(0.0) : texture2D(u_texture, sideAt / sheet);
    vec4 aBack = (backAt.x < first || backAt.x > last) ? vec4(0.0) : texture2D(u_texture, backAt / sheet);
    vec4 b = texture2D(u_texture, (middle + vec2(0.0, toward.y)) / sheet);
    vec4 bBack = texture2D(u_texture, (middle - vec2(0.0, toward.y)) / sheet);

    vec2 pixel = max(fwidth(texel), vec2(0.0001)) * 0.5 * c_spriteSmooth;   // half a screen pixel, in picture pixels
    vec4 colour = solidOf(e);
    colour = mix(colour, solidOf(a), smoothstep(0.5 - pixel.x, 0.5 + pixel.x, abs(off.x)));
    colour = mix(colour, solidOf(b), smoothstep(0.5 - pixel.y, 0.5 + pixel.y, abs(off.y)));
    if (alike(a, b) && !alike(a, e) && !alike(b, aBack) && !alike(a, bBack)) {
        float pastDiagonal = abs(off.x) + abs(off.y) - 0.5;
        float soft = (pixel.x + pixel.y) * 0.5;
        colour = mix(colour, solidOf(mix(a, b, 0.5)), smoothstep(-soft, soft, pastDiagonal));
    }
    return vec4(colour.rgb / max(colour.a, 0.0001), colour.a);
}

float height(vec2 at) {
    vec4 texel = texture2D(u_texture, at);
    return texel.a * (0.65 + 0.35 * dot(texel.rgb, vec3(0.299, 0.587, 0.114)));
}

void main() {
    vec4 texel = spriteAt(v_texCoords);
    vec3 baked = v_color.rgb;
    // Light passed on from the lit stone round about, and shade where the place is closed in, as walls and
    // floors take them.
    if (u_spreadOrigin.z > 0.5 && (c_spread > 0.0 || c_mapShade > 0.0)) {
        vec2 onSpread = (v_place.xz - u_spreadOrigin.xy) / 64.0;
        if (onSpread.x > 0.0 && onSpread.y > 0.0 && onSpread.x < 1.0 && onSpread.y < 1.0) {
            vec4 spreadHere = texture2D(u_spreadMap, vec2(onSpread.x, onSpread.y * 0.5));
            float closed = 1.0 - spreadHere.a;
            float mapShade = 1.0 - c_mapShade * closed * closed;
            vec3 ambient = min(u_AmbientColor.rgb * v_color.a, baked);
            baked = ambient * mapShade + (baked - ambient) * mix(1.0, mapShade, 0.5)
                + spreadHere.rgb * 2.0 * c_spread;
        }
    }
    vec4 color = vec4(graded(baked), v_color.a) * texel;
    if (color.a < 0.01) discard;

    if (u_FixedCount > 0.5) {
        // The picture's own directions in the level: across it, up it, and out of it towards the eye.
        vec3 acrossPlace = dFdx(v_place);
        vec3 upPlace = dFdy(v_place);
        float acrossSize = length(acrossPlace);
        float upSize = length(upPlace);
        if (acrossSize > 0.0 && upSize > 0.0) {
            vec3 across = acrossPlace / acrossSize;
            vec3 up = upPlace / upSize;
            vec3 out_ = normalize(cross(across, up));
            mat4 m = u_projectionViewMatrix;
            if (dot(out_, vec3(m[0][2], m[1][2], m[2][2])) > 0.0) out_ = -out_;

            // One texel of a 16-pixel picture to either side, as a slope.
            vec2 stepAcross = dFdx(v_texCoords) / acrossSize / 16.0;
            vec2 stepUp = dFdy(v_texCoords) / upSize / 16.0;
            vec2 slope = vec2(height(v_texCoords + stepAcross) - height(v_texCoords - stepAcross),
                              height(v_texCoords + stepUp) - height(v_texCoords - stepUp));
            vec3 facing = normalize(vec3(-slope * c_round, 1.0));
            // Only the outline counts as an edge, not the light and dark inside the picture, and not
            // the foot of a figure, where it meets the floor.
            float edge = clamp(length(slope) * 2.0 - 0.7, 0.0, 1.0) * smoothstep(-0.9, -0.2, -slope.y / max(length(slope), 0.0001));

            float total = 0.0;
            float shaped = 0.0;
            vec3 rim = vec3(0.0);
            vec3 glint = vec3(0.0);
            // What the picture is made of, guessed from its colour as the world shader does for models:
            // bright grey steel and warm gold glint small and bright in their own colour; the rest is matte.
            vec3 c = texel.rgb;
            float most = max(c.r, max(c.g, c.b)), least = min(c.r, min(c.g, c.b));
            float colourful = (most - least) / max(most, 0.001);
            float steel = smoothstep(0.42, 0.62, most) * (1.0 - smoothstep(0.08, 0.2, colourful));
            float gold = smoothstep(0.4, 0.6, c.r) * step(c.b, c.g * 0.7) * step(c.g, c.r) * smoothstep(0.3, 0.45, c.g);
            float metal = max(steel, gold);
            float gloss = mix(10.0, 60.0, metal);
            float strength = mix(0.12, 1.0, metal);
            for (int i = 0; i < 8; i++) {
                if (float(i) < u_FixedCount) {
                    vec3 toTorch = u_FixedAt[i] - v_place;
                    float span = length(toTorch);
                    vec3 direction = toTorch / max(span, 0.0001);
                    float near = max(1.0 - span / u_FixedColour[i].a, 0.0);
                    // A torch's own flame is one of these pictures; it is left alone.
                    float share = near * near * dot(u_FixedColour[i].rgb, vec3(0.3333)) * smoothstep(0.3, 0.7, span);
                    vec3 light = vec3(dot(direction, across), dot(direction, up), dot(direction, out_));
                    total += share;
                    shaped += share * (max(dot(facing, light), 0.0) - max(light.z, 0.0));
                    // From behind, light only catches the edge nearest it.
                    float behind = smoothstep(0.25, -0.35, light.z);
                    // A torch straight behind lights the whole outline; one off to a side, that side of it.
                    float aside = length(light.xy);
                    float towards = max(dot(normalize(-slope + vec2(0.0001)), light.xy / max(aside, 0.0001)), 0.0);
                    towards = mix(1.0, towards, smoothstep(0.15, 0.7, aside));
                    rim += min(u_FixedColour[i].rgb, vec3(1.0)) * share * behind * towards * edge;
                    // The glint: where the surface faces halfway between the light and the eye (straight out).
                    vec3 halfway = normalize(light + vec3(0.0, 0.0, 1.0));
                    float spec = pow(max(dot(facing, halfway), 0.0), gloss) * (gloss + 2.0) / 8.0;
                    glint += min(u_FixedColour[i].rgb, vec3(1.0)) * share * spec * max(light.z, 0.0);
                }
            }
            float known = clamp(total * 6.0, 0.0, 1.0);
            // Only as far as the game has lit the figure: the code half can't tell what a wall hides.
            float lit = min(dot(v_color.rgb, vec3(0.3333)) * 2.5, 1.0);
            color.rgb *= max(1.0 + c_side * known * shaped / max(total, 0.02), 0.45);
            // The rim is as strong as the torches behind are among all the light here, not as their
            // raw brightness, and takes half its colour from the light and half from the picture.
            rim /= max(total, 0.25);
            color.rgb += mix(texel.rgb, vec3(1.0), 0.5) * min(rim, vec3(1.0)) * c_rim * lit;
            // Metal mirrors in its own colour, the rest in the light's.
            glint /= max(total, 0.25);
            color.rgb += mix(vec3(1.0), texel.rgb * 1.4, metal * 0.7) * min(glint, vec3(1.5)) * strength * c_spriteShine * lit * texel.a;
        }
    }

    // Smoke, dust and other see-through pictures fade out where they meet the room, where otherwise
    // they are cut off in a hard line. Solid pictures are drawn without blending, so this leaves
    // monsters and items as they are.
    if (u_softOn > 0.5 && c_soft > 0.0) {
        float gap = aheadOf(texture2D(u_sceneDepth, gl_FragCoord.xy / u_canvas).r) - aheadOf(gl_FragCoord.z);
        color.a *= smoothstep(0.0, c_soft, gap);
    }

    // Light past full brightness rolls off instead of being cut off at the top: right by a torch the
    // stone keeps its detail rather than going flat yellow. Where the picture keeps such light, the HD
    // filter rolls it off at the end instead, after the glow has seen how bright it is.
    color.rgb = mix(color.rgb, rolledOff(color.rgb), c_highlights * (1.0 - u_hdr));
    gl_FragColor = mix(u_FogColor, color, v_fogFactor);
}
