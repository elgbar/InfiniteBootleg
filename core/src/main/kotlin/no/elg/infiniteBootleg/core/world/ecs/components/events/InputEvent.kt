package no.elg.infiniteBootleg.core.world.ecs.components.events

import no.elg.infiniteBootleg.core.world.Staff

sealed interface InputEvent : ECSEvent {

  interface MouseInputEvent {
    val screenX: Int
    val screenY: Int
  }

  /**
   * Key was just pressed down
   */
  value class KeyDownEvent(val keycode: Int) : InputEvent

  /**
   * Key is being held down. Will be fired on the first frame it was pushed down, together with [KeyDownEvent]
   */
  value class KeyIsDownEvent(val keycode: Int) : InputEvent

  value class KeyUpEvent(val keycode: Int) : InputEvent

  value class KeyTypedEvent(val char: Char) : InputEvent

  value class TouchDownEvent(override val screenX: Int, override val screenY: Int, val pointer: Int, val button: Int) :
    InputEvent,
    MouseInputEvent

  value class TouchUpEvent(override val screenX: Int, override val screenY: Int, val pointer: Int, val button: Int) :
    InputEvent,
    MouseInputEvent

  value class TouchDraggedEvent(override val screenX: Int, override val screenY: Int, val pointer: Int, val buttons: Set<Int>, val justPressed: Boolean) :
    InputEvent,
    MouseInputEvent

  value class MouseMovedEvent(override val screenX: Int, override val screenY: Int) :
    InputEvent,
    MouseInputEvent

  value class ScrolledEvent(val amountX: Float, val amountY: Float) : InputEvent

  value class SpellCastEvent(val staff: Staff) : InputEvent
}
