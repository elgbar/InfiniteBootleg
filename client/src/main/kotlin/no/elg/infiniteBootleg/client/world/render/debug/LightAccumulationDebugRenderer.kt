package no.elg.infiniteBootleg.client.world.render.debug

import no.elg.infiniteBootleg.client.world.render.ClientWorldRender
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.api.render.OverlayRenderer
import no.elg.infiniteBootleg.core.world.blocks.Block

/**
 * Draw the raw GPU light (one pixel per subcell, before tone mapping) over the region it covers
 */
class LightAccumulationDebugRenderer(private val worldRender: ClientWorldRender) : OverlayRenderer {
  override val isActive: Boolean
    get() = Settings.debugGpuLightAccumulation && Settings.gpuLightingActive

  override fun render() {
    val area = worldRender.blockRegion.area
    val texture = worldRender.gpuLight.fbo?.colorBufferTexture ?: return
    val batch = worldRender.batch
    // Draw opaque: the alpha channel holds the light intensity, it is not transparency
    batch.disableBlending()
    batch.draw(
      /* texture = */ texture,
      /* x = */ area.minX * Block.BLOCK_TEXTURE_SIZE_F,
      /* y = */ area.minY * Block.BLOCK_TEXTURE_SIZE_F,
      /* width = */ area.width * Block.BLOCK_TEXTURE_SIZE_F,
      /* height = */ area.height * Block.BLOCK_TEXTURE_SIZE_F,
      // Row 0 of the framebuffer is the lowest row of the region, the plain draw overload would flip it
      /* u = */ 0f,
      /* v = */ 0f,
      /* u2 = */ 1f,
      /* v2 = */ 1f
    )
    batch.enableBlending()
  }
}
