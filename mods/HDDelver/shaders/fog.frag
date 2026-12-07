// Delver HD: the puffs of fog the game hangs over water and in damp places. Drawn as the game draws them, but
// for fading out where they meet the room. The game's puff is a flat picture standing upright: where it went
// through the water or a floor it was cut off in a straight line, which looked like a pale block lying on the pool.
//
// This pairs with the game's own fog.vert.
#ifdef GL_ES
precision mediump float;
#endif

uniform sampler2D u_texture;
uniform vec4 u_FogColor;

// From the code half: the depth of the room as drawn so far, water and all, and how far from a surface, in
// tiles, a puff starts to fade (three times sprite.frag's c_soft: these are far bigger than a puff of smoke).
uniform sampler2D u_sceneDepth;
uniform vec2 u_canvas;
uniform vec4 u_lens;
uniform float u_softOn;
uniform float u_softReach;

varying vec4 v_color;
varying vec2 v_texCoords;
varying float v_fogFactor;
varying float v_eyeDistance;   // from the game's vertex shader, with its sign turned round

// How far from the eye, straight ahead, a depth value from the canvas is.
float aheadOf(float depth) {
    float d = depth * 2.0 - 1.0;
    return 2.0 * u_lens.x * u_lens.y / (u_lens.y + u_lens.x - d * (u_lens.y - u_lens.x));
}

void main() {
    vec4 puff = v_color * texture2D(u_texture, v_texCoords);
    if (puff.a < 0.001) discard;

    // Thin close to the eye, and paler than the level's fog, as the game has it.
    vec4 colour = mix(u_FogColor, puff, v_fogFactor);
    colour.a *= clamp((-v_eyeDistance - 0.6) * 0.4 * puff.a, 0.0, puff.a);
    colour.rgb += (0.05 + u_FogColor.rgb * 0.35) * v_fogFactor;

    if (u_softOn > 0.5 && u_softReach > 0.0) {
        float gap = aheadOf(texture2D(u_sceneDepth, gl_FragCoord.xy / u_canvas).r) - aheadOf(gl_FragCoord.z);
        colour.a *= smoothstep(0.0, u_softReach, gap);
    }
    gl_FragColor = colour;
}
