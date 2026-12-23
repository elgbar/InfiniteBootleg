package no.elg.infiniteBootleg.client.world.render.light

import io.github.oshai.kotlinlogging.KotlinLogging
import no.elg.infiniteBootleg.client.world.world.ClientWorld
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.util.BlockUnit
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.launchOnMultithreadedAsyncSuspendable
import no.elg.infiniteBootleg.core.world.blocks.BlockLight
import no.elg.infiniteBootleg.core.world.blocks.LightMap
import no.elg.infiniteBootleg.core.world.world.World
import java.util.Locale
import kotlin.math.abs

private val logger = KotlinLogging.logger {}

object LightParityCheck {

  // One step of the 8-bit back buffer: a smaller difference in light cannot move a pixel by more than one step
  private const val VISIBLE_DIFFERENCE = 1f / 255f

  private const val NANOS_PER_SECOND = 1_000_000_000.0

  /**
   * Compare the light the GPU draws with a full light pass and with [no.elg.infiniteBootleg.core.world.light.LightQuery], block by block, and log the result.
   *
   * Must be called on the render thread. The light is copied there, the comparison then runs on another thread against the live world,
   * so a world that changes meanwhile shows up as differences
   */
  fun start(world: ClientWorld) {
    if (!Settings.gpuLightingActive) {
      logger.error { "The GPU light renderer is not active, see the lightRenderer and lights commands" }
      return
    }
    val render = world.render
    val region = render.blockRegion
    // Otherwise changes made since the last frame would only be in the full pass
    region.update(render.chunksInView.snapshot())
    render.gpuLight.accumulate(world, region)
    val snapshot = render.gpuLight.readRawLight() ?: run {
      logger.error { "The GPU has not drawn any light yet" }
      return
    }
    // The light pass only gathers the sources inside its region, while LightQuery looks this far around a block.
    // The blocks closer to the border than that differ by design, and their chunks are not drawn either
    val margin = World.LIGHT_SOURCE_LOOK_BLOCKS_WITH_EXTRA
    val minX = snapshot.originX + margin
    val minY = snapshot.originY + margin
    val width = snapshot.widthBlocks - 2 * margin
    val height = snapshot.heightBlocks - 2 * margin
    if (width <= 0 || height <= 0) {
      logger.error { "The light region of ${snapshot.widthBlocks} x ${snapshot.heightBlocks} blocks is too small to check" }
      return
    }
    val sky = BooleanArray(width * height) { region.isSky(minX + it % width, minY + it / width) == true }
    render.gpuLight.accumulate(world, region, forceEverything = true)
    val fullPass = render.gpuLight.readRawLight()
    logger.info { "Comparing the GPU light of $width x $height blocks with LightQuery, keep the world still until the result is logged" }
    launchOnMultithreadedAsyncSuspendable {
      if (fullPass != null) {
        compareWithFullPass(snapshot, fullPass, margin)
      }
      compare(world, snapshot, sky, minX, minY, width, height)
    }
  }

  private fun compareWithFullPass(snapshot: RawLightSnapshot, fullPass: RawLightSnapshot, margin: BlockUnit) {
    // After moving, the border still has light from sources that are now outside the region, which a full pass does not find
    val difference = snapshot.differenceFrom(fullPass, margin)
    logger.info {
      if (difference == null) {
        "GPU light as drawn against a full pass: exactly equal"
      } else {
        String.format(
          Locale.ROOT,
          "GPU light as drawn against a full pass: %d subcells differ, largest raw difference %.6f at block %d, %d. The full pass has replaced it, so a new check starts clean",
          difference.subcells,
          difference.largest,
          difference.worldX,
          difference.worldY
        )
      }
    }
  }

  private fun compare(
    world: World,
    snapshot: RawLightSnapshot,
    sky: BooleanArray,
    minX: WorldCoord,
    minY: WorldCoord,
    width: BlockUnit,
    height: BlockUnit
  ) {
    val startNanos = System.nanoTime()
    val query = world.lightQuery
    var skyMismatches = 0
    var visibleSubcells = 0
    var totalDifference = 0.0
    var worstDifference = 0f
    var worst = "nowhere"
    for (y in minY until minY + height) {
      for (x in minX until minX + width) {
        val isSky = sky[(y - minY) * width + (x - minX)]
        if (isSky != query.isAboveTopBlock(x, y)) {
          skyMismatches++
        }
        val cpu = query.sample(x, y)
        val gpu = if (isSky) LightMap.SKYLIGHT_LIGHT_MAP else snapshot.lightMap(x, y).toneMapped(Settings.lightToneMapping)
        for (subcellX in 0 until BlockLight.LIGHT_RESOLUTION) {
          for (subcellY in 0 until BlockLight.LIGHT_RESOLUTION) {
            val gpuCell = gpu[subcellX, subcellY]
            val cpuCell = cpu[subcellX, subcellY]
            val difference = maxOf(abs(gpuCell.r - cpuCell.r), abs(gpuCell.g - cpuCell.g), abs(gpuCell.b - cpuCell.b))
            totalDifference += difference
            if (difference > VISIBLE_DIFFERENCE) {
              visibleSubcells++
            }
            if (difference > worstDifference) {
              worstDifference = difference
              worst = String.format(
                Locale.ROOT,
                "block %d, %d subcell %d, %d (gpu rgb %.4f %.4f %.4f, cpu rgb %.4f %.4f %.4f, sky %b)",
                x,
                y,
                subcellX,
                subcellY,
                gpuCell.r,
                gpuCell.g,
                gpuCell.b,
                cpuCell.r,
                cpuCell.g,
                cpuCell.b,
                isSky
              )
            }
          }
        }
      }
    }
    val subcells = width * height * BlockLight.LIGHT_RESOLUTION * BlockLight.LIGHT_RESOLUTION
    val seconds = (System.nanoTime() - startNanos) / NANOS_PER_SECOND
    logger.info {
      String.format(
        Locale.ROOT,
        "GPU light against LightQuery, %d blocks in %.1f s: largest difference %.4f at %s | mean difference %.6f | " +
          "subcells off by more than 1/255: %d of %d | blocks where the sky flag disagrees: %d",
        width * height,
        seconds,
        worstDifference,
        worst,
        totalDifference / subcells,
        visibleSubcells,
        subcells,
        skyMismatches
      )
    }
  }
}
