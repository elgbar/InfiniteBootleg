package no.elg.infiniteBootleg.client.world.render.light

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.GL30
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.graphics.glutils.GLFrameBuffer
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.utils.BufferUtils
import com.badlogic.gdx.utils.Disposable
import ktx.graphics.use
import no.elg.infiniteBootleg.client.world.render.tile.BlockRegion
import no.elg.infiniteBootleg.client.world.render.tile.RegionQuad
import no.elg.infiniteBootleg.client.world.render.tile.WorldShaders
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.world.blocks.BlockLight.Companion.LIGHT_RESOLUTION
import no.elg.infiniteBootleg.core.world.blocks.CellLight
import no.elg.infiniteBootleg.core.world.blocks.LightMap
import no.elg.infiniteBootleg.core.world.light.BlockRect
import no.elg.infiniteBootleg.core.world.light.LightModel
import no.elg.infiniteBootleg.core.world.light.LightReach
import no.elg.infiniteBootleg.core.world.light.LightSource
import no.elg.infiniteBootleg.core.world.light.forEachSkylightSource
import no.elg.infiniteBootleg.core.world.world.World
import java.nio.FloatBuffer

class GpuLightTextureUpdater : Disposable {

  private val shader = WorldShaders.load("light_accumulate.vert", "light_accumulate.frag")
  private val resolveShader = WorldShaders.load("light_resolve.vert", "light_resolve.frag")
  private val quad = RegionQuad()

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

  /** The settings the light in [fbo] was made with, `null` when [fbo] holds no light yet */
  private var accumulatedWith: LightPassSettings? = null
  private var resolvedWith: Settings.LightToneMapping? = null

  private val projection = Matrix4()

  /** The raw light, one pixel per subcell */
  var fbo: FrameBuffer? = null
    private set

  /** Swapped with [fbo] when the region moves, as a framebuffer cannot be copied onto itself */
  private var spareFbo: FrameBuffer? = null

  /** The blocks [fbo] covers */
  private var fboArea = BlockRect(0, 0, 0, 0)

  private var resolvedFbo: FrameBuffer? = null

  /** The light to multiply the world with: tone mapped, and white for open sky. One pixel per subcell, `null` before the first [accumulate] */
  val finalLight: Texture? get() = resolvedFbo?.colorBufferTexture

  /** RGBA of the 2x2 subcells of one block, for [readRawLightMap] */
  private val readBackBuffer = BufferUtils.newFloatBuffer(LIGHT_RESOLUTION * LIGHT_RESOLUTION * 4)

  /** 16 ints, as some drivers write more than one value for glGetIntegerv */
  private val boundFramebuffer = BufferUtils.newIntBuffer(16)

  /**
   * Bring the light up to date with [region] and the light settings. Only the areas a change can reach are calculated again,
   * unless [forceEverything].
   * Must be called on the render thread, outside of any batch, after [BlockRegion.update]
   */
  fun accumulate(world: World, region: BlockRegion, forceEverything: Boolean = Settings.gpuLightAlwaysAccumulate) {
    val area = region.area
    if (area.isEmpty) return
    val changes = region.takeLightChanges()
    val settings = LightPassSettings(
      intensityMapping = Settings.lightIntensityMapping,
      occlusion = Settings.lightOcclusion,
      intensityMultiplier = Settings.lightIntensityMultiplier,
      colorEnergyCompensation = Settings.lightColorEnergyCompensation
    )
    val moved = area != fboArea
    if (moved) {
      moveTo(area)
    }

    val everything = settings != accumulatedWith || forceEverything || changes.sumOf(BlockRect::area) * FULL_PASS_DIVISOR > area.area
    val areas = if (everything) listOf(area) else changes
    if (areas.isNotEmpty()) {
      accumulateAreas(world, region, areas)
      accumulatedWith = settings
    }
    val toneMapping = Settings.lightToneMapping
    val resolveAreas = if (moved || toneMapping != resolvedWith) listOf(area) else areas
    if (resolveAreas.isNotEmpty()) {
      resolve(region, resolveAreas, toneMapping)
      resolvedWith = toneMapping
    }
  }

  private fun accumulateAreas(world: World, region: BlockRegion, areas: List<BlockRect>) {
    val target = fbo ?: return
    val originX = fboArea.minX
    val originY = fboArea.minY
    lightsInLastPass = 0
    passCount++
    target.use {
      Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST)
      // Alpha is the intensity channel, so it must start at 0 as well
      Gdx.gl.glClearColor(0f, 0f, 0f, 0f)
      // Additive blending: pixel = fragment + pixel, the same as adding the CellLight of each source on the CPU
      Gdx.gl.glEnable(GL20.GL_BLEND)
      Gdx.gl.glBlendFunc(GL20.GL_ONE, GL20.GL_ONE)

      shader.use { shader ->
        // Region block units to the whole framebuffer, so one block covers LIGHT_RESOLUTION pixels
        shader.setUniformMatrix("u_projTrans", projection)
        shader.setUniformi("u_intensityMapping", Settings.lightIntensityMapping.ordinal)
        shader.setUniformi("u_occlusion", if (Settings.lightOcclusion) 1 else 0)
        val opacities = region.images.opacities
        shader.setUniform1fv("u_opacities", opacities, 0, opacities.size)
        region.bind(BLOCKS_UNIT)
        shader.setUniformi("u_blocks", BLOCKS_UNIT)

        for (area in areas) {
          scissor(area)
          Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
          // The same sources in the same order as when everything is lit again, so adding them up is rounded the same way
          val sources = area.grow(LightReach.RADIUS).intersect(fboArea)
          val maxX = sources.maxX - 1
          val maxY = sources.maxY - 1
          world.forEachSkylightSource(sources.minX, maxX, sources.minY, maxY) { source -> addSource(source, originX, originY) }
          world.forEachLightSource(sources.minX, sources.minY, maxX, maxY) { source -> addSource(source, originX, originY) }
          flush()
        }
      }
      Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST)
    }
    // Leave the blend function as SpriteBatch expects it
    Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
  }

  private fun resolve(region: BlockRegion, areas: List<BlockRect>, toneMapping: Settings.LightToneMapping) {
    val rawLight = fbo?.colorBufferTexture ?: return
    val target = resolvedFbo ?: return
    target.use {
      Gdx.gl.glDisable(GL20.GL_BLEND)
      Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST)
      resolveShader.use { shader ->
        shader.setUniformi("u_toneMapping", toneMapping.ordinal)
        region.bind(BLOCKS_UNIT)
        shader.setUniformi("u_blocks", BLOCKS_UNIT)
        rawLight.bind(RAW_LIGHT_UNIT)
        shader.setUniformi("u_rawLight", RAW_LIGHT_UNIT)
        // bind leaves its unit active, but SpriteBatch binds its textures to the active unit and samples unit 0
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)
        for (area in areas) {
          scissor(area)
          quad.draw(shader)
        }
      }
      Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST)
      Gdx.gl.glEnable(GL20.GL_BLEND)
    }
  }

  private fun scissor(area: BlockRect) {
    Gdx.gl.glScissor(
      (area.minX - fboArea.minX) * LIGHT_RESOLUTION,
      (area.minY - fboArea.minY) * LIGHT_RESOLUTION,
      area.width * LIGHT_RESOLUTION,
      area.height * LIGHT_RESOLUTION
    )
  }

  /** Make the framebuffers cover [newArea], and keep the light of the blocks that were already covered. The rest is undefined until it is accumulated */
  private fun moveTo(newArea: BlockRect) {
    val oldArea = fboArea
    val oldFbo = fbo
    val width = newArea.width * LIGHT_RESOLUTION
    val height = newArea.height * LIGHT_RESOLUTION

    val reusable = spareFbo?.takeIf { it.width == width && it.height == height }
    if (reusable == null) {
      spareFbo?.dispose()
    }
    val newFbo = reusable ?: createRawLightFbo(width, height)

    val kept = oldArea.intersect(newArea)
    if (oldFbo != null && !kept.isEmpty) {
      val fromX = (kept.minX - oldArea.minX) * LIGHT_RESOLUTION
      val fromY = (kept.minY - oldArea.minY) * LIGHT_RESOLUTION
      val toX = (kept.minX - newArea.minX) * LIGHT_RESOLUTION
      val toY = (kept.minY - newArea.minY) * LIGHT_RESOLUTION
      val keptWidth = kept.width * LIGHT_RESOLUTION
      val keptHeight = kept.height * LIGHT_RESOLUTION
      Gdx.gl.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, oldFbo.framebufferHandle)
      Gdx.gl.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, newFbo.framebufferHandle)
      Gdx.gl30.glBlitFramebuffer(
        fromX, fromY, fromX + keptWidth, fromY + keptHeight, toX, toY, toX + keptWidth, toY + keptHeight, GL20.GL_COLOR_BUFFER_BIT, GL20.GL_NEAREST
      )
      GLFrameBuffer.unbind()
    }

    spareFbo = oldFbo
    fbo = newFbo
    fboArea = newArea
    projection.setToOrtho2D(0f, 0f, newArea.width.toFloat(), newArea.height.toFloat())

    val resolved = resolvedFbo
    if (resolved == null || resolved.width != width || resolved.height != height) {
      resolved?.dispose()
      resolvedFbo = FrameBuffer(Pixmap.Format.RGBA8888, width, height, false).also(::setNearestFilter)
    }
  }

  private fun createRawLightFbo(width: Int, height: Int): FrameBuffer =
    GLFrameBuffer.FrameBufferBuilder(width, height)
      .addFloatAttachment(GL30.GL_RGBA16F, GL30.GL_RGBA, GL20.GL_FLOAT, true)
      .build()
      .also(::setNearestFilter)

  /** FrameBuffer defaults to linear filtering, which would blend neighbouring subcells */
  private fun setNearestFilter(fbo: FrameBuffer) = fbo.colorBufferTexture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest)

  /**
   * Read the raw light of one block back from [fbo], before tone mapping, to compare with the CPU. For debugging only:
   * reading from the GPU waits for it to finish drawing, so do not call it for many blocks per frame
   *
   * Open sky is never accumulated and reads as no light, check [BlockRegion.isSky] first like the resolve pass does
   *
   * @return `null` when there is no light yet, or the block is outside its region
   */
  fun readRawLightMap(worldX: WorldCoord, worldY: WorldCoord): LightMap? {
    val fbo = fbo ?: return null
    if (!fboArea.contains(worldX, worldY)) return null
    val x = (worldX - fboArea.minX) * LIGHT_RESOLUTION
    val y = (worldY - fboArea.minY) * LIGHT_RESOLUTION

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
    return RawLightSnapshot(fboArea.minX, fboArea.minY, fbo.width, fbo.height, pixels)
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
    resolveShader.dispose()
    mesh.dispose()
    quad.dispose()
    fbo?.dispose()
    spareFbo?.dispose()
    resolvedFbo?.dispose()
    fbo = null
    spareFbo = null
    resolvedFbo = null
  }

  /** Everything the light pass reads besides the world. All light must be calculated again when any of these differ, so anything new it reads belongs here */
  private data class LightPassSettings(
    val intensityMapping: Settings.LightIntensityMapping,
    val occlusion: Boolean,
    val intensityMultiplier: Float,
    val colorEnergyCompensation: Boolean
  )

  companion object {
    private const val BLOCKS_UNIT = 1
    private const val RAW_LIGHT_UNIT = 2

    /** One pass over everything is simpler for the GPU than many areas that together cover more than half of it */
    private const val FULL_PASS_DIVISOR = 2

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
