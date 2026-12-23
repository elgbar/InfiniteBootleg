package no.elg.infiniteBootleg.client.world.render.light

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.GL30
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.glutils.FloatTextureData
import com.badlogic.gdx.utils.Disposable
import ktx.assets.dispose
import no.elg.infiniteBootleg.core.events.BlockChangedEvent
import no.elg.infiniteBootleg.core.events.ChunkColumnUpdatedEvent
import no.elg.infiniteBootleg.core.events.api.EventManager
import no.elg.infiniteBootleg.core.events.api.RegisteredEventListener
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.world.Material.Companion.emitsLight
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.materialOrAir
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn.Companion.FeatureFlag.BLOCKS_LIGHT_FLAG
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn.Companion.FeatureFlag.isBlocksLightFlag
import no.elg.infiniteBootleg.core.world.render.ChunksInViewSnapshot
import no.elg.infiniteBootleg.core.world.world.World
import java.util.concurrent.atomic.AtomicBoolean

class OpacityTexture : Disposable {
  var texture: Texture? = null
    private set(value) {
      field?.dispose()
      field = value
    }
  var chunksInView: ChunksInViewSnapshot? = null
    private set
  private lateinit var data: FloatTextureData

  /** The chunk in each slot of the region at the last rebuild, `null` when it was not loaded. Chunk x major, the same order as the loops in [update] */
  private var slotChunks: Array<Chunk?> = emptyArray()

  /** Set from any thread when the opacity of a block or the sky of a column changed, so the next [update] rebuilds the texture */
  private val worldChanged = AtomicBoolean(true)

  private val lightSourcesChanged = AtomicBoolean(false)

  /**
   * Changes whenever [update] finds that the light may differ from last time because of the world: this texture was rebuilt, or a light source in it changed.
   * The light settings are not part of it
   */
  var lightInputsVersion = 0
    private set

  /**
   * Registered on the first [update], not when created: disposing the previous world clears every listener, and that can happen after this was created.
   * Kept as a field, the EventManager only holds weak references to its listeners
   */
  private var listeners: List<RegisteredEventListener>? = null

  private fun registerListeners(): List<RegisteredEventListener> =
    listOf(
      EventManager.registerListener { e: BlockChangedEvent ->
        val oldMaterial = e.oldBlock.materialOrAir()
        val newMaterial = e.newBlock.materialOrAir()
        if (oldMaterial.lightOpacity != newMaterial.lightOpacity) {
          worldChanged.set(true)
        }
        // Must be true whenever ChunkImpl.setBlock rebuilds a chunk's light sources. A torch placed in the air changes no opacity, so the test above misses it
        if (oldMaterial.emitsLight || newMaterial.emitsLight) {
          lightSourcesChanged.set(true)
        }
      },
      EventManager.registerListener { e: ChunkColumnUpdatedEvent ->
        if (e.flag.isBlocksLightFlag()) {
          worldChanged.set(true)
        }
      }
    )

  /**
   * Make the texture describe [chunksInView]. Rebuilding reads every block in the region, which is slow when zoomed out,
   * so it is only done when the region, the chunks loaded in it, or the opacity or sky of a block changed since the last rebuild.
   *
   * Must be called before every light pass, as it is what moves [lightInputsVersion]
   */
  fun update(world: World, chunksInView: ChunksInViewSnapshot) {
    if (listeners == null) {
      listeners = registerListeners()
    }
    val width = chunksInView.horizontalLength * Chunk.CHUNK_SIZE
    val height = chunksInView.verticalLength * Chunk.CHUNK_SIZE
    val lastTexture = texture
    val activeTexture = if (lastTexture == null || lastTexture.width != width || lastTexture.height != height) {
      val newData = FloatTextureData(
        /* w = */ width,
        /* h = */ height,
        /* internalFormat = */ GL30.GL_RG32F,
        /* format = */ GL30.GL_RG,
        /* type = */ GL20.GL_FLOAT,
        /* isGpuOnly = */ false
      )
      val newTexture = Texture(newData)
      texture = newTexture
      data = newData
      newTexture
    } else {
      lastTexture
    }
    val regionChanged = activeTexture !== lastTexture || chunksInView != this.chunksInView
    // Clear the flags before the world is read, here and by the light pass, so a change made meanwhile is seen by the next update
    val blocksChanged = worldChanged.getAndSet(false)
    val sourcesChanged = lightSourcesChanged.getAndSet(false)
    val chunksChanged = updateSlotChunks(world, chunksInView, regionChanged)
    val rebuild = regionChanged || blocksChanged || chunksChanged
    if (rebuild || sourcesChanged) {
      lightInputsVersion++
    }
    if (!rebuild) return
    this.chunksInView = chunksInView

    val buffer = data.buffer
    val originX = chunksInView.horizontalStart.chunkToWorld()
    val originY = chunksInView.verticalStart.chunkToWorld()
    var slot = 0
    for (chunkX in chunksInView.horizontalStart until chunksInView.horizontalEnd) {
      val chunkColumn = world.getChunkColumn(chunkX)
      for (chunkY in chunksInView.verticalStart until chunksInView.verticalEnd) {
        val chunk = slotChunks[slot++]

        for (localX in 0 until Chunk.CHUNK_SIZE) {
          val topY = chunkColumn.topBlockHeight(localX, BLOCKS_LIGHT_FLAG)
          val worldX = chunkX.chunkToWorld(localX)
          for (localY in 0 until Chunk.CHUNK_SIZE) {
            val worldY = chunkY.chunkToWorld(localY)

            val sky = if (worldY > topY) 1f else 0f
            val opacity = chunk?.getRawBlock(localX, localY).materialOrAir().lightOpacity

            val index = ((worldY - originY) * width + (worldX - originX)) * 2
            buffer.put(index, opacity)
            buffer.put(index + 1, sky)
          }
        }
      }
    }

    activeTexture.bind()
    Gdx.gl.glTexSubImage2D(GL20.GL_TEXTURE_2D, 0, 0, 0, width, height, GL30.GL_RG, GL20.GL_FLOAT, buffer)
  }

  /**
   * Look up which chunk is loaded in every slot of the region. No event is needed for chunks loading or unloading:
   * a chunk is only valid once it has finished loading, and stops being valid when it is disposed
   *
   * @return whether any slot holds another chunk than at the last rebuild
   */
  private fun updateSlotChunks(world: World, chunksInView: ChunksInViewSnapshot, regionChanged: Boolean): Boolean {
    val slots = chunksInView.horizontalLength * chunksInView.verticalLength
    if (slotChunks.size != slots) {
      slotChunks = arrayOfNulls(slots)
    }
    var changed = regionChanged
    var slot = 0
    for (chunkX in chunksInView.horizontalStart until chunksInView.horizontalEnd) {
      for (chunkY in chunksInView.verticalStart until chunksInView.verticalEnd) {
        val chunk = world.getChunk(chunkX, chunkY, false)?.takeIf { it.isValid }
        if (chunk !== slotChunks[slot]) {
          slotChunks[slot] = chunk
          changed = true
        }
        slot++
      }
    }
    return changed
  }

  /**
   * Whether the texture marks this block as open sky, which the composite lights fully. Reads the copy of the texture kept on the CPU, so it is what the GPU used
   *
   * @return `null` when the block is outside the region of the texture
   */
  fun isSky(worldX: WorldCoord, worldY: WorldCoord): Boolean? {
    val chunksInView = chunksInView ?: return null
    val texture = texture ?: return null
    val x = worldX - chunksInView.horizontalStart.chunkToWorld()
    val y = worldY - chunksInView.verticalStart.chunkToWorld()
    if (x !in 0 until texture.width || y !in 0 until texture.height) return null
    return data.buffer.get((y * texture.width + x) * 2 + 1) > 0.5f
  }

  override fun dispose() {
    listeners?.forEach(RegisteredEventListener::removeListener)
    texture.dispose(Exception::printStackTrace)
  }
}
