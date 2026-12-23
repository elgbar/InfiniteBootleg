package no.elg.infiniteBootleg.core.world.blocks

/**
 * The light of a block, split into [LIGHT_RESOLUTION] x [LIGHT_RESOLUTION] (i.e., 2x2) sub-cells.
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
   * @return This light mapped into `0f..1f`
   */
  fun toneMapped(): LightMap = LightMap(x0y0.toneMapped(), x0y1.toneMapped(), x1y0.toneMapped(), x1y1.toneMapped())

  companion object {

    /**
     * How bright a block is
     *
     * The range is from [COMPLETE_DARKNESS] to [FULL_BRIGHTNESS]
     */
    typealias Brightness = Float

    /**
     * Lower inclusive bound for brightness
     *
     * `0f`
     */
    const val COMPLETE_DARKNESS: Brightness = 0f

    /**
     * Upper inclusive bound for brightness
     *
     * `1f`
     */
    const val FULL_BRIGHTNESS: Brightness = 1f

    /**
     * How many sub-cells each block is split into along each axis. Fixed to 2, as [LightMap] holds exactly 2x2 [CellLight]s
     */
    const val LIGHT_RESOLUTION = 2

    private const val SUBCELLS = 4f

    val SKYLIGHT_LIGHT_MAP: LightMap = LightMap(CellLight.FULLY_LIT, CellLight.FULLY_LIT, CellLight.FULLY_LIT, CellLight.FULLY_LIT)
    val NO_LIGHTS_LIGHT_MAP: LightMap = LightMap(CellLight.DARK, CellLight.DARK, CellLight.DARK, CellLight.DARK)

    fun centerOfSubcell(subcellCoordinate: Int): Double = ((1.0 / LIGHT_RESOLUTION) + subcellCoordinate.toDouble()) / LIGHT_RESOLUTION
  }
}
