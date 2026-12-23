package no.elg.infiniteBootleg.client.world.render

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color.WHITE_FLOAT_BITS
import com.badlogic.gdx.graphics.GL30
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.math.MathUtils
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.math.Rectangle
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.utils.DragAndDrop
import com.badlogic.gdx.utils.Disposable
import io.github.oshai.kotlinlogging.KotlinLogging
import ktx.assets.dispose
import no.elg.infiniteBootleg.client.inventory.ui.SlotSource.Companion.DRAG_ICON_SIZE
import no.elg.infiniteBootleg.client.inventory.ui.createContainerActor
import no.elg.infiniteBootleg.client.main.ClientMain
import no.elg.infiniteBootleg.client.screens.StageScreen
import no.elg.infiniteBootleg.client.util.IBVisWindow
import no.elg.infiniteBootleg.client.world.managers.interfaces.InterfaceManager
import no.elg.infiniteBootleg.client.world.render.debug.BlockLightDebugRenderer
import no.elg.infiniteBootleg.client.world.render.debug.ClosestBlockToChunkDebugRenderer
import no.elg.infiniteBootleg.client.world.render.debug.DebugChunkAddedToChunkRenderer
import no.elg.infiniteBootleg.client.world.render.debug.DebugChunkRenderer
import no.elg.infiniteBootleg.client.world.render.debug.EntityMarkerBlockRenderer
import no.elg.infiniteBootleg.client.world.render.debug.EntityPositionDebugRenderer
import no.elg.infiniteBootleg.client.world.render.debug.GroundedTouchingArea
import no.elg.infiniteBootleg.client.world.render.debug.InvisibleBlockRenderer
import no.elg.infiniteBootleg.client.world.render.debug.LeafDecayDebugRenderer
import no.elg.infiniteBootleg.client.world.render.debug.LightAccumulationDebugRenderer
import no.elg.infiniteBootleg.client.world.render.debug.LightOpacityDebugRenderer
import no.elg.infiniteBootleg.client.world.render.debug.TopBlockChangeRenderer
import no.elg.infiniteBootleg.client.world.render.debug.TopBlockChunkColumnRenderer
import no.elg.infiniteBootleg.client.world.render.light.GpuLightCompositeRenderer
import no.elg.infiniteBootleg.client.world.render.light.GpuLightTextureUpdater
import no.elg.infiniteBootleg.client.world.render.light.GpuTimer
import no.elg.infiniteBootleg.client.world.render.light.GpuTimer.Companion.use
import no.elg.infiniteBootleg.client.world.render.light.GpuTimers
import no.elg.infiniteBootleg.client.world.render.light.GpuTimingMode
import no.elg.infiniteBootleg.client.world.render.light.LightBenchmark
import no.elg.infiniteBootleg.client.world.render.tile.BlockRegion
import no.elg.infiniteBootleg.client.world.render.tile.LitShaders
import no.elg.infiniteBootleg.client.world.render.tile.WorldLayerRenderer
import no.elg.infiniteBootleg.client.world.world.ClientWorld
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.api.Renderer
import no.elg.infiniteBootleg.core.api.render.OverlayRenderer.Companion.isInactive
import no.elg.infiniteBootleg.core.inventory.container.InterfaceId
import no.elg.infiniteBootleg.core.inventory.container.OwnedContainer
import no.elg.infiniteBootleg.core.util.ChunkCoord
import no.elg.infiniteBootleg.core.util.CompatBox2dDebugRenderer
import no.elg.infiniteBootleg.core.util.CompatSpriteBatch
import no.elg.infiniteBootleg.core.util.WorldCompactLoc
import no.elg.infiniteBootleg.core.util.WorldCoordNumber
import no.elg.infiniteBootleg.core.util.decompactLocX
import no.elg.infiniteBootleg.core.util.decompactLocY
import no.elg.infiniteBootleg.core.util.safeUse
import no.elg.infiniteBootleg.core.util.worldToChunk
import no.elg.infiniteBootleg.core.world.BOX2D_LOCK
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.render.WorldRender
import kotlin.math.abs

private val logger = KotlinLogging.logger {}

/**
 * @author Elg
 */
class ClientWorldRender(override val world: ClientWorld) : WorldRender {

  private val viewBound: Rectangle = Rectangle()
  private val box2dDebugM4 = Matrix4()
  val worldLayer = WorldLayerRenderer(this)
  private val renderers: Array<Renderer> = arrayOf(
    worldLayer,
    CachedChunkRenderer(this),
    HoveringBlockRenderer(this),
    EntityRenderer(this),
    // Lights everything above, so it must come after the renderers it lights and before the debug renderers
    GpuLightCompositeRenderer(this),
    // debug renderers goes after/above normal renderers
    InvisibleBlockRenderer(this),
    TopBlockChunkColumnRenderer(this),
    DebugChunkRenderer(this),
    DebugChunkAddedToChunkRenderer(this),
    BlockLightDebugRenderer(this),
    TopBlockChangeRenderer(this),
    LeafDecayDebugRenderer(this),
    FuturePositionRenderer(this),
    EntityMarkerBlockRenderer(this),
    ClosestBlockToChunkDebugRenderer(this),
    GroundedTouchingArea(this),
    EntityPositionDebugRenderer(this),
    LightOpacityDebugRenderer(this),
    LightAccumulationDebugRenderer(this)
  )

  private var lastZoom = 0f

  private val maybeStage: Stage?
    get() {
      return (ClientMain.inst().screen as? StageScreen)?.stage.also { stage ->
        if (stage == null) {
          logger.warn { "Could not get stage from screen ${ClientMain.inst().screen}" }
        }
      }
    }

  val blockRegion = BlockRegion(world)

  // Lazy, so the shaders are only compiled once the GPU light is used
  private val gpuLightDelegate = lazy { GpuLightTextureUpdater() }
  val gpuLight: GpuLightTextureUpdater by gpuLightDelegate
  private val litShadersDelegate = lazy { LitShaders() }
  val litShaders: LitShaders by litShadersDelegate

  /** If each renderer lights what it draws, instead of [GpuLightCompositeRenderer] lighting it all afterwards */
  val isLitWhileDrawn: Boolean get() = Settings.blockDataActive && Settings.gpuLightingActive
  val gpuTimers = GpuTimers()
  val lightBenchmark = LightBenchmark(this)
  val chunksInView: ClientChunksInView = ClientChunksInView()
  val batch: SpriteBatch = CompatSpriteBatch().also {
    it.enableBlending()
  }
  val camera: OrthographicCamera = OrthographicCamera().also {
    it.setToOrtho(false)
    it.zoom = 1f
    it.position.x = 0f
    it.position.y = 0f
  }
  val chunkRenderer: QueuedChunkRenderer = QueuedChunkRenderer(this)
  val box2DDebugRenderer: CompatBox2dDebugRenderer by lazy { CompatBox2dDebugRenderer() }

  private val dad: DragAndDrop = DragAndDrop().apply {
    setButton(-1)
    setDragActorPosition(DRAG_ICON_SIZE / 2f, -DRAG_ICON_SIZE / 2f) // center on drag image
    dragTime = 50 // ms
  }

  val interfaceManager = InterfaceManager(world)

  fun openInterface(interfaceId: InterfaceId, createIfMissing: () -> IBVisWindow) {
    interfaceManager.openInterface(interfaceId, maybeStage ?: return, createIfMissing)
  }

  fun closeInterface(interfaceId: InterfaceId) {
    interfaceManager.closeInterface(interfaceId)
  }

  fun toggleInterface(interfaceId: InterfaceId, createIfMissing: () -> IBVisWindow) {
    interfaceManager.toggleInterface(interfaceId, maybeStage ?: return, createIfMissing)
  }

  fun createContainerActor(ownedContainer: OwnedContainer) = world.createContainerActor(ownedContainer, dad, batch)

  fun lookAt(loc: WorldCompactLoc) = lookAt(loc.decompactLocX(), loc.decompactLocY())
  fun lookAt(worldX: WorldCoordNumber, worldY: WorldCoordNumber) {
    camera.position.set(worldX.toFloat() * Block.BLOCK_TEXTURE_SIZE, worldY.toFloat() * Block.BLOCK_TEXTURE_SIZE, 0f)
    update()
  }

  private fun gpuTimerOf(renderer: Renderer): GpuTimer? =
    when {
      gpuTimers.mode == GpuTimingMode.OFF -> null
      renderer is CachedChunkRenderer || renderer is WorldLayerRenderer -> gpuTimers.chunkLayer
      renderer is GpuLightCompositeRenderer -> gpuTimers.composite
      else -> null
    }

  private fun renderLit(renderer: Renderer) {
    val light = if (isLitWhileDrawn && (renderer is EntityRenderer || renderer is HoveringBlockRenderer)) gpuLight.finalLight else null
    if (light != null) {
      litShaders.use(batch, light, blockRegion.area, renderer::render)
    } else {
      renderer.render()
    }
  }

  override fun render() {
    lightBenchmark.frame()
    gpuTimers.frame()
    if (Settings.blockDataActive || Settings.gpuLightingActive) {
      blockRegion.update(chunksInView.snapshot())
    }
    if (Settings.gpuLightingActive) {
      gpuTimers.lightPass.use(gpuTimers.mode) {
        gpuLight.accumulate(world, blockRegion)
      }
    }
    chunkRenderer.renderMultiple()
    batch.safeUse(camera.combined) {
      for (renderer in renderers) {
        if (renderer.isInactive) continue

        if (!batch.projectionMatrix.values.contentEquals(camera.combined.values)) {
          batch.projectionMatrix = camera.combined
        }

        if (batch.isDrawing) {
          // Flush to make sure everything is drawn before the next renderer
          batch.flush()
        } else {
          batch.begin()
        }

        // reset between renderers
        batch.packedColor = WHITE_FLOAT_BITS
        Gdx.gl.glEnable(GL30.GL_BLEND)

        val gpuTimer = gpuTimerOf(renderer)
        gpuTimer.use(gpuTimers.mode) {
          renderLit(renderer)
          if (gpuTimer != null) {
            // The batch may still hold the renderer's last sprites, and they must be drawn before the timer stops
            batch.flush()
          }
        }

        if (!batch.isDrawing) {
          logger.warn { "Batch is no longer drawing after ${renderer::class}" }
        }
      }
    }
    if (Settings.renderBox2dDebug) {
      synchronized(BOX2D_LOCK) {
        box2DDebugRenderer.render(world.worldBody.box2dWorld, box2dDebugM4)
      }
    }
  }

  override fun update() {
    camera.update()
    box2dDebugM4.set(camera.combined).scl(Block.BLOCK_TEXTURE_SIZE_F)
    val width = camera.viewportWidth * camera.zoom
    val height = camera.viewportHeight * camera.zoom
    val w = width * abs(camera.up.y) + height * abs(camera.up.x)
    val h = height * abs(camera.up.y) + width * abs(camera.up.x)
    viewBound[camera.position.x - w / 2, camera.position.y - h / 2, w] = h
    chunksInView.horizontalStart = MathUtils.floor(viewBound.x / Chunk.CHUNK_TEXTURE_SIZE) - WorldRender.CHUNKS_IN_VIEW_HORIZONTAL_PHYSICS
    chunksInView.horizontalEnd =
      (MathUtils.floor((viewBound.x + viewBound.width + Chunk.CHUNK_TEXTURE_SIZE) / Chunk.CHUNK_TEXTURE_SIZE) + WorldRender.CHUNKS_IN_VIEW_HORIZONTAL_PHYSICS)
    chunksInView.verticalStart = MathUtils.floor(viewBound.y / Chunk.CHUNK_TEXTURE_SIZE) - WorldRender.CHUNKS_IN_VIEW_PADDING_RENDER
    chunksInView.verticalEnd =
      (MathUtils.floor((viewBound.y + viewBound.height + Chunk.CHUNK_TEXTURE_SIZE) / Chunk.CHUNK_TEXTURE_SIZE) + WorldRender.CHUNKS_IN_VIEW_PADDING_RENDER)
    if (abs(lastZoom - camera.zoom) > WorldRender.SKYLIGHT_ZOOM_THRESHOLD) {
      lastZoom = camera.zoom
    }
  }

  override fun resize(width: Int, height: Int) {
    val old = camera.position.cpy()
    camera.setToOrtho(false, width.toFloat(), height.toFloat())
    camera.position.set(old)
    update()
  }

  override fun dispose() {
    lightBenchmark.cancel(relightChunks = false)
    gpuTimers.dispose(Exception::printStackTrace)
    blockRegion.dispose(Exception::printStackTrace)
    if (gpuLightDelegate.isInitialized()) {
      gpuLight.dispose(Exception::printStackTrace)
    }
    if (litShadersDelegate.isInitialized()) {
      litShaders.dispose(Exception::printStackTrace)
    }
    batch.dispose(Exception::printStackTrace)
    chunkRenderer.dispose(Exception::printStackTrace)
    box2DDebugRenderer.dispose(Exception::printStackTrace)
    for (renderer in renderers.filterIsInstance<Disposable>()) {
      renderer.dispose(Exception::printStackTrace)
    }
  }

  override fun isOutOfView(chunkX: ChunkCoord, chunkY: ChunkCoord): Boolean = chunksInView.snapshot().isOutOfView(chunkX, chunkY)
  override fun isInView(chunkX: ChunkCoord, chunkY: ChunkCoord): Boolean = chunksInView.snapshot().isInView(chunkX, chunkY)

  override val chunkLocationsInView get() = chunkLocationsAlwaysInView + chunksInView.snapshot().sequence()
  override val chunkLocationsAlwaysInView get() = sequenceOf(world.spawn.worldToChunk())
  override val chunkColumnsInView get() = chunksInView.snapshot().chunkColumnsInView()
}
