package no.elg.infiniteBootleg.client.world.render

import com.badlogic.gdx.graphics.g2d.TextureRegion
import no.elg.infiniteBootleg.client.main.ClientMain
import no.elg.infiniteBootleg.client.world.textureRegion
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.api.Renderer
import no.elg.infiniteBootleg.core.items.ToolItem
import no.elg.infiniteBootleg.core.main.Main
import no.elg.infiniteBootleg.core.util.Progress
import no.elg.infiniteBootleg.core.util.WorldCompactLoc
import no.elg.infiniteBootleg.core.util.component1
import no.elg.infiniteBootleg.core.util.component2
import no.elg.infiniteBootleg.core.util.placeableBlocks
import no.elg.infiniteBootleg.core.util.withColor
import no.elg.infiniteBootleg.core.world.Material
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.blocks.BlockLight
import no.elg.infiniteBootleg.core.world.ecs.components.LocallyControlledComponent.Companion.locallyControlledComponentOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.inventory.HotbarComponent.Companion.canNotHoldItems
import no.elg.infiniteBootleg.core.world.ecs.components.inventory.HotbarComponent.Companion.selectedItem
import no.elg.infiniteBootleg.core.world.ecs.components.transients.CurrentlyBreakingComponent.Companion.currentlyBreakingComponentOrNull
import no.elg.infiniteBootleg.core.world.world.World
import kotlin.math.roundToInt

class HoveringBlockRenderer(private val worldRender: ClientWorldRender) : Renderer {

  override fun render() {
    val world = worldRender.world
    if (Main.isServerClient) {
      ClientMain.inst().serverClient?.breakingBlockCache?.asMap()?.forEach { (blockWorldLoc, rawProgress) ->
        renderBreakingOverlay(world, blockWorldLoc, rawProgress)
      }
    }

    if (ClientMain.inst().shouldIgnoreWorldInput()) {
      return
    }
    val mouseLocator = ClientMain.inst().mouseLocator

    for (entity in worldRender.world.selectedMaterialEntities) {
      if (entity.canNotHoldItems) continue
      val controls = entity.locallyControlledComponentOrNull ?: continue
      val selectedItem = entity.selectedItem
      val element = selectedItem.element
      val isBreaking = controls.isBreaking(entity)
      val breakingComponent = entity.currentlyBreakingComponentOrNull

      if (selectedItem is ToolItem<*>) {
        val breakableBlocks = selectedItem.data.breakableLocs(entity, world, mouseLocator.mouseBlockX, mouseLocator.mouseBlockY)
        if (breakableBlocks.none()) {
          renderPlaceableBlock(world, ClientMain.inst().assets.canNotBreakTexture, mouseLocator.mouseBlockCompactLoc)
        } else {
          breakableBlocks.forEach { blockWorldLoc ->
            if (isBreaking) {
              val rawProgress: Progress = breakingComponent?.breaking?.get(blockWorldLoc)?.progressHandler?.progress ?: run { 0f }
              if (Main.isServerClient) {
                ClientMain.inst().serverClient?.let {
                  val serverProgress = it.breakingBlockCache.getIfPresent(blockWorldLoc)
                  if (serverProgress != null && serverProgress > rawProgress) {
                    // If the server progress is greater than the local progress, do not render the local progress
                    return@forEach
                  }
                }
              }
              renderBreakingOverlay(world, blockWorldLoc, rawProgress)
            } else {
              renderPlaceableBlock(world, ClientMain.inst().assets.breakableBlockTexture.textureRegion, blockWorldLoc)
            }
          }
        }
      } else if (element is Material && !isBreaking) {
        val texture = element.textureRegion?.textureRegionOrNull ?: continue
        val placeableBlocks = entity.placeableBlocks(world, mouseLocator.mouseBlockX, mouseLocator.mouseBlockY, controls.placeRadius, element)
        if (placeableBlocks.none()) {
          renderPlaceableBlock(world, ClientMain.inst().assets.canNotPlaceTexture, mouseLocator.mouseBlockCompactLoc)
        } else {
          placeableBlocks.forEach { blockWorldLoc ->
            renderPlaceableBlock(world, texture, blockWorldLoc)
          }
        }
      }
    }
  }

  private fun renderBreakingOverlay(world: World, blockWorldLoc: WorldCompactLoc, rawProgress: Progress) {
    val progress = rawProgress.coerceIn(0f, 1f)
    if (progress == 0f) {
      // Render nothing when there is no progress made yet
      return
    }
    val textures = ClientMain.inst().assets.breakingBlockTextures.size - 1f
    val index = (textures * progress).roundToInt()
    renderPlaceableBlock(world, ClientMain.inst().assets.breakingBlockTextures[index].textureRegion, blockWorldLoc, 1f)
  }

  private fun renderPlaceableBlock(world: World, texture: TextureRegion, blockWorldLoc: WorldCompactLoc, overrideAlpha: Float? = null) {
    val (blockWorldX, blockWorldY) = blockWorldLoc
    // Without the legacy light the block is drawn unlit, the GPU light is applied on top of it
    val averageBrightness = if (Settings.legacyLightingActive) {
      val blockBrightness = world.getBlockLight(blockWorldX, blockWorldY, loadChunk = false)?.averageBrightness ?: BlockLight.FULL_BRIGHTNESS
      if (blockBrightness == BlockLight.COMPLETE_DARKNESS) {
        // no need to render a black block
        return
      }
      blockBrightness
    } else {
      BlockLight.FULL_BRIGHTNESS
    }
    val alpha = overrideAlpha ?: (1f - averageBrightness).coerceAtLeast(0.33f)
    worldRender.batch.withColor(averageBrightness, averageBrightness, averageBrightness, alpha) {
      val mouseScreenX = blockWorldX * Block.BLOCK_TEXTURE_SIZE
      val mouseScreenY = blockWorldY * Block.BLOCK_TEXTURE_SIZE
      val diffFromBlockSizeX = Math.floorMod(mouseScreenX, Block.BLOCK_TEXTURE_SIZE).toFloat()
      val diffFromBlockSizeY = Math.floorMod(mouseScreenY, Block.BLOCK_TEXTURE_SIZE).toFloat()
      it.draw(
        texture,
        // Draw the block aligned to the block grid
        mouseScreenX - diffFromBlockSizeX, mouseScreenY - diffFromBlockSizeY, 0f, 0f, Block.BLOCK_TEXTURE_SIZE_F, Block.BLOCK_TEXTURE_SIZE_F, 1f, 1f, 0f
      )
    }
  }
}
