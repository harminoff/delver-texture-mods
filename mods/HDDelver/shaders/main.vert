// HD Delver: walls, floors and ceilings. The moving lights are added per pixel in the fragment shader;
// see hd-lighting.glsl.txt.
uniform mat4 u_projectionViewMatrix;
uniform float u_fogStart;
uniform float u_fogEnd;
uniform float u_time;

uniform vec4 u_AmbientColor;
uniform vec4 u_FogColor;

attribute vec4 a_position;
attribute vec4 a_color;
attribute vec2 a_texCoord0;

varying vec2 v_texCoords;
varying vec4 v_color;
varying float v_fogFactor;
varying float v_eyeDistance;
varying vec3 v_place;
varying float v_lightMask;
varying float v_hasUp;

void main() {
  v_texCoords = a_texCoord0;
  gl_Position = u_projectionViewMatrix * a_position;

  // The level's fixed light, baked into the corner's colour.
  v_color = a_color + u_AmbientColor;
  v_color.a = 1.0;

  // Where this corner is, for the fragment shader to light each pixel from.
  v_place = a_position.xyz;
  // Levels are drawn in the world's own space, where y is up.
  v_hasUp = 1.0;
  // The colour's alpha says how much moving lights and fog count here (none on the sky).
  v_lightMask = a_color.a;

  float distanceToEye = -gl_Position.z - u_fogEnd * (1.0 - a_color.a);
  v_fogFactor = clamp((u_fogEnd + distanceToEye) / (u_fogEnd - u_fogStart), 0.0, 1.0);
  v_eyeDistance = -gl_Position.z;
}
