package no.elg.infiniteBootleg.core.world

import com.badlogic.ashley.core.Entity
import com.badlogic.gdx.graphics.Color
import io.github.oshai.kotlinlogging.KotlinLogging
import it.unimi.dsi.fastutil.longs.LongIterators
import no.elg.infiniteBootleg.core.items.ItemType
import no.elg.infiniteBootleg.core.items.MaterialItem
import no.elg.infiniteBootleg.core.main.Main
import no.elg.infiniteBootleg.core.util.LocalCoord
import no.elg.infiniteBootleg.core.util.WorldCompactLoc
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.component1
import no.elg.infiniteBootleg.core.util.component2
import no.elg.infiniteBootleg.core.util.safeWith
import no.elg.infiniteBootleg.core.util.sealedSubclassObjectInstances
import no.elg.infiniteBootleg.core.util.stringifyCompactLoc
import no.elg.infiniteBootleg.core.util.stringifyCompactLocWithChunk
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.blocks.BlockImpl
import no.elg.infiniteBootleg.core.world.blocks.BlockShape
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.ecs.api.ProtoConverter
import no.elg.infiniteBootleg.core.world.ecs.components.ExplosiveComponent
import no.elg.infiniteBootleg.core.world.ecs.components.required.EntityTypeComponent.Companion.entityTypeComponent
import no.elg.infiniteBootleg.core.world.ecs.creation.DOOR_HEIGHT
import no.elg.infiniteBootleg.core.world.ecs.creation.DOOR_WIDTH
import no.elg.infiniteBootleg.core.world.ecs.creation.createBlockEntity
import no.elg.infiniteBootleg.core.world.ecs.creation.createContainerEntity
import no.elg.infiniteBootleg.core.world.ecs.creation.createDoorBlockEntity
import no.elg.infiniteBootleg.core.world.ecs.creation.createGravityAffectedBlockEntity
import no.elg.infiniteBootleg.core.world.ecs.creation.createLeafEntity
import no.elg.infiniteBootleg.core.world.ecs.creation.createPhosphorusSpellBlockEntity
import no.elg.infiniteBootleg.core.world.ecs.explosiveBlockFamily
import no.elg.infiniteBootleg.core.world.ecs.load
import no.elg.infiniteBootleg.core.world.world.World
import no.elg.infiniteBootleg.protobuf.ProtoWorld
import no.elg.infiniteBootleg.protobuf.material
import java.util.concurrent.CompletableFuture
import kotlin.math.ceil
import it.unimi.dsi.fastutil.longs.LongIterator as FastUtilLongIterator

private val logger = KotlinLogging.logger {}

@Suppress("unused")
sealed interface Material : ContainerElement {
  /**
   * How hard it is to break this material
   */
  val hardness: Float

  /**
   * @return If the texture of the material has any transparency
   */
  val hasTransparentTexture: Boolean get() = false

  /**
   * @return If this material can be collided with
   */
  val isCollidable: Boolean get() = true

  /**
   * @return If this material blocks light
   */
  val blocksLight: Boolean get() = true

  /**
   * How much this material attenuates light passing through it.
   * 0.0 = fully transparent to light, 1.0 = fully opaque
   */
  val lightOpacity: Float get() = if (blocksLight) 0.25f else 0.0f

  /**
   * @return What color this material emits. If null, the material does not emit light
   */
  val lightColor: Color? get() = null

  /**
   * Relative brightness (in `0f..1f`) of this material, only applicable when [emitsLight].
   * Half the value lets the light travel half as far.
   */
  val lightRelativeBrightness: Float get() = 1f

  /**
   * @return If this material has no texture
   */
  val invisibleBlock: Boolean get() = false

  /**
   * Whether this material can be placed as a [BlockShape.STAIR_*][BlockShape] (smooth slope) variant.
   *
   * Defaults to true for any normally collidable, visible material; materials that aren't drawn
   * as a square block (Air, Door, non-collidable Torches/Container/PhosphorusSpell) opt out.
   */
  val canFormStair: Boolean get() = isCollidable && !invisibleBlock

  override val canBeHandled: Boolean get() = true

  override val isAlwaysPresent: Boolean get() = false

  /**
   * Remember to set [canBeCreated] accordingly if you set this!
   *
   * @return The entity to attach to this block
   */
  val createNew: ((world: World, worldX: WorldCoord, worldY: WorldCoord, material: Material) -> CompletableFuture<Entity>)? get() = null

  /**
   * Whether a new block can be loaded or created of this material at a given location.
   * Useful to check bounds or other conditions.
   *
   * Must be called before loading or creating a block.
   */
  val canBeCreated: ((world: World, worldX: WorldCoord, worldY: WorldCoord) -> Boolean) get() = CAN_ALWAYS_BE_CREATED

  val category: MaterialCategory?

  override val stateless: Boolean get() = true

  override val itemType: ItemType get() = ItemType.BLOCK
  override fun toItem(maxStock: UInt, stock: UInt): MaterialItem = MaterialItem(this, maxStock, stock)
//  val textureName: String? get() = if (canBeHandled) if (customTextureName != null) customTextureName else this::class.simpleName. else null

  sealed interface TexturedMaterial :
    Material,
    TexturedContainerElement

  object Air : Material {
    override val hardness get() = 0.0f
    override val hasTransparentTexture get() = true
    override val isCollidable get() = false
    override val blocksLight get() = false
    override val invisibleBlock get() = true
    override val canBeHandled get() = false
    override val category: MaterialCategory? get() = null
  }

  object Stone : TexturedMaterial {
    override val hardness get() = 1.5f
    override val textureName: String get() = "stone"
    override val category: MaterialCategory get() = PLAIN_ROCK
  }

  object Brick : TexturedMaterial {
    override val hardness get() = 2.0f
    override val textureName: String get() = "brick"
    override val category: MaterialCategory get() = PLAIN_ROCK
  }

  object Dirt : TexturedMaterial {
    override val hardness get() = 1.0f
    override val textureName: String get() = "dirt"
    override val category: MaterialCategory get() = SOIL
  }

  object Grass : TexturedMaterial {
    override val hardness get() = 0.8f
    override val lightOpacity: Float get() = 0.15f
    override val textureName: String get() = "grass"
    override val category: MaterialCategory get() = SOIL
  }

  object Tnt : TexturedMaterial {
    override val hardness get() = 0.5f
    override val textureName: String get() = "tnt"
    override val category: MaterialCategory get() = CRAFTED
    override val createNew = { world: World, worldX: WorldCoord, worldY: WorldCoord, material: Material ->
      world.engine.createBlockEntity(world, worldX, worldY, material, arrayOf(explosiveBlockFamily to "explosiveBlockFamily")) {
        safeWith { ExplosiveComponent() }
      }
    }
  }

  object Sand : TexturedMaterial {
    override val hardness get() = 0.75f
    override val textureName: String get() = "sand"
    override val hasTransparentTexture: Boolean get() = false
    override val category: MaterialCategory get() = SOIL
    override val createNew = { world: World, worldX: WorldCoord, worldY: WorldCoord, material: Material ->
      world.engine.createGravityAffectedBlockEntity(world, worldX, worldY, material)
    }
  }

  object Torch : TexturedMaterial {
    override val hardness get() = 0.1f
    override val textureName: String get() = "torch"
    override val hasTransparentTexture get() = true
    override val isCollidable get() = false
    override val blocksLight get() = false
    override val lightColor: Color = Color.valueOf("#FFE4CE") // 5000k ish
    override val category: MaterialCategory get() = CRAFTED
    override val lightRelativeBrightness: Float get() = 0.9f
    override val createNew = { world: World, worldX: WorldCoord, worldY: WorldCoord, material: Material ->
      world.engine.createGravityAffectedBlockEntity(world, worldX, worldY, material)
    }
  }

  object DimTorch : TexturedMaterial {
    override val hardness get() = 0.2f
    override val textureName: String get() = "torch"
    override val hasTransparentTexture get() = true
    override val isCollidable get() = false
    override val blocksLight get() = false
    override val lightColor: Color = Color.valueOf("#FFCED0") // bit more red than normal torch
    override val category: MaterialCategory get() = CRAFTED
    override val lightRelativeBrightness: Float get() = 0.5f
    override val createNew = { world: World, worldX: WorldCoord, worldY: WorldCoord, material: Material ->
      world.engine.createGravityAffectedBlockEntity(world, worldX, worldY, material)
    }
  }

  object TorchStillRed : TexturedMaterial {
    override val hardness get() = 0.1f
    override val textureName: String get() = "torch"
    override val hasTransparentTexture get() = true
    override val isCollidable get() = false
    override val blocksLight get() = false
    override val lightColor: Color get() = Color.RED
    override val category: MaterialCategory get() = CRAFTED
  }

  object TorchStillGreen : TexturedMaterial {
    override val hardness get() = 0.1f
    override val textureName: String get() = "torch"
    override val hasTransparentTexture get() = true
    override val isCollidable get() = false
    override val blocksLight get() = false
    override val lightColor: Color get() = Color.GREEN
    override val category: MaterialCategory get() = CRAFTED
  }

  object TorchStillBlue : TexturedMaterial {
    override val hardness get() = 0.1f
    override val textureName: String get() = "torch"
    override val hasTransparentTexture get() = true
    override val isCollidable get() = false
    override val blocksLight get() = false
    override val lightColor: Color get() = Color.BLUE
    override val category: MaterialCategory get() = CRAFTED
  }

  object PhosphorusSpell : TexturedMaterial {
    override val hardness get() = Float.MAX_VALUE
    override val textureName: String get() = "spell"
    override val hasTransparentTexture get() = true
    override val isCollidable get() = false
    override val blocksLight get() = false
    override val lightColor: Color get() = Color.YELLOW
    override val category: MaterialCategory get() = MAGIC
    override val lightRelativeBrightness: Float get() = 1f
    override val canBeHandled: Boolean get() = false
    override val createNew = { world: World, worldX: WorldCoord, worldY: WorldCoord, material: Material ->
      world.engine.createPhosphorusSpellBlockEntity(world, worldX, worldY, material)
    }
  }

  object Glass : TexturedMaterial {
    override val hardness get() = 0.1f
    override val textureName: String get() = "glass"
    override val hasTransparentTexture get() = true
    override val blocksLight get() = false
    override val category: MaterialCategory get() = CRAFTED
  }

  object Door : TexturedMaterial {
    override val hardness get() = 1.0f
    override val textureName: String get() = "door"
    override val hasTransparentTexture get() = true
    override val isCollidable get() = false
    override val blocksLight get() = false
    override val invisibleBlock get() = true
    override val category: MaterialCategory get() = CRAFTED
    override val createNew = { world: World, worldX: WorldCoord, worldY: WorldCoord, material: Material ->
      world.engine.createDoorBlockEntity(world, worldX, worldY, material)
    }
    override val canBeCreated = { world: World, worldX: WorldCoord, worldY: WorldCoord ->
      val blocks =
        world.getBlocksAABB(
          worldX.toFloat(),
          worldY.toFloat(),
          ceil(DOOR_WIDTH) - 1f,
          ceil(DOOR_HEIGHT) - 1f,
          raw = true,
          loadChunk = false,
          includeAir = false,
          cancel = { blocks -> blocks != null }
        )
      blocks.size == 0
    }
  }

  object BirchTrunk : TexturedMaterial {
    override val hardness get() = 1.25f
    override val textureName: String get() = "birch_trunk"
    override val hasTransparentTexture get() = true
    override val isCollidable get() = false
    override val blocksLight get() = false
    override val category: MaterialCategory get() = ORGANIC
  }

  object BirchLeaves : TexturedMaterial {
    override val hardness get() = 0.5f
    override val textureName: String get() = "birch_leaves"
    override val hasTransparentTexture get() = true
    override val isCollidable get() = false
    override val blocksLight get() = false
    override val lightOpacity get() = 0.1f
    override val category: MaterialCategory get() = ORGANIC
    override val createNew = { world: World, worldX: WorldCoord, worldY: WorldCoord, material: Material ->
      world.engine.createLeafEntity(world, worldX, worldY, material)
    }
  }

  object Sandstone : TexturedMaterial {
    override val hardness get() = 1.0f
    override val textureName: String get() = "sandstone"
    override val category: MaterialCategory get() = PLAIN_ROCK
  }

  object Container : TexturedMaterial {
    override val hardness get() = 1.0f
    override val textureName: String get() = "container"
    override val category: MaterialCategory get() = CRAFTED
    override val isCollidable get() = false
    override val createNew = { world: World, worldX: WorldCoord, worldY: WorldCoord, material: Material ->
      world.engine.createContainerEntity(world, worldX, worldY, material)
    }
  }

  object CoalOre : TexturedMaterial {
    override val hardness get() = 1.25f
    override val textureName: String get() = "coal_ore"
    override val category: MaterialCategory get() = ORE
  }

  object CopperOre : TexturedMaterial {
    override val hardness get() = 2.0f
    override val textureName: String get() = "copper_ore"
    override val category: MaterialCategory get() = ORE
  }

  object IronOre : TexturedMaterial {
    override val hardness get() = 3.0f
    override val textureName: String get() = "iron_ore"
    override val category: MaterialCategory get() = ORE
  }

  object GoldOre : TexturedMaterial {
    override val hardness get() = 1.0f
    override val textureName: String get() = "gold_ore"
    override val category: MaterialCategory get() = ORE
  }

  /**
   * @param world World this block this exists in
   * @param chunk
   * @param localX Relative x in the chunk
   * @param localY Relative y in the chunk
   * @param tryRevalidateChunk If the chunk is disposed, should it be fetched from the world?
   * @param onBlockEntityAddedCallback If an entity is added to the block this block will execute
   * @return A block of this type
   */
  fun createBlock(
    world: World,
    chunk: Chunk,
    localX: LocalCoord,
    localY: LocalCoord,
    protoEntity: ProtoWorld.Entity? = null,
    tryRevalidateChunk: Boolean = true,
    onBlockEntityAddedCallback: ((Block, Entity) -> Unit)? = null,
    shape: BlockShape = BlockShape.FULL
  ): Block? {
    val validChunk = if (chunk.isDisposed && tryRevalidateChunk) world.getChunk(chunk.compactLocation) else chunk
    requireNotNull(validChunk) { "No valid chunk found" }
    require(validChunk.isNotDisposed) { "Chunk has been disposed" }
    val worldX: WorldCoord = validChunk.worldX + localX
    val worldY: WorldCoord = validChunk.worldY + localY
    val effectiveShape = if (shape.isStair && !canFormStair) {
      logger.warn { "Tried to use shape $shape on material $this, which cannot form stairs" }
      BlockShape.FULL
    } else {
      shape
    }
    if (canBeCreated(world, worldX, worldY)) {
      return BlockImpl(validChunk, localX, localY, this, shape = effectiveShape).also { block ->
        if (Main.isAuthoritative) {
          // Blocks client side should not have any entity in them
          val futureEntity = protoEntity?.let { world.load(it, validChunk) } ?: createNew?.invoke(world, worldX, worldY, this)
          futureEntity?.thenApply { entity: Entity ->

            if (block.isDisposed || validChunk.isDisposed) {
              world.removeEntity(entity)
              // This will fire when generating features in the world (i.e., trees next to other trees)
              logger.debug {
                "Block@${stringifyCompactLocWithChunk(block)} was disposed before entity (type ${entity.entityTypeComponent.hudDebug()}) was fully created. " +
                  "Is the chunk disposed? ${validChunk.isDisposed}, block disposed? ${block.isDisposed}"
              }
            } else {
              block.entity = entity
              onBlockEntityAddedCallback?.invoke(block, entity)
            }
          }
        }
      }
    } else {
      logger.warn { "Tried to create block of material $this at ${stringifyCompactLoc(worldX, worldY)} where it is not allowed" }
      return null
    }
  }

  /**
   * Create blocks of this material at the given locations
   *
   * @return number of blocks that were not created
   */
  fun createBlocks(world: World, locs: LongArray, prioritize: Boolean = true, allowOverwriteNonAir: Boolean = false): UInt =
    createBlocks(world, LongIterators.wrap(locs), prioritize, allowOverwriteNonAir)

  /**
   * Create blocks of this material at the given locations
   *
   * @return number of blocks that were not created
   */
  fun createBlocks(world: World, locs: Iterable<WorldCompactLoc>, prioritize: Boolean = true, allowOverwriteNonAir: Boolean = false): UInt =
    createBlocks(world, LongIterators.asLongIterator(locs.iterator()), prioritize, allowOverwriteNonAir)

  /**
   * Create blocks of this material at the given locations
   *
   * @return number of blocks that were not created
   */
  fun createBlocks(world: World, locs: FastUtilLongIterator, prioritize: Boolean = true, allowOverwriteNonAir: Boolean = false): UInt {
    val chunks = mutableSetOf<Chunk>()
    var notCreated = 0
    for ((worldX, worldY) in locs) {
      if (allowOverwriteNonAir || world.isAirBlock(worldX, worldY)) {
        val block = world.setBlock(worldX, worldY, this, false, prioritize)
        chunks += block?.chunk ?: let {
          notCreated++
          continue
        }
      }
    }
    for (chunk in chunks) {
      chunk.dirty(prioritize)
    }
    return notCreated.toUInt()
  }

  companion object : ProtoConverter<Material, ProtoWorld.Material> {

    /**
     * Mark a block as always able to be created.
     */
    private val CAN_ALWAYS_BE_CREATED: ((World, WorldCoord, WorldCoord) -> Boolean) = { _, _, _ -> true }

    val materials: List<Material> by lazy { sealedSubclassObjectInstances<Material>() }

    /**
     * All materials that can be interacted in a normal fashion by the player
     */
    val normalMaterials: List<Material> = materials.filter(ContainerElement::canBeHandled)

    private val nameToMaterial: Map<String, Material> = materials.associateBy { it.javaClass.simpleName.lowercase() } + mapOf("" to Air)

    private val materialToName: Map<Material, String> = materials.associateWith { it.javaClass.simpleName.lowercase() }

    /**
     * @return If this material emits light
     */
    val Material.emitsLight: Boolean get() = lightColor != null

    fun nameOf(material: Material): String = materialToName[material] ?: error("Failed to find name for material $material")

    fun valueOfOrNull(name: String): Material? = nameToMaterial[name.lowercase()]

    fun valueOf(name: String): Material = valueOfOrNull(name) ?: error("Unknown material with name '$name'")

    override fun Material.asProto(): ProtoWorld.Material =
      material {
        name = if (this@asProto === Air) "" else nameOf(this@asProto)
      }

    override fun ProtoWorld.Material.fromProto(): Material = valueOf(this@fromProto.name)
    fun ProtoWorld.Material.fromProtoOrNull(): Material? = valueOfOrNull(this@fromProtoOrNull.name)
  }
}
