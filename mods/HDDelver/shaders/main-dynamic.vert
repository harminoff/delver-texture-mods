// Delver HD: 3D models (props, doors). The moving lights are added per pixel in the fragment shader;
// see hd-lighting.glsl.txt.
uniform mat4 u_projectionViewMatrix;
uniform float u_fogStart;
uniform float u_fogEnd;
uniform float u_time;

uniform vec4 u_AmbientColor;
uniform vec4 u_FogColor;
// From the code half, while the ink line round a solid enemy is drawn: how far this copy of it is moved across
// and up the screen (before the divide), how many tiles further off it lies, and what turns that into depth.
// 0 for everything else.
uniform vec4 u_inkShift;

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

  // A model's own colour is set by the game through the ambient colour.
  v_color = u_AmbientColor;
  v_color.a = 1.0;

  // Where this corner is, for the fragment shader to light each pixel from.
  v_place = a_position.xyz;
  // A model is drawn in its own space, turned any way, so "up" isn't known here.
  v_hasUp = 0.0;
  v_lightMask = 1.0;

  v_fogFactor = clamp((u_fogEnd - gl_Position.z) / (u_fogEnd - u_fogStart), 0.0, 1.0);
  v_eyeDistance = -gl_Position.z;

  if (u_inkShift.w > 0.0) {
    gl_Position.z += u_inkShift.w * u_inkShift.z / max(gl_Position.w + u_inkShift.z, 0.0001);
    gl_Position.xy += u_inkShift.xy;
  }
}
