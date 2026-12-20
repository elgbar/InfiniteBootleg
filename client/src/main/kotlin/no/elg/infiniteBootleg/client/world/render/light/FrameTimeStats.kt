package no.elg.infiniteBootleg.client.world.render.light

/**
 * @param frameNanos how long each frame took, only the first [count] are used
 */
class FrameTimeStats(frameNanos: LongArray, count: Int) {

  private val sortedNanos = frameNanos.copyOf(count).also { it.sort() }

  val frames: Int get() = sortedNanos.size
  val meanMillis: Double = if (sortedNanos.isEmpty()) Double.NaN else sortedNanos.sum() / NANOS_PER_MILLI / sortedNanos.size
  val maxMillis: Double = if (sortedNanos.isEmpty()) Double.NaN else sortedNanos.last() / NANOS_PER_MILLI
  val fps: Double = MILLIS_PER_SECOND / meanMillis

  /**
   * @param percentile in `1..100`
   * @return the shortest frame time that at least [percentile] percent of the frames stayed within (nearest rank)
   */
  fun percentileMillis(percentile: Int): Double {
    require(percentile in 1..100) { "Percentile must be in 1..100, got $percentile" }
    if (sortedNanos.isEmpty()) return Double.NaN
    val rank = (percentile * sortedNanos.size + PERCENT - 1) / PERCENT
    return sortedNanos[rank - 1] / NANOS_PER_MILLI
  }

  companion object {
    private const val NANOS_PER_MILLI = 1_000_000.0
    private const val MILLIS_PER_SECOND = 1_000.0
    private const val PERCENT = 100
  }
}
