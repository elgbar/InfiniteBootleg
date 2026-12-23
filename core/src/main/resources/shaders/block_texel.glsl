#include "generated_constants.glsl"

uniform usampler2D u_blocks; // one texel per block, row 0 = lowest row of the region

uint blockTexel(ivec2 block) { return texelFetch(u_blocks, block, 0).r; }

uint imageLayer(uint texel) { return texel & IMAGE_MASK; }
uint background(uint texel) { return (texel >> BACKGROUND_SHIFT) & BACKGROUND_MASK; }
uint shape(uint texel) { return (texel >> SHAPE_SHIFT) & SHAPE_MASK; }
uint openEdges(uint texel) { return (texel >> EDGES_SHIFT) & EDGES_MASK; }
uint opacityIndex(uint texel) { return (texel >> OPACITY_SHIFT) & OPACITY_MASK; }
bool isSky(uint texel) { return (texel & SKY_BIT) != 0u; }
