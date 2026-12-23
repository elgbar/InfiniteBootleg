#version 330 core

uniform mat4 u_projTrans;
uniform vec2 u_regionOrigin; // world pixels
uniform vec2 u_regionSize;   // world pixels

in vec2 a_position;
out vec2 v_pixel;            // relative to the region: small numbers keep their precision far from the world origin

void main() {
  v_pixel = a_position * u_regionSize;
  gl_Position = u_projTrans * vec4(u_regionOrigin + v_pixel, 0.0, 1.0);
}
