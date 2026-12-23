package no.elg.infiniteBootleg.client.world.render.light

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.GL30
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.graphics.glutils.GLFrameBuffer
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.utils.BufferUtils
import com.badlogic.gdx.utils.Disposable
import ktx.graphics.use
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.util.BlockUnit
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.world.blocks.BlockLight.Companion.LIGHT_RESOLUTION
import no.elg.infiniteBootleg.core.world.blocks.CellLight
import no.elg.infiniteBootleg.core.world.blocks.LightMap
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.light.LightModel
import no.elg.infiniteBootleg.core.world.light.LightSource
import no.elg.infiniteBootleg.core.world.light.forEachSkylightSource
import no.elg.infiniteBootleg.core.world.world.World
import java.nio.FloatBuffer

class GpuLightTextureUpdater : Disposable {

  private val shader = ShaderProgram(Gdx.files.internal("shaders/light_accumulate.vert"), Gdx.files.internal("shaders/light_accumulate.frag")).also {
    require(it.isCompiled) { "Light accumulation shader failed to compile:\n${it.log}" }
  }

  private val mesh = Mesh(
    false,
    MAX_LIGHTS * VERTICES_PER_LIGHT,
    MAX_LIGHTS * INDICES_PER_LIGHT,
    VertexAttribute(VertexAttributes.Usage.Position, 2, "a_position"),
    VertexAttribute(VertexAttributes.Usage.Generic, 2, "a_lightPos"),
    VertexAttribute(VertexAttributes.Usage.Generic, 3, "a_tint"),
    VertexAttribute(VertexAttributes.Usage.Generic, 1, "a_scale"),
    VertexAttribute(VertexAttributes.Usage.Generic, 1, "a_maxDistance")
  ).also { it.setIndices(createIndices()) }

  private val vertices = FloatArray(MAX_LIGHTS * VERTICES_PER_LIGHT * FLOATS_PER_VERTEX)
  private var lightCount = 0

  var lightsInLastPass = 0
    private set

  var passCount = 0
    private set

  /** What the light in [fbo] was made from, `null` when [fbo] holds no light yet */
  private var accumulatedFrom: LightPassInputs? = null

  private val projection = Matrix4()

  var fbo: FrameBuffer? = null
    private set(value) {
      field?.dispose()
      field = value
    }

  /** World coordinate of the bottom left block of [fbo] */
  private var fboOriginX: WorldCoord = 0
  private var fboOriginY: WorldCoord = 0

  /** RGBA of the 2x2 subcells of one block, for [readRawLightMap] */
  private val readBackBuffer = BufferUtils.newFloatBuffer(LIGHT_RESOLUTION * LIGHT_RESOLUTION * 4)

  /** 16 ints, as some drivers write more than one value for glGetIntegerv */
  private val boundFramebuffer = BufferUtils.newIntBuffer(16)

  /**
   * Add the light of every source in the [opacity] texture's region into [fbo], one pixel per subcell, before tone mapping.
   * Does nothing when [fbo] already holds the light of the same world and settings, unless [Settings.gpuLightAlwaysAccumulate].
   * Must be called on the render thread, outside of any batch, after [OpacityTexture.update]
   */
  fun accumulate(world: World, opacity: OpacityTexture) {
    // Use the opacity texture's snapshot, so the light and the opacity always describe the same region
    val view = opacity.chunksInView ?: return
    val opacityTexture = opacity.texture ?: return
    val widthBlocks = view.horizontalLength * Chunk.CHUNK_SIZE
    val heightBlocks = view.verticalLength * Chunk.CHUNK_SIZE
    val originX: WorldCoord = view.horizontalStart.chunkToWorld()
    val originY: WorldCoord = view.verticalStart.chunkToWorld()
    val maxX: WorldCoord = originX + widthBlocks - 1
    val maxY: WorldCoord = originY + heightBlocks - 1

    // Before the comparison: a new framebuffer holds no light, so it clears accumulatedFrom
    val target = ensureFrameBuffer(widthBlocks, heightBlocks)
    val inputs = LightPassInputs(
      worldVersion = opacity.lightInputsVersion,
      intensityMapping = Settings.lightIntensityMapping,
      occlusion = Settings.lightOcclusion,
      intensityMultiplier = Settings.lightIntensityMultiplier,
      colorEnergyCompensation = Settings.lightColorEnergyCompensation
    )
    if (inputs == accumulatedFrom && !Settings.gpuLightAlwaysAccumulate) return

    fboOriginX = originX
    fboOriginY = originY
    lightsInLastPass = 0
    passCount++
    target.use {
      // Alpha is the intensity channel, so it must start at 0 as well
      Gdx.gl.glClearColor(0f, 0f, 0f, 0f)
      Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
      // Additive blending: pixel = fragment + pixel, the same as adding the CellLight of each source on the CPU
      Gdx.gl.glEnable(GL20.GL_BLEND)
      Gdx.gl.glBlendFunc(GL20.GL_ONE, GL20.GL_ONE)

      shader.use { shader ->
        // Region block units to the whole framebuffer, so one block covers LIGHT_RESOLUTION pixels
        shader.setUniformMatrix("u_projTrans", projection)
        shader.setUniformi("u_intensityMapping", Settings.lightIntensityMapping.ordinal)
        shader.setUniformi("u_occlusion", if (Settings.lightOcclusion) 1 else 0)
        opacityTexture.bind(1)
        shader.setUniformi("u_opacity", 1)
        // bind(1) leaves unit 1 active, but SpriteBatch binds its textures to the active unit and samples unit 0
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)

        // The same sources as LightQuery.forEachSource. No distance filter: the falloff is 0 beyond maxDistance
        world.forEachSkylightSource(originX, maxX, originY, maxY) { source -> addSource(source, originX, originY) }
        world.forEachLightSource(originX, originY, maxX, maxY) { source -> addSource(source, originX, originY) }
        flush()
      }
    }
    accumulatedFrom = inputs

    // Leave the blend function as SpriteBatch expects it
    Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
  }

  /** Reuse the current framebuffer, or replace it when the region changed size (zoom, resize, or the view crossing chunk borders) */
  private fun ensureFrameBuffer(blockWidth: BlockUnit, blockHeight: BlockUnit): FrameBuffer {
    val current = fbo
    val fboWidth = blockWidth * LIGHT_RESOLUTION
    val fboHeight = blockHeight * LIGHT_RESOLUTION
    if (current != null && current.width == fboWidth && current.height == fboHeight) return current
    val newFbo = GLFrameBuffer.FrameBufferBuilder(fboWidth, fboHeight)
      .addFloatAttachment(GL30.GL_RGBA16F, GL30.GL_RGBA, GL20.GL_FLOAT, true)
      .build()
    // FrameBuffer defaults to linear filtering, which would blend neighbouring subcells
    newFbo.colorBufferTexture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest)
    projection.setToOrtho2D(0f, 0f, blockWidth.toFloat(), blockHeight.toFloat())
    fbo = newFbo
    accumulatedFrom = null
    return newFbo
  }

  /**
   * Read the raw light of one block back from [fbo], before tone mapping, to compare with the CPU. For debugging only:
   * reading from the GPU waits for it to finish drawing, so do not call it for many blocks per frame
   *
   * Open sky is never accumulated and reads as no light, check [OpacityTexture.isSky] first like the composite does
   *
   * @return `null` when there is no light yet, or the block is outside its region
   */
  fun readRawLightMap(worldX: WorldCoord, worldY: WorldCoord): LightMap? {
    val fbo = fbo ?: return null
    val x = (worldX - fboOriginX) * LIGHT_RESOLUTION
    val y = (worldY - fboOriginY) * LIGHT_RESOLUTION
    if (x < 0 || y < 0 || x + LIGHT_RESOLUTION > fbo.width || y + LIGHT_RESOLUTION > fbo.height) return null

    readPixels(fbo, x, y, LIGHT_RESOLUTION, LIGHT_RESOLUTION, readBackBuffer)

    fun cell(pixel: Int): CellLight {
      val i = pixel * 4
      return CellLight(readBackBuffer.get(i), readBackBuffer.get(i + 1), readBackBuffer.get(i + 2), readBackBuffer.get(i + 3))
    }
    // Pixels come row by row from the bottom: (0,0) (1,0) (0,1) (1,1)
    return LightMap(x0y0 = cell(0), x0y1 = cell(2), x1y0 = cell(1), x1y1 = cell(3))
  }

  /**
   * Read the raw light of the whole region back from [fbo]. Waits for the GPU like [readRawLightMap], and allocates the copy, so only for one-off checks
   *
   * @return `null` when there is no light yet
   */
  fun readRawLight(): RawLightSnapshot? {
    val fbo = fbo ?: return null
    val pixels = BufferUtils.newFloatBuffer(fbo.width * fbo.height * RawLightSnapshot.COMPONENTS)
    readPixels(fbo, 0, 0, fbo.width, fbo.height, pixels)
    return RawLightSnapshot(fboOriginX, fboOriginY, fbo.width, fbo.height, pixels)
  }

  /** Read from the light framebuffer, then put back whatever was bound (normally the screen) */
  private fun readPixels(
    fbo: FrameBuffer,
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    target: FloatBuffer
  ) {
    Gdx.gl.glGetIntegerv(GL20.GL_FRAMEBUFFER_BINDING, boundFramebuffer)
    Gdx.gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, fbo.framebufferHandle)
    Gdx.gl.glReadPixels(x, y, width, height, GL20.GL_RGBA, GL20.GL_FLOAT, target)
    Gdx.gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, boundFramebuffer.get(0))
  }

  /** The same values accumulate() works out per source on the CPU */
  private fun addSource(source: LightSource, originX: WorldCoord, originY: WorldCoord) {
    val tint = source.material.lightColor ?: Color.WHITE
    addLight(
      lightX = source.worldX - originX + 0.5f,
      lightY = source.worldY - originY + 0.5f,
      tint = tint,
      scale = LightModel.colorCompensation(tint) * Settings.lightIntensityMultiplier,
      maxDistance = LightModel.maxDistance(source.material)
    )
  }

  /** Write one quad covering everything the light can reach. Draws and empties the array first when it is full */
  private fun addLight(
    lightX: Float,
    lightY: Float,
    tint: Color,
    scale: Float,
    maxDistance: Float
  ) {
    if (lightCount == MAX_LIGHTS) flush()
    val x0 = lightX - maxDistance
    val x1 = lightX + maxDistance
    val y0 = lightY - maxDistance
    val y1 = lightY + maxDistance
    var offset = lightCount * VERTICES_PER_LIGHT * FLOATS_PER_VERTEX
    // Corner order must match createIndices: bottom-left, bottom-right, top-right, top-left
    offset = putVertex(offset, x0, y0, lightX, lightY, tint, scale, maxDistance)
    offset = putVertex(offset, x1, y0, lightX, lightY, tint, scale, maxDistance)
    offset = putVertex(offset, x1, y1, lightX, lightY, tint, scale, maxDistance)
    val _ = putVertex(offset, x0, y1, lightX, lightY, tint, scale, maxDistance)
    lightCount++
    lightsInLastPass++
  }

  /** Field order must match the VertexAttribute order of the mesh */
  private fun putVertex(
    offset: Int,
    x: Float,
    y: Float,
    lightX: Float,
    lightY: Float,
    tint: Color,
    scale: Float,
    maxDistance: Float
  ): Int {
    vertices[offset] = x
    vertices[offset + 1] = y
    vertices[offset + 2] = lightX
    vertices[offset + 3] = lightY
    vertices[offset + 4] = tint.r
    vertices[offset + 5] = tint.g
    vertices[offset + 6] = tint.b
    vertices[offset + 7] = scale
    vertices[offset + 8] = maxDistance
    return offset + FLOATS_PER_VERTEX
  }

  /** Copy the filled part of the array to the GPU and draw it. The shader must be bound */
  private fun flush() {
    if (lightCount == 0) return
    mesh.setVertices(vertices, 0, lightCount * VERTICES_PER_LIGHT * FLOATS_PER_VERTEX)
    mesh.render(shader, GL20.GL_TRIANGLES, 0, lightCount * INDICES_PER_LIGHT)
    lightCount = 0
  }

  override fun dispose() {
    shader.dispose()
    mesh.dispose()
    fbo = null
  }

  /** Everything the light pass reads. The pass must be run again when any of these differ, so anything new it reads belongs here */
  private data class LightPassInputs(
    val worldVersion: Int,
    val intensityMapping: Settings.LightIntensityMapping,
    val occlusion: Boolean,
    val intensityMultiplier: Float,
    val colorEnergyCompensation: Boolean
  )

  companion object {
    /** Index values are shorts: 8191 * 4 vertices = 32764 fits below Short.MAX_VALUE. Same limit as SpriteBatch */
    private const val MAX_LIGHTS = 8191
    private const val VERTICES_PER_LIGHT = 4
    private const val INDICES_PER_LIGHT = 6
    private const val FLOATS_PER_VERTEX = 9 // 2 position + 2 lightPos + 3 tint + 1 scale + 1 maxDistance

    /** Two triangles per quad: (bl, br, tr) and (tr, tl, bl). The same for every frame, so set once */
    private fun createIndices(): ShortArray {
      val indices = ShortArray(MAX_LIGHTS * INDICES_PER_LIGHT)
      for (light in 0 until MAX_LIGHTS) {
        val v = light * VERTICES_PER_LIGHT
        val i = light * INDICES_PER_LIGHT
        indices[i] = v.toShort()
        indices[i + 1] = (v + 1).toShort()
        indices[i + 2] = (v + 2).toShort()
        indices[i + 3] = (v + 2).toShort()
        indices[i + 4] = (v + 3).toShort()
        indices[i + 5] = v.toShort()
      }
      return indices
    }
  }
}
