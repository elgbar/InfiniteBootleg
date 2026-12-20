package no.elg.infiniteBootleg.client.world.render.light

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.nio.FloatBuffer

class RawLightSnapshotTest {

  private fun snapshotWhereRedIsThePixelColumnAndGreenItsRow(originX: Int, originY: Int): RawLightSnapshot {
    val pixels = FloatBuffer.allocate(WIDTH_PIXELS * HEIGHT_PIXELS * RawLightSnapshot.COMPONENTS)
    for (y in 0 until HEIGHT_PIXELS) {
      for (x in 0 until WIDTH_PIXELS) {
        val i = (y * WIDTH_PIXELS + x) * RawLightSnapshot.COMPONENTS
        pixels.put(i, x.toFloat())
        pixels.put(i + 1, y.toFloat())
        pixels.put(i + 2, BLUE)
        pixels.put(i + 3, INTENSITY)
      }
    }
    return RawLightSnapshot(originX, originY, WIDTH_PIXELS, HEIGHT_PIXELS, pixels)
  }

  @Test
  @DisplayName("a block is two pixels wide and two pixels high")
  fun sizeInBlocks() {
    val snapshot = snapshotWhereRedIsThePixelColumnAndGreenItsRow(0, 0)
    assertEquals(3, snapshot.widthBlocks)
    assertEquals(2, snapshot.heightBlocks)
  }

  @Test
  @DisplayName("the origin block reads the bottom left 2x2 pixels, x1 to the right and y1 above")
  fun subcellsOfTheOriginBlock() {
    val lightMap = snapshotWhereRedIsThePixelColumnAndGreenItsRow(0, 0).lightMap(0, 0)
    assertEquals(0f, lightMap.x0y0.r)
    assertEquals(0f, lightMap.x0y0.g)
    assertEquals(1f, lightMap.x1y0.r)
    assertEquals(0f, lightMap.x1y0.g)
    assertEquals(0f, lightMap.x0y1.r)
    assertEquals(1f, lightMap.x0y1.g)
    assertEquals(1f, lightMap.x1y1.r)
    assertEquals(1f, lightMap.x1y1.g)
  }

  @Test
  @DisplayName("a block is found relative to the origin, also when the origin is negative")
  fun blockRelativeToANegativeOrigin() {
    val lightMap = snapshotWhereRedIsThePixelColumnAndGreenItsRow(-10, 5).lightMap(-8, 6)
    assertEquals(4f, lightMap.x0y0.r)
    assertEquals(2f, lightMap.x0y0.g)
    assertEquals(5f, lightMap.x1y1.r)
    assertEquals(3f, lightMap.x1y1.g)
  }

  @Test
  @DisplayName("blue and intensity are the third and fourth component of a pixel")
  fun blueAndIntensity() {
    val cell = snapshotWhereRedIsThePixelColumnAndGreenItsRow(0, 0).lightMap(2, 1).x1y0
    assertEquals(BLUE, cell.b)
    assertEquals(INTENSITY, cell.i)
  }

  @Test
  @DisplayName("a block outside the snapshot is rejected")
  fun blockOutsideTheSnapshot() {
    val snapshot = snapshotWhereRedIsThePixelColumnAndGreenItsRow(-10, 5)
    assertThrows(IllegalArgumentException::class.java) { val _ = snapshot.lightMap(-11, 5) }
    assertThrows(IllegalArgumentException::class.java) { val _ = snapshot.lightMap(-10, 4) }
    assertThrows(IllegalArgumentException::class.java) { val _ = snapshot.lightMap(-7, 5) }
    assertThrows(IllegalArgumentException::class.java) { val _ = snapshot.lightMap(-10, 7) }
  }

  companion object {
    private const val WIDTH_PIXELS = 6
    private const val HEIGHT_PIXELS = 4
    private const val BLUE = 0.25f
    private const val INTENSITY = 7f
  }
}
