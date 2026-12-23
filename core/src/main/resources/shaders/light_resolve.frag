#version 330 core

#include "block_texel.glsl"

uniform sampler2D u_rawLight;

out vec4 fragColor;

vec3 reinhard(vec3 v) { return v / (1.0 + v); }

// Mirrors CellLight.toneMapped, any change here must also be made there
vec3 toneMapped(vec3 rgb) {
  float luminance = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
  vec3 tv = reinhard(rgb);
  vec3 a = rgb / (1.0 + luminance);
  return a + tv * (tv - a);
}

void main() {
  ivec2 cell = ivec2(gl_FragCoord.xy);
  // light_accumulate skips open sky, so the raw light has nothing there
  if (isSky(blockTexel(cell / LIGHT_RESOLUTION))) {
    fragColor = vec4(1.0);
    return;
  }
  fragColor = vec4(toneMapped(texelFetch(u_rawLight, cell, 0).rgb), 1.0);
}
