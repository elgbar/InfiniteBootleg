package no.elg.infiniteBootleg.client.world.render

import com.badlogic.ashley.core.Entity
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.utils.Align
import no.elg.infiniteBootleg.client.main.ClientMain
import no.elg.infiniteBootleg.client.world.ecs.components.transients.LastServerPositionComponent.Companion.lastServerPositionComponentOrNull
import no.elg.infiniteBootleg.client.world.ecs.components.transients.RotatableTextureRegionComponent.Companion.rotatableTextureRegion
import no.elg.infiniteBootleg.client.world.ecs.system.FollowEntitySystem
import no.elg.infiniteBootleg.client.world.textureRegion
import no.elg.infiniteBootleg.client.world.world.ClientWorld
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.Settings.renderEntityPosDifference
import no.elg.infiniteBootleg.core.api.Renderer
import no.elg.infiniteBootleg.core.util.CompatShapeRenderer
import no.elg.infiniteBootleg.core.util.safeUse
import no.elg.infiniteBootleg.core.util.worldToBlock
import no.elg.infiniteBootleg.core.util.worldToScreen
import no.elg.infiniteBootleg.core.world.Staff
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.HALF_BLOCK_TEXTURE_SIZE_F
import no.elg.infiniteBootleg.core.world.blocks.BlockLight.Companion.LIGHT_RESOLUTION
import no.elg.infiniteBootleg.core.world.box2d.degrees
import no.elg.infiniteBootleg.core.world.box2d.extensions.position
import no.elg.infiniteBootleg.core.world.box2d.extensions.rotation
import no.elg.infiniteBootleg.core.world.box2d.extensions.x
import no.elg.infiniteBootleg.core.world.box2d.extensions.y
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn
import no.elg.infiniteBootleg.core.world.ecs.components.Box2DBodyComponent
import no.elg.infiniteBootleg.core.world.ecs.components.Box2DBodyComponent.Companion.box2d
import no.elg.infiniteBootleg.core.world.ecs.components.GroundedComponent.Companion.groundedComponentOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.LookDirectionComponent.Companion.lookDirectionComponentOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.MaterialComponent.Companion.materialComponentOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.NameComponent.Companion.nameOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.TintedComponent.Companion.tintedComponentOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.VelocityComponent.Companion.EFFECTIVE_ZERO
import no.elg.infiniteBootleg.core.world.ecs.components.VelocityComponent.Companion.velocityOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.inventory.HotbarComponent.Companion.canNotHoldItems
import no.elg.infiniteBootleg.core.world.ecs.components.inventory.HotbarComponent.Companion.selectedElement
import no.elg.infiniteBootleg.core.world.ecs.components.required.PositionComponent.Companion.position
import no.elg.infiniteBootleg.core.world.ecs.components.tags.FollowedByCameraTag.Companion.followedByCamera
import no.elg.infiniteBootleg.core.world.ecs.components.transients.LastSpellCastComponent.Companion.lastSpellCastOrNull
import no.elg.infiniteBootleg.core.world.magic.SpellState.Companion.canNotCastAgain
import no.elg.infiniteBootleg.core.world.magic.SpellState.Companion.timeToCast
import no.elg.infiniteBootleg.core.world.render.texture.RotatableTextureRegion
import no.elg.infiniteBootleg.protobuf.ProtoWorld
import kotlin.math.abs

class EntityRenderer(private val worldRender: ClientWorldRender) : Renderer {

  private val nameLayout = GlyphLayout()
  private val lightVector: Vector2 = Vector2()
  private val posVector: Vector2 = Vector2()

  private val entityLightDebugColor: Color = Color()
  private var entityLightDebugXSubCell: Int = 0
  private var entityLightDebugYSubCell: Int = 0

  private val shapeRenderer: ShapeRenderer = CompatShapeRenderer().also {
    it.setAutoShapeType(true)
  }

  private val tmpColor = Color()
  private val tmpVel = Vector2()

  private val batch: Batch
    get() = worldRender.batch
  private val world: ClientWorld
    get() = worldRender.world

  private fun Entity.currentTexture(): TextureRegion {
    val lookDirectionOrNull = lookDirectionComponentOrNull
    val velocityOrNull = velocityOrNull(tmpVel)
    val rotatableTextureRegion: RotatableTextureRegion = if (box2d.type == ProtoWorld.Entity.Box2D.BodyType.PLAYER && velocityOrNull != null) {
      if (velocityOrNull.isZero(EFFECTIVE_ZERO)) {
        ClientMain.inst().assets.playerIdleTextures.getKeyFrame(globalAnimationTimer)
      } else if (abs(velocityOrNull.x) > EFFECTIVE_ZERO && groundedComponentOrNull?.onGround == true) {
        ClientMain.inst().assets.playerWalkingTextures.getKeyFrame(globalAnimationTimer)
      } else {
        ClientMain.inst().assets.playerTexture
      }
    } else {
      this.rotatableTextureRegion
    }
    val textureRegion: TextureRegion = rotatableTextureRegion.textureRegion
    val shouldFlipX =
      lookDirectionOrNull != null && ((lookDirectionOrNull.direction.dx < 0 && textureRegion.isFlipX) || (lookDirectionOrNull.direction.dx > 0 && !textureRegion.isFlipX))
    textureRegion.flip(shouldFlipX, false)
    return textureRegion
  }

  private fun setupEntityLight(centerPos: Vector2) {
    // Without the legacy light the entity is drawn unlit, the GPU light is applied on top of it
    if (Settings.legacyLightingActive) {
      val blockX = centerPos.x.worldToBlock()
      val blockY = centerPos.y.worldToBlock()
      val topBlockY = world.getTopBlockWorldY(blockX, ChunkColumn.Companion.FeatureFlag.BLOCKS_LIGHT_FLAG)
      if (blockY > topBlockY) {
        if (Settings.debugEntityLight) {
          lightVector.set(blockX.worldToScreen(), (topBlockY + 1).worldToScreen())
        }
        batch.color = Color.WHITE
      } else {
        val blockLight = world.getBlockLight(blockX, blockY, false)
        if (blockLight != null) {
          if (blockLight.isSkylight) {
            batch.color = Color.WHITE
          } else if (blockLight.isLit) {
            entityLightDebugXSubCell = calcLightSubCell(centerPos.x)
            entityLightDebugYSubCell = calcLightSubCell(centerPos.y)
            val cellLight = blockLight.lightMap[entityLightDebugXSubCell, entityLightDebugYSubCell]
            batch.setColor(cellLight.r, cellLight.g, cellLight.b, 1f)
          } else {
            batch.color = Color.BLACK
          }
          if (Settings.debugEntityLight) {
            lightVector.set(blockX.worldToScreen(), blockY.worldToScreen())
          }
        } else {
          if (Settings.debugEntityLight) {
            lightVector.setZero()
          }
          batch.color = Color.WHITE
        }
      }
    } else {
      if (Settings.debugEntityLight) {
        lightVector.setZero()
      }
      batch.color = Color.WHITE
    }
    if (Settings.debugEntityLight) {
      entityLightDebugColor.set(batch.color)
    }
  }

  fun drawBox2d(box2d: Box2DBodyComponent, texture: TextureRegion, screenX: Float, screenY: Float) {
    if (box2d.fixedRotation) {
      batch.draw(texture, screenX, screenY, box2d.worldWidth, box2d.worldHeight)
    } else {
      batch.draw(
        texture, screenX, screenY, box2d.worldWidth / 2f, box2d.worldHeight / 2f, box2d.worldWidth, box2d.worldHeight, 1f, 1f, box2d.body.rotation.degrees
      )
    }
  }

  fun drawHolding(entity: Entity, screenX: Float, screenY: Float) {
    if (entity.canNotHoldItems) {
      return
    }
    val size = Block.BLOCK_TEXTURE_SIZE / 2f
    val holding = entity.selectedElement
    val holdingTexture = holding.textureRegion?.textureRegionOrNull
    if (holdingTexture != null) {
      val ratio = holdingTexture.regionWidth.toFloat() / holdingTexture.regionHeight.toFloat()
      batch.draw(holdingTexture, screenX, screenY, size, size * ratio)
    }

    if (holding is Staff) {
      val lastSpellCaste = entity.lastSpellCastOrNull
      if (lastSpellCaste.canNotCastAgain()) {
        batch.end() // End the batch to draw the shape renderer
        val shapes = if (worldRender.isLitWhileDrawn) worldRender.litShaders.shapeRenderer else shapeRenderer
        shapes.color = Color.GREEN
        shapes.safeUse(ShapeRenderer.ShapeType.Line, batch.projectionMatrix) {
          val width = size
          val height = size / 2f
          val x = size + screenX + 1 // place to the right of the held item, +1 to avoid overlap
          shapes.rect(x, screenY, width, height)
          shapes.set(ShapeRenderer.ShapeType.Filled)
          val percent = 1 - lastSpellCaste.timeToCast() / lastSpellCaste.castDelay
          shapes.rect(x, screenY, width * percent.toFloat(), height)
        }
        batch.begin()
      }
    }
  }

  fun drawName(entity: Entity, box2d: Box2DBodyComponent, screenX: Float, screenY: Float) {
    entity.nameOrNull?.let { name ->
      val font = ClientMain.inst().assets.font10pt
      nameLayout.setText(font, name, batch.color, 0f, Align.center, false)
      font.draw(batch, nameLayout, screenX + box2d.worldWidth / 2f, screenY + box2d.worldHeight + font.capHeight + font.lineHeight / 2f)
    }
  }

  fun debugEntityLight() {
    if (Settings.debugEntityLight) {
      batch.color = entityLightDebugColor // Make sure we can see the debug light
      val xOffset = entityLightDebugXSubCell * HALF_BLOCK_TEXTURE_SIZE_F
      val yOffset = entityLightDebugYSubCell * HALF_BLOCK_TEXTURE_SIZE_F
      batch.draw(ClientMain.inst().assets.whiteTexture.textureRegion, lightVector.x + xOffset, lightVector.y + yOffset, HALF_BLOCK_TEXTURE_SIZE_F, HALF_BLOCK_TEXTURE_SIZE_F)
    }
  }

  @Suppress("GDXKotlinFlushInsideLoop")
  override fun render() {
    if (!world.worldTicker.isPaused) {
      globalAnimationTimer += Gdx.graphics.deltaTime
    }

    // Sort entities so that block entities are rendered behind other
    val materialEntities = world.drawableMaterialEntities
    val nonMaterialEntities = world.drawableNonMaterialEntities

    materialEntities.forEach(::renderEntity)
    nonMaterialEntities.forEach(::renderEntity)
  }

  fun renderEntity(entity: Entity) {
    val box2d: Box2DBodyComponent = entity.box2d

    @Suppress("GDXKotlinFlushInsideLoop")
    val centerPos: Vector2 = if (entity.followedByCamera) {
      // We must render the entity we're following at the same position as the last calculated position, otherwise we'll get a weird jitter effect
      // Also to make camera is correct we must update the projection matrix again
      batch.projectionMatrix = worldRender.camera.combined
      FollowEntitySystem.processedPosition
    } else {
      entity.position(posVector)
    }

    val texture = entity.currentTexture()

    val activeScreenX: Float
    val activeScreenY: Float
    if (entity.materialComponentOrNull != null) {
      // Render blocks from their corner, not their center
      val position = box2d.bodyOrNull?.position ?: return // body disposed, do not render the entity
      activeScreenX = (position.x - box2d.halfBox2dWidth).worldToScreen()
      activeScreenY = (position.y - box2d.halfBox2dHeight).worldToScreen()
    } else {
      activeScreenX = (centerPos.x - box2d.halfBox2dWidth).worldToScreen()
      activeScreenY = (centerPos.y - box2d.halfBox2dHeight).worldToScreen()
    }

    setupEntityLight(centerPos)

    // Draw with a tint if there is one
    entity.tintedComponentOrNull?.also {
      batch.color = tmpColor.set(batch.color).mul(it.tint)
    }

    if (renderEntityPosDifference) {
      box2d.bodyOrNull?.let {
        batch.color = ASHLEY_COLOR
        val position = it.position
        val ashleyScreenX = (position.x - box2d.halfBox2dWidth).worldToScreen()
        val ashleyScreenY = (position.y - box2d.halfBox2dHeight).worldToScreen()
        drawBox2d(box2d, texture, ashleyScreenX, ashleyScreenY)
      }

      batch.color = BOX2D_COLOR
      val screenX = (centerPos.x - box2d.halfBox2dWidth).worldToScreen()
      val screenY = (centerPos.y - box2d.halfBox2dHeight).worldToScreen()
      drawBox2d(box2d, texture, screenX, screenY)

      entity.lastServerPositionComponentOrNull?.let { serverPos ->
        batch.color = SERVER_COLOR
        val screenX = (serverPos.worldX - box2d.halfBox2dWidth).worldToScreen()
        val screenY = (serverPos.worldY - box2d.halfBox2dHeight).worldToScreen()
        drawBox2d(box2d, texture, screenX, screenY)
      }

      batch.color = Color.WHITE
    } else {
      drawBox2d(box2d, texture, activeScreenX, activeScreenY)
    }
    drawHolding(entity, activeScreenX, activeScreenY)
    drawName(entity, box2d, activeScreenX, activeScreenY)
    debugEntityLight()
  }

  companion object {
    var globalAnimationTimer = 0f
    val ASHLEY_COLOR = Color(1f, 0f, 0f, 0.33f)
    val BOX2D_COLOR = Color(0f, 0f, 1f, 0.33f)
    val SERVER_COLOR = Color(0f, 1f, 0f, 0.33f)

    fun calcLightSubCell(coord: Float): Int = ((coord - coord.worldToBlock()) * LIGHT_RESOLUTION).toInt()
  }
}
