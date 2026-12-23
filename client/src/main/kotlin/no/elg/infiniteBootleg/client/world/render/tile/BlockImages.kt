package no.elg.infiniteBootleg.client.world.render.tile

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.GL30
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.utils.Disposable
import ktx.graphics.use
import no.elg.infiniteBootleg.client.main.ClientMain
import no.elg.infiniteBootleg.client.world.render.texture.TextureNeighbor
import no.elg.infiniteBootleg.client.world.textureRegion
import no.elg.infiniteBootleg.core.util.CompatSpriteBatch
import no.elg.infiniteBootleg.core.util.safeUse
import no.elg.infiniteBootleg.core.world.Direction
import no.elg.infiniteBootleg.core.world.Material
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.render.texture.RotatableTextureRegion
import java.nio.Buffer
import java.util.IdentityHashMap

/**
 * The image of every block as one layer of an array texture, and which layer each material uses.
 *
 * Must be created on the render thread after the assets are loaded, outside of any batch
 */
class BlockImages : Disposable {

  /** An image used instead of the normal one when the neighbours match, `null` matches any material */
  internal value class NeighborImage(val north: Material?, val east: Material?, val south: Material?, val west: Material?, val layer: Int)

  /** What the block data needs to know about a material, looked up once per block */
  class MaterialImages internal constructor(
    val material: Material,
    private val firstLayer: Int,
    val isRotatable: Boolean,
    private val neighborImages: Array<NeighborImage>,
    val opacityIndex: Int
  ) {
    val isTransparent: Boolean
      get() = material.hasTransparentTexture
    val isInvisible: Boolean
      get() = material.invisibleBlock
    val isCollidable: Boolean
      get() = material.isCollidable

    /** @return The layer to use because of the neighbours, or [NO_IMAGE] when they do not matter */
    fun neighborLayer(north: Material, east: Material, south: Material, west: Material): Int {
      for (image in neighborImages) {
        if ((image.north == null || image.north === north) &&
          (image.east == null || image.east === east) &&
          (image.south == null || image.south === south) &&
          (image.west == null || image.west === west)
        ) {
          return image.layer
        }
      }
      return NO_IMAGE
    }

    /** @param quarterTurns must be 0 unless [isRotatable] */
    fun layer(quarterTurns: Int): Int = firstLayer + quarterTurns
  }

  private class LayerSource(val region: RotatableTextureRegion, val quarterTurns: Int)

  private val layerSources = ArrayList<LayerSource?>()
  private val firstLayers = HashMap<String, Int>()
  private val materials = IdentityHashMap<Material, MaterialImages>()

  /** The distinct [Material.lightOpacity] values, [MaterialImages.opacityIndex] points into it */
  val opacities: FloatArray = Material.materials.map(Material::lightOpacity).distinct().sorted().toFloatArray()

  val textureHandle: Int

  init {
    require(opacities.size <= BlockTexel.MAX_OPACITIES) { "Too many different light opacities to fit in the block data: ${opacities.size}" }
    val assets = ClientMain.inst().assets
    layerSources += null
    check(addImage(assets.skyTexture) == SKY_LAYER) { "The shaders expect the sky at layer $SKY_LAYER" }
    check(addImage(assets.caveTexture) == CAVE_LAYER) { "The shaders expect the cave at layer $CAVE_LAYER" }

    for (material in Material.materials) {
      val texture = material.textureRegion
      val neighborImages = TextureNeighbor.neighborTextures(material).map { neighborTexture ->
        fun wanted(direction: Direction): Material? = neighborTexture.neighbor.firstOrNull { (wantedDirection, _) -> wantedDirection == direction }?.second
        NeighborImage(
          north = wanted(Direction.NORTH),
          east = wanted(Direction.EAST),
          south = wanted(Direction.SOUTH),
          west = wanted(Direction.WEST),
          layer = addImage(neighborTexture.textureRegion)
        )
      }
      materials[material] = MaterialImages(
        material = material,
        firstLayer = if (texture == null) NO_IMAGE else addImage(texture),
        isRotatable = texture?.rotationAllowed == true,
        neighborImages = neighborImages.toTypedArray(),
        opacityIndex = opacities.indexOfFirst { it == material.lightOpacity }
      )
    }
    require(layerSources.size <= BlockTexel.MAX_IMAGE_LAYERS) { "Too many block images to fit in the block data: ${layerSources.size}" }
    textureHandle = createArrayTexture()
  }

  operator fun get(material: Material): MaterialImages = materials[material] ?: error("Material $material is not in Material.materials")

  internal fun sourceOf(layer: Int): RotatableTextureRegion? = layerSources[layer]?.region

  /** @return The first layer of the image. A rotatable image has one layer per quarter turn */
  private fun addImage(region: RotatableTextureRegion): Int {
    if (region.textureRegionOrNull == null) return NO_IMAGE
    return firstLayers.getOrPut(region.name) {
      val firstLayer = layerSources.size
      for (quarterTurns in 0 until if (region.rotationAllowed) QUARTER_TURNS else 1) {
        layerSources += LayerSource(region, quarterTurns)
      }
      firstLayer
    }
  }

  private fun createArrayTexture(): Int {
    val handle = Gdx.gl.glGenTexture()
    Gdx.gl.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, handle)
    val noPixels: Buffer? = null
    Gdx.gl30.glTexImage3D(
      GL30.GL_TEXTURE_2D_ARRAY, 0, GL30.GL_RGBA8, SIZE, SIZE, layerSources.size, 0, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, noPixels
    )
    Gdx.gl.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL20.GL_TEXTURE_MIN_FILTER, GL20.GL_NEAREST)
    Gdx.gl.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL20.GL_TEXTURE_MAG_FILTER, GL20.GL_NEAREST)

    // Many images are larger than a block is drawn. They are shrunk by drawing them, as that decides which of their pixels are kept
    val frameBuffer = FrameBuffer(Pixmap.Format.RGBA8888, SIZE, SIZE, false)
    val batch: SpriteBatch = CompatSpriteBatch(1)
    batch.projectionMatrix = Matrix4().setToOrtho2D(0f, 0f, SIZE.toFloat(), SIZE.toFloat())
    batch.disableBlending()
    try {
      frameBuffer.use {
        for ((layer, source) in layerSources.withIndex()) {
          Gdx.gl.glClearColor(0f, 0f, 0f, 0f)
          Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
          if (source != null) {
            batch.safeUse { draw(it, source) }
          }
          Gdx.gl.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, handle)
          Gdx.gl30.glCopyTexSubImage3D(GL30.GL_TEXTURE_2D_ARRAY, 0, 0, 0, layer, 0, 0, SIZE, SIZE)
        }
      }
    } finally {
      batch.dispose()
      frameBuffer.dispose()
    }
    return handle
  }

  private fun draw(batch: SpriteBatch, source: LayerSource) {
    val region = source.region.textureRegion
    val size = SIZE.toFloat()
    if (source.quarterTurns == 0) {
      batch.draw(region, 0f, 0f, size, size)
    } else {
      batch.draw(region, 0f, 0f, size / 2f, size / 2f, size, size, 1f, 1f, source.quarterTurns * DEGREES_PER_QUARTER_TURN)
    }
  }

  override fun dispose() {
    Gdx.gl.glDeleteTexture(textureHandle)
  }

  companion object {
    const val NO_IMAGE = 0
    const val QUARTER_TURNS = 4

    internal const val SKY_LAYER = 1
    internal const val CAVE_LAYER = 2
    private const val SIZE = Block.BLOCK_TEXTURE_SIZE
    private const val DEGREES_PER_QUARTER_TURN = 90f
  }
}
