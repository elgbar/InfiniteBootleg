package no.elg.infiniteBootleg.core.world.render

import no.elg.infiniteBootleg.core.util.ChunkCompactLoc
import no.elg.infiniteBootleg.core.util.ChunkCoord
import no.elg.infiniteBootleg.core.util.ChunkUnit
import no.elg.infiniteBootleg.core.util.compactInt
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.world.World

interface ChunksInView {

  var horizontalStart: ChunkCoord
  var horizontalEnd: ChunkCoord
  var verticalStart: ChunkCoord
  var verticalEnd: ChunkCoord

  fun snapshot(): ChunksInViewSnapshot = ChunksInViewSnapshot(horizontalStart, horizontalEnd, verticalStart, verticalEnd)
}

value class ChunksInViewSnapshot(val horizontalStart: ChunkCoord, val horizontalEnd: ChunkCoord, val verticalStart: ChunkCoord, val verticalEnd: ChunkCoord) {

  val horizontalLength: ChunkUnit
    get() = horizontalEnd - horizontalStart
  val verticalLength: ChunkUnit
    get() = verticalEnd - verticalStart
  val size: ChunkUnit
    get() = horizontalLength * verticalLength

  fun isOutOfView(chunkX: ChunkCoord, chunkY: ChunkCoord): Boolean = !isInView(chunkX, chunkY)

  fun isInView(chunkX: ChunkCoord, chunkY: ChunkCoord): Boolean = (chunkX in horizontalStart..<horizontalEnd) && (chunkY in verticalStart..<verticalEnd)

  /**
   * @param world The chunk in the world to iterator over, might be null if not loaded or invalid
   * @return An iterator for the given world
   */
  inline fun forEach(world: World, loadChunk: Boolean = true, apply: (chunk: Chunk) -> Unit) {
    for (y in verticalStart until verticalEnd) {
      for (x in horizontalStart until horizontalEnd) {
        val chunk = world.getChunk(x, y, loadChunk)?.takeIf(Chunk::isValid) ?: continue
        apply(chunk)
      }
    }
  }

  fun sequence(): Sequence<ChunkCompactLoc> =
    sequence {
      for (y in verticalStart until verticalEnd) {
        for (x in horizontalStart until horizontalEnd) {
          yield(compactInt(x, y))
        }
      }
    }

  fun chunkColumnsInView(): Set<ChunkCoord> = (horizontalStart..horizontalEnd).toSet()
}
