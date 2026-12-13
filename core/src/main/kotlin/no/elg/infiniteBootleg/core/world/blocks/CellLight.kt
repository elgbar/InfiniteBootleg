package no.elg.infiniteBootleg.core.world.blocks

import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.world.blocks.BlockLight.Companion.COMPLETE_DARKNESS
import no.elg.infiniteBootleg.core.world.blocks.BlockLight.Companion.FULL_BRIGHTNESS
import no.elg.infiniteBootleg.core.world.blocks.LightMap.Companion.Brightness

/**
 * The light of one sub-cell of a block.
 *
 * While light sources are being added the values are unbounded (HDR), after [toneMapped] they are in `0f..1f`
 *
 * @property r red channel
 * @property g green channel
 * @property b blue channel
 * @property i intensity channel, the light before any color is applied. Not changed by tone mapping
 */
value class CellLight(val r: Brightness, val g: Brightness, val b: Brightness, val i: Brightness) {

  operator fun plus(other: CellLight): CellLight = CellLight(r + other.r, g + other.g, b + other.b, i + other.i)

  /**
   * @return This light mapped into `0f..1f` with the given tone mapping
   */
  fun toneMapped(toneMapping: Settings.LightToneMapping): CellLight =
    when (toneMapping) {
      Settings.LightToneMapping.REINHARD -> CellLight(reinhard(r), reinhard(g), reinhard(b), i)
      Settings.LightToneMapping.REINHARD_JODIE_LUMINANCE_BY_INTENSITY -> reinhardJodie(luminance = i)
      Settings.LightToneMapping.REINHARD_JODIE_LUMINANCE_BY_COLOR -> reinhardJodie(luminance = r * 0.2126f + g * 0.7152f + b * 0.0722f)
      Settings.LightToneMapping.CLAMP -> this
    }

  private fun reinhardJodie(luminance: Float): CellLight = CellLight(reinhardJodie(r, luminance), reinhardJodie(g, luminance), reinhardJodie(b, luminance), i)

  companion object {
    val DARK: CellLight = CellLight(COMPLETE_DARKNESS, COMPLETE_DARKNESS, COMPLETE_DARKNESS, COMPLETE_DARKNESS)
    val FULLY_LIT: CellLight = CellLight(FULL_BRIGHTNESS, FULL_BRIGHTNESS, FULL_BRIGHTNESS, FULL_BRIGHTNESS)

    private fun reinhard(v: Float): Float = v / (1f + v)

    private fun reinhardJodie(v: Float, luminance: Float): Float {
      val tv = reinhard(v)
      // lerp from luminance based reinhard to per channel reinhard
      val a = v / (1f + luminance)
      return a + tv * (tv - a)
    }
  }
}
