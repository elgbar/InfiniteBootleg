package no.elg.infiniteBootleg.core.world.light

import no.elg.infiniteBootleg.core.util.BlockUnit
import no.elg.infiniteBootleg.core.util.WorldCoord
import kotlin.math.max
import kotlin.math.min

/**
 * An area of blocks in world coordinates. The max coordinates are exclusive
 */
data class BlockRect(val minX: WorldCoord, val minY: WorldCoord, val maxX: WorldCoord, val maxY: WorldCoord) {

  val width: BlockUnit get() = maxX - minX
  val height: BlockUnit get() = maxY - minY
  val isEmpty: Boolean get() = width <= 0 || height <= 0
  val area: Long get() = if (isEmpty) 0L else width.toLong() * height

  fun contains(worldX: WorldCoord, worldY: WorldCoord): Boolean = worldX in minX until maxX && worldY in minY until maxY

  fun overlaps(other: BlockRect): Boolean = minX < other.maxX && other.minX < maxX && minY < other.maxY && other.minY < maxY

  fun grow(blocks: BlockUnit): BlockRect = BlockRect(minX - blocks, minY - blocks, maxX + blocks, maxY + blocks)

  /** Empty when the two do not overlap, check [isEmpty] */
  fun intersect(other: BlockRect): BlockRect = BlockRect(max(minX, other.minX), max(minY, other.minY), min(maxX, other.maxX), min(maxY, other.maxY))

  /** @return What is left of this without the part [other] covers, as areas that do not overlap */
  operator fun minus(other: BlockRect): List<BlockRect> {
    val covered = intersect(other)
    if (covered.isEmpty) return if (isEmpty) emptyList() else listOf(this)
    return listOf(
      BlockRect(minX, minY, covered.minX, maxY),
      BlockRect(covered.maxX, minY, maxX, maxY),
      BlockRect(covered.minX, minY, covered.maxX, covered.minY),
      BlockRect(covered.minX, covered.maxY, covered.maxX, maxY)
    ).filterNot(BlockRect::isEmpty)
  }

  fun union(other: BlockRect): BlockRect = BlockRect(min(minX, other.minX), min(minY, other.minY), max(maxX, other.maxX), max(maxY, other.maxY))
}
