#version 330 core

uniform mat4 u_projTrans;    // the camera
uniform vec2 u_regionOrigin; // bottom left corner of the region, world pixels
uniform vec2 u_regionSize;   // world pixels

in vec2 a_position;          // corner of the region, 0..1
out vec2 v_pixel;            // relative to the region: small numbers keep their precision far from the world origin

void main() {
  v_pixel = a_position * u_regionSize;
  gl_Position = u_projTrans * vec4(u_regionOrigin + v_pixel, 0.0, 1.0);
}
