package no.elg.infiniteBootleg.core.world.chunks

import com.badlogic.gdx.utils.Disposable
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.events.BlockChangedEvent
import no.elg.infiniteBootleg.core.events.ChunkColumnUpdatedEvent
import no.elg.infiniteBootleg.core.events.api.EventManager
import no.elg.infiniteBootleg.core.events.api.RegisteredEventListener
import no.elg.infiniteBootleg.core.events.chunks.ChunkLightChangedEvent
import no.elg.infiniteBootleg.core.events.chunks.ChunkLoadedEvent
import no.elg.infiniteBootleg.core.util.ChunkCoord
import no.elg.infiniteBootleg.core.util.compactChunkToWorld
import no.elg.infiniteBootleg.core.util.decompactLocX
import no.elg.infiniteBootleg.core.util.decompactLocY
import no.elg.infiniteBootleg.core.util.isWithinRadius
import no.elg.infiniteBootleg.core.util.worldToChunk
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.queryEntities
import no.elg.infiniteBootleg.core.world.box2d.extensions.isAwake
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn.Companion.FeatureFlag.isBlocksLightFlag
import no.elg.infiniteBootleg.core.world.world.World
import no.elg.infiniteBootleg.core.world.world.World.Companion.LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

class ChunkListeners(private val world: World) : Disposable {

  private val registered = AtomicBoolean(false)

  @Volatile
  private var listeners: List<RegisteredEventListener> = emptyList()

  private fun loadedChunk(chunkX: ChunkCoord, chunkY: ChunkCoord): Chunk? = world.getChunk(chunkX, chunkY, false)

  private inline fun forEachLoadedNeighbor(chunkX: ChunkCoord, chunkY: ChunkCoord, action: (Chunk) -> Unit) {
    for (dx in -1..1) {
      for (dy in -1..1) {
        if (dx == 0 && dy == 0) continue
        loadedChunk(chunkX + dx, chunkY + dy)?.also(action)
      }
    }
  }

  private fun onBlockChangedUpdateTexture(block: Block) {
    forEachLoadedNeighbor(block.chunk.chunkX, block.chunk.chunkY) { neighbor ->
      if (neighbor is TexturedChunk && neighbor.isWithinRadius(block, 1f)) {
        neighbor.queueForRendering(false)
      }
    }
  }

  private fun onTopBlockChangedUpdateTexture(event: ChunkColumnUpdatedEvent) {
    val minChunkY = min(event.oldTopWorldY, event.newTopWorldY).worldToChunk()
    val maxChunkY = max(event.oldTopWorldY, event.newTopWorldY).worldToChunk()
    for (chunkY in minChunkY..maxChunkY) {
      val chunk = loadedChunk(event.chunkX, chunkY)
      if (chunk is TexturedChunk) {
        chunk.queueForRendering(false)
      }
    }
  }

  private fun onTopBlockChangedQueueLegacyLight(event: ChunkColumnUpdatedEvent) {
    val minChunkY = (min(event.oldTopWorldY, event.newTopWorldY) - LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA).worldToChunk()
    val maxChunkY = (max(event.oldTopWorldY, event.newTopWorldY) + LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA).worldToChunk()
    val diffColumn = event.calculatedDiffColumn
    for (chunkX in (event.chunkX - LEGACY_LIGHT_CHUNK_COLUMN_RANGE)..(event.chunkX + LEGACY_LIGHT_CHUNK_COLUMN_RANGE)) {
      for (chunkY in minChunkY..maxChunkY) {
        loadedChunk(chunkX, chunkY)?.queueLightSources(diffColumn)
      }
    }
  }

  private fun onBlockChangeAwakeBox2dBodies(block: Block) {
    if (block.chunk.isValid) {
      block.queryEntities { body, _ -> body.isAwake = true }
    }
  }

  fun registerListenersIfNeeded() {
    if (!registered.compareAndSet(false, true)) return
    listeners = listOf(
      EventManager.registerListener { event: BlockChangedEvent ->
        if (world.hasDisposeBegun) return@registerListener
        val block = event.oldOrNewBlock ?: return@registerListener
        onBlockChangeAwakeBox2dBodies(block)
        onBlockChangedUpdateTexture(block)
      },

      /*
       * Register a location to be updated on the next chunk tick, in the chunk of the location and its neighbors
       */
      EventManager.registerListener { event: ChunkLightChangedEvent ->
        if (!Settings.legacyLightingActive || world.hasDisposeBegun) return@registerListener
        val source = compactChunkToWorld(event.chunkLoc, event.localX, event.localY)
        val chunkX = event.chunkLoc.decompactLocX()
        val chunkY = event.chunkLoc.decompactLocY()
        loadedChunk(chunkX, chunkY)?.queueLightSource(source)
        forEachLoadedNeighbor(chunkX, chunkY) { it.queueLightSource(source) }
      },

      /*
       * Update chunk light and texture when the top light-blocking block of a chunk column is updated
       */
      EventManager.registerListener { event: ChunkColumnUpdatedEvent ->
        if (!event.flag.isBlocksLightFlag() || world.hasDisposeBegun) return@registerListener
        if (Settings.legacyLightingActive) {
          onTopBlockChangedQueueLegacyLight(event)
        }
        onTopBlockChangedUpdateTexture(event)
      },

      /*
       * When a neighbor chunk is loaded we might have to update the lights of the chunks around it, since it might contain lights that affect them
       */
      EventManager.registerListener { event: ChunkLoadedEvent ->
        if (!Settings.legacyLightingActive || world.hasDisposeBegun) return@registerListener
        forEachLoadedNeighbor(event.chunk.chunkX, event.chunk.chunkY) { it.updateAllBlockLights() }
      }
    )
  }

  override fun dispose() {
    listeners.forEach(RegisteredEventListener::removeListener)
    listeners = emptyList()
  }

  companion object {
    /** How many chunk columns to each side of a changed column the legacy light is queued in */
    private const val LEGACY_LIGHT_CHUNK_COLUMN_RANGE = 2
  }
}
