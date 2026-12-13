package no.elg.infiniteBootleg.core.world.light

import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.world.Material

/**
 * A block that light shines from.
 *
 * @property material What emits the light. A material without a [light color][Material.lightColor] (i.e., air) is skylight
 */
value class LightSource(val worldX: WorldCoord, val worldY: WorldCoord, val material: Material) {

  companion object {
    val NO_LIGHT_SOURCES: Array<LightSource> = emptyArray()
  }
}
