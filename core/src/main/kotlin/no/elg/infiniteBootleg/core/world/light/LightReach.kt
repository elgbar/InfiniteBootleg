package no.elg.infiniteBootleg.core.world.light

import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.world.world.World

/** Everything outside the returned areas must keep the light it had, as it is not calculated again */
object LightReach {

  const val RADIUS = World.LIGHT_SOURCE_MAX_DISTANCE

  /** A ray that crosses the block starts and ends within [RADIUS] of it on both axes */
  fun ofBlock(worldX: WorldCoord, worldY: WorldCoord): BlockRect = BlockRect(worldX, worldY, worldX + 1, worldY + 1).grow(RADIUS)

  /** The skylight sources are the blocks above the top block, and depend on the top of the neighbouring columns too */
  fun ofTopBlock(worldX: WorldCoord, minTopY: WorldCoord, maxTopY: WorldCoord): BlockRect = BlockRect(worldX - 1, minTopY + 1, worldX + 2, maxTopY + 2).grow(RADIUS)

  fun ofArea(area: BlockRect): BlockRect = area.grow(RADIUS)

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
