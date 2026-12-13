#version 330 core

uniform mat4 u_projTrans;

in vec2 a_position;    // quad corner, region block units
in vec2 a_lightPos;    // centre of the source block, region block units
in vec3 a_tint;        // material.lightColor, or white for skylight
in float a_scale;      // colorCompensation(tint) * lightIntensityMultiplier
in float a_maxDistance;

flat out vec2 v_lightPos;
flat out vec3 v_tint;
flat out float v_scale;
flat out float v_maxDistance;

void main() {
  v_lightPos = a_lightPos;
  v_tint = a_tint;
  v_scale = a_scale;
  v_maxDistance = a_maxDistance;
  gl_Position = u_projTrans * vec4(a_position, 0.0, 1.0);
}
