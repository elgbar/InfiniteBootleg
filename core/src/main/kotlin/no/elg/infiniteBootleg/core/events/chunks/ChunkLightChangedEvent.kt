package no.elg.infiniteBootleg.core.events.chunks

import no.elg.infiniteBootleg.core.events.api.ReasonedEvent
import no.elg.infiniteBootleg.core.events.api.ThreadType
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent.Companion.THREADS_ASYNC_PHYSICS
import no.elg.infiniteBootleg.core.util.ChunkCompactLoc
import no.elg.infiniteBootleg.core.util.LocalCoord

/**
 * Indicates that a chunk's light is about to be updated
 */
value class ChunkLightChangedEvent(override val chunkLoc: ChunkCompactLoc, val localX: LocalCoord, val localY: LocalCoord) :
  ThreadedEvent,
  ChunkPositionEvent,
  ReasonedEvent {

  override fun expectedThreadType(): Array<ThreadType> = THREADS_ASYNC_PHYSICS
  override val reason: String
    get() = "Chunk light changed"
}
