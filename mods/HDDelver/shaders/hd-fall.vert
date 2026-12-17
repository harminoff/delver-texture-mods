// Delver HD: a waterfall's own sheet of water. The game draws a fall on the flat face under a raised pool. The
// mod's code half (FallSheets.java) adds the water itself as a sheet that leaves the lip and falls clear of
// the rock in a curve, and hands it to the game with this shader. Each point of it says where on the fall it
// is; hd-fall.frag draws the water there. Lit as the game's water is: by the level's light where it stands
// and by the lights that move.
uniform mat4 u_projectionViewMatrix;
uniform float u_fogStart;
uniform float u_fogEnd;

uniform vec4 u_LightColors[{{MAX_DYNAMIC_LIGHTS}}];
uniform vec3 u_LightPositions[{{MAX_DYNAMIC_LIGHTS}}];
uniform int u_UsedLights;

attribute vec4 a_position;
attribute vec3 a_normal;      // the way straight out from the rock, level with the floor
attribute vec4 a_light;       // the level's light there
attribute vec2 a_texCoord0;   // how far along the lip (in the level's own measure), and how far it has dropped
attribute vec2 a_texCoord1;   // how far it is from each end of the fall; far off where the fall goes on next door
attribute vec2 a_texCoord2;   // how far the fall drops in all, and how far out from the rock it lands
attribute vec2 a_texCoord3;   // how far down its curve this is (0 at the lip, 1 at the foot), and which way the next side's measure runs
attribute vec4 a_round;       // round an outer corner: the next side's measure along its lip, how far round (0 to 1); and the way along the lip

varying vec3 v_at;
varying vec3 v_out;
varying vec2 v_fall;
varying vec2 v_ends;
varying vec3 v_drop;
varying vec4 v_round;
varying float v_otherWay;
varying vec3 v_light;
varying float v_fogFactor;

void main() {
    gl_Position = u_projectionViewMatrix * a_position;
    v_at = a_position.xyz;
    v_out = a_normal;
    v_fall = a_texCoord0;
    v_ends = a_texCoord1;
    v_drop = vec3(a_texCoord2, a_texCoord3.x);
    v_round = a_round;
    v_otherWay = a_texCoord3.y;

    vec4 light = a_light;
    if (u_UsedLights != 0) {
        for (int i = 0; i < {{MAX_DYNAMIC_LIGHTS}}; i++) {
            if (u_LightColors[i].a != 0.0) {
                float lightDistance = length(u_LightPositions[i] - gl_Position.xyz) / u_LightColors[i].a;
                float diffuse = 1.0 / (1.0 + lightDistance * lightDistance);
                light += u_LightColors[i] * diffuse * a_light.a;
            }
        }
    }
    v_light = light.rgb;

    v_fogFactor = clamp((u_fogEnd - gl_Position.z) / max(u_fogEnd - u_fogStart, 0.0001), 0.0, 1.0);
}
