package no.elg.infiniteBootleg.client.world.render.tile

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.GL30
import com.badlogic.gdx.utils.BufferUtils
import com.badlogic.gdx.utils.Disposable
import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import no.elg.infiniteBootleg.core.events.BlockChangedEvent
import no.elg.infiniteBootleg.core.events.api.EventManager
import no.elg.infiniteBootleg.core.events.api.RegisteredEventListener
import no.elg.infiniteBootleg.core.util.ChunkCoord
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.chunkOffset
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.util.compactInt
import no.elg.infiniteBootleg.core.util.decompactLocX
import no.elg.infiniteBootleg.core.util.decompactLocY
import no.elg.infiniteBootleg.core.util.getNoisePositive
import no.elg.infiniteBootleg.core.util.isMarkerBlock
import no.elg.infiniteBootleg.core.util.worldToChunk
import no.elg.infiniteBootleg.core.world.Material.Companion.emitsLight
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.materialOrAir
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.worldX
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.worldY
import no.elg.infiniteBootleg.core.world.blocks.BlockShape
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn.Companion.FeatureFlag.BLOCKS_LIGHT_FLAG
import no.elg.infiniteBootleg.core.world.generator.noise.FastNoiseLite
import no.elg.infiniteBootleg.core.world.light.BlockRect
import no.elg.infiniteBootleg.core.world.light.LightReach
import no.elg.infiniteBootleg.core.world.render.ChunksInViewSnapshot
import no.elg.infiniteBootleg.core.world.world.World
import java.nio.IntBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * One [BlockTexel] for every block in view, on the GPU and as a copy here. Only what changed is worked out again.
 *
 * Everything except the event listener must be called on the render thread
 */
class BlockRegion(private val world: World) : Disposable {

  private val imagesDelegate = lazy { BlockImages() }
  val images: BlockImages by imagesDelegate

  var view: ChunksInViewSnapshot? = null
    private set
  var area = BlockRect(0, 0, 0, 0)
    private set
  var textureHandle = 0
    private set

  private var texels: IntBuffer = BufferUtils.newIntBuffer(0)
  private var spareTexels: IntBuffer = texels

  /** The loaded chunk in each slot, row by row */
  private var slotChunks: Array<Chunk?> = emptyArray()

  /** The top light-blocking block of every column, and of one more column on each side as the skylight sources depend on the neighbours */
  private var topLights = IntArray(0)

  private var firstDirtyRow = Int.MAX_VALUE
  private var lastDirtyRow = -1

  private val dirtyAreas = ArrayList<BlockRect>()
  private val newLightChanges = ArrayList<BlockRect>()
  private var lightChanges: List<BlockRect> = emptyList()

  private val eventLock = Any()
  private var changedBlocks = LongOpenHashSet()
  private var changedLightBlocks = LongOpenHashSet()

  /**
   * Registered on the first [update], not when created: disposing the previous world clears every listener, and that can happen after this was created.
   * Kept as a field, the EventManager only holds weak references to its listeners
   */
  private var listener: RegisteredEventListener? = null

  private val rotationNoise = FastNoiseLite(world.seed.toInt()).also {
    it.setNoiseType(FastNoiseLite.NoiseType.OpenSimplex2)
    it.setFrequency(1.0)
  }

  private fun registerListener(): RegisteredEventListener =
    EventManager.registerListener { e: BlockChangedEvent ->
      val block = e.oldOrNewBlock ?: return@registerListener
      val position = compactInt(block.worldX, block.worldY)
      val oldMaterial = e.oldBlock.materialOrAir()
      val newMaterial = e.newBlock.materialOrAir()
      // Not found by comparing texels: the texel may already have been refreshed because of a neighbour when this event arrives.
      // The emitsLight tests must be true whenever ChunkImpl.setBlock rebuilds a chunk's light sources
      val lightChanged = oldMaterial.lightOpacity != newMaterial.lightOpacity || oldMaterial.emitsLight || newMaterial.emitsLight
      synchronized(eventLock) {
        changedBlocks.add(position)
        if (lightChanged) {
          changedLightBlocks.add(position)
        }
      }
    }

  /** Make the region describe [newView] and the world as it is now. Must be called outside of any batch */
  fun update(newView: ChunksInViewSnapshot) {
    if (listener == null) {
      listener = registerListener()
    }
    // Take the events before the world is read, so a change made meanwhile is seen by the next update
    val blocks: LongOpenHashSet
    val lightBlocks: LongOpenHashSet
    synchronized(eventLock) {
      blocks = changedBlocks
      lightBlocks = changedLightBlocks
      if (blocks.isNotEmpty()) {
        changedBlocks = LongOpenHashSet()
        changedLightBlocks = LongOpenHashSet()
      }
    }

    val moved = view != newView
    if (moved) {
      moveTo(newView)
    }
    refreshSlots(newView)
    refreshTopLights()

    for (dirtyArea in dirtyAreas) {
      refreshArea(dirtyArea.intersect(area))
    }
    dirtyAreas.clear()
    if (blocks.isNotEmpty()) {
      val changed = blocks.iterator()
      while (changed.hasNext()) {
        val position = changed.nextLong()
        refreshChangedBlock(position.decompactLocX(), position.decompactLocY())
      }
      val lightChanged = lightBlocks.iterator()
      while (lightChanged.hasNext()) {
        val position = lightChanged.nextLong()
        newLightChanges += LightReach.ofBlock(position.decompactLocX(), position.decompactLocY())
      }
    }

    if (moved || newLightChanges.isNotEmpty()) {
      lightChanges = LightReach.merge((lightChanges + newLightChanges).map { it.intersect(area) })
      newLightChanges.clear()
    }
    upload(moved)
  }

  /** @return The areas where the light may have changed since the last call. They do not overlap */
  fun takeLightChanges(): List<BlockRect> = lightChanges.also { lightChanges = emptyList() }

  /** @return If the block is open sky, which is always fully lit, or `null` when it is outside the region */
  fun isSky(worldX: WorldCoord, worldY: WorldCoord): Boolean? = if (area.contains(worldX, worldY)) texelAt(worldX, worldY).isSky else null

  internal fun texelAt(worldX: WorldCoord, worldY: WorldCoord): BlockTexel = BlockTexel(texels.get(texelIndex(worldX, worldY)))

  private fun texelIndex(worldX: WorldCoord, worldY: WorldCoord): Int = (worldY - area.minY) * area.width + (worldX - area.minX)

  private fun topLight(worldX: WorldCoord): WorldCoord = topLights[worldX - area.minX + 1]

  private fun loadedChunk(chunkX: ChunkCoord, chunkY: ChunkCoord): Chunk? = world.getChunk(chunkX, chunkY, false)?.takeIf(Chunk::isValid)

  private fun moveTo(newView: ChunksInViewSnapshot) {
    val oldView = view
    val oldArea = area
    val oldTexels = texels
    val oldTopLights = topLights
    val oldSlotChunks = slotChunks
    val newArea = BlockRect(
      newView.horizontalStart.chunkToWorld(),
      newView.verticalStart.chunkToWorld(),
      newView.horizontalEnd.chunkToWorld(),
      newView.verticalEnd.chunkToWorld()
    )
    val size = newArea.width * newArea.height
    val newTexels = if (spareTexels !== oldTexels && spareTexels.capacity() == size) spareTexels else BufferUtils.newIntBuffer(size)

    val kept = oldArea.intersect(newArea)
    if (!kept.isEmpty) {
      for (worldY in kept.minY until kept.maxY) {
        val from = (worldY - oldArea.minY) * oldArea.width + (kept.minX - oldArea.minX)
        val to = (worldY - newArea.minY) * newArea.width + (kept.minX - newArea.minX)
        newTexels.put(to, oldTexels, from, kept.width)
      }
    }

    slotChunks = Array(newView.size) { slot ->
      val chunkX = newView.horizontalStart + slot % newView.horizontalLength
      val chunkY = newView.verticalStart + slot / newView.horizontalLength
      if (oldView != null && oldView.isInView(chunkX, chunkY)) {
        oldSlotChunks[(chunkY - oldView.verticalStart) * oldView.horizontalLength + (chunkX - oldView.horizontalStart)]
      } else {
        loadedChunk(chunkX, chunkY)
      }
    }
    topLights = IntArray(newArea.width + 2) { index ->
      val worldX = newArea.minX - 1 + index
      val oldIndex = worldX - oldArea.minX + 1
      if (oldIndex in oldTopLights.indices) oldTopLights[oldIndex] else world.getTopBlockWorldY(worldX, BLOCKS_LIGHT_FLAG)
    }

    spareTexels = oldTexels
    texels = newTexels
    area = newArea
    view = newView

    for (exposed in newArea.minus(oldArea)) {
      // The blocks next to it had these as neighbours outside the region, where chunks loading or unloading is not noticed
      dirtyAreas += exposed.grow(1)
      newLightChanges += LightReach.ofArea(exposed)
    }
  }

  private fun refreshSlots(view: ChunksInViewSnapshot) {
    var slot = 0
    for (chunkY in view.verticalStart until view.verticalEnd) {
      for (chunkX in view.horizontalStart until view.horizontalEnd) {
        val chunk = loadedChunk(chunkX, chunkY)
        if (chunk !== slotChunks[slot]) {
          slotChunks[slot] = chunk
          val chunkArea = BlockRect(chunkX.chunkToWorld(), chunkY.chunkToWorld(), (chunkX + 1).chunkToWorld(), (chunkY + 1).chunkToWorld())
          dirtyAreas += chunkArea.grow(1)
          newLightChanges += LightReach.ofArea(chunkArea)
        }
        slot++
      }
    }
  }

  private fun refreshTopLights() {
    // Moves beyond these change nothing inside the region, and the top block of an empty column can be too far away to calculate with
    val lowest = area.minY - 2
    val highest = area.maxY + 2
    var column: ChunkColumn? = null
    for (index in topLights.indices) {
      val worldX = area.minX - 1 + index
      val chunkX = worldX.worldToChunk()
      val currentColumn = column?.takeIf { it.chunkX == chunkX } ?: world.getChunkColumn(chunkX).also { column = it }
      val newTop = currentColumn.topBlockHeight(worldX.chunkOffset(), BLOCKS_LIGHT_FLAG)
      val oldTop = topLights[index]
      if (newTop == oldTop) continue
      topLights[index] = newTop
      val minTop = min(oldTop, newTop).coerceIn(lowest, highest)
      val maxTop = max(oldTop, newTop).coerceIn(lowest, highest)
      if (minTop == maxTop) continue
      dirtyAreas += BlockRect(worldX, minTop, worldX + 1, maxTop + 1)
      newLightChanges += LightReach.ofTopBlock(worldX, minTop, maxTop)
    }
  }

  private fun refreshArea(dirtyArea: BlockRect) {
    for (worldY in dirtyArea.minY until dirtyArea.maxY) {
      for (worldX in dirtyArea.minX until dirtyArea.maxX) {
        refreshTexel(worldX, worldY)
      }
    }
  }

  private fun refreshChangedBlock(worldX: WorldCoord, worldY: WorldCoord) {
    refreshIfInside(worldX, worldY + 1)
    refreshIfInside(worldX + 1, worldY)
    refreshIfInside(worldX, worldY - 1)
    refreshIfInside(worldX - 1, worldY)
    refreshIfInside(worldX, worldY)
  }

  private fun refreshIfInside(worldX: WorldCoord, worldY: WorldCoord) {
    if (area.contains(worldX, worldY)) {
      refreshTexel(worldX, worldY)
    }
  }

  private fun refreshTexel(worldX: WorldCoord, worldY: WorldCoord) {
    val index = texelIndex(worldX, worldY)
    val bits = texelOf(worldX, worldY).bits
    if (texels.get(index) == bits) return
    texels.put(index, bits)
    val row = worldY - area.minY
    firstDirtyRow = min(firstDirtyRow, row)
    lastDirtyRow = max(lastDirtyRow, row)
  }

  private fun blockAt(worldX: WorldCoord, worldY: WorldCoord): Block? {
    if (!area.contains(worldX, worldY)) return world.getRawBlock(worldX, worldY, false)
    val slot = ((worldY - area.minY) / Chunk.CHUNK_SIZE) * (area.width / Chunk.CHUNK_SIZE) + (worldX - area.minX) / Chunk.CHUNK_SIZE
    return slotChunks[slot]?.getRawBlock(worldX.chunkOffset(), worldY.chunkOffset())
  }

  private fun texelOf(worldX: WorldCoord, worldY: WorldCoord): BlockTexel {
    val block = blockAt(worldX, worldY)
    val material = block.materialOrAir()
    val materialImages = images[material]
    val topLight = topLight(worldX)
    val isMarker = block.isMarkerBlock()
    val isInvisible = isMarker || materialImages.isInvisible
    val shape = if (isInvisible || block == null) BlockShape.FULL else block.shape

    var layer = BlockImages.NO_IMAGE
    var openEdges = 0
    if (block != null && !isMarker && (!isInvisible || materialImages.isCollidable)) {
      val north = blockAt(worldX, worldY + 1)
      val east = blockAt(worldX + 1, worldY)
      val south = blockAt(worldX, worldY - 1)
      val west = blockAt(worldX - 1, worldY)
      if (!isInvisible) {
        layer = materialImages.neighborLayer(north.materialOrAir(), east.materialOrAir(), south.materialOrAir(), west.materialOrAir())
        if (layer == BlockImages.NO_IMAGE) {
          layer = materialImages.layer(if (materialImages.isRotatable && !shape.isStair) quarterTurns(worldX, worldY) else 0)
        }
      }
      if (materialImages.isCollidable) {
        if (isOpen(north)) openEdges = openEdges or BlockTexel.EDGE_NORTH
        if (isOpen(east)) openEdges = openEdges or BlockTexel.EDGE_EAST
        if (isOpen(south)) openEdges = openEdges or BlockTexel.EDGE_SOUTH
        if (isOpen(west)) openEdges = openEdges or BlockTexel.EDGE_WEST
      }
    }

    return BlockTexel(
      imageLayer = layer,
      background = BlockTexel.backgroundOf(
        isMarker = isMarker,
        isInvisible = isInvisible,
        // A visible block without an image is black, also when it is see-through
        isSeeThrough = layer != BlockImages.NO_IMAGE && (materialImages.isTransparent || shape.isStair),
        worldY = worldY,
        topLightY = topLight
      ),
      shape = shape,
      openEdges = openEdges,
      opacityIndex = materialImages.opacityIndex,
      isSky = worldY > topLight
    )
  }

  private fun isOpen(neighbor: Block?): Boolean = neighbor.isMarkerBlock() || !neighbor.materialOrAir().isCollidable

  private fun quarterTurns(worldX: WorldCoord, worldY: WorldCoord): Int =
    (rotationNoise.getNoisePositive(worldX, worldY) * BlockImages.QUARTER_TURNS).toInt() % BlockImages.QUARTER_TURNS

  private fun upload(moved: Boolean) {
    if (!moved && lastDirtyRow < 0) return
    val gl = Gdx.gl
    gl.glActiveTexture(GL20.GL_TEXTURE0)
    if (textureHandle == 0) {
      textureHandle = gl.glGenTexture()
      gl.glBindTexture(GL20.GL_TEXTURE_2D, textureHandle)
      // Integer textures cannot be filtered, with the default filters the texture is incomplete and reads as 0
      gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MIN_FILTER, GL20.GL_NEAREST)
      gl.glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MAG_FILTER, GL20.GL_NEAREST)
    } else {
      gl.glBindTexture(GL20.GL_TEXTURE_2D, textureHandle)
    }
    if (moved) {
      texels.position(0)
      gl.glTexImage2D(GL20.GL_TEXTURE_2D, 0, GL30.GL_R32UI, area.width, area.height, 0, GL30.GL_RED_INTEGER, GL20.GL_UNSIGNED_INT, texels)
    } else {
      texels.position(firstDirtyRow * area.width)
      gl.glTexSubImage2D(
        GL20.GL_TEXTURE_2D, 0, 0, firstDirtyRow, area.width, lastDirtyRow - firstDirtyRow + 1, GL30.GL_RED_INTEGER, GL20.GL_UNSIGNED_INT, texels
      )
      texels.position(0)
    }
    firstDirtyRow = Int.MAX_VALUE
    lastDirtyRow = -1
  }

  /** Leaves texture unit 0 active, the one SpriteBatch uses */
  fun bind(unit: Int) {
    Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0 + unit)
    Gdx.gl.glBindTexture(GL20.GL_TEXTURE_2D, textureHandle)
    Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)
  }

  override fun dispose() {
    listener?.removeListener()
    if (textureHandle != 0) {
      Gdx.gl.glDeleteTexture(textureHandle)
      textureHandle = 0
    }
    if (imagesDelegate.isInitialized()) {
      images.dispose()
    }
  }
}
