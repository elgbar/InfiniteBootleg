package no.elg.infiniteBootleg.core.world.light

import com.badlogic.gdx.graphics.Color
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.world.Material
import no.elg.infiniteBootleg.core.world.world.World
import kotlin.math.sqrt

/**
 * The formulas of the light model, shared by every light implementation.
 *
 * The GPU light shaders mirror these functions one-to-one (same names), so any change here must also be made there.
 */
object LightModel {

  /**
   * @return How far (in blocks) light from the given [material] reaches
   */
  fun maxDistance(material: Material): Float = material.lightRelativeBrightness * World.LIGHT_SOURCE_MAX_DISTANCE_F

  /**
   * @return How far (in blocks, center to center) to look for light emitting blocks of the given [material]. Slightly larger than [maxDistance]
   */
  fun searchRadius(material: Material): Float = material.lightRelativeBrightness * World.LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA_F

  /**
   * @param distSq Squared distance from the light source
   * @param maxDistance How far the light reaches, see [maxDistance]
   * @return Light intensity in `0.0..1.0` at the given distance, using [Settings.lightIntensityMapping]
   */
  fun intensity(distSq: Double, maxDistance: Float): Double =
    when (Settings.lightIntensityMapping) {
      // Linear falloff: 1.0 at source, 0.0 at maxDistance
      Settings.LightIntensityMapping.LINEAR -> {
        val t = (sqrt(distSq) / maxDistance).coerceIn(0.0, 1.0)
        1.0 - t
      }

      // Smoothstep falloff: zero derivative at both ends, same brightness profile as linear
      Settings.LightIntensityMapping.SMOOTH_FALLOFF_LINEAR_SPACE -> {
        val t = (sqrt(distSq) / maxDistance).coerceIn(0.0, 1.0)
        1.0 - t * t * (3.0 - 2.0 * t)
      }

      // Smoothstep in squared-distance space: bright for longer, fast falloff near edge, no sqrt needed
      Settings.LightIntensityMapping.SMOOTH_FALLOFF_SQUARED_SPACE -> {
        val maxDistSq = maxDistance * maxDistance
        val tSq = (distSq / maxDistSq).coerceIn(0.0, 1.0)
        1.0 - tSq * tSq * (3.0 - 2.0 * tSq)
      }
    }

  /**
   * Compensate intensity so all tint colors produce equal total light energy as white
   */
  fun colorCompensation(tint: Color): Float {
    val tintSum = tint.r + tint.g + tint.b
    return if (Settings.lightColorEnergyCompensation && tintSum > 0f) 3f / tintSum else 1f
  }

  /**
   * @param opacity The [Material.lightOpacity] of the block the ray steps through
   * @param opacityNormalizer L2/L1 ratio of the ray direction, so diagonal rays are not over-attenuated
   * @return How much light passes through one ray step, multiply this with the accumulated attenuation
   */
  fun stepTransmittance(opacity: Float, opacityNormalizer: Float): Float = 1.0f - opacity * opacityNormalizer
}
