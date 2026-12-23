#version 330 core

#include "block_texel.glsl"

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

// texelFetch outside a texture is undefined, and the far edge of the quad can round up to the first pixel outside the region
ivec2 insideRegion(ivec2 pixel) { return clamp(pixel, ivec2(0), textureSize(u_blocks, 0) * BLOCK_PIXELS - 1); }

bool isSolidAt(ivec2 pixel) {
  ivec2 inside = insideRegion(pixel);
  uint texel = blockTexel(inside / BLOCK_PIXELS);
  return isSolid(texel) && !isCutAway(inside & LAST, shape(texel));
}

// How many outlines cross this pixel. They are blended one by one, so a corner is not the same as an edge
int outlineCount(ivec2 pixel) {
  if (!isSolidAt(pixel)) return 0;
  int count = 0;
  if (!isSolidAt(pixel + ivec2(0, 1))) count++;
  if (!isSolidAt(pixel + ivec2(1, 0))) count++;
  if (!isSolidAt(pixel - ivec2(0, 1))) count++;
  if (!isSolidAt(pixel - ivec2(1, 0))) count++;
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
  ivec2 pixel = insideRegion(ivec2(floor(v_pixel)));
  ivec2 p = pixel & LAST;
  uint texel = blockTexel(pixel / BLOCK_PIXELS);
  uint blockShape = shape(texel);

  vec3 color = vec3(0.0);
  uint behind = background(texel);
  if (behind == BACKGROUND_SKY || (behind == BACKGROUND_SKY_ABOVE_CAVE && p.y >= HALF)) {
    color = image(p, SKY_LAYER).rgb;
  } else if (behind != BACKGROUND_NONE) {
    color = image(p, CAVE_LAYER).rgb;
  }

  uint layer = imageLayer(texel);
  if (layer != NO_IMAGE && !isCutAway(p, blockShape)) {
    vec4 front = image(p, int(layer));
    color = mix(color, front.rgb, front.a);
  }

  int outlines = outlineCount(pixel);
  if (outlines > 0) {
    vec3 outline = image(p, CAVE_LAYER).rgb * u_outlineStrength;
    for (int i = 0; i < outlines; i++) color = blendOutline(outline, color);
  }

  if (u_lit == 1) color *= texelFetch(u_light, min(pixel / LIGHT_CELL_PIXELS, textureSize(u_light, 0) - 1), 0).rgb;
  fragColor = vec4(color, 1.0);
}
