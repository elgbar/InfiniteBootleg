package no.elg.infiniteBootleg.client.world.render.tile

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.utils.Disposable
import ktx.graphics.use
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.light.BlockRect

/** Shaders that multiply sprites and shapes with the light at the place in the world each pixel is drawn */
class LitShaders : Disposable {

  private val spriteShader = WorldShaders.load("sprite_batch_lit.vert", "sprite_batch_lit.frag")
  private val shapeShader = WorldShaders.load("shape_renderer_lit.vert", "shape_renderer_lit.frag")

  val shapeRenderer = ShapeRenderer(MAX_SHAPE_VERTICES, shapeShader).also { it.setAutoShapeType(true) }

  /** Draw what [action] draws with [batch] and [shapeRenderer] lit by [light], which covers [area] */
  fun use(batch: SpriteBatch, light: Texture, area: BlockRect, action: () -> Unit) {
    light.bind(LIGHT_UNIT)
    Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)
    shapeShader.use { setLight(it, area) }
    batch.shader = spriteShader
    setLight(spriteShader, area)
    try {
      action()
    } finally {
      batch.shader = null
    }
  }

  private fun setLight(shader: ShaderProgram, area: BlockRect) {
    shader.setUniformi("u_light", LIGHT_UNIT)
    shader.setUniformf("u_lightOrigin", area.minX * Block.BLOCK_TEXTURE_SIZE_F, area.minY * Block.BLOCK_TEXTURE_SIZE_F)
  }

  override fun dispose() {
    spriteShader.dispose()
    shapeShader.dispose()
    shapeRenderer.dispose()
  }

  companion object {
    private const val LIGHT_UNIT = 1
    private const val MAX_SHAPE_VERTICES = 5000
  }
}
