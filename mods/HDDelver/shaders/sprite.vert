// HD Delver: monsters, items and other flat pictures. Delver's own, with one addition: where each
// corner is in the level, so the fragment shader can tell which side the torches are on.
uniform mat4 u_projectionViewMatrix;
uniform float u_fogStart;
uniform float u_fogEnd;

uniform vec4 u_AmbientColor;
uniform vec4 u_FogColor;

uniform vec4 u_LightColors[{{MAX_DYNAMIC_LIGHTS}}];
uniform vec3 u_LightPositions[{{MAX_DYNAMIC_LIGHTS}}];
uniform int u_UsedLights;

attribute vec4 a_position;
attribute vec4 a_color;
attribute vec2 a_texCoord0;

varying vec2 v_texCoords;
varying vec4 v_color;
varying float v_fogFactor;
varying float v_eyeDistance;
varying vec3 v_place;

void main() {
  v_texCoords = a_texCoord0;
  gl_Position = u_projectionViewMatrix * a_position;
  v_place = a_position.xyz;

  v_color = a_color + (u_AmbientColor * a_color.a);

  for (int i = 0; i < {{MAX_DYNAMIC_LIGHTS}}; i++) {
    if (v_color.a != 0.0 && u_LightColors[i].a != 0.0) {
      float lightDistance = length(u_LightPositions[i] - gl_Position.xyz) / u_LightColors[i].a;
      float diffuse = (1.0 / (1.0 + (lightDistance * lightDistance)));
      v_color += u_LightColors[i] * diffuse;
    }
  }

  v_color.a = 1.0;

  v_fogFactor = clamp((u_fogEnd - gl_Position.z) / (u_fogEnd - u_fogStart), 0.0, 1.0);
  v_eyeDistance = -gl_Position.z;
}
