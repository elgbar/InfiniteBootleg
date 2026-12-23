package no.elg.infiniteBootleg.core.world.light

import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.world.world.World

/**
 * How far a change in the world can change the light. Everything outside the returned areas keeps the light it had
 */
object LightReach {

  const val RADIUS = World.LIGHT_SOURCE_MAX_DISTANCE

  /** A light source or the opacity at the given block changed: a ray that crosses the block starts and ends within [RADIUS] of it on both axes */
  fun ofBlock(worldX: WorldCoord, worldY: WorldCoord): BlockRect = BlockRect(worldX, worldY, worldX + 1, worldY + 1).grow(RADIUS)

  /**
   * The top light-blocking block of a column moved. The skylight sources of a column depend on the top of its neighbours too,
   * and the sources are the blocks above the top block
   */
  fun ofTopBlock(worldX: WorldCoord, minTopY: WorldCoord, maxTopY: WorldCoord): BlockRect = BlockRect(worldX - 1, minTopY + 1, worldX + 2, maxTopY + 2).grow(RADIUS)

  /** Every block in the area might have changed */
  fun ofArea(area: BlockRect): BlockRect = area.grow(RADIUS)

  /** Replace overlapping areas with the smallest area that covers them, until none overlap */
  fun merge(areas: Iterable<BlockRect>): List<BlockRect> {
    val merged = ArrayList<BlockRect>()
    for (area in areas) {
      if (area.isEmpty) continue
      var current = area
      var index = 0
      while (index < merged.size) {
        if (merged[index].overlaps(current)) {
          current = current.union(merged.removeAt(index))
          // The larger area may overlap those already passed
          index = 0
        } else {
          index++
        }
      }
      merged += current
    }
    return merged
  }
}
