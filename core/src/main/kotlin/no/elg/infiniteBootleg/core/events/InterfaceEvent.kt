package no.elg.infiniteBootleg.core.events

import no.elg.infiniteBootleg.core.events.api.Event
import no.elg.infiniteBootleg.core.inventory.container.InterfaceId

sealed interface InterfaceEvent : Event {

  val interfaceId: InterfaceId

  /**
   * Fired just before an interface is shown
   */
  value class Opening(override val interfaceId: InterfaceId) : InterfaceEvent

  /**
   * Fired just after an interface is hidden
   */
  value class Closed(override val interfaceId: InterfaceId) : InterfaceEvent

  /**
   * Fired after a new interface has been created
   */
  value class Added(override val interfaceId: InterfaceId) : InterfaceEvent

  /**
   * Fired after an interface is removed
   */
  value class Removed(override val interfaceId: InterfaceId) : InterfaceEvent
}
