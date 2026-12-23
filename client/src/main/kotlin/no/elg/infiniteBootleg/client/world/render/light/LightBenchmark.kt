package no.elg.infiniteBootleg.client.world.render.light

import com.badlogic.gdx.Gdx
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import no.elg.infiniteBootleg.client.main.ClientMain
import no.elg.infiniteBootleg.client.screens.HUDRenderer
import no.elg.infiniteBootleg.client.util.logGraphicsInfo
import no.elg.infiniteBootleg.client.world.render.ClientWorldRender
import no.elg.infiniteBootleg.client.world.render.QueuedChunkRenderer
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.chunkOffset
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.util.launchOnBox2dSuspendable
import no.elg.infiniteBootleg.core.util.worldToChunk
import no.elg.infiniteBootleg.core.world.Material
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.chunks.Chunk.Companion.CHUNK_SIZE
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn.Companion.FeatureFlag
import no.elg.infiniteBootleg.core.world.render.WorldRender
import no.elg.infiniteBootleg.core.world.world.World
import java.util.EnumMap
import java.util.Locale

private val logger = KotlinLogging.logger {}

/**
 * Measures how long frames take with each light renderer, in a still scene and while blocks are placed and removed at the surface.
 *
 * The stress cases change the same blocks at the same rate for both renderers, so they do the same work per second
 * and their frame times can be compared. A renderer that falls behind shows up as a growing chunk render queue instead
 */
class LightBenchmark(private val worldRender: ClientWorldRender) {

  private enum class Case(val label: String, val lightRenderer: Settings.LightRenderer, val stress: Boolean) {
    CPU_STATIC("CPU static", Settings.LightRenderer.CPU, false),
    GPU_STATIC("GPU static", Settings.LightRenderer.GPU, false),
    CPU_STRESS("CPU stress", Settings.LightRenderer.CPU, true),
    GPU_STRESS("GPU stress", Settings.LightRenderer.GPU, true)
  }

  private enum class Stage {
    SETTLE,
    WARM_UP,
    FRAME_TIMES,
    GPU_QUERY,
    GPU_FINISH
  }

  private class StressBlock(val worldX: WorldCoord, val worldY: WorldCoord, val material: Material)

  private class SectionMillis(val lightPass: Double, val chunkLayer: Double, val composite: Double, val frame: Double)

  private class CaseResult(val frameTimes: FrameTimeStats, val queueMean: Double, val queueMax: Int, val lights: Int, val lightPasses: Int) {
    var byQuery: SectionMillis? = null
    var byFinish: SectionMillis? = null
  }

  private inner class Run(val hud: HUDRenderer, val cases: List<Case>, val stressBlocks: List<StressBlock>, val measureNanos: Long, nowNanos: Long) {
    val hudModus = hud.modus
    val consoleWasVisible = ClientMain.inst().console.isVisible
    val lightRenderer = Settings.lightRenderer
    val timerMode = worldRender.gpuTimers.mode
    val timerLogging = worldRender.gpuTimers.logEachSecond
    val gpuStageNanos = (measureNanos / GPU_STAGE_DIVISOR).coerceAtLeast(MIN_GPU_STAGE_NANOS)
    val results = EnumMap<Case, CaseResult>(Case::class.java)

    var caseIndex = 0
    val case: Case get() = cases[caseIndex]
    var stage = Stage.SETTLE
    var stageStartNanos = nowNanos
    var quietSinceNanos = nowNanos
    var lastFrameNanos = nowNanos

    val frameNanos = LongArray(MAX_FRAMES)
    var frameCount = 0
    var queueTotal = 0L
    var queueMax = 0
    var lightPassesAtStageStart = 0

    var stressJob: Job? = null

    @Volatile
    var stressing = false

    fun record(nanos: Long) {
      if (frameCount == frameNanos.size) return
      frameNanos[frameCount++] = nanos
      val queued = QueuedChunkRenderer.chunksInRenderQueue
      queueTotal += queued
      if (queued > queueMax) {
        queueMax = queued
      }
    }
  }

  private var run: Run? = null

  val isRunning: Boolean get() = run != null

  /**
   * Must be called on the render thread
   *
   * @param seconds how long to measure each case
   * @param columns how many surface columns the stress cases place blocks in
   */
  fun start(seconds: Float, columns: Int, hud: HUDRenderer) {
    check(run == null) { "The light benchmark is already running" }
    val stressBlocks = findStressBlocks(columns)
    val cases = RUN_ORDER.filter { !it.stress || stressBlocks.isNotEmpty() }
    val now = System.nanoTime()
    val run = Run(hud, cases, stressBlocks, (seconds * NANOS_PER_SECOND).toLong(), now)
    this.run = run

    Gdx.graphics.setVSync(false)
    Gdx.graphics.setForegroundFPS(UNLIMITED_FPS)
    // The debug HUD reads the GPU light back every frame, which makes the render thread wait for the GPU in GPU mode only
    hud.displayNothing()
    ClientMain.inst().console.isVisible = false
    worldRender.gpuTimers.logEachSecond = false

    logger.info {
      "Light benchmark started: ${cases.size} cases of $seconds s each, ${stressBlocks.size} blocks toggled every $STRESS_TOGGLE_MILLIS ms under stress. " +
        "Do not move the camera. Run lightBench again to cancel"
    }
    beginCase(run, now)
  }

  /**
   * @param relightChunks `false` when the world is going away, so its chunks are not touched
   */
  fun cancel(relightChunks: Boolean = true) {
    val run = run ?: return
    this.run = null
    restore(run, relightChunks)
    logger.info { "Light benchmark cancelled" }
  }

  /** Call first in every rendered frame, so the time between two calls is one whole frame */
  fun frame() {
    val run = run ?: return
    val now = System.nanoTime()
    val frameNanos = now - run.lastFrameNanos
    run.lastFrameNanos = now
    val stageNanos = now - run.stageStartNanos
    when (run.stage) {
      Stage.SETTLE -> {
        if (QueuedChunkRenderer.chunksInRenderQueue > 0 || run.stressJob?.isActive == true) {
          run.quietSinceNanos = now
        }
        val settled = now - run.quietSinceNanos >= SETTLE_QUIET_NANOS
        if (settled || stageNanos >= SETTLE_TIMEOUT_NANOS) {
          if (!settled) {
            logger.warn { "The chunk render queue never emptied before ${run.case.label}, measuring anyway" }
          }
          if (run.case.stress) {
            startStress(run)
          }
          enter(run, Stage.WARM_UP, GpuTimingMode.OFF, now)
        }
      }

      Stage.WARM_UP -> if (stageNanos >= WARM_UP_NANOS) {
        enter(run, Stage.FRAME_TIMES, GpuTimingMode.OFF, now)
      }

      Stage.FRAME_TIMES -> {
        run.record(frameNanos)
        if (stageNanos >= run.measureNanos) {
          run.results[run.case] = CaseResult(
            frameTimes = FrameTimeStats(run.frameNanos, run.frameCount),
            queueMean = if (run.frameCount == 0) Double.NaN else run.queueTotal.toDouble() / run.frameCount,
            queueMax = run.queueMax,
            lights = if (Settings.gpuLightingActive) worldRender.gpuLight.lightsInLastPass else 0,
            lightPasses = lightPassCount() - run.lightPassesAtStageStart
          )
          enter(run, Stage.GPU_QUERY, GpuTimingMode.QUERY, now)
        }
      }

      Stage.GPU_QUERY -> {
        run.record(frameNanos)
        if (stageNanos >= run.gpuStageNanos) {
          run.results.getValue(run.case).byQuery = sectionMillis(run)
          enter(run, Stage.GPU_FINISH, GpuTimingMode.FINISH, now)
        }
      }

      Stage.GPU_FINISH -> {
        run.record(frameNanos)
        if (stageNanos >= run.gpuStageNanos) {
          run.results.getValue(run.case).byFinish = sectionMillis(run)
          finishCase(run, now)
        }
      }
    }
  }

  private fun enter(run: Run, stage: Stage, timing: GpuTimingMode, now: Long) {
    run.stage = stage
    run.stageStartNanos = now
    run.quietSinceNanos = now
    run.frameCount = 0
    run.queueTotal = 0L
    run.queueMax = 0
    run.lightPassesAtStageStart = lightPassCount()
    worldRender.gpuTimers.mode = timing
  }

  private fun lightPassCount(): Int = if (Settings.gpuLightingActive) worldRender.gpuLight.passCount else 0

  private fun beginCase(run: Run, now: Long) {
    val case = run.case
    logger.info { "Light benchmark: ${case.label}" }
    if (Settings.lightRenderer != case.lightRenderer) {
      Settings.lightRenderer = case.lightRenderer
      worldRender.world.applyLightRendererToChunks()
    }
    enter(run, Stage.SETTLE, GpuTimingMode.OFF, now)
  }

  private fun finishCase(run: Run, now: Long) {
    run.stressing = false
    run.caseIndex++
    if (run.caseIndex < run.cases.size) {
      beginCase(run, now)
    } else {
      this.run = null
      restore(run, relightChunks = true)
      report(run)
    }
  }

  private fun sectionMillis(run: Run): SectionMillis {
    val timers = worldRender.gpuTimers
    return SectionMillis(
      lightPass = timers.lightPass.meanMillis,
      chunkLayer = timers.chunkLayer.meanMillis,
      composite = timers.composite.meanMillis,
      frame = FrameTimeStats(run.frameNanos, run.frameCount).meanMillis
    )
  }

  private fun restore(run: Run, relightChunks: Boolean) {
    run.stressing = false
    val timers = worldRender.gpuTimers
    timers.mode = run.timerMode
    timers.logEachSecond = run.timerLogging
    Gdx.graphics.setVSync(Settings.vsync)
    Gdx.graphics.setForegroundFPS(Settings.foregroundFPS)
    run.hud.enableMode(run.hudModus)
    ClientMain.inst().console.isVisible = run.consoleWasVisible
    if (Settings.lightRenderer != run.lightRenderer) {
      Settings.lightRenderer = run.lightRenderer
      if (relightChunks) {
        worldRender.world.applyLightRendererToChunks()
      }
    }
  }

  /**
   * In evenly spread columns of the visible chunks: a torch on the surface and a stone roof above it.
   * The roof moves the column's top block and changes opacity, the torch is a light source in the shade the roof makes
   *
   * @return nothing when the surface is not in view, or the blocks cannot be changed from this client
   */
  private fun findStressBlocks(columns: Int): List<StressBlock> {
    if (columns <= 0) return emptyList()
    if (!ClientMain.inst().isSingleplayer) {
      logger.warn { "The stress cases change blocks, so they only run in singleplayer. Only the static cases are measured" }
      return emptyList()
    }
    val view = worldRender.chunksInView.snapshot()
    val minX = (view.horizontalStart + WorldRender.CHUNKS_IN_VIEW_HORIZONTAL_PHYSICS).chunkToWorld()
    val maxX = (view.horizontalEnd - WorldRender.CHUNKS_IN_VIEW_HORIZONTAL_PHYSICS).chunkToWorld()
    val minY = (view.verticalStart + WorldRender.CHUNKS_IN_VIEW_PADDING_RENDER).chunkToWorld()
    val maxY = (view.verticalEnd - WorldRender.CHUNKS_IN_VIEW_PADDING_RENDER).chunkToWorld()
    val stride = ((maxX - minX) / columns).coerceAtLeast(1)
    val blocks = mutableListOf<StressBlock>()
    var x = minX
    val surfaceY = (minY + maxY) / 2
    while (x < maxX && blocks.size < columns * BLOCKS_PER_COLUMN) {
      val torchY = surfaceY + 1
      val roofY = surfaceY + ROOF_HEIGHT
      if (torchY >= minY && roofY < maxY) {
        // A torch that does not fall: Material.Torch becomes an entity
        blocks += StressBlock(x, torchY, Material.TorchStillRed)
        blocks += StressBlock(x, roofY, Material.Stone)
      }
      x += stride
    }
    if (blocks.isEmpty()) {
      logger.warn { "Found no free surface column in view (${view.horizontalLength * Chunk.CHUNK_SIZE} columns looked at). Only the static cases are measured" }
    }
    return blocks
  }

  private fun startStress(run: Run) {
    val world = worldRender.world
    val blocks = run.stressBlocks
    run.stressing = true
    run.stressJob = world.launchOnBox2dSuspendable {
      var placed = false
      while (run.stressing) {
        placed = !placed
        toggle(world, blocks, placed)
        delay(STRESS_TOGGLE_MILLIS)
      }
      if (placed) {
        toggle(world, blocks, place = false)
      }
    }
  }

  private fun toggle(world: World, blocks: List<StressBlock>, place: Boolean) {
    for (block in blocks) {
      if (place) {
        world.setBlock(block.worldX, block.worldY, block.material, prioritize = true, loadChunk = false)
      } else {
        world.removeBlock(block.worldX, block.worldY, loadChunk = false, prioritize = true)
      }
    }
  }

  private fun report(run: Run) {
    val view = worldRender.chunksInView.snapshot()
    val graphics = Gdx.graphics
    logGraphicsInfo()
    logger.info {
      "Light benchmark result. Light region ${view.horizontalLength} x ${view.verticalLength} chunks " +
        "(${view.horizontalLength * Chunk.CHUNK_SIZE} x ${view.verticalLength * Chunk.CHUNK_SIZE} blocks), " +
        "back buffer ${graphics.backBufferWidth} x ${graphics.backBufferHeight} px, MSAA asked for ${Settings.msaa}, " +
        "${run.stressBlocks.size} blocks toggled every $STRESS_TOGGLE_MILLIS ms under stress. " +
        "Vsync and the FPS cap are back to the settings (vsync ${Settings.vsync}, cap ${Settings.foregroundFPS}) " +
        "Zoom ${worldRender.camera.zoom} chunks to render each frame ${Settings.chunksToRenderEachFrame}"
    }
    logger.info {
      "Frame times with the GPU timers off. queue is the chunk render queue, lights the sources of one light pass, passes how many of the frames ran a light pass"
    }
    logger.info {
      String.format(Locale.ROOT, FRAME_ROW, "case", "frames", "fps", "mean ms", "p50 ms", "p95 ms", "p99 ms", "max ms", "queue avg", "queue max", "lights", "passes")
    }
    for (case in Case.entries) {
      val result = run.results[case] ?: continue
      val stats = result.frameTimes
      logger.info {
        String.format(
          Locale.ROOT,
          FRAME_ROW,
          case.label,
          stats.frames,
          number(stats.fps, 1),
          number(stats.meanMillis, 3),
          number(stats.percentileMillis(P50), 3),
          number(stats.percentileMillis(P95), 3),
          number(stats.percentileMillis(P99), 3),
          number(stats.maxMillis, 3),
          number(result.queueMean, 1),
          result.queueMax,
          result.lights,
          result.lightPasses
        )
      }
    }
    logger.info { "Mean GPU ms per frame. query is the GPU's own timer, finish is the wall time between two glFinish. frame is the whole frame in that mode" }
    logger.info {
      String.format(Locale.ROOT, GPU_ROW, "case", "query light", "chunks", "composite", "frame", "finish light", "chunks", "composite", "frame")
    }
    for (case in Case.entries) {
      val result = run.results[case] ?: continue
      val query = result.byQuery
      val finish = result.byFinish
      logger.info {
        String.format(
          Locale.ROOT,
          GPU_ROW,
          case.label,
          number(query?.lightPass, 3),
          number(query?.chunkLayer, 3),
          number(query?.composite, 3),
          number(query?.frame, 3),
          number(finish?.lightPass, 3),
          number(finish?.chunkLayer, 3),
          number(finish?.composite, 3),
          number(finish?.frame, 3)
        )
      }
    }
  }

  private fun number(value: Double?, decimals: Int): String = if (value == null || value.isNaN()) "-" else String.format(Locale.ROOT, "%.${decimals}f", value)

  companion object {
    private val RUN_ORDER = listOf(Case.CPU_STATIC, Case.CPU_STRESS, Case.GPU_STATIC, Case.GPU_STRESS)

    private const val NANOS_PER_SECOND = 1_000_000_000L
    private const val SETTLE_QUIET_NANOS = NANOS_PER_SECOND
    private const val SETTLE_TIMEOUT_NANOS = 60 * NANOS_PER_SECOND
    private const val WARM_UP_NANOS = NANOS_PER_SECOND
    private const val GPU_STAGE_DIVISOR = 4
    private const val MIN_GPU_STAGE_NANOS = NANOS_PER_SECOND
    private const val MAX_FRAMES = 1 shl 17

    private const val UNLIMITED_FPS = 0
    private const val STRESS_TOGGLE_MILLIS = 20L
    private const val BLOCKS_PER_COLUMN = 2
    private const val ROOF_HEIGHT = 3

    private const val P50 = 50
    private const val P95 = 95
    private const val P99 = 99

    private const val FRAME_ROW = "%-11s %7s %8s %8s %8s %8s %8s %8s %10s %10s %7s %7s"
    private const val GPU_ROW = "%-11s | %12s %8s %10s %8s | %12s %8s %10s %8s"
  }
}
