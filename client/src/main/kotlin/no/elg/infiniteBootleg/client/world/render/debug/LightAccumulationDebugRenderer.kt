package no.elg.infiniteBootleg.client.world.render.debug

import no.elg.infiniteBootleg.client.world.render.ClientWorldRender
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.api.render.OverlayRenderer
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.chunks.Chunk

/**
 * Draw the raw GPU light (one pixel per subcell, before tone mapping) over the region it covers
 */
class LightAccumulationDebugRenderer(private val worldRender: ClientWorldRender) : OverlayRenderer {
  override val isActive: Boolean
    get() = Settings.debugGpuLightAccumulation && Settings.gpuLightingActive

  override fun render() {
    val chunksInView = worldRender.lightOpacity.chunksInView ?: return
    val texture = worldRender.gpuLight.fbo?.colorBufferTexture ?: return
    val batch = worldRender.batch
    // Draw opaque: the alpha channel holds the light intensity, it is not transparency
    batch.disableBlending()
    batch.draw(
      /* texture = */ texture,
      /* x = */ chunksInView.horizontalStart.chunkToWorld() * Block.BLOCK_TEXTURE_SIZE_F,
      /* y = */ chunksInView.verticalStart.chunkToWorld() * Block.BLOCK_TEXTURE_SIZE_F,
      /* width = */ chunksInView.horizontalLength * Chunk.CHUNK_TEXTURE_SIZE_F,
      /* height = */ chunksInView.verticalLength * Chunk.CHUNK_TEXTURE_SIZE_F,
      // Row 0 of the framebuffer is the lowest row of the region, the plain draw overload would flip it
      /* u = */ 0f,
      /* v = */ 0f,
      /* u2 = */ 1f,
      /* v2 = */ 1f
    )
    batch.enableBlending()
  }
}
