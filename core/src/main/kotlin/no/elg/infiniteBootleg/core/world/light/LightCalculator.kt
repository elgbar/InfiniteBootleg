package no.elg.infiniteBootleg.core.world.light

import com.badlogic.gdx.graphics.Color
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.distCubed
import no.elg.infiniteBootleg.core.world.Material
import no.elg.infiniteBootleg.core.world.blocks.BlockLight.Companion.LIGHT_RESOLUTION
import no.elg.infiniteBootleg.core.world.blocks.BlockLight.Companion.centerOfSubcell
import no.elg.infiniteBootleg.core.world.blocks.BlockLight.Companion.lightMapIndex
import no.elg.infiniteBootleg.core.world.blocks.LightMap
import no.elg.infiniteBootleg.core.world.world.World
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

private const val LIGHT_CELL_SIZE = 1.0 / LIGHT_RESOLUTION

/**
 * Calculates the light a single block receives from light sources, on the CPU.
 *
 * Usage: call [accumulate] once per light source shining on the target block, then [finish] once.
 */
value class LightCalculator(val world: World) {

  /**
   * Add the light from the source block at ([srcWorldX], [srcWorldY]) to each sub-cell of the target block at ([targetWorldX], [targetWorldY])
   *
   * @param srcMaterial The material of the light source. A material that does not [emit light][Material.lightColor] is treated as white skylight
   * @param out The (untone-mapped) light map to add the light to
   */
  fun accumulate(
    srcWorldX: WorldCoord,
    srcWorldY: WorldCoord,
    srcMaterial: Material,
    targetWorldX: WorldCoord,
    targetWorldY: WorldCoord,
    out: LightMap
  ) {
    val nx = srcWorldX + 0.5
    val ny = srcWorldY + 0.5
    // If null but we still got here, then the block is a skylight and thus should be white
    val tint: Color = srcMaterial.lightColor ?: Color.WHITE
    val brightnessCompensation = LightModel.colorCompensation(tint)
    val maxDistance = LightModel.maxDistance(srcMaterial)

    for (dx in 0 until LIGHT_RESOLUTION) {
      for (dy in 0 until LIGHT_RESOLUTION) {
        val cellX = targetWorldX + centerOfSubcell(dx)
        val cellY = targetWorldY + centerOfSubcell(dy)

        // Compute ray attenuation per subcell, stepping at subcell resolution
        val attenuation = if (Settings.lightOcclusion) {
          rayAttenuation(nx, ny, cellX, cellY)
        } else {
          1.0f
        }
        if (attenuation <= 0f) continue

        val distSq = distCubed(cellX, cellY, nx, ny)
        val intensity = LightModel.intensity(distSq, maxDistance)

        out.updateColor(lightMapIndex(dx, dy), (intensity * Settings.lightIntensityMultiplier * brightnessCompensation * attenuation).toFloat(), tint)
      }
    }
  }

  /**
   * Apply tone mapping, using [Settings.lightToneMapping], after all light sources have been [accumulated][accumulate]
   */
  fun finish(out: LightMap) {
    when (Settings.lightToneMapping) {
      Settings.LightToneMapping.REINHARD -> out.calculateReinhardToneMapping()
      Settings.LightToneMapping.REINHARD_JODIE_LUMINANCE_BY_INTENSITY -> out.calculateReinhardJodieToneMapping()
      Settings.LightToneMapping.REINHARD_JODIE_LUMINANCE_BY_COLOR -> out.calculateReinhardJodieToneMappingLuminanceByColor()
      Settings.LightToneMapping.CLAMP -> Unit
    }
  }

  /**
   * Compute light attenuation along the ray from source to destination using DDA at subcell resolution.
   * Steps through a grid that is [LIGHT_RESOLUTION] times finer than the block grid for precise ray paths.
   * Opacity is applied on every subcell step, so a ray crossing a block is attenuated about [LIGHT_RESOLUTION] times by it.
   * Skips source and destination subcells.
   *
   * @return attenuation in [0.0, 1.0] where 1.0 = no occlusion, 0.0 = fully blocked
   */
  private fun rayAttenuation(srcX: Double, srcY: Double, dstX: Double, dstY: Double): Float {
    // Convert to subcell grid coordinates
    val srcCellX = floor(srcX / LIGHT_CELL_SIZE).toInt()
    val srcCellY = floor(srcY / LIGHT_CELL_SIZE).toInt()
    val dstCellX = floor(dstX / LIGHT_CELL_SIZE).toInt()
    val dstCellY = floor(dstY / LIGHT_CELL_SIZE).toInt()

    if (srcCellX == dstCellX && srcCellY == dstCellY) return 1.0f

    val dirX = dstX - srcX
    val dirY = dstY - srcY

    // Normalize per-step opacity by L2/L1 ratio of the ray direction.
    // Diagonal rays have more DDA steps than axis-aligned rays for the same distance,
    // so we scale down each step's opacity to compensate, producing circular shadows.
    val euclidean = sqrt(dirX * dirX + dirY * dirY)
    val manhattan = abs(dirX) + abs(dirY)
    val opacityNormalizer = if (manhattan > 0) (euclidean / manhattan).toFloat() else 1f

    val stepX = if (dirX > 0) 1 else -1
    val stepY = if (dirY > 0) 1 else -1

    val tDeltaX = if (dirX != 0.0) abs(LIGHT_CELL_SIZE / dirX) else Double.MAX_VALUE
    val tDeltaY = if (dirY != 0.0) abs(LIGHT_CELL_SIZE / dirY) else Double.MAX_VALUE

    var tMaxX = if (dirX > 0) {
      ((srcCellX + 1) * LIGHT_CELL_SIZE - srcX) / dirX
    } else if (dirX < 0) {
      (srcX - srcCellX * LIGHT_CELL_SIZE) / -dirX
    } else {
      Double.MAX_VALUE
    }

    var tMaxY = if (dirY > 0) {
      ((srcCellY + 1) * LIGHT_CELL_SIZE - srcY) / dirY
    } else if (dirY < 0) {
      (srcY - srcCellY * LIGHT_CELL_SIZE) / -dirY
    } else {
      Double.MAX_VALUE
    }

    var cx = srcCellX
    var cy = srcCellY
    var attenuation = 1.0f

    while (true) {
      // Step to the next subcell
      if (tMaxX < tMaxY) {
        cx += stepX
        tMaxX += tDeltaX
      } else {
        cy += stepY
        tMaxY += tDeltaY
      }

      // Reached destination subcell, stop
      if (cx == dstCellX && cy == dstCellY) break

      // Convert subcell coords to block coords
      val blockX: WorldCoord = Math.floorDiv(cx, LIGHT_RESOLUTION)
      val blockY: WorldCoord = Math.floorDiv(cy, LIGHT_RESOLUTION)

      val material = world.getMaterial(blockX, blockY, loadChunk = false)
      attenuation *= LightModel.stepTransmittance(material.lightOpacity, opacityNormalizer)
      if (attenuation <= 0f) return 0f
    }

    return attenuation
  }
}
