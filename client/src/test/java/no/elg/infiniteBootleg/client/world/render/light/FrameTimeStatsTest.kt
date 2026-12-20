package no.elg.infiniteBootleg.client.world.render.light

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class FrameTimeStatsTest {

  private fun millis(vararg values: Long): LongArray = LongArray(values.size) { values[it] * NANOS_PER_MILLI }

  private fun oneToHundredMillisShuffled(): LongArray = LongArray(100) { ((it * 37) % 100 + 1) * NANOS_PER_MILLI }

  @Test
  @DisplayName("percentiles of 1..100 ms are the percentile itself, whatever order the frames came in")
  fun percentilesOfOneToHundred() {
    val stats = FrameTimeStats(oneToHundredMillisShuffled(), 100)
    assertEquals(50.0, stats.percentileMillis(50), DELTA)
    assertEquals(95.0, stats.percentileMillis(95), DELTA)
    assertEquals(99.0, stats.percentileMillis(99), DELTA)
    assertEquals(100.0, stats.percentileMillis(100), DELTA)
    assertEquals(1.0, stats.percentileMillis(1), DELTA)
  }

  @Test
  @DisplayName("mean, max, frame count and fps of 1..100 ms")
  fun summaryOfOneToHundred() {
    val stats = FrameTimeStats(oneToHundredMillisShuffled(), 100)
    assertEquals(100, stats.frames)
    assertEquals(50.5, stats.meanMillis, DELTA)
    assertEquals(100.0, stats.maxMillis, DELTA)
    assertEquals(1000.0 / 50.5, stats.fps, DELTA)
  }

  @Test
  @DisplayName("a percentile between two frames rounds up to the slower frame")
  fun percentileRoundsUpToTheSlowerFrame() {
    val stats = FrameTimeStats(millis(10, 20, 30, 40), 4)
    assertEquals(20.0, stats.percentileMillis(50), DELTA)
    assertEquals(30.0, stats.percentileMillis(51), DELTA)
    assertEquals(40.0, stats.percentileMillis(95), DELTA)
  }

  @Test
  @DisplayName("frames after count are ignored")
  fun framesAfterCountAreIgnored() {
    val stats = FrameTimeStats(millis(4, 2, 900, 900), 2)
    assertEquals(2, stats.frames)
    assertEquals(3.0, stats.meanMillis, DELTA)
    assertEquals(4.0, stats.maxMillis, DELTA)
  }

  @Test
  @DisplayName("no frames gives NaN instead of failing")
  fun noFrames() {
    val stats = FrameTimeStats(LongArray(8), 0)
    assertEquals(0, stats.frames)
    assertTrue(stats.meanMillis.isNaN())
    assertTrue(stats.maxMillis.isNaN())
    assertTrue(stats.percentileMillis(50).isNaN())
  }

  @Test
  @DisplayName("a percentile outside 1..100 is rejected")
  fun percentileOutOfRange() {
    val stats = FrameTimeStats(millis(1), 1)
    assertThrows(IllegalArgumentException::class.java) { val _ = stats.percentileMillis(0) }
    assertThrows(IllegalArgumentException::class.java) { val _ = stats.percentileMillis(101) }
  }

  companion object {
    private const val NANOS_PER_MILLI = 1_000_000L
    private const val DELTA = 1e-9
  }
}
