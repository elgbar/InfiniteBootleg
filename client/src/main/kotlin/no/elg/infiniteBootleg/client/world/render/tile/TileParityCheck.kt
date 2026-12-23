package no.elg.infiniteBootleg.client.world.render.tile

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.utils.BufferUtils
import io.github.oshai.kotlinlogging.KotlinLogging
import ktx.graphics.use
import no.elg.infiniteBootleg.client.world.render.ChunkRenderer
import no.elg.infiniteBootleg.client.world.render.ClientWorldRender
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.chunks.TexturedChunk
import no.elg.infiniteBootleg.core.world.render.texture.RotatableTextureRegion
import java.nio.ByteBuffer
import kotlin.math.abs

private val logger = KotlinLogging.logger {}

object TileParityCheck {

  private const val SIZE = Chunk.CHUNK_TEXTURE_SIZE
  private const val COMPONENTS = 4
  private const val COLOR_COMPONENTS = 3
  private const val BLOCK_PIXELS = Block.BLOCK_TEXTURE_SIZE * Block.BLOCK_TEXTURE_SIZE
  private const val MAX_LOGGED_BLOCKS = 5

  /** One step comes from rounding: the chunk texture is rounded to 8 bits after every sprite, the shader only once */
  private const val ALLOWED_DIFFERENCE = 1

  /**
   * Draw every loaded chunk in view without light, both to its chunk texture and from the block data, and log how much the pixels differ.
   *
   * Must be called on the render thread, outside of any batch
   */
  fun run(worldRender: ClientWorldRender) {
    if (Settings.legacyLightingActive) {
      logger.error { "The CPU light is part of the chunk textures, so they cannot be compared. Switch with the lightRenderer command first" }
      return
    }
    val view = worldRender.chunksInView.snapshot()
    worldRender.blockRegion.update(view)

    val expected = BufferUtils.newByteBuffer(SIZE * SIZE * COMPONENTS)
    val actual = BufferUtils.newByteBuffer(SIZE * SIZE * COMPONENTS)
    val projection = Matrix4()
    val target = FrameBuffer(Pixmap.Format.RGBA8888, SIZE, SIZE, false)
    val chunkRenderer = ChunkRenderer(worldRender.world)

    val images = worldRender.blockRegion.images
    val inner = worldRender.blockRegion.area.grow(-1)
    var chunks = 0
    var largestDifference = 0
    var wrongImagePixels = 0
    var sameSizePixels = 0
    val problemBlocks = LinkedHashSet<String>()
    val shrunkBlocks = HashMap<Int, ShrunkBlocks>()
    try {
      view.forEach(worldRender.world, loadChunk = false) { chunk ->
        val texturedChunk = chunk as? TexturedChunk ?: return@forEach
        val chunkTexture = texturedChunk.frameBuffer ?: return@forEach
        chunkRenderer.renderChunk(texturedChunk)
        chunkTexture.use { read(expected) }

        projection.setToOrtho2D(chunk.chunkX * Chunk.CHUNK_TEXTURE_SIZE_F, chunk.chunkY * Chunk.CHUNK_TEXTURE_SIZE_F, SIZE.toFloat(), SIZE.toFloat())
        target.use {
          worldRender.worldLayer.draw(projection, light = null)
          read(actual)
        }

        chunks++
        for (localY in 0 until Chunk.CHUNK_SIZE) {
          for (localX in 0 until Chunk.CHUNK_SIZE) {
            val worldX = chunk.chunkX.chunkToWorld(localX)
            val worldY = chunk.chunkY.chunkToWorld(localY)
            // A neighbour outside the region can load or unload unnoticed. These blocks are off screen, and refreshed before they come into view
            if (!inner.contains(worldX, worldY)) continue
            val texel = worldRender.blockRegion.texelAt(worldX, worldY)
            val source = images.sourceOf(texel.imageLayer)
            val sameBlocks = if (source != null && isShrunk(source)) shrunkBlocks.getOrPut(texel.bits) { ShrunkBlocks(source.name) } else null

            var blockPixels = 0
            for (pixel in 0 until BLOCK_PIXELS) {
              val x = localX * Block.BLOCK_TEXTURE_SIZE + pixel % Block.BLOCK_TEXTURE_SIZE
              val y = localY * Block.BLOCK_TEXTURE_SIZE + pixel / Block.BLOCK_TEXTURE_SIZE
              val offset = (y * SIZE + x) * COMPONENTS
              val difference = difference(expected, offset, actual, offset)
              largestDifference = maxOf(largestDifference, difference)
              val isDifferent = difference > ALLOWED_DIFFERENCE
              if (isDifferent) blockPixels++
              sameBlocks?.add(pixel, expected, offset, isDifferent)
            }
            sameBlocks?.endBlock()
            if (blockPixels == 0) continue

            val oldName = if (source == null) null else chunk.getRawBlock(localX, localY)?.let { block -> with(chunkRenderer) { block.texture }?.name }
            val isWrongImage = source != null && oldName != source.name
            if (isWrongImage) {
              wrongImagePixels += blockPixels
            } else if (sameBlocks == null) {
              sameSizePixels += blockPixels
            }
            if ((isWrongImage || sameBlocks == null) && problemBlocks.size < MAX_LOGGED_BLOCKS) {
              problemBlocks += "$worldX, $worldY (old $oldName, new ${source?.name})"
            }
          }
        }
      }
    } finally {
      chunkRenderer.dispose()
      target.dispose()
    }
    val worstShrunk = shrunkBlocks.values.filter { it.steadyPixels > 0 }.sortedByDescending { it.steadyPixels }.take(MAX_LOGGED_BLOCKS)
    logger.info {
      "Blocks drawn from data in ${worldRender.blockRegion.area} against $chunks chunk textures, outline ${Settings.outlineFunc}: largest difference $largestDifference of 255 | " +
        "pixels off by more than $ALLOWED_DIFFERENCE of ${chunks.toLong() * SIZE * SIZE}: " +
        "another image chosen $wrongImagePixels, image not shrunk $sameSizePixels, " +
        "shrunk image where the chunk textures disagree with each other ${shrunkBlocks.values.sumOf { it.varyingPixels }}, " +
        "shrunk image where they agree ${shrunkBlocks.values.sumOf { it.steadyPixels }} | " +
        "first blocks with another image or not shrunk: ${problemBlocks.joinToString().ifEmpty { "none" }} | " +
        "shrunk images where they agree: ${worstShrunk.joinToString { "${it.name} ${it.steadyPixels} px in ${it.blocks} blocks" }.ifEmpty { "none" }}"
    }
  }

  private class ShrunkBlocks(val name: String) {
    private val first = BufferUtils.newByteBuffer(BLOCK_PIXELS * COMPONENTS)
    private val varies = BooleanArray(BLOCK_PIXELS)
    private val different = IntArray(BLOCK_PIXELS)
    var blocks = 0
      private set

    val varyingPixels: Int get() = different.indices.sumOf { if (varies[it]) different[it] else 0 }
    val steadyPixels: Int get() = different.sum() - varyingPixels

    fun add(pixel: Int, expected: ByteBuffer, offset: Int, isDifferent: Boolean) {
      val firstOffset = pixel * COMPONENTS
      if (blocks == 0) {
        for (component in 0 until COMPONENTS) {
          first.put(firstOffset + component, expected.get(offset + component))
        }
      } else if (difference(first, firstOffset, expected, offset) > ALLOWED_DIFFERENCE) {
        varies[pixel] = true
      }
      if (isDifferent) different[pixel]++
    }

    fun endBlock() {
      blocks++
    }
  }

  private fun isShrunk(source: RotatableTextureRegion): Boolean {
    val region = source.textureRegion
    return region.regionWidth != Block.BLOCK_TEXTURE_SIZE || region.regionHeight != Block.BLOCK_TEXTURE_SIZE
  }

  private fun read(into: ByteBuffer) = Gdx.gl.glReadPixels(0, 0, SIZE, SIZE, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, into)

  /** Alpha is left out, neither path uses it when drawing to the screen */
  private fun difference(a: ByteBuffer, aOffset: Int, b: ByteBuffer, bOffset: Int): Int {
    var largest = 0
    for (component in 0 until COLOR_COMPONENTS) {
      largest = maxOf(largest, abs(a.get(aOffset + component).toUByte().toInt() - b.get(bOffset + component).toUByte().toInt()))
    }
    return largest
  }
}
