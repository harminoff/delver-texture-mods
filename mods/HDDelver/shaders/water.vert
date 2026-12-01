// Delver HD: Delver's own shader for water and lava, with one change: lava is laid still and flush
// with the floor, where the game lifts and rolls it as it does water.
uniform mat4 u_projectionViewMatrix;
uniform float u_fogStart;
uniform float u_fogEnd;
uniform float u_time;
uniform float u_waterSpeed;
// The sheet of textures being drawn from, and how wide one of its textures is as a share of it.
uniform sampler2D u_texture;
uniform float u_tex_width;

const float c_lava = 1.0;      // set together with water.frag's: above 0, lava lies still and flush with the floor

uniform vec4 u_FogColor;

uniform vec4 u_LightColors[{{MAX_DYNAMIC_LIGHTS}}];
uniform vec3 u_LightPositions[{{MAX_DYNAMIC_LIGHTS}}];
uniform int u_UsedLights;

attribute vec4 a_position;
attribute vec4 a_color;
attribute vec2 a_texCoord0;

varying vec4 v_position;
varying vec2 v_texCoords;
varying vec4 v_color;
varying float v_waveFactor;
// 1 on lava, 0 on water; -1 where the sheet's layout isn't known and water.frag decides pixel by pixel.
varying float v_molten;
// What else the liquid is, from its texture's colour: 0 water (or lava), 1 slime, 2 blood.
varying float v_liquid;

varying float v_fogFactor;
varying float v_eyeDistance;

const float c_zerof = 0.0;
const float c_onef = 1.0;

vec4 vertexPositionInEye;

float calcFogFactor(float distanceToEye);
float fluidWave(float steepness, float amplitude, float w, float phase_const, vec2 direction);

void main() {
    float wave = sin(u_time * 0.01 + a_position.x * 200.0 + a_position.z * 200.0);
    v_texCoords = a_texCoord0;
    v_position = a_position;
    vec4 newPosition = a_position;

    v_waveFactor = fluidWave(8.0, 0.055, 1.0, 0.05, vec2(0.5, 0.5));
    v_waveFactor += fluidWave(8.0, 0.015, 1.0, 0.1, vec2(0.2, -0.8));

    // The game lifts every liquid a little above the floor round it and rolls waves through it. That
    // suits water, but lava with a crust on it then looks like a raised slab with a lip. This tile's
    // texture says which it is, read at five places across it (one texel of a pack's lava can be dark):
    // red well above blue is lava, which is laid still and flush, and which water.frag draws as lava.
    v_molten = -1.0;
    v_liquid = 0.0;
    if (u_tex_width > 0.0) {
        float left = floor(a_texCoord0.x / u_tex_width) * u_tex_width;
        vec4 kind = texture2D(u_texture, vec2(left + 0.5 * u_tex_width, 0.5))
                  + texture2D(u_texture, vec2(left + 0.25 * u_tex_width, 0.25))
                  + texture2D(u_texture, vec2(left + 0.75 * u_tex_width, 0.25))
                  + texture2D(u_texture, vec2(left + 0.25 * u_tex_width, 0.75))
                  + texture2D(u_texture, vec2(left + 0.75 * u_tex_width, 0.75));
        kind /= 5.0;
        // Blood is red too, but with hardly any green in it; lava's green is about half its red.
        float bloody = step(0.2, kind.r - kind.b) * step(kind.g, kind.r * 0.26);
        v_molten = step(0.2, kind.r - kind.b) * (1.0 - bloody);
        // Slime is green well above both its red and its blue, as no water of Delver's is.
        float slimy = step(0.18, kind.g - max(kind.r, kind.b));
        v_liquid = bloody * 2.0 + slimy * (1.0 - bloody);
    } else {
        v_liquid = 0.0;
    }
    float molten = c_lava > 0.0 ? max(v_molten, 0.0) : 0.0;
    v_waveFactor *= 1.0 - molten;
    // Slime and blood are thick: they swell slowly and little.
    v_waveFactor *= v_liquid > 0.5 ? 0.45 : 1.0;
    newPosition.y += v_waveFactor * 0.1;
    newPosition.y += mix(0.05, 0.003, molten);
    
    gl_Position = u_projectionViewMatrix * newPosition;
    
    v_texCoords.y = v_texCoords.y + sin(u_time * 0.01 + a_position.x) * 0.1;
    v_texCoords.y -= u_time * u_waterSpeed;
    
    v_color = a_color;
    
    if(u_UsedLights != 0) {
      for(int i=0; i < {{MAX_DYNAMIC_LIGHTS}}; i++)
      {
        if(u_LightColors[i].a != 0.0)
        {
  	      float lightDistance = length(u_LightPositions[i] - gl_Position.xyz) / u_LightColors[i].a;
          float diffuse = (1.0 / (1.0 + (lightDistance * lightDistance)));
          v_color += (u_LightColors[i] * diffuse) * a_color.a;
        }
      }
    }

    v_color.rgb *= 1.0 + (v_waveFactor * 0.3);
    v_color.a = 1.0;
    
    vertexPositionInEye = gl_Position;
    v_fogFactor = calcFogFactor(-vertexPositionInEye.z - u_fogEnd * (1.0 - a_color.a));
    v_eyeDistance = -vertexPositionInEye.z;
}

float calcFogFactor(float distanceToEye)
{
    float f = (u_fogEnd - -distanceToEye) / (u_fogEnd - u_fogStart);
	return clamp(f, c_zerof, c_onef);
    
    // Exponential
	/*float f = exp((distanceToEye * u_fogDensity));
     return clamp(f, c_zerof, c_onef);*/
}

float fluidWave(float steepness, float amplitude, float w, float phase_const, vec2 direction)
{
  return ((steepness * amplitude) * direction.y * cos(w * dot(direction, (a_position.xz * 4.0)) + (phase_const * u_time)));
}