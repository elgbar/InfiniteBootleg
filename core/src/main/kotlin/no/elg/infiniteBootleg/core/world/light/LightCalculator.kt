package no.elg.infiniteBootleg.core.world.light

import com.badlogic.gdx.graphics.Color
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.util.ChunkCoord
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.chunkOffset
import no.elg.infiniteBootleg.core.util.distCubed
import no.elg.infiniteBootleg.core.util.worldToChunk
import no.elg.infiniteBootleg.core.world.Material
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.materialOrAir
import no.elg.infiniteBootleg.core.world.blocks.BlockLight.Companion.LIGHT_RESOLUTION
import no.elg.infiniteBootleg.core.world.blocks.BlockLight.Companion.centerOfSubcell
import no.elg.infiniteBootleg.core.world.blocks.CellLight
import no.elg.infiniteBootleg.core.world.blocks.LightMap
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.world.World
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

private const val LIGHT_CELL_SIZE = 1.0 / LIGHT_RESOLUTION

/**
 * Calculates the light a single block receives from light sources, on the CPU.
 *
 * Usage: start with [LightMap.Companion.NO_LIGHTS_LIGHT_MAP], [accumulate] once per light source shining on the target block, then [finish] once.
 */
value class LightCalculator(val world: World) {

  /**
   * Add the light from the source block at ([srcWorldX], [srcWorldY]) to each sub-cell of the target block at ([targetWorldX], [targetWorldY])
   *
   * @param srcMaterial The material of the light source. A material that does not [emit light][Material.lightColor] is treated as white skylight
   * @param current The (untone-mapped) light the target block has received so far
   * @return [current] plus the light from the source
   */
  fun accumulate(
    srcWorldX: WorldCoord,
    srcWorldY: WorldCoord,
    srcMaterial: Material,
    targetWorldX: WorldCoord,
    targetWorldY: WorldCoord,
    current: LightMap
  ): LightMap {
    val nx = srcWorldX + 0.5
    val ny = srcWorldY + 0.5
    // If null but we still got here, then the block is a skylight and thus should be white
    val tint: Color = srcMaterial.lightColor ?: Color.WHITE
    val brightnessCompensation = LightModel.colorCompensation(tint)
    val maxDistance = LightModel.maxDistance(srcMaterial)

    val left = targetWorldX + centerOfSubcell(0)
    val right = targetWorldX + centerOfSubcell(1)
    val bottom = targetWorldY + centerOfSubcell(0)
    val top = targetWorldY + centerOfSubcell(1)
    return LightMap(
      current.x0y0 + cellLight(nx, ny, left, bottom, tint, brightnessCompensation, maxDistance),
      current.x0y1 + cellLight(nx, ny, left, top, tint, brightnessCompensation, maxDistance),
      current.x1y0 + cellLight(nx, ny, right, bottom, tint, brightnessCompensation, maxDistance),
      current.x1y1 + cellLight(nx, ny, right, top, tint, brightnessCompensation, maxDistance)
    )
  }

  /**
   * @return The light from the source at ([srcX], [srcY]) reaching the sub-cell centered at ([cellX], [cellY])
   */
  private fun cellLight(
    srcX: Double,
    srcY: Double,
    cellX: Double,
    cellY: Double,
    tint: Color,
    brightnessCompensation: Float,
    maxDistance: Float
  ): CellLight {
    // Check the falloff first, so no ray is traced to cells beyond the light's reach
    val distSq = distCubed(cellX, cellY, srcX, srcY)
    val falloff = LightModel.intensity(distSq, maxDistance)
    if (falloff <= 0.0) return CellLight.DARK

    // Compute ray attenuation per subcell, stepping at subcell resolution
    val attenuation = if (Settings.lightOcclusion) {
      rayAttenuation(srcX, srcY, cellX, cellY)
    } else {
      1.0f
    }
    if (attenuation <= 0f) return CellLight.DARK

    val intensity = (falloff * Settings.lightIntensityMultiplier * brightnessCompensation * attenuation).toFloat()
    return CellLight(intensity * tint.r, intensity * tint.g, intensity * tint.b, intensity)
  }

  /**
   * Apply tone mapping, using [Settings.lightToneMapping], after all light sources have been [accumulated][accumulate]
   */
  fun finish(current: LightMap): LightMap = current.toneMapped(Settings.lightToneMapping)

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

    // A ray crosses at most a few chunks and visits each block on about LIGHT_RESOLUTION steps in a row,
    // so remember the current chunk and the current block's transmittance instead of looking them up on every step
    var chunkX: ChunkCoord = Int.MIN_VALUE
    var chunkY: ChunkCoord = Int.MIN_VALUE
    var chunk: Chunk? = null
    var blockX: WorldCoord = Int.MIN_VALUE
    var blockY: WorldCoord = Int.MIN_VALUE
    var blockTransmittance = 1.0f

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
      // note: this assumes LIGHT_RESOLUTION=2, otherwise we must use floorDiv
      val stepBlockX: WorldCoord = cx shr 1 // Math.floorDiv(cx, LIGHT_RESOLUTION)
      val stepBlockY: WorldCoord = cy shr 1 // Math.floorDiv(cy, LIGHT_RESOLUTION)

      if (stepBlockX != blockX || stepBlockY != blockY) {
        blockX = stepBlockX
        blockY = stepBlockY
        val stepChunkX = blockX.worldToChunk()
        val stepChunkY = blockY.worldToChunk()
        if (stepChunkX != chunkX || stepChunkY != chunkY) {
          chunkX = stepChunkX
          chunkY = stepChunkY
          chunk = world.getChunk(chunkX, chunkY, load = false)
        }
        // Unloaded chunks are treated as air, the same as World.getMaterial with loadChunk = false
        val material = chunk?.getRawBlock(blockX.chunkOffset(), blockY.chunkOffset()).materialOrAir()
        blockTransmittance = LightModel.stepTransmittance(material.lightOpacity, opacityNormalizer)
      }

      // Opacity is still applied on every subcell step
      attenuation *= blockTransmittance
      if (attenuation <= 0f) return 0f
    }

    return attenuation
  }
}
