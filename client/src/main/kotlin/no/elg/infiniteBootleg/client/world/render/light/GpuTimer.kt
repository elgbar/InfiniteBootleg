package no.elg.infiniteBootleg.client.world.render.light

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL30
import com.badlogic.gdx.utils.BufferUtils
import com.badlogic.gdx.utils.Disposable
import io.github.oshai.kotlinlogging.KotlinLogging
import java.util.Locale
import kotlin.contracts.contract

private val logger = KotlinLogging.logger {}

enum class GpuTimingMode {
  OFF,

  /** The GPU reports the time itself and the result is read in a later frame, so the render thread never waits for it */
  QUERY,

  /** Wait for the GPU before and after each section. The waits make the frame slower, so frame times measured in this mode are not comparable */
  FINISH
}

/**
 * How long the GPU spends on the GL commands issued between [begin] and [end]. Only one timer can run at a time, time queries do not nest
 */
class GpuTimer(val name: String) : Disposable {

  private val queryIds = BufferUtils.newIntBuffer(QUERY_COUNT)
  private val awaitingResult = BooleanArray(QUERY_COUNT)
  private val queryValue = BufferUtils.newIntBuffer(1)
  private var queriesCreated = false
  private var nextQuery = 0
  private var runningQuery = NO_QUERY
  private var runningMode = GpuTimingMode.OFF
  private var finishStartNanos = 0L

  var sampleCount = 0
    private set
  private var totalNanos = 0L
  private var maxNanos = 0L

  val meanMillis: Double get() = if (sampleCount == 0) Double.NaN else totalNanos / NANOS_PER_MILLI / sampleCount
  val maxMillis: Double get() = if (sampleCount == 0) Double.NaN else maxNanos / NANOS_PER_MILLI

  fun begin(mode: GpuTimingMode) {
    runningMode = mode
    when (mode) {
      GpuTimingMode.OFF -> Unit

      GpuTimingMode.QUERY -> beginQuery()

      GpuTimingMode.FINISH -> {
        Gdx.gl.glFinish()
        finishStartNanos = System.nanoTime()
      }
    }
  }

  fun end() {
    when (runningMode) {
      GpuTimingMode.OFF -> return

      GpuTimingMode.QUERY -> endQuery()

      GpuTimingMode.FINISH -> {
        Gdx.gl.glFinish()
        record(System.nanoTime() - finishStartNanos)
      }
    }
    runningMode = GpuTimingMode.OFF
  }

  private fun beginQuery() {
    if (!queriesCreated) {
      Gdx.gl30.glGenQueries(QUERY_COUNT, queryIds)
      // The LWJGL3 backend writes the ids with relative puts
      queryIds.flip()
      queriesCreated = true
    }
    collectFinishedQueries()
    val query = nextQuery
    if (awaitingResult[query]) {
      // The GPU has not finished any of the queries yet. Asking for a result now would wait for it, so this frame is not measured
      return
    }
    Gdx.gl30.glBeginQuery(GL_TIME_ELAPSED, queryIds.get(query))
    runningQuery = query
    nextQuery = (query + 1) % QUERY_COUNT
  }

  private fun endQuery() {
    val query = runningQuery
    if (query == NO_QUERY) return
    Gdx.gl30.glEndQuery(GL_TIME_ELAPSED)
    awaitingResult[query] = true
    runningQuery = NO_QUERY
  }

  private fun collectFinishedQueries() {
    for (query in 0 until QUERY_COUNT) {
      if (!awaitingResult[query]) continue
      val id = queryIds.get(query)
      Gdx.gl30.glGetQueryObjectuiv(id, GL30.GL_QUERY_RESULT_AVAILABLE, queryValue)
      if (queryValue.get(0) == 0) continue
      Gdx.gl30.glGetQueryObjectuiv(id, GL30.GL_QUERY_RESULT, queryValue)
      awaitingResult[query] = false
      record(queryValue.get(0).toLong() and UNSIGNED_INT_MASK)
    }
  }

  private fun record(nanos: Long) {
    sampleCount++
    totalNanos += nanos
    if (nanos > maxNanos) {
      maxNanos = nanos
    }
  }

  /** Forget the samples, and the queries the GPU has not answered yet so they do not end up in the next samples */
  fun reset() {
    sampleCount = 0
    totalNanos = 0L
    maxNanos = 0L
    awaitingResult.fill(false)
  }

  fun describe(): String =
    if (sampleCount == 0) {
      "$name no samples"
    } else {
      String.format(Locale.ROOT, "%s %.3f (max %.3f, %d samples)", name, meanMillis, maxMillis, sampleCount)
    }

  override fun dispose() {
    if (queriesCreated) {
      Gdx.gl30.glDeleteQueries(QUERY_COUNT, queryIds)
      queriesCreated = false
    }
  }

  companion object {
    private const val QUERY_COUNT = 4
    private const val NO_QUERY = -1

    // Desktop GL 3.3, so missing from libGDX's GL30 which mirrors GLES 3.0
    private const val GL_TIME_ELAPSED = 0x88BF
    private const val GL_QUERY_COUNTER_BITS = 0x8864

    private const val UNSIGNED_INT_MASK = 0xFFFFFFFFL
    private const val NANOS_PER_MILLI = 1_000_000.0

    inline fun GpuTimer?.use(mode: GpuTimingMode, crossinline action: () -> Unit) {
      contract { callsInPlace(action, EXACTLY_ONCE) }
      if (this == null) {
        action()
      } else {
        begin(mode)
        try {
          action()
        } finally {
          end()
        }
      }
    }

    /** @return how many bits the driver counts elapsed time with, `0` when it does not support timing at all */
    fun timerQueryBits(): Int {
      val bits = BufferUtils.newIntBuffer(1)
      Gdx.gl30.glGetQueryiv(GL_TIME_ELAPSED, GL_QUERY_COUNTER_BITS, bits)
      return bits.get(0)
    }
  }
}

class GpuTimers : Disposable {

  val lightPass = GpuTimer("light pass")
  val chunkLayer = GpuTimer("chunk layer")
  val composite = GpuTimer("composite")
  private val timers = listOf(lightPass, chunkLayer, composite)

  var mode = GpuTimingMode.OFF
    set(value) {
      field = value
      reset()
    }

  var logEachSecond = false

  private var logWindowStartNanos = 0L
  private var framesInLogWindow = 0

  fun reset() {
    timers.forEach(GpuTimer::reset)
    logWindowStartNanos = System.nanoTime()
    framesInLogWindow = 0
  }

  /** Call once per rendered frame */
  fun frame() {
    if (!logEachSecond || mode == GpuTimingMode.OFF) return
    framesInLogWindow++
    val windowNanos = System.nanoTime() - logWindowStartNanos
    if (windowNanos < LOG_INTERVAL_NANOS) return
    val fps = framesInLogWindow * NANOS_PER_SECOND / windowNanos
    logger.info { String.format(Locale.ROOT, "GPU ms by %s at %.0f fps: %s", mode, fps, timers.joinToString(transform = GpuTimer::describe)) }
    reset()
  }

  override fun dispose() {
    timers.forEach(GpuTimer::dispose)
  }

  companion object {
    private const val NANOS_PER_SECOND = 1_000_000_000.0
    private const val LOG_INTERVAL_NANOS = 1_000_000_000L
  }
}
