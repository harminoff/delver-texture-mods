// Delver HD: pictures that give their own light (torch flames, fires, fireballs, glowing things).
//
// Delver's flames are still pictures that swap between a few frames. Here the fire-coloured part of a
// picture sways and licks upward all the time, more towards its top, and its brightness wavers. What
// isn't fire-coloured (a torch's handle, a potion) stays exactly where it is.
//
// Doom's pictures, as Doom Delver brings them in, are left still: Doom draws its lamps full-bright, and a
// candelabra's gold or a candle's wax is as yellow as fire, so it swayed as a second, wavering copy over
// the still one. Their flames are the HD filter's living ones (DoomFlames) instead.
#ifdef GL_ES
precision mediump float;
#endif

uniform sampler2D u_texture;
uniform vec4 u_FogColor;
uniform float u_time;

// From the game: one over the sheet's width and height in pixels, and how many pictures it has across.
uniform float u_tex_width;
uniform float u_tex_height;
uniform int u_sprite_columns;

// From the code half: Doom Delver's sheets, each as one over its width and height and its pictures across
// (as the game gives them above), to leave still. None without the code half.
uniform vec3 u_stillSheets[8];
uniform float u_stillCount;
// From the code half: 1 when the picture keeps light past full brightness (the HD filter tones it down).
uniform float u_hdr;

// Whether the sheet being drawn from is one of those.
bool stillSheet() {
    for (int i = 0; i < 8; i++) {
        if (float(i) >= u_stillCount) break;
        vec3 sheet = u_stillSheets[i];
        if (abs(sheet.x - u_tex_width) <= sheet.x * 0.001 && abs(sheet.y - u_tex_height) <= sheet.y * 0.001
                && abs(sheet.z - float(u_sprite_columns)) < 0.5) return true;
    }
    return false;
}

varying vec4 v_color;
varying vec2 v_texCoords;
varying float v_fogFactor;
varying float v_eyeDistance;
varying vec3 v_place;

const float c_hdrBright = 2.0;   // with the HD filter's c_hdr: how many times brighter than its picture a thing that gives light is drawn, so it outshines a lit wall and glows by it; 1 leaves it as bright as its picture
const float c_flames = 1.0;    // how much flames sway and lick; 0 leaves them as the game draws them

// Yellow and orange count as fire; red, white and the rest don't.
bool fiery(vec4 texel) {
    return texel.a > 0.5 && texel.r > 0.55 && texel.r > texel.b * 1.7 && texel.g > texel.b * 1.15;
}

void main() {
    vec4 here = texture2D(u_texture, v_texCoords);
    vec4 texel = here;

    if (c_flames > 0.0 && u_sprite_columns > 0 && u_tex_width > 0.0 && u_tex_height > 0.0 && !stillSheet()) {
        // Which picture of the sheet this is, and where in it (0 to 1, with 0 at the top).
        vec2 cells = vec2(float(u_sprite_columns), float(u_sprite_columns) * u_tex_width / u_tex_height);
        vec2 cell = floor(v_texCoords * cells);
        vec2 within = v_texCoords * cells - cell;
        // Each flame keeps its own time, from where it stands.
        float beat = u_time * 9.0 + dot(floor(v_place * 2.0), vec3(12.9, 78.2, 37.7));
        float high = 1.0 - within.y;
        vec2 push = vec2(sin(beat + within.y * 9.0) * 0.07 + sin(beat * 1.7 + within.y * 17.0) * 0.04,
                         (0.5 + 0.5 * sin(beat * 2.3 + within.x * 11.0)) * 0.10) * high * c_flames;
        vec4 moved = texture2D(u_texture, (cell + clamp(within + push, 0.001, 0.999)) / cells);
        // Fire that has swayed to here is drawn. Where it has swayed away the flame is left as it was,
        // so the flame reaches and licks without holes opening in it.
        if (fiery(moved)) texel = moved;
        if (fiery(texel)) texel.rgb *= 1.0 + 0.22 * sin(beat * 1.3) * c_flames;
    }

    vec4 color = v_color * texel;
    if (color.a < 0.01) discard;
    // Flames, fires and lamps are brighter than their pictures where the picture can keep it; their dark
    // parts (a stick, a lamp's iron) are left as they are.
    color.rgb *= 1.0 + (c_hdrBright - 1.0) * u_hdr * smoothstep(0.3, 0.8, dot(color.rgb, vec3(0.299, 0.587, 0.114)));

    gl_FragColor = mix(u_FogColor, color, v_fogFactor);
}
