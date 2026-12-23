package no.elg.infiniteBootleg.core.world.chunks

import com.badlogic.ashley.core.Entity
import com.badlogic.gdx.box2d.structs.b2BodyId
import io.github.oshai.kotlinlogging.KotlinLogging
import it.unimi.dsi.fastutil.objects.ObjectArrayList
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.events.BlockChangedEvent
import no.elg.infiniteBootleg.core.events.api.EventManager
import no.elg.infiniteBootleg.core.events.chunks.ChunkUnloadedEvent
import no.elg.infiniteBootleg.core.exceptions.checkChunkCorrupt
import no.elg.infiniteBootleg.core.main.Main
import no.elg.infiniteBootleg.core.net.clientBoundBlockUpdate
import no.elg.infiniteBootleg.core.net.serverBoundBlockUpdate
import no.elg.infiniteBootleg.core.util.ChunkCompactLoc
import no.elg.infiniteBootleg.core.util.ChunkCoord
import no.elg.infiniteBootleg.core.util.LocalCoord
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.chunkOffset
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.util.compactInt
import no.elg.infiniteBootleg.core.util.isAir
import no.elg.infiniteBootleg.core.util.isInsideChunk
import no.elg.infiniteBootleg.core.util.launchOnAsyncSuspendable
import no.elg.infiniteBootleg.core.util.singleLinePrinter
import no.elg.infiniteBootleg.core.util.stringifyChunkToWorld
import no.elg.infiniteBootleg.core.util.stringifyCompactLoc
import no.elg.infiniteBootleg.core.world.Material
import no.elg.infiniteBootleg.core.world.Material.Companion.emitsLight
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.materialOrAir
import no.elg.infiniteBootleg.core.world.box2d.ChunkBody
import no.elg.infiniteBootleg.core.world.ecs.load
import no.elg.infiniteBootleg.core.world.ecs.save
import no.elg.infiniteBootleg.core.world.light.LightSource
import no.elg.infiniteBootleg.core.world.light.LightSource.Companion.NO_LIGHT_SOURCES
import no.elg.infiniteBootleg.core.world.world.World
import no.elg.infiniteBootleg.protobuf.ProtoWorld
import no.elg.infiniteBootleg.protobuf.chunk
import no.elg.infiniteBootleg.protobuf.vector2i
import org.jetbrains.annotations.Contract
import java.util.concurrent.CompletableFuture

private val logger = KotlinLogging.logger {}

open class ChunkImpl(final override val world: World, final override val chunkX: ChunkCoord, final override val chunkY: ChunkCoord) : Chunk {

  val blocks: Array<Array<Block?>> = Array(Chunk.CHUNK_SIZE) { arrayOfNulls(Chunk.CHUNK_SIZE) }

  override val chunkBody: ChunkBody = ChunkBody(this)

  /**
   * if allair needs to be updated
   */
  @Volatile
  final override var isDirty = true
    private set

  /**
   * If the chunk has been modified since loaded
   */
  protected var modified: Boolean = false

  override var allowedToUnload: Boolean = true
    set(value) {
      // already unloaded, then it must have been allowed to be unloaded
      field = isDisposed || value
    }

  /**
   * If the chunk is still being initialized, meaning not all blocks are in [blocks]
   */
  protected var initializing: Boolean = true
  protected val initialized: Boolean get() = !initializing

  override var isAllAir: Boolean = false
    get() {
      updateIfDirty()
      return field
    }

  private var disposed: Boolean = false

  @Volatile
  final override var lightSources: Array<LightSource> = NO_LIGHT_SOURCES
    private set

  override fun updateIfDirty() {
    if (isInvalid || !isDirty) {
      return
    }
    synchronized(blocks) {
      if (!isDirty || initializing) {
        return
      }
      isDirty = false
      checkForNonAir()
    }
  }

  private fun checkForNonAir() {
    synchronized(blocks) {
      // test if all the blocks in this chunk has the material air
      var allAir = true
      outer@ for (localX in 0 until Chunk.CHUNK_SIZE) {
        for (localY in 0 until Chunk.CHUNK_SIZE) {
          val b = blocks[localX][localY]
          if (b != null && b.material !== Material.Air) {
            allAir = false
            break@outer
          }
        }
      }
      this.isAllAir = allAir
    }
  }

  @Contract("_, _, !null, _, _ -> !null; _, _, null, _, _ -> null")
  override fun setBlock(
    localX: LocalCoord,
    localY: LocalCoord,
    material: Material?,
    sendUpdatePacket: Boolean,
    onBlockEntityAddedCallback: ((Block, Entity) -> Unit)?
  ): Block? {
    val block = material?.createBlock(world, this, localX, localY, onBlockEntityAddedCallback = onBlockEntityAddedCallback) ?: return null
    return setBlock(localX = localX, localY = localY, block = block, sendUpdatePacket = sendUpdatePacket)
  }

  override fun removeBlock(localX: LocalCoord, localY: LocalCoord, sendUpdatePacket: Boolean) {
    setBlock(localX = localX, localY = localY, block = null, sendUpdatePacket = sendUpdatePacket)
  }

  override fun setBlock(localX: LocalCoord, localY: LocalCoord, block: Block?, sendUpdatePacket: Boolean): Block? {
    if (isDisposed || world.hasDisposeBegun) {
      Settings.handleChangingBlockInDeposedChunk.handle {
        "Changed block in chunk ${stringifyChunkToWorld(this, localX, localY)}, chunk disposed? $isDisposed, world hasDisposeBegun? ${world.hasDisposeBegun}. block: $block"
      }
      return null
    }
    if (block != null) {
      require(block.localX == localX) { "The local coordinate of the block does not match the given localX. Block localX: ${block.localX} != localX $localX" }
      require(block.localY == localY) { "The local coordinate of the block does not match the given localY. Block localY: ${block.localY} != localY $localY" }
      require(block.chunk === this) { "The chunk of the block is not this chunk. block chunk: ${block.chunk}, this: $this" }
    }
    // Should we notify the rest of the system about this change
    val isRealChange: Boolean
    val currBlock = synchronized(blocks) {
      val currBlock = getRawBlock(localX, localY)
      if (currBlock == block) {
        block?.dispose()
        return currBlock
      }
      isRealChange = !areBothAirish(currBlock, block)
      if (!isRealChange && currBlock != null && (block == null || block::class == currBlock::class)) {
        // Ok to return here, an air block exists here and the new block is also air (or null)
        block?.dispose()
        return currBlock
      }
      blocks[localX][localY] = block
      if (initialized && (currBlock.materialOrAir().emitsLight || block.materialOrAir().emitsLight)) {
        rebuildLightSources()
      }
      currBlock
    }
    if (isRealChange) {
      // Note chunkBody must be called after the body is inserted into the chunk
      chunkBody.replaceBlock(currBlock, block)

      if (initialized) {
        modified = true
        checkForNonAir()
        isDirty = true
        launchOnAsyncSuspendable { chunkColumn.updateTopBlock(localX, chunkY.chunkToWorld(localY)) }

        // Only dispatch events when there is a real change and the chunk is initialized
        EventManager.dispatchEventAsync(BlockChangedEvent(currBlock, block))

        if (sendUpdatePacket && Main.isMultiplayer) {
          val worldX = chunkX.chunkToWorld(localX)
          val worldY = chunkY.chunkToWorld(localY)
          Main.inst().packetSender.sendDuplexPacketInView(
            ifIsServer = { clientBoundBlockUpdate(worldX, worldY, block) to compactLocation },
            ifIsClient = { serverBoundBlockUpdate(worldX, worldY, block) }
          )
        }
      }
    }
    currBlock?.dispose()
    return block
  }

  override fun getRawBlock(localX: LocalCoord, localY: LocalCoord): Block? = blocks[localX][localY]

  override val isDisposed: Boolean get() = disposed

  override val isNotDisposed: Boolean
    get() = !disposed
  override val isValid: Boolean
    get() = !disposed && initialized
  override val isInvalid: Boolean
    get() = disposed || initializing

  override val chunkColumn: ChunkColumn
    get() = world.getChunkColumn(chunkX)

  @get:Contract(pure = true)
  override val compactLocation: ChunkCompactLoc = compactInt(chunkX, chunkY)

  override val worldX: WorldCoord
    get() = chunkX.chunkToWorld()

  override val worldY: WorldCoord
    get() = chunkY.chunkToWorld()

  override fun shouldSave(): Boolean = modified

  override fun iterator(): Iterator<Block?> {
    return object : MutableIterator<Block?> {
      var x = 0
      var y = 0
      override fun hasNext(): Boolean = y < Chunk.CHUNK_SIZE - 1 || x < Chunk.CHUNK_SIZE

      override fun next(): Block? {
        if (x == Chunk.CHUNK_SIZE) {
          x = 0
          y++
        }
        if (y >= Chunk.CHUNK_SIZE) {
          throw NoSuchElementException()
        }
        return getRawBlock(x++, y)
      }

      override fun remove() {
        removeBlock(x, y)
      }
    }
  }

  override fun getBlock(localX: LocalCoord, localY: LocalCoord): Block {
    if (!isValid) {
      logger.warn { "Fetched block from invalid chunk ${stringifyChunkToWorld(this, localX, localY)}" }
    }
    require(
      isInsideChunk(
        localX,
        localY
      )
    ) { "Given arguments are not inside this chunk, localX=$localX localY=$localY" }
    return getRawBlock(localX, localY) ?: setBlock(localX, localY, Material.Air, sendUpdatePacket = false) ?: error("Failed to create air block!")
  }

  override fun getBlock(worldX: WorldCoord, worldY: WorldCoord, loadChunk: Boolean): Block? {
    if (compactLocation == compactInt(worldX, worldY)) {
      return getBlock(worldX.chunkOffset(), worldY.chunkOffset())
    }
    return world.getBlock(worldX, worldY, loadChunk)
  }

  @Synchronized
  override fun dispose() {
    if (isDisposed) {
      return
    }
    EventManager.dispatchEvent(ChunkUnloadedEvent(this))
    disposed = true
    chunkBody.dispose()
    for (blockArr in blocks) {
      for (block in blockArr) {
        block?.dispose()
      }
    }
  }

  /**
   * Internal loading of blocks have been completed, finish setting up the internal state but before
   * the chunks have been added to the world
   */
  @Synchronized
  fun finishLoading() {
    if (initialized) {
      return
    }
    initializing = false
    // Rebuild after marking the chunk as initialized, so a block set while loading is either seen here or updates the light sources itself
    synchronized(blocks) {
      rebuildLightSources()
    }
    isDirty = true
    chunkBody.update()
    world.chunkListeners.registerListenersIfNeeded()
  }

  /**
   * Replace [lightSources] with a new snapshot of all light emitting blocks in this chunk. Must be called while holding the [blocks] lock
   */
  private fun rebuildLightSources() {
    var sources: ObjectArrayList<LightSource>? = null
    for (localX in 0 until Chunk.CHUNK_SIZE) {
      for (localY in 0 until Chunk.CHUNK_SIZE) {
        val material = blocks[localX][localY]?.material ?: continue
        if (material.emitsLight) {
          val actualSources = sources ?: ObjectArrayList<LightSource>(1).also { sources = it }
          actualSources += LightSource(chunkX.chunkToWorld(localX), chunkY.chunkToWorld(localY), material)
        }
      }
    }
    lightSources = sources?.toTypedArray() ?: NO_LIGHT_SOURCES
  }

  override fun queryEachEntities(callback: ((b2BodyId, Entity) -> Unit)) {
    world.worldBody.queryEntities(
      chunkX.chunkToWorld(),
      chunkY.chunkToWorld(),
      chunkX.chunkToWorld(Chunk.CHUNK_SIZE),
      chunkY.chunkToWorld(Chunk.CHUNK_SIZE),
      EMPTY_AABB_QUERY_AFTER_ALL_CALLBACK,
      callback
    )
  }

  override fun queryAllEntities(afterAllCallback: (Set<Entity>) -> Unit) {
    world.worldBody.queryEntities(
      chunkX.chunkToWorld(),
      chunkY.chunkToWorld(),
      chunkX.chunkToWorld(Chunk.CHUNK_SIZE),
      chunkY.chunkToWorld(Chunk.CHUNK_SIZE),
      afterAllCallback,
      EMPTY_AABB_QUERY_FOR_EACH_CALLBACK
    )
  }

  override fun toProto(): CompletableFuture<ProtoWorld.Chunk> {
    val future = CompletableFuture<ProtoWorld.Chunk>()
    val protoChunkWithoutEntities = saveBlocksOnly()
    queryAllEntities { entities ->
      val protoWorldEntities = entities.mapNotNull { entity ->
        if (entity in world.playersEntities) {
          // do not save players
          null
        } else {
          entity.save(toAuthoritative = true)
        }
      }
      val protoChunk = protoChunkWithoutEntities.toBuilder().addAllEntities(protoWorldEntities).build()
      if (Settings.debug && Settings.logPersistence) {
        logger.debug { singleLinePrinter.printToString(protoChunk) }
      }
      future.complete(protoChunk)
    }
    return future
  }

  override fun saveBlocksOnly() =
    chunk {
      position = vector2i {
        x = chunkX
        y = chunkY
      }
      if (!isAllAir) {
        // If we're all air, we save no blocks
        blocks += this@ChunkImpl.map { it?.save() ?: AIR_BLOCK_PROTO }
      }
    }

  override fun fromProto(protoChunk: ProtoWorld.Chunk): Boolean {
    check(initializing) { "Cannot load from proto chunk after chunk has been initialized" }
    if (Settings.debug && Settings.logPersistence) {
      logger.debug { singleLinePrinter.printToString(protoChunk) }
    }
    val chunkPosition = protoChunk.position
    checkChunkCorrupt(protoChunk, chunkPosition.x == chunkX && chunkPosition.y == chunkY) {
      "Invalid chunk coordinates given. Expected ${stringifyCompactLoc(chunkX, chunkY)} but got ${
        stringifyCompactLoc(
          chunkPosition
        )
      }"
    }
    // Load blocks, no blocks means all air
    if (protoChunk.blocksCount > 0) {
      checkChunkCorrupt(protoChunk, protoChunk.blocksCount == Chunk.CHUNK_SIZE * Chunk.CHUNK_SIZE) {
        "Invalid number of blocks. Expected ${Chunk.CHUNK_SIZE * Chunk.CHUNK_SIZE}, but got ${protoChunk.blocksCount}"
      }
      var index = 0
      val protoBlocks: List<ProtoWorld.Block> = protoChunk.blocksList
      synchronized(blocks) {
        for (localY in 0 until Chunk.CHUNK_SIZE) {
          for (localX in 0 until Chunk.CHUNK_SIZE) {
            checkChunkCorrupt(protoChunk, blocks[localX][localY] == null) {
              "Double assemble of ${stringifyCompactLoc(localX, localY)} in chunk ${stringifyCompactLoc(chunkPosition)}"
            }
            val protoBlock = protoBlocks[index++]
            blocks[localX][localY] = Block.fromProto(world, this, localX, localY, protoBlock)
          }
        }
      }
    }
    for (protoEntity in protoChunk.entitiesList) {
      world.load(protoEntity, this)
    }
    return true
  }

  override fun hashCode(): Int {
    var result = world.hashCode()
    result = 31 * result + chunkX
    result = 31 * result + chunkY
    return result
  }

  override fun equals(other: Any?): Boolean {
    if (this === other) {
      return true
    }
    if (other !is ChunkImpl) {
      return false
    }
    if (chunkX != other.chunkX) {
      return false
    }
    return if (chunkY != other.chunkY) {
      false
    } else {
      world == other.world
    }
  }

  override fun toString(): String = "Chunk{world=${world.name}, chunkX=$chunkX, chunkY=$chunkY, valid=$isValid}"

  override fun compareTo(other: Chunk): Int {
    val compare = chunkX.compareTo(other.chunkX)
    return if (compare != 0) compare else chunkY.compareTo(other.chunkY)
  }

  companion object {
    val AIR_BLOCK_PROTO: ProtoWorld.Block = Block.save(Material.Air).build()

    private val EMPTY_AABB_QUERY_AFTER_ALL_CALLBACK: (Set<Entity>) -> Unit = { }
    private val EMPTY_AABB_QUERY_FOR_EACH_CALLBACK: (b2BodyId, Entity) -> Unit = { _, _ -> }

    /**
     * @return true if both blocks are air or null. Marker blocks are not considered air
     */
    @Contract(pure = true)
    private fun areBothAirish(blockA: Block?, blockB: Block?): Boolean = blockA.isAir(markerIsAir = false) && blockB.isAir(markerIsAir = false)
  }
}
