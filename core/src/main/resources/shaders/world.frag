#version 330 core

#include "block_texel.glsl"

const int SKY_LAYER = 1;
const int CAVE_LAYER = 2;

const int BLOCK_PIXELS = 16;
const int HALF = BLOCK_PIXELS / 2;
const int LAST = BLOCK_PIXELS - 1;

uniform sampler2DArray u_images;
uniform sampler2D u_light;       // from light_resolve, 2x2 texels per block, same region as u_blocks
uniform int u_lit;
uniform int u_outlineFunc;       // Settings.outlineFunc.ordinal
uniform float u_outlineStrength;

in vec2 v_pixel;
out vec4 fragColor;

vec4 image(ivec2 p, int layer) { return texelFetch(u_images, ivec3(p, layer), 0); }

bool isCutAway(ivec2 p, uint blockShape) {
  bool right = p.x >= HALF;
  bool top = p.y >= HALF;
  if (blockShape == SHAPE_STAIR_NE) return top && right;
  if (blockShape == SHAPE_STAIR_NW) return top && !right;
  if (blockShape == SHAPE_STAIR_SE) return !top && right;
  if (blockShape == SHAPE_STAIR_SW) return !top && !right;
  return false;
}

// How many outlines cross this pixel. They are blended one by one, so a corner is not the same as an edge
int outlineCount(ivec2 p, uint blockShape, uint edges) {
  int count = 0;
  if (blockShape == SHAPE_FULL) return count;
  if (!isCutAway(p, blockShape)) {
    if (p.y == LAST && (edges & EDGE_NORTH) != 0u) count++;
    if (p.x == LAST && (edges & EDGE_EAST) != 0u) count++;
    if (p.y == 0 && (edges & EDGE_SOUTH) != 0u) count++;
    if (p.x == 0 && (edges & EDGE_WEST) != 0u) count++;
  }

  // The two edges along the cut are always drawn, on the solid side of it
  bool cutRight = blockShape == SHAPE_STAIR_NE || blockShape == SHAPE_STAIR_SE;
  bool cutTop = blockShape == SHAPE_STAIR_NE || blockShape == SHAPE_STAIR_NW;
  int solidX = cutRight ? HALF - 1 : HALF;
  int solidY = cutTop ? HALF - 1 : HALF;
  if (p.y == solidY && (p.x >= HALF) == cutRight) count++;
  if (p.x == solidX && (p.y >= HALF) == cutTop) count++;
  return count;
}

// What glBlendEquation does with GL_ONE, GL_ONE and the outline as the source
vec3 blendOutline(vec3 outline, vec3 color) {
  if (u_outlineFunc == 0) return min(outline + color, 1.0);
  if (u_outlineFunc == 1) return max(outline - color, 0.0);
  if (u_outlineFunc == 2) return max(color - outline, 0.0);
  if (u_outlineFunc == 3) return min(outline, color);
  return max(outline, color);
}

void main() {
  ivec2 pixel = ivec2(floor(v_pixel));
  ivec2 p = pixel & LAST;
  // The far edge of the quad can round up to the first pixel outside the region
  ivec2 block = min(pixel >> 4, textureSize(u_blocks, 0) - 1);
  uint texel = blockTexel(block);
  uint blockShape = shape(texel);

  vec3 color = vec3(0.0);
  uint behind = background(texel);
  if (behind == BACKGROUND_SKY || (behind == BACKGROUND_SKY_ABOVE_CAVE && p.y >= HALF)) {
    color = image(p, SKY_LAYER).rgb;
  } else if (behind != BACKGROUND_NONE) {
    color = image(p, CAVE_LAYER).rgb;
  }

  uint layer = imageLayer(texel);
  if (layer != 0u && !isCutAway(p, blockShape)) {
    vec4 front = image(p, int(layer));
    color = mix(color, front.rgb, front.a);
  }

  int outlines = outlineCount(p, blockShape, openEdges(texel));
  if (outlines > 0) {
    vec3 outline = image(p, CAVE_LAYER).rgb * u_outlineStrength;
    for (int i = 0; i < outlines; i++) color = blendOutline(outline, color);
  }

  if (u_lit == 1) color *= texelFetch(u_light, min(pixel >> 3, textureSize(u_light, 0) - 1), 0).rgb;
  fragColor = vec4(color, 1.0);
}
