package no.elg.infiniteBootleg.core.events

import no.elg.infiniteBootleg.core.events.api.ReasonedEvent
import no.elg.infiniteBootleg.core.events.api.ThreadType
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent.Companion.THREADS_ASYNC_PHYSICS
import no.elg.infiniteBootleg.core.world.blocks.Block

/**
 * Indicates that a block in a chunk have been modified.
 *
 * This event will not be triggered when a non-existing block becomes an air block or the other way around
 */
value class BlockChangedEvent(val oldBlock: Block?, val newBlock: Block?) :
  ThreadedEvent,
  ReasonedEvent {

  val oldOrNewBlock get() = oldBlock ?: newBlock
  val chunk get() = oldOrNewBlock?.chunk
  val world get() = oldOrNewBlock?.world

  override fun expectedThreadType(): Array<ThreadType> = THREADS_ASYNC_PHYSICS
  override val reason: String
    get() = "Block changed from ${oldBlock?.material} to ${newBlock?.material}"
}
