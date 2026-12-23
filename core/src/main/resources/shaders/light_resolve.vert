#version 330 core

in vec2 a_position; // corner of the target, 0..1

void main() {
  gl_Position = vec4(a_position * 2.0 - 1.0, 0.0, 1.0);
}
