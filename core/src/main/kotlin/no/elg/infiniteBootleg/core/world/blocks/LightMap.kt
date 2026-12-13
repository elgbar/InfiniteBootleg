package no.elg.infiniteBootleg.core.world.blocks

import no.elg.infiniteBootleg.core.Settings

/**
 * The light of a block, split into [BlockLight.LIGHT_RESOLUTION] x [BlockLight.LIGHT_RESOLUTION] (i.e., 2x2) sub-cells.
 *
 * The sub-cell `x0y0` is the bottom left quarter of the block, `x1y1` the top right.
 */
value class LightMap(val x0y0: CellLight, val x0y1: CellLight, val x1y0: CellLight, val x1y1: CellLight) {

  /**
   * @param subcellX `0` for the left half of the block, `1` for the right half
   * @param subcellY `0` for the bottom half of the block, `1` for the top half
   */
  operator fun get(subcellX: Int, subcellY: Int): CellLight =
    if (subcellX == 0) {
      if (subcellY == 0) x0y0 else x0y1
    } else {
      if (subcellY == 0) x1y0 else x1y1
    }

  operator fun plus(other: LightMap): LightMap = LightMap(x0y0 + other.x0y0, x0y1 + other.x0y1, x1y0 + other.x1y0, x1y1 + other.x1y1)

  /**
   * @return The brightest color channel averaged over all sub-cells, in `0f..1f`
   */
  fun averageBrightness(): Brightness =
    maxOf(
      (x0y0.r + x0y1.r + x1y0.r + x1y1.r) / SUBCELLS,
      (x0y0.g + x0y1.g + x1y0.g + x1y1.g) / SUBCELLS,
      (x0y0.b + x0y1.b + x1y0.b + x1y1.b) / SUBCELLS
    ).coerceIn(0f, 1f)

  /**
   * @return This light mapped into `0f..1f` with the given tone mapping
   */
  fun toneMapped(toneMapping: Settings.LightToneMapping): LightMap =
    LightMap(x0y0.toneMapped(toneMapping), x0y1.toneMapped(toneMapping), x1y0.toneMapped(toneMapping), x1y1.toneMapped(toneMapping))

  companion object {

    /**
     * How bright a block is
     *
     * The range is from [BlockLight.Companion.COMPLETE_DARKNESS] to [BlockLight.Companion.FULL_BRIGHTNESS]
     */
    typealias Brightness = Float

    private const val SUBCELLS = 4f

    val SKYLIGHT_LIGHT_MAP: LightMap = LightMap(CellLight.FULLY_LIT, CellLight.FULLY_LIT, CellLight.FULLY_LIT, CellLight.FULLY_LIT)
    val NO_LIGHTS_LIGHT_MAP: LightMap = LightMap(CellLight.DARK, CellLight.DARK, CellLight.DARK, CellLight.DARK)
  }
}
