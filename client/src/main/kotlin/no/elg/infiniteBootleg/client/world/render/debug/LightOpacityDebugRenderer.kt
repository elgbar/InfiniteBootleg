package no.elg.infiniteBootleg.client.world.render.debug

import com.badlogic.gdx.utils.Disposable
import no.elg.infiniteBootleg.client.main.ClientMain
import no.elg.infiniteBootleg.client.world.render.ClientWorldRender
import no.elg.infiniteBootleg.client.world.render.tile.WorldShaders
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.api.render.OverlayRenderer
import no.elg.infiniteBootleg.core.util.withColor
import no.elg.infiniteBootleg.core.world.blocks.Block

class LightOpacityDebugRenderer(private val worldRender: ClientWorldRender) :
  OverlayRenderer,
  Disposable {

  private val shaderDelegate = lazy { WorldShaders.load("sprite_batch.vert", "light_opacity_debug.frag") }
  private val shader by shaderDelegate

  override val isActive: Boolean
    get() = Settings.debugGpuLightOpacity && Settings.gpuLightingActive

  override fun render() {
    val region = worldRender.blockRegion
    val area = region.area
    val batch = worldRender.batch
    batch.shader = shader
    region.bind(BLOCKS_UNIT)
    shader.setUniformi("u_blocks", BLOCKS_UNIT)
    val opacities = region.images.opacities
    shader.setUniform1fv("u_opacities", opacities, 0, opacities.size)
    batch.withColor(1f, 1f, 1f, 0.5f) {
      it.draw(
        /* texture = */ ClientMain.inst().assets.whiteTexture.textureRegion.texture,
        /* x = */ area.minX * Block.BLOCK_TEXTURE_SIZE_F,
        /* y = */ area.minY * Block.BLOCK_TEXTURE_SIZE_F,
        /* width = */ area.width * Block.BLOCK_TEXTURE_SIZE_F,
        /* height = */ area.height * Block.BLOCK_TEXTURE_SIZE_F,
        /* u = */ 0f,
        /* v = */ 0f,
        /* u2 = */ 1f,
        /* v2 = */ 1f
      )
    }
    batch.shader = null
  }

  override fun dispose() {
    if (shaderDelegate.isInitialized()) {
      shader.dispose()
    }
  }

  companion object {
    private const val BLOCKS_UNIT = 1
  }
}
