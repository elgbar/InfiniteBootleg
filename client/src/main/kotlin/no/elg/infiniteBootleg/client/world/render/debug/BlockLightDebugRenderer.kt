package no.elg.infiniteBootleg.client.world.render.debug

import com.badlogic.gdx.graphics.g2d.Batch
import no.elg.infiniteBootleg.client.main.ClientMain
import no.elg.infiniteBootleg.client.world.render.ClientWorldRender
import no.elg.infiniteBootleg.client.world.world.ClientWorld
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.api.render.OverlayRenderer
import no.elg.infiniteBootleg.core.util.worldToScreen
import no.elg.infiniteBootleg.core.world.Material.Companion.emitsLight
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.BLOCK_TEXTURE_SIZE_F

class BlockLightDebugRenderer(private val worldRender: ClientWorldRender) : OverlayRenderer {

  private val skylightDebugTexture by lazy { ClientMain.inst().assets.skylightDebugTexture.textureRegion }
  private val luminanceDebugTexture by lazy { ClientMain.inst().assets.luminanceDebugTexture.textureRegion }

  override val isActive: Boolean
    get() = Settings.renderLight && Settings.debugBlockLight

  override fun render() {
    val batch: Batch = worldRender.batch
    val world: ClientWorld = worldRender.world
    val mouseLocator = ClientMain.inst().mouseLocator
    val pointerWorldX = mouseLocator.mouseBlockX
    val pointerWorldY = mouseLocator.mouseBlockY

    val lightQuery = world.lightQuery
    if (lightQuery.isAboveTopBlock(pointerWorldX, pointerWorldY)) return
    lightQuery.forEachSource(pointerWorldX, pointerWorldY) { source ->
      val texture = if (source.material.emitsLight) luminanceDebugTexture else skylightDebugTexture
      batch.draw(texture, source.worldX.toFloat().worldToScreen(), source.worldY.toFloat().worldToScreen(), BLOCK_TEXTURE_SIZE_F, BLOCK_TEXTURE_SIZE_F)
    }
  }
}
