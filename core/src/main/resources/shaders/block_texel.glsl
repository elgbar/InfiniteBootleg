// The bit layout is written by BlockTexel.kt, so the two must be changed together

const uint BACKGROUND_NONE = 0u;
const uint BACKGROUND_SKY = 1u;
const uint BACKGROUND_CAVE = 2u;
const uint BACKGROUND_SKY_ABOVE_CAVE = 3u;

const uint SHAPE_FULL = 0u;
const uint SHAPE_STAIR_NE = 1u;
const uint SHAPE_STAIR_NW = 2u;
const uint SHAPE_STAIR_SE = 3u;
const uint SHAPE_STAIR_SW = 4u;

const uint EDGE_NORTH = 1u;
const uint EDGE_EAST = 2u;
const uint EDGE_SOUTH = 4u;
const uint EDGE_WEST = 8u;

uniform usampler2D u_blocks; // one texel per block, row 0 = lowest row of the region

uint blockTexel(ivec2 block) { return texelFetch(u_blocks, block, 0).r; }

uint imageLayer(uint texel) { return texel & 1023u; }
uint background(uint texel) { return (texel >> 10) & 3u; }
uint shape(uint texel) { return (texel >> 12) & 7u; }
uint openEdges(uint texel) { return (texel >> 15) & 15u; }
uint opacityIndex(uint texel) { return (texel >> 19) & 15u; }
bool isSky(uint texel) { return ((texel >> 23) & 1u) != 0u; }
