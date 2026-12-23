#include "generated_constants.glsl"

uniform sampler2D u_light;
uniform vec2 u_lightOrigin; // world pixels

vec3 lightAt(vec2 worldPixel) {
  ivec2 cell = ivec2(floor((worldPixel - u_lightOrigin) / float(LIGHT_CELL_PIXELS)));
  return texelFetch(u_light, clamp(cell, ivec2(0), textureSize(u_light, 0) - 1), 0).rgb;
}
