package no.elg.infiniteBootleg.core.world.light

import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.chunkOffset
import no.elg.infiniteBootleg.core.util.dst2
import no.elg.infiniteBootleg.core.util.isWithinRadius
import no.elg.infiniteBootleg.core.util.worldToChunk
import no.elg.infiniteBootleg.core.world.blocks.BlockLight.Companion.COMPLETE_DARKNESS
import no.elg.infiniteBootleg.core.world.blocks.LightMap
import no.elg.infiniteBootleg.core.world.blocks.LightMap.Companion.Brightness
import no.elg.infiniteBootleg.core.world.blocks.LightMap.Companion.NO_LIGHTS_LIGHT_MAP
import no.elg.infiniteBootleg.core.world.blocks.LightMap.Companion.SKYLIGHT_LIGHT_MAP
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn.Companion.FeatureFlag.BLOCKS_LIGHT_FLAG
import no.elg.infiniteBootleg.core.world.world.World
import no.elg.infiniteBootleg.core.world.world.World.Companion.HALF_BLOCK_SIZE
import no.elg.infiniteBootleg.core.world.world.World.Companion.LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA
import no.elg.infiniteBootleg.core.world.world.World.Companion.LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA_POW

/**
 * Calculate the light of a single block on demand, with the same light model as the rendered light.
 *
 * Meant for game rules that need to know how bright a few blocks are (e.g., monster spawning), not for lighting the whole world.
 * Thread safe, nothing is cached.
 */
value class LightQuery(val world: World) {

  /**
   * @return The average brightness of the block at the given location, in `0f..1f`
   */
  fun brightness(worldX: WorldCoord, worldY: WorldCoord): Brightness = sample(worldX, worldY).averageBrightness()

  /**
   * Cheaper than checking [brightness] against [COMPLETE_DARKNESS], as it stops at the first light source that reaches the block
   *
   * @return If any light reaches the block at the given location
   */
  fun isLit(worldX: WorldCoord, worldY: WorldCoord): Boolean {
    if (isAboveTopBlock(worldX, worldY)) return true
    val calculator = LightCalculator(world)
    forEachSource(worldX, worldY) { source ->
      // Tone mapping keeps zero at zero and anything above zero, above zero; so the untone-mapped light of one source is enough
      val light = calculator.accumulate(source.worldX, source.worldY, source.material, worldX, worldY, NO_LIGHTS_LIGHT_MAP)
      if (light.averageBrightness() > COMPLETE_DARKNESS) return true
    }
    return false
  }

  /**
   * Calculate the tone-mapped light of each sub-cell of the block at the given location
   *
   * @return The light of the block. Do not modify it, it might be the shared [SKYLIGHT_LIGHT_MAP] or [NO_LIGHTS_LIGHT_MAP]
   */
  fun sample(worldX: WorldCoord, worldY: WorldCoord): LightMap {
    if (isAboveTopBlock(worldX, worldY)) {
      // Skylight blocks are always fully lit
      return SKYLIGHT_LIGHT_MAP
    }
    val calculator = LightCalculator(world)
    var lightMap: LightMap? = null
    forEachSource(worldX, worldY) { source ->
      lightMap = calculator.accumulate(source.worldX, source.worldY, source.material, worldX, worldY, lightMap ?: NO_LIGHTS_LIGHT_MAP)
    }
    return lightMap?.let(calculator::finish) ?: NO_LIGHTS_LIGHT_MAP
  }

  /**
   * Call [action] for each light source (skylight first, then light emitting blocks) that might shine on the block at the given location
   */
  inline fun forEachSource(worldX: WorldCoord, worldY: WorldCoord, action: (LightSource) -> Unit) {
    val minX = worldX - LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA
    val maxX = worldX + LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA
    val minY = worldY - LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA
    val maxY = worldY + LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA

    world.forEachSkylightSource(minX, maxX, minY, maxY) { source ->
      if (dst2(worldX, worldY, source.worldX, source.worldY) <= LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA_POW) {
        action(source)
      }
    }
    val centerX = worldX + HALF_BLOCK_SIZE
    val centerY = worldY + HALF_BLOCK_SIZE
    world.forEachLightSource(minX, minY, maxX, maxY) { source ->
      if (isWithinRadius(LightModel.searchRadius(source.material), centerX, centerY, source.worldX, source.worldY)) {
        action(source)
      }
    }
  }

  fun isAboveTopBlock(worldX: WorldCoord, worldY: WorldCoord): Boolean =
    world.getChunkColumn(worldX.worldToChunk()).isBlockAboveTopBlock(worldX.chunkOffset(), worldY, BLOCKS_LIGHT_FLAG)
}
