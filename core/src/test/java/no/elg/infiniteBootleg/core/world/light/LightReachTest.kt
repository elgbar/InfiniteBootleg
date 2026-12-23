package no.elg.infiniteBootleg.core.world.light

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class LightReachTest {

  @Test
  @DisplayName("a changed block reaches the light radius in every direction")
  fun blockReach() {
    val expected = BlockRect(10 - LightReach.RADIUS, 7 - LightReach.RADIUS, 11 + LightReach.RADIUS, 8 + LightReach.RADIUS)
    assertEquals(expected, LightReach.ofBlock(10, 7))
  }

  @Test
  @DisplayName("a moved top block reaches the sources of both neighbouring columns, from above the lowest top to above the highest")
  fun topBlockReach() {
    val expected = BlockRect(9 - LightReach.RADIUS, 21 - LightReach.RADIUS, 12 + LightReach.RADIUS, 32 + LightReach.RADIUS)
    assertEquals(expected, LightReach.ofTopBlock(10, 20, 30))
  }

  @Test
  @DisplayName("areas that do not overlap are kept apart, also when they share an edge")
  fun separateAreasAreKept() {
    val left = BlockRect(0, 0, 4, 4)
    val right = BlockRect(4, 0, 8, 4)
    assertEquals(listOf(left, right), LightReach.merge(listOf(left, right)))
  }

  @Test
  @DisplayName("an area that joins two others merges all three")
  fun chainIsMerged() {
    val areas = listOf(BlockRect(0, 0, 4, 4), BlockRect(6, 0, 10, 4), BlockRect(3, 0, 7, 4))
    assertEquals(listOf(BlockRect(0, 0, 10, 4)), LightReach.merge(areas))
  }

  @Test
  @DisplayName("merged areas never overlap, also when a merge grows into an area already passed")
  fun mergedAreasNeverOverlap() {
    val areas = listOf(BlockRect(0, 0, 2, 10), BlockRect(4, 8, 6, 12), BlockRect(1, 11, 5, 13))
    val merged = LightReach.merge(areas)
    assertEquals(listOf(BlockRect(0, 0, 6, 13)), merged)
  }

  @Test
  @DisplayName("empty areas are dropped")
  fun emptyAreasAreDropped() {
    assertEquals(emptyList<BlockRect>(), LightReach.merge(listOf(BlockRect(3, 3, 3, 9))))
  }

  @Test
  @DisplayName("a region that moved diagonally exposes an L of areas that do not overlap")
  fun exposedByADiagonalMove() {
    val exposed = BlockRect(16, 16, 80, 80) - BlockRect(0, 0, 64, 64)
    assertEquals(listOf(BlockRect(64, 16, 80, 80), BlockRect(16, 64, 64, 80)), exposed)
    assertEquals(64L * 64 - 48L * 48, exposed.sumOf(BlockRect::area))
  }

  @Test
  @DisplayName("a region that shrank exposes nothing")
  fun exposedByShrinking() {
    assertEquals(emptyList<BlockRect>(), BlockRect(16, 16, 32, 32) - BlockRect(0, 0, 64, 64))
  }

  @Test
  @DisplayName("a region that moved away from everything it covered is exposed as a whole")
  fun exposedByAJump() {
    val moved = BlockRect(100, 100, 164, 164)
    assertEquals(listOf(moved), moved - BlockRect(0, 0, 64, 64))
  }

  @Test
  @DisplayName("the intersection of areas apart is empty")
  fun intersectionOfAreasApart() {
    val a = BlockRect(0, 0, 4, 4)
    val b = BlockRect(10, 10, 12, 12)
    assertFalse(a.overlaps(b))
    assertTrue(a.intersect(b).isEmpty)
    assertEquals(0L, a.intersect(b).area)
  }
}
