package no.elg.infiniteBootleg.client.world.render.light

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.GL30
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.glutils.FloatTextureData
import com.badlogic.gdx.utils.Disposable
import ktx.assets.dispose
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.world.blocks.Block.Companion.materialOrAir
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.chunks.ChunkColumn.Companion.FeatureFlag.BLOCKS_LIGHT_FLAG
import no.elg.infiniteBootleg.core.world.render.ChunksInViewSnapshot
import no.elg.infiniteBootleg.core.world.world.World

class OpacityTexture : Disposable {
  var texture: Texture? = null
    private set(value) {
      field?.dispose()
      field = value
    }
  var chunksInView: ChunksInViewSnapshot? = null
    private set
  private lateinit var data: FloatTextureData

  fun update(world: World, chunksInView: ChunksInViewSnapshot) {
    val width = chunksInView.horizontalLength * Chunk.CHUNK_SIZE
    val height = chunksInView.verticalLength * Chunk.CHUNK_SIZE
    val lastTexture = texture
    val texture = if (lastTexture == null || lastTexture.width != width || lastTexture.height != height) {
      val newData = FloatTextureData(
        /* w = */ width,
        /* h = */ height,
        /* internalFormat = */ GL30.GL_RG32F,
        /* format = */ GL30.GL_RG,
        /* type = */ GL20.GL_FLOAT,
        /* isGpuOnly = */ false
      )
      val newTexture = Texture(newData)
      texture = newTexture // calls newData.prepare(), which allocates the FloatBuffer, then uploads it once
      data = newData
      newTexture
    } else {
      lastTexture
    }
    this@OpacityTexture.chunksInView = chunksInView

    val buffer = data.buffer
    val originX = chunksInView.horizontalStart.chunkToWorld()
    val originY = chunksInView.verticalStart.chunkToWorld()
    for (chunkX in chunksInView.horizontalStart until chunksInView.horizontalEnd) {
      val chunkColumn = world.getChunkColumn(chunkX)
      for (chunkY in chunksInView.verticalStart until chunksInView.verticalEnd) {
        val chunk = world.getChunk(chunkX, chunkY, false)?.takeIf { it.isValid }

        for (localX in 0 until Chunk.CHUNK_SIZE) {
          val topY = chunkColumn.topBlockHeight(localX, BLOCKS_LIGHT_FLAG)
          val worldX = chunkX.chunkToWorld(localX)
          for (localY in 0 until Chunk.CHUNK_SIZE) {
            val worldY = chunkY.chunkToWorld(localY)

            val sky = if (worldY > topY) 1f else 0f
            val opacity = chunk?.getRawBlock(localX, localY).materialOrAir().lightOpacity

            val index = ((worldY - originY) * width + (worldX - originX)) * 2
            buffer.put(index, opacity)
            buffer.put(index + 1, sky)
          }
        }
      }
    }

    texture.bind()
    Gdx.gl.glTexSubImage2D(GL20.GL_TEXTURE_2D, 0, 0, 0, width, height, GL30.GL_RG, GL20.GL_FLOAT, buffer)
  }

  override fun dispose() {
    texture.dispose(Exception::printStackTrace)
  }
}
