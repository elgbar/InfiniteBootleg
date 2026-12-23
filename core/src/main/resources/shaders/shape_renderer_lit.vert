#version 330 core

in vec4 a_position;
in vec4 a_color;
uniform mat4 u_projModelView;
out vec4 v_col;
out vec2 v_worldPixel;

void main()
{
  gl_Position = u_projModelView * a_position;
  v_col = a_color;
  v_col.a *= 255.0 / 254.0;
  v_worldPixel = a_position.xy;
  gl_PointSize = 1.0;
}
