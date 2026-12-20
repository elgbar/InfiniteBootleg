package no.elg.infiniteBootleg.client.world.render.light

import no.elg.infiniteBootleg.core.util.BlockUnit
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.world.blocks.BlockLight
import no.elg.infiniteBootleg.core.world.blocks.CellLight
import no.elg.infiniteBootleg.core.world.blocks.LightMap
import java.nio.FloatBuffer

/**
 * A copy of the whole light target of [GpuLightTextureUpdater], before tone mapping
 *
 * @param originX World coordinate of the bottom left block
 * @param pixels RGBA of each subcell, row by row from the bottom
 */
class RawLightSnapshot(val originX: WorldCoord, val originY: WorldCoord, private val widthPixels: Int, private val heightPixels: Int, private val pixels: FloatBuffer) {

  val widthBlocks: BlockUnit get() = widthPixels / BlockLight.LIGHT_RESOLUTION
  val heightBlocks: BlockUnit get() = heightPixels / BlockLight.LIGHT_RESOLUTION

  fun lightMap(worldX: WorldCoord, worldY: WorldCoord): LightMap {
    val x = (worldX - originX) * BlockLight.LIGHT_RESOLUTION
    val y = (worldY - originY) * BlockLight.LIGHT_RESOLUTION
    require(x >= 0 && y >= 0 && x + BlockLight.LIGHT_RESOLUTION <= widthPixels && y + BlockLight.LIGHT_RESOLUTION <= heightPixels) {
      "Block $worldX, $worldY is outside the snapshot"
    }
    return LightMap(x0y0 = cell(x, y), x0y1 = cell(x, y + 1), x1y0 = cell(x + 1, y), x1y1 = cell(x + 1, y + 1))
  }

  private fun cell(x: Int, y: Int): CellLight {
    val i = (y * widthPixels + x) * COMPONENTS
    return CellLight(pixels.get(i), pixels.get(i + 1), pixels.get(i + 2), pixels.get(i + 3))
  }

  companion object {
    const val COMPONENTS = 4
  }
}
