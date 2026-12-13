package no.elg.infiniteBootleg.core.world.light

import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.chunkOffset
import no.elg.infiniteBootleg.core.util.worldToChunk
import no.elg.infiniteBootleg.core.world.Material
import no.elg.infiniteBootleg.core.world.Material.Companion.emitsLight
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.materialOrAir
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn.Companion.FeatureFlag.BLOCKS_LIGHT_FLAG
import no.elg.infiniteBootleg.core.world.world.World
import kotlin.math.max
import kotlin.math.min

/**
 * Call [action] for each skylight source within the given world coordinates (all inclusive). Only blocks in loaded chunks are sources.
 *
 * A skylight source is the block just above the top light-blocking block of a column. Where a neighbouring column is taller (a cliff), every block from
 * this column's top up to the neighbour's top is a source too, so light shines sideways into the cliff face.
 *
 * Sources are emitted as [Material.Air], i.e., white light reaching [LightModel.maxDistance] of air. The consumer must check the distance to the light receiver.
 */
inline fun World.forEachSkylightSource(
  minWorldX: WorldCoord,
  maxWorldX: WorldCoord,
  minWorldY: WorldCoord,
  maxWorldY: WorldCoord,
  action: (LightSource) -> Unit
) {
  for (worldX in minWorldX..maxWorldX) {
    // The first non-light-blocking block of this column and its neighbours
    val topWorldY: WorldCoord = getTopBlockWorldY(worldX, BLOCKS_LIGHT_FLAG) + 1
    val neighbourTopWorldY: WorldCoord = max(getTopBlockWorldY(worldX - 1, BLOCKS_LIGHT_FLAG), getTopBlockWorldY(worldX + 1, BLOCKS_LIGHT_FLAG)) + 1

    // Every block from topWorldY and upward is above the top block, so no need to check for that.
    // When the neighbours are not taller, the range is only the top block
    for (worldY in max(topWorldY, minWorldY)..min(max(topWorldY, neighbourTopWorldY), maxWorldY)) {
      if (isSkylightSourceMaterial(worldX, worldY)) {
        action(LightSource(worldX, worldY, Material.Air))
      }
    }
  }
}

/**
 * @return If the block at the given location is in a loaded chunk and lets skylight through without being a light source itself
 */
@PublishedApi
internal fun World.isSkylightSourceMaterial(worldX: WorldCoord, worldY: WorldCoord): Boolean {
  val chunk = getChunk(worldX.worldToChunk(), worldY.worldToChunk(), load = false) ?: return false
  if (chunk.isInvalid) return false
  val material = chunk.getRawBlock(worldX.chunkOffset(), worldY.chunkOffset()).materialOrAir()
  return !material.blocksLight && !material.emitsLight
}
