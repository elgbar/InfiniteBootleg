#version 330 core

#include "final_light.glsl"

in vec4 v_color;
in vec2 v_texCoords;
in vec2 v_worldPixel;
uniform sampler2D u_texture;
out vec4 fragColor;

void main()
{
  vec4 color = v_color * texture(u_texture, v_texCoords);
  fragColor = vec4(color.rgb * lightAt(v_worldPixel), color.a);
}
