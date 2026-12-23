#version 330 core

#include "block_texel.glsl"

uniform sampler2D u_texture;
uniform float u_opacities[16];

in vec4 v_color;
in vec2 v_texCoords; // 0..1 over the region
out vec4 fragColor;

void main() {
  ivec2 size = textureSize(u_blocks, 0);
  uint texel = blockTexel(min(ivec2(v_texCoords * vec2(size)), size - 1));
  // SpriteBatch requires u_texture to be used, it is drawn with a white texture
  fragColor = v_color * texture(u_texture, v_texCoords) * vec4(u_opacities[opacityIndex(texel)], isSky(texel) ? 1.0 : 0.0, 0.0, 1.0);
}
