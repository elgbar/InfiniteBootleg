package no.elg.infiniteBootleg.core.world.chunks

import no.elg.infiniteBootleg.core.util.LocalCoord
import no.elg.infiniteBootleg.core.util.WorldCompactLocArray
import no.elg.infiniteBootleg.core.world.blocks.BlockLight
import no.elg.infiniteBootleg.core.world.light.LightSource

interface LitChunk {

  /**
   * All light emitting blocks in this chunk. Empty until the chunk has finished loading.
   *
   * The array is a snapshot that is replaced (never modified) when a light emitting block is added or removed. Do not modify it.
   */
  val lightSources: Array<LightSource>

  /** Update the light of the chunk  */
  fun updateAllBlockLights()

  fun getBlockLight(localX: LocalCoord, localY: LocalCoord): BlockLight

  /** Add a single world-coordinate light source to the chunk's pending-flush queue. */
  fun queueLightSource(compactWorldLoc: Long)

  /** Add many world-coordinate light sources to the chunk's pending-flush queue. */
  fun queueLightSources(compactWorldLocs: WorldCompactLocArray)

  /**
   * Drain the pending-flush queue and recalculate lighting for the affected blocks.
   * Cheap fast-path when the queue is empty.
   */
  fun flushPendingLightUpdates()

  /** Drop the pending-flush queue and cancel any running light recalculation */
  fun cancelLightUpdates()
}
