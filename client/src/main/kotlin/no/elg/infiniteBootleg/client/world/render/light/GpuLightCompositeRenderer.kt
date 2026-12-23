package no.elg.infiniteBootleg.client.world.render.light

import com.badlogic.gdx.graphics.GL20
import no.elg.infiniteBootleg.client.world.render.ClientWorldRender
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.api.render.OverlayRenderer
import no.elg.infiniteBootleg.core.world.blocks.Block

/**
 * Light the chunk textures and everything else drawn before this renderer, by multiplying it with [GpuLightTextureUpdater.finalLight].
 *
 * Not used when the blocks are drawn from data, they are lit as they are drawn
 */
class GpuLightCompositeRenderer(private val worldRender: ClientWorldRender) : OverlayRenderer {

  override val isActive: Boolean get() = Settings.gpuLightingActive && !Settings.blockDataActive

  override fun render() {
    val area = worldRender.blockRegion.area
    val lightTexture = worldRender.gpuLight.finalLight ?: return
    val batch = worldRender.batch

    val oldSrc = batch.blendSrcFunc
    val oldDst = batch.blendDstFunc
    val oldSrcAlpha = batch.blendSrcFuncAlpha
    val oldDstAlpha = batch.blendDstFuncAlpha
    // Colour: light × world. Alpha: keep the world's own
    batch.setBlendFunctionSeparate(GL20.GL_DST_COLOR, GL20.GL_ZERO, GL20.GL_ZERO, GL20.GL_ONE)
    batch.draw(
      /* texture = */ lightTexture,
      /* x = */ area.minX * Block.BLOCK_TEXTURE_SIZE_F,
      /* y = */ area.minY * Block.BLOCK_TEXTURE_SIZE_F,
      /* width = */ area.width * Block.BLOCK_TEXTURE_SIZE_F,
      /* height = */ area.height * Block.BLOCK_TEXTURE_SIZE_F,
      // Row 0 of the light is the lowest row of the region, the plain draw overload would flip it
      /* u = */ 0f,
      /* v = */ 0f,
      /* u2 = */ 1f,
      /* v2 = */ 1f
    )
    batch.setBlendFunctionSeparate(oldSrc, oldDst, oldSrcAlpha, oldDstAlpha)
  }
}
