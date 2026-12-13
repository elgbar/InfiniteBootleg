package no.elg.infiniteBootleg.core.events

import no.elg.infiniteBootleg.core.events.api.ReasonedEvent
import no.elg.infiniteBootleg.core.events.api.ThreadType
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent.Companion.THREADS_ASYNC
import no.elg.infiniteBootleg.core.util.ChunkColumnFeatureFlag
import no.elg.infiniteBootleg.core.util.ChunkCoord
import no.elg.infiniteBootleg.core.util.LocalCoord
import no.elg.infiniteBootleg.core.util.WorldCompactLocArray
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn
import no.elg.infiniteBootleg.core.world.world.World
import kotlin.math.max
import kotlin.math.min

data class ChunkColumnUpdatedEvent(val chunkX: ChunkCoord, val localX: LocalCoord, val newTopWorldY: WorldCoord, val oldTopWorldY: WorldCoord, val flag: ChunkColumnFeatureFlag) :
  ThreadedEvent,
  ReasonedEvent {

  /**
   * All world locations from the old top coordinate to the new top coordinate, including the new changed coordinates
   */
  val calculatedDiffColumn: WorldCompactLocArray by lazy {
    val worldX = chunkX.chunkToWorld(localX).toDouble()
    val minY = min(oldTopWorldY, newTopWorldY).toDouble()
    val maxY = max(oldTopWorldY, newTopWorldY).toDouble()
    val offset = maxY - minY
    World.getLocationsAABBFromCorner(worldX, maxY, 0.0, offset)
  }

  override fun expectedThreadType(): Array<ThreadType> = THREADS_ASYNC
  override val reason: String
    get() = "Chunk column updated with flag ${ChunkColumn.Companion.FeatureFlag.featureFlagToString(flag)}"
}
