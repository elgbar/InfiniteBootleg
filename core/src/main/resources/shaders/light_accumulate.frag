#version 330 core

const float LIGHT_RESOLUTION = 2.0;
const float LIGHT_CELL_SIZE = 1.0 / LIGHT_RESOLUTION;

#include "block_texel.glsl"

uniform float u_opacities[16];   // BlockImages.opacities, indexed by opacityIndex
uniform int u_intensityMapping;  // Settings.lightIntensityMapping.ordinal: 0 LINEAR, 1 SMOOTH_FALLOFF_LINEAR_SPACE, 2 SMOOTH_FALLOFF_SQUARED_SPACE
uniform int u_occlusion;         // 1 when Settings.lightOcclusion

flat in vec2 v_lightPos;
flat in vec3 v_tint;
flat in float v_scale;
flat in float v_maxDistance;

out vec4 fragColor;


float intensity(float distSq, float maxDistance) {
  /* port LightModel.intensity */
  if (u_intensityMapping == 0){
    //Settings.LightIntensityMapping.LINEAR
    // Linear falloff: 1.0 at source, 0.0 at maxDistance
    return 1.0 - clamp(sqrt(distSq) / maxDistance, 0.0, 1.0);
  } else if (u_intensityMapping == 1){
    //Settings.LightIntensityMapping.SMOOTH_FALLOFF_LINEAR_SPACE
    // Smoothstep falloff: zero derivative at both ends, same brightness profile as linear
    float t = clamp(sqrt(distSq) / maxDistance, 0.0, 1.0);
    return 1.0 - t * t * (3.0 - 2.0 * t);
  } else {
    // Settings.LightIntensityMapping.SMOOTH_FALLOFF_SQUARED_SPACE
    // Smoothstep in squared-distance space: bright for longer, fast falloff near edge, no sqrt needed
    float maxDistSq = maxDistance * maxDistance;
    float tSq = clamp(distSq / maxDistSq, 0.0, 1.0);
    return 1.0 - tSq * tSq * (3.0 - 2.0 * tSq);
  }
}

float stepTransmittance(float opacity, float opacityNormalizer) { return 1.0f - opacity * opacityNormalizer; }

float rayAttenuation(vec2 src, vec2 dst) {
  // Which subcell each point is in
  ivec2 srcCell = ivec2(floor(src / LIGHT_CELL_SIZE));
  ivec2 dstCell = ivec2(floor(dst / LIGHT_CELL_SIZE));
  if (srcCell == dstCell) return 1.0;

  vec2 dir = dst - src;

  // Diagonal rays take more steps over the same distance, so each step is weakened to compensate
  float opacityNormalizer = length(dir) / (abs(dir.x) + abs(dir.y));

  // Called stepDir because step() is a built-in GLSL function
  ivec2 stepDir = ivec2(dir.x > 0.0 ? 1 : -1, dir.y > 0.0 ? 1 : -1);

  // How much t it takes to cross one whole subcell along each axis. 1e30 stands in for Double.MAX_VALUE: never
  vec2 tDelta = vec2(
    dir.x != 0.0 ? abs(LIGHT_CELL_SIZE / dir.x) : 1e30,
    dir.y != 0.0 ? abs(LIGHT_CELL_SIZE / dir.y) : 1e30
  );

  // The t at which the ray reaches the next grid line on each axis
  vec2 tMax;
  if (dir.x > 0.0) {
    tMax.x = (float(srcCell.x + 1) * LIGHT_CELL_SIZE - src.x) / dir.x;
  } else if (dir.x < 0.0) {
    tMax.x = (src.x - float(srcCell.x) * LIGHT_CELL_SIZE) / -dir.x;
  } else {
    tMax.x = 1e30;
  }
  if (dir.y > 0.0) {
    tMax.y = (float(srcCell.y + 1) * LIGHT_CELL_SIZE - src.y) / dir.y;
  } else if (dir.y < 0.0) {
    tMax.y = (src.y - float(srcCell.y) * LIGHT_CELL_SIZE) / -dir.y;
  } else {
    tMax.y = 1e30;
  }

  ivec2 cell = srcCell;
  float attenuation = 1.0;

  // The walk takes exactly this many steps. As a loop bound it guarantees the loop ends,
  // even if float rounding ever steps past the destination
  int steps = abs(dstCell.x - srcCell.x) + abs(dstCell.y - srcCell.y);
  for (int s = 0; s < steps; s++) {
    // Cross whichever grid line comes first
    if (tMax.x < tMax.y) {
      cell.x += stepDir.x;
      tMax.x += tDelta.x;
    } else {
      cell.y += stepDir.y;
      tMax.y += tDelta.y;
    }

    // Arrived: the destination's own block does not dim it
    if (cell == dstCell) break;

    // cell >> 1 is the block this subcell belongs to, and the block texture has one texel per block
    // with the same origin as everything here, so that is also the texel coordinate
    float opacity = u_opacities[opacityIndex(blockTexel(cell >> 1))];
    attenuation *= stepTransmittance(opacity, opacityNormalizer);
    if (attenuation <= 0.0) return 0.0;
  }
  return attenuation;
}


void main() {
  vec2 cell = gl_FragCoord.xy / LIGHT_RESOLUTION; // centre of this subcell, region block units
  // Open sky is always fully lit by light_resolve (like SKYLIGHT_LIGHT_MAP on the CPU), so do not spend a ray on it.
  // ivec2(cell) is the block of this subcell, as cell is never negative
  if (isSky(blockTexel(ivec2(cell)))) discard;
  vec2 d = cell - v_lightPos;
  float falloff = intensity(dot(d, d), v_maxDistance);
  if (falloff <= 0.0) discard;
  float attenuation = u_occlusion == 1 ? rayAttenuation(v_lightPos, cell) : 1.0;
  if (attenuation <= 0.0) discard;
  float i = falloff * v_scale * attenuation;
  fragColor = vec4(v_tint * i, i);
}
