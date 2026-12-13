package no.elg.infiniteBootleg.core.world.blocks

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.events.BlockLightChangedEvent
import no.elg.infiniteBootleg.core.events.api.EventManager
import no.elg.infiniteBootleg.core.util.LocalCoord
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.world.blocks.LightMap.Companion.Brightness
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn

class BlockLight(val chunk: Chunk, val localX: LocalCoord, val localY: LocalCoord) {

  /**
   * Whether this block is above the top-most block of the given world y-coordinate
   *
   * It denotes that this is a fully lit block, and thus light can be skipped rendered on it.
   */
  var isSkylight: Boolean = false
    private set

  /**
   * If this block have any light shining onto it. If not then it should be rendered as a black square
   */
  var isLit: Boolean = false
    private set

  /**
   * The average brightness of the block
   */
  var averageBrightness: Brightness = COMPLETE_DARKNESS
    private set

  /**
   * Brightness, in the range `0f..1f`, of each sub-cells.
   *
   * ## Layout
   *
   * The array is a 2D array with the size of [LIGHT_RESOLUTION] x [LIGHT_RESOLUTION], stored in row-major order.
   *
   * Do not modify
   */
  @field:Volatile
  var lightMap: LightMap = NO_LIGHTS_LIGHT_MAP
    private set

  private val event by lazy(LazyThreadSafetyMode.PUBLICATION) { BlockLightChangedEvent(chunk, localX, localY) }

  init {
    if (isAboveTopBlock()) {
      setToSkyLight(false)
    } else {
      setToNoLight(false)
    }
  }

  private fun isAboveTopBlock(worldY: WorldCoord = chunk.chunkY.chunkToWorld(localY)): Boolean =
    chunk.chunkColumn.isBlockAboveTopBlock(
      localX,
      worldY,
      ChunkColumn.Companion.FeatureFlag.BLOCKS_LIGHT_FLAG
    )

  private fun setToSkyLight(publishEvent: Boolean) {
    isLit = true
    isSkylight = true
    averageBrightness = FULL_BRIGHTNESS
    lightMap = SKYLIGHT_LIGHT_MAP
    if (publishEvent) {
      dispatchLightChangeEvent()
    }
  }

  private fun setToNoLight(publishEvent: Boolean) {
    isLit = false
    isSkylight = false
    averageBrightness = COMPLETE_DARKNESS
    lightMap = NO_LIGHTS_LIGHT_MAP
    if (publishEvent) {
      dispatchLightChangeEvent()
    }
  }

  private fun dispatchLightChangeEvent() {
    // Note: Currently we only use this event for debugging
    if (Settings.renderBlockLightUpdates) {
      EventManager.dispatchEventAsync(event)
    }
  }

  /**
   * @return If any changes was made to the lighting
   */
  suspend fun recalculateLighting(): Boolean {
    if (!Settings.renderLight || chunk.isInvalid) {
      return false
    }
    val worldX = chunk.chunkX.chunkToWorld(localX)
    val worldY = chunk.chunkY.chunkToWorld(localY)

    if (isAboveTopBlock(worldY)) {
      if (isSkylight) {
        return false
      }
      // This block is a skylight, its always lit fully
      setToSkyLight(publishEvent = true)
      return true
    }

    val newLightMap = chunk.world.lightQuery.sample(worldX, worldY)
    currentCoroutineContext().ensureActive()

    val newAverageBrightness = newLightMap.averageBrightness()
    if (newAverageBrightness == COMPLETE_DARKNESS) {
      if (!isLit) {
        return false
      }
      setToNoLight(publishEvent = true)
    } else {
      averageBrightness = newAverageBrightness
      isLit = true
      isSkylight = false
      lightMap = newLightMap
      dispatchLightChangeEvent()
    }
    return true
  }

  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is BlockLight) return false

    if (chunk != other.chunk) return false
    if (localX != other.localX) return false
    return localY == other.localY
  }

  override fun hashCode(): Int {
    var result = chunk.hashCode()
    result = 31 * result + localX
    result = 31 * result + localY
    return result
  }

  companion object {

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

    const val LIGHT_RESOLUTION = 2
    const val LIGHT_RESOLUTION_SQUARE = LIGHT_RESOLUTION * LIGHT_RESOLUTION

    inline fun lightMapIndex(dx: Int, dy: Int): Int = dx * LIGHT_RESOLUTION + dy

    fun centerOfSubcell(subcellCoordinate: Int): Double = ((1.0 / LIGHT_RESOLUTION) + subcellCoordinate.toDouble()) / LIGHT_RESOLUTION
  }
}
