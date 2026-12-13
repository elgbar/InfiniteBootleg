package no.elg.infiniteBootleg.client.world.render.light

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.utils.Disposable
import no.elg.infiniteBootleg.client.world.render.ClientWorldRender
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.api.render.OverlayRenderer
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.chunks.Chunk

/**
 * Light everything drawn before this renderer with the GPU light.
 *
 * Draws the light of [GpuLightTextureUpdater] over its region with a custom SpriteBatch shader, which tone maps it and makes open sky fully lit,
 * and multiplies the result with the world below it. Must come right after the renderers it should light, and before the debug renderers
 */
class GpuLightCompositeRenderer(private val worldRender: ClientWorldRender) :
  OverlayRenderer,
  Disposable {

  // Lazy, so the shader is only compiled once the GPU light is used
  private val shaderDelegate = lazy {
    ShaderProgram(Gdx.files.internal("shaders/light_composite.vert"), Gdx.files.internal("shaders/light_composite.frag")).also {
      require(it.isCompiled) { "Light composite shader failed to compile:\n${it.log}" }
    }
  }
  private val shader: ShaderProgram by shaderDelegate

  override val isActive: Boolean get() = Settings.gpuLightingActive

  override fun render() {
    val opacity = worldRender.lightOpacity
    val chunksInView = opacity.chunksInView ?: return
    val opacityTexture = opacity.texture ?: return
    val lightTexture = worldRender.gpuLight.fbo?.colorBufferTexture ?: return
    val batch = worldRender.batch

    val oldSrc = batch.blendSrcFunc
    val oldDst = batch.blendDstFunc
    val oldSrcAlpha = batch.blendSrcFuncAlpha
    val oldDstAlpha = batch.blendDstFuncAlpha
    // Colour: light × world. Alpha: keep the world's own
    batch.setBlendFunctionSeparate(GL20.GL_DST_COLOR, GL20.GL_ZERO, GL20.GL_ZERO, GL20.GL_ONE)
    // Flushes what was drawn so far with the old shader, then binds ours and sets u_projTrans and u_texture
    batch.shader = shader
    shader.setUniformi("u_toneMapping", Settings.lightToneMapping.ordinal)
    opacityTexture.bind(1)
    shader.setUniformi("u_opacity", 1)
    // bind(1) leaves unit 1 active, but SpriteBatch binds the drawn texture to the active unit and samples unit 0
    Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)

    batch.draw(
      /* texture = */ lightTexture,
      /* x = */ chunksInView.horizontalStart.chunkToWorld() * Block.BLOCK_TEXTURE_SIZE_F,
      /* y = */ chunksInView.verticalStart.chunkToWorld() * Block.BLOCK_TEXTURE_SIZE_F,
      /* width = */ chunksInView.horizontalLength * Chunk.CHUNK_TEXTURE_SIZE_F,
      /* height = */ chunksInView.verticalLength * Chunk.CHUNK_TEXTURE_SIZE_F,
      // Row 0 of the light is the lowest row of the region, the plain draw overload would flip it
      /* u = */ 0f,
      /* v = */ 0f,
      /* u2 = */ 1f,
      /* v2 = */ 1f
    )

    // Flushes the light with our shader, then back to SpriteBatch's own shader
    batch.shader = null
    batch.setBlendFunctionSeparate(oldSrc, oldDst, oldSrcAlpha, oldDstAlpha)
  }

  override fun dispose() {
    if (shaderDelegate.isInitialized()) {
      shader.dispose()
    }
  }
}
