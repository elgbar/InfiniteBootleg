#version 330 core

// Used as a custom SpriteBatch shader: SpriteBatch supplies the attributes and sets u_projTrans

uniform mat4 u_projTrans;   // the camera
in vec4 a_position;         // from batch.draw
in vec2 a_texCoord0;        // the u/v passed to batch.draw
out vec2 v_texCoords;       // not flat: interpolated across the quad, so each pixel reads its own texel

void main() {
  v_texCoords = a_texCoord0;
  gl_Position = u_projTrans * a_position;
}
