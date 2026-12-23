package no.elg.infiniteBootleg.core.world.chunks

import com.badlogic.gdx.utils.Disposable
import no.elg.infiniteBootleg.core.events.BlockChangedEvent
import no.elg.infiniteBootleg.core.events.api.EventManager
import no.elg.infiniteBootleg.core.events.api.RegisteredEventListener
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.queryEntities
import no.elg.infiniteBootleg.core.world.box2d.extensions.isAwake
import no.elg.infiniteBootleg.core.world.world.World
import java.util.concurrent.atomic.AtomicBoolean

class ChunkListeners(private val world: World) : Disposable {

  private val registered = AtomicBoolean(false)

  @Volatile
  private var listener: RegisteredEventListener? = null

  private fun onBlockChangeAwakeBox2dBodies(block: Block) {
    if (block.chunk.isValid) {
      block.queryEntities { body, _ -> body.isAwake = true }
    }
  }

  fun registerListenersIfNeeded() {
    if (!registered.compareAndSet(false, true)) return
    listener = EventManager.registerListener { event: BlockChangedEvent ->
      if (world.hasDisposeBegun) return@registerListener
      val block = event.oldOrNewBlock ?: return@registerListener
      onBlockChangeAwakeBox2dBodies(block)
    }
  }

  override fun dispose() {
    listener?.removeListener()
    listener = null
  }
}
