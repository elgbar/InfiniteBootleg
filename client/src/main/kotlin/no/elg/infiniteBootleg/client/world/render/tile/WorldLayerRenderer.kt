package no.elg.infiniteBootleg.client.world.render.tile

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.GL30
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.utils.Disposable
import ktx.graphics.use
import no.elg.infiniteBootleg.client.world.render.ClientWorldRender
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.api.render.OverlayRenderer
import no.elg.infiniteBootleg.core.util.launchOnBox2d
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.chunks.ViewableChunk

/** Draws every block in view with one quad, from [BlockRegion] */
class WorldLayerRenderer(private val worldRender: ClientWorldRender) :
  OverlayRenderer,
  Disposable {

  private val shaderDelegate = lazy { WorldShaders.load("world.vert", "world.frag") }
  private val shader by shaderDelegate
  private val quadDelegate = lazy { RegionQuad() }
  private val quad by quadDelegate

  override val isActive: Boolean get() = Settings.blockDataActive

  override fun render() {
    keepChunksInViewLoaded()
    // SpriteBatch expects its own shader to stay bound between begin and end
    worldRender.batch.end()
    draw(worldRender.camera.combined, if (Settings.gpuLightingActive) worldRender.gpuLight.finalLight else null)
    worldRender.batch.begin()
  }

  private fun keepChunksInViewLoaded() {
    val world = worldRender.world
    val view = worldRender.chunksInView.snapshot()
    for (chunkY in view.verticalStart until view.verticalEnd) {
      for (chunkX in view.horizontalStart until view.horizontalEnd) {
        val chunk = world.getChunk(chunkX, chunkY, load = false)
        if (chunk == null) {
          world.launchOnBox2d { world.loadChunk(chunkX, chunkY) }
        } else {
          (chunk as? ViewableChunk)?.view()
        }
      }
    }
  }

  /**
   * Must be called outside of any batch
   *
   * @param projection from world pixels to the bound framebuffer
   * @param light covers the same region as the block data, `null` to draw the blocks fully lit
   */
  fun draw(projection: Matrix4, light: Texture?) {
    val region = worldRender.blockRegion
    if (region.textureHandle == 0) return
    val area = region.area
    Gdx.gl.glDisable(GL20.GL_BLEND)
    shader.use { shader ->
      shader.setUniformMatrix("u_projTrans", projection)
      shader.setUniformf("u_regionOrigin", area.minX * Block.BLOCK_TEXTURE_SIZE_F, area.minY * Block.BLOCK_TEXTURE_SIZE_F)
      shader.setUniformf("u_regionSize", area.width * Block.BLOCK_TEXTURE_SIZE_F, area.height * Block.BLOCK_TEXTURE_SIZE_F)
      shader.setUniformi("u_outlineFunc", Settings.outlineFunc.ordinal)
      // A sprite batch colour has 8 bits per channel and is rounded down
      shader.setUniformf("u_outlineStrength", (Settings.outlineHighlightPercent * COLOR_STEPS).toInt() / COLOR_STEPS)
      shader.setUniformi("u_lit", if (light != null) 1 else 0)

      region.bind(BLOCKS_UNIT)
      shader.setUniformi("u_blocks", BLOCKS_UNIT)
      Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0 + IMAGES_UNIT)
      Gdx.gl.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, region.images.textureHandle)
      shader.setUniformi("u_images", IMAGES_UNIT)
      light?.bind(LIGHT_UNIT)
      // Samplers of different types may not share a unit, so it needs its own also when there is no light
      shader.setUniformi("u_light", LIGHT_UNIT)
      Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)
      quad.draw(shader)
    }
    Gdx.gl.glEnable(GL20.GL_BLEND)
  }

  override fun dispose() {
    if (shaderDelegate.isInitialized()) {
      shader.dispose()
    }
    if (quadDelegate.isInitialized()) {
      quad.dispose()
    }
  }

  companion object {
    private const val BLOCKS_UNIT = 1
    private const val IMAGES_UNIT = 2
    private const val LIGHT_UNIT = 3
    private const val COLOR_STEPS = 255f
  }
}
