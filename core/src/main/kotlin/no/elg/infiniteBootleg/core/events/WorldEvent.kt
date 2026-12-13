package no.elg.infiniteBootleg.core.events

import no.elg.infiniteBootleg.core.events.api.ThreadType
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent
import no.elg.infiniteBootleg.core.events.api.ThreadedEvent.Companion.THREADS_PHYSICS
import no.elg.infiniteBootleg.core.world.world.World

/**
 * Events which happen in the context of a [world].
 */
interface WorldEvent : ThreadedEvent {
  val world: World

  override fun expectedThreadType(): Array<ThreadType> = THREADS_PHYSICS
}
