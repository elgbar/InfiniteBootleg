package no.elg.infiniteBootleg.core.events

import it.unimi.dsi.fastutil.longs.LongSet
import no.elg.infiniteBootleg.core.events.api.ReasonedEvent
import no.elg.infiniteBootleg.core.events.api.ThreadType
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent.Companion.THREADS_PHYSICS
import no.elg.infiniteBootleg.core.util.WorldCompactLoc

value class LeafDecayCheckEvent(val compactBlockLoc: WorldCompactLoc, val seen: LongSet) :
  ThreadedEvent,
  ReasonedEvent {
  override fun expectedThreadType(): Array<ThreadType> = THREADS_PHYSICS
  override val reason: String
    get() = "Checking if the leaf should decay"
}
