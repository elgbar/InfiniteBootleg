package no.elg.infiniteBootleg.core.events.chunks

import no.elg.infiniteBootleg.core.events.api.ReasonedEvent
import no.elg.infiniteBootleg.core.events.api.ThreadType
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent.Companion.THREADS_ASYNC_PHYSICS
import no.elg.infiniteBootleg.core.world.chunks.Chunk

/**
 * Fired when a chunk has been fully loaded and can be used normally
 */
value class ChunkLoadedEvent(override val chunk: Chunk, val isNewlyGenerated: Boolean) :
  ThreadedEvent,
  ChunkEvent,
  ReasonedEvent {

  override fun expectedThreadType(): Array<ThreadType> = THREADS_ASYNC_PHYSICS
  override val reason: String
    get() = if (isNewlyGenerated) "Chunk was newly generated" else "Chunk was loaded from disk"
}
