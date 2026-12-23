package no.elg.infiniteBootleg.client.world.render.tile

import no.elg.infiniteBootleg.core.world.blocks.BlockShape
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class BlockTexelTest {

  @Test
  @DisplayName("every field keeps its largest value without touching the others")
  fun fieldsDoNotOverlap() {
    val image = BlockTexel(BlockTexel.MAX_IMAGE_LAYERS - 1, BlockBackground.NONE, BlockShape.FULL, 0, 0, false)
    assertEquals(BlockTexel.MAX_IMAGE_LAYERS - 1, image.imageLayer)
    assertEquals(BlockBackground.NONE, image.background)

    val background = BlockTexel(0, BlockBackground.SKY_ABOVE_CAVE, BlockShape.FULL, 0, 0, false)
    assertEquals(0, background.imageLayer)
    assertEquals(BlockBackground.SKY_ABOVE_CAVE, background.background)
    assertEquals(BlockShape.FULL, background.shape)

    val shape = BlockTexel(0, BlockBackground.NONE, BlockShape.STAIR_SW, 0, 0, false)
    assertEquals(BlockBackground.NONE, shape.background)
    assertEquals(BlockShape.STAIR_SW, shape.shape)
    assertEquals(0, shape.openEdges)

    val edges = BlockTexel(0, BlockBackground.NONE, BlockShape.FULL, 15, 0, false)
    assertEquals(BlockShape.FULL, edges.shape)
    assertEquals(15, edges.openEdges)
    assertEquals(0, edges.opacityIndex)

    val opacity = BlockTexel(0, BlockBackground.NONE, BlockShape.FULL, 0, BlockTexel.MAX_OPACITIES - 1, false)
    assertEquals(0, opacity.openEdges)
    assertEquals(BlockTexel.MAX_OPACITIES - 1, opacity.opacityIndex)
    assertFalse(opacity.isSky)
  }

  @Test
  @DisplayName("open sky is kept next to the other fields")
  fun skyIsKept() {
    val texel = BlockTexel(5, BlockBackground.SKY, BlockShape.STAIR_NE, BlockTexel.EDGE_WEST, 3, true)
    assertTrue(texel.isSky)
    assertEquals(5, texel.imageLayer)
    assertEquals(BlockTexel.EDGE_WEST, texel.openEdges)
    assertEquals(3, texel.opacityIndex)
  }

  private fun backgroundOf(worldY: Int, isMarker: Boolean = false, isInvisible: Boolean = false, isSeeThrough: Boolean = false): BlockBackground =
    BlockTexel.backgroundOf(isMarker = isMarker, isInvisible = isInvisible, isSeeThrough = isSeeThrough, worldY = worldY, topLightY = TOP)

  @Test
  @DisplayName("an invisible block is sky above the top block, and cave at it and below")
  fun invisibleBlock() {
    assertEquals(BlockBackground.SKY, backgroundOf(TOP + 1, isInvisible = true))
    assertEquals(BlockBackground.CAVE, backgroundOf(TOP, isInvisible = true))
    assertEquals(BlockBackground.CAVE, backgroundOf(TOP - 1, isInvisible = true))
  }

  @Test
  @DisplayName("a see-through block has sky behind it at the top block too")
  fun seeThroughBlock() {
    assertEquals(BlockBackground.SKY, backgroundOf(TOP + 1, isSeeThrough = true))
    assertEquals(BlockBackground.SKY, backgroundOf(TOP, isSeeThrough = true))
    assertEquals(BlockBackground.CAVE, backgroundOf(TOP - 1, isSeeThrough = true))
  }

  @Test
  @DisplayName("a marker block is half sky only when it is the top block")
  fun markerBlock() {
    assertEquals(BlockBackground.SKY, backgroundOf(TOP + 1, isMarker = true, isInvisible = true))
    assertEquals(BlockBackground.SKY_ABOVE_CAVE, backgroundOf(TOP, isMarker = true, isInvisible = true))
    assertEquals(BlockBackground.CAVE, backgroundOf(TOP - 1, isMarker = true, isInvisible = true))
  }

  @Test
  @DisplayName("an opaque block has no background")
  fun opaqueBlock() {
    assertEquals(BlockBackground.NONE, backgroundOf(TOP + 1))
    assertEquals(BlockBackground.NONE, backgroundOf(TOP - 1))
  }

  companion object {
    private const val TOP = 7
  }
}
