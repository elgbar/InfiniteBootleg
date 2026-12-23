#version 330 core

#include "block_texel.glsl"

// Turns the raw accumulated light into the final light, which everything in the world is multiplied with.
// Mirrors LightCalculator.finish (tone mapping) and the skylight shortcut in LightQuery.sample

uniform sampler2D u_rawLight;  // from light_accumulate, one texel per subcell
uniform int u_toneMapping;     // Settings.lightToneMapping.ordinal

out vec4 fragColor;

// Overloaded on vec3, so it works on all three colour channels at once
vec3 reinhard(vec3 v) { return v / (1.0 + v); }

// Mirrors CellLight.reinhardJodie (the code, not its comment)
vec3 reinhardJodie(vec3 v, float luminance) {
  vec3 tv = reinhard(v);
  vec3 a = v / (1.0 + luminance);
  return a + tv * (tv - a);
}

// Mirrors CellLight.toneMapped
vec3 toneMapped(vec3 rgb, float i) {
  if (u_toneMapping == 0) {
    // REINHARD
    return reinhard(rgb);
  } else if (u_toneMapping == 1) {
    // REINHARD_JODIE_LUMINANCE_BY_INTENSITY
    return reinhardJodie(rgb, i);
  } else if (u_toneMapping == 2) {
    // REINHARD_JODIE_LUMINANCE_BY_COLOR: dot(rgb, weights) = r * 0.2126 + g * 0.7152 + b * 0.0722
    return reinhardJodie(rgb, dot(rgb, vec3(0.2126, 0.7152, 0.0722)));
  } else {
    // CLAMP: CellLight leaves the light as is, but the CPU renderer passes it through Color.set, which clamps it to 0..1
    return clamp(rgb, 0.0, 1.0);
  }
}

void main() {
  ivec2 cell = ivec2(gl_FragCoord.xy);
  // Open sky is always fully lit, like SKYLIGHT_LIGHT_MAP on the CPU. The accumulation pass skips it, so there is no light to read there
  if (isSky(blockTexel(cell >> 1))) {
    fragColor = vec4(1.0);
    return;
  }
  vec4 light = texelFetch(u_rawLight, cell, 0); // rgb = colour, a = the intensity channel i
  fragColor = vec4(toneMapped(light.rgb, light.a), 1.0);
}
