package no.elg.infiniteBootleg.client.world.render.debug

import no.elg.infiniteBootleg.client.world.render.ClientWorldRender
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.api.render.OverlayRenderer
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.util.withColor
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.chunks.Chunk

class LightOpacityDebugRenderer(private val worldRender: ClientWorldRender) : OverlayRenderer {
  override val isActive: Boolean
    get() = Settings.debugGpuLightOpacity && Settings.gpuLightingActive

  override fun render() {
    val lightOpacity = worldRender.lightOpacity
    val texture = lightOpacity.texture ?: return
    val chunksInView = lightOpacity.chunksInView ?: return
    worldRender.batch.withColor(1f, 1f, 1f, 0.5f) {
      it.draw(
        /* texture = */ texture,
        /* x = */ chunksInView.horizontalStart.chunkToWorld() * Block.BLOCK_TEXTURE_SIZE_F,
        /* y = */ chunksInView.verticalStart.chunkToWorld() * Block.BLOCK_TEXTURE_SIZE_F,
        /* width = */ chunksInView.horizontalLength * Block.BLOCK_TEXTURE_SIZE_F * Chunk.CHUNK_SIZE,
        /* height = */ chunksInView.verticalLength * Block.BLOCK_TEXTURE_SIZE_F * Chunk.CHUNK_SIZE,
        /* u = */ 0f,
        /* v = */ 0f,
        /* u2 = */ 1f,
        /* v2 = */ 1f
      )
    }
  }
}
