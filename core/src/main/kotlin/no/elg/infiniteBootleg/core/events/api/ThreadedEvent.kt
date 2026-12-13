package no.elg.infiniteBootleg.core.events.api

import no.elg.infiniteBootleg.core.Settings

/**
 * An event which is expected to run one of the thread types specified in [expectedThreadType]
 */
interface ThreadedEvent : Event {

  fun expectedThreadType(): Array<ThreadType>

  fun checkDispatchThread() {
    val dispatchedThreadType: ThreadType = ThreadType.currentThreadType()
    val expectedThreadType = expectedThreadType()
    if (expectedThreadType.isNotEmpty() && dispatchedThreadType !in expectedThreadType) {
      Settings.handleWrongThreadAsyncEvents.handle {
        "Expected the event ${this::class.simpleName} to be dispatched on one of ${expectedThreadType.contentToString()}, but it was dispatched from a $dispatchedThreadType thread type"
      }
    }
  }

  companion object {
    val THREADS_ASYNC: Array<ThreadType> = arrayOf(ThreadType.ASYNC)
    val THREADS_PHYSICS: Array<ThreadType> = arrayOf(ThreadType.PHYSICS)
    val THREADS_ASYNC_PHYSICS: Array<ThreadType> = arrayOf(ThreadType.ASYNC, ThreadType.PHYSICS)
  }
}
