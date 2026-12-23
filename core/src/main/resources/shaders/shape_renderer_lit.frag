#version 330 core

#include "final_light.glsl"

in vec4 v_col;
in vec2 v_worldPixel;
out vec4 fragColor;

void main()
{
  fragColor = vec4(v_col.rgb * lightAt(v_worldPixel), v_col.a);
}
