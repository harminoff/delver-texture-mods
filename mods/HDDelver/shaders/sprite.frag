// HD Delver: monsters, items and other flat pictures, shaped by torchlight.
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

varying vec4 v_color;
varying vec2 v_texCoords;
varying float v_fogFactor;
varying float v_eyeDistance;
varying vec3 v_place;

const float c_side = 0.9;      // how much brighter the side towards a torch is, and darker the side away
const float c_rim = 0.7;       // how bright the rim is that a torch behind a figure gives it
const float c_soft = 0.15;     // how far from a wall or floor, in tiles, see-through pictures (smoke, dust) start to fade; 0 is off
const float c_round = 1.6;     // how rounded a picture is taken to be

// How far from the eye, straight ahead, a depth value is.
float aheadOf(float depth) {
    float d = depth * 2.0 - 1.0;
    return 2.0 * u_lens.x * u_lens.y / (u_lens.y + u_lens.x - d * (u_lens.y - u_lens.x));
}

float height(vec2 at) {
    vec4 texel = texture2D(u_texture, at);
    return texel.a * (0.65 + 0.35 * dot(texel.rgb, vec3(0.299, 0.587, 0.114)));
}

void main() {
    vec4 texel = texture2D(u_texture, v_texCoords);
    vec4 color = v_color * texel;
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
        }
    }

    // Smoke, dust and other see-through pictures fade out where they meet the room, where otherwise
    // they are cut off in a hard line. Solid pictures are drawn without blending, so this leaves
    // monsters and items as they are.
    if (u_softOn > 0.5 && c_soft > 0.0) {
        float gap = aheadOf(texture2D(u_sceneDepth, gl_FragCoord.xy / u_canvas).r) - aheadOf(gl_FragCoord.z);
        color.a *= smoothstep(0.0, c_soft, gap);
    }

    gl_FragColor = mix(u_FogColor, color, v_fogFactor);
}
