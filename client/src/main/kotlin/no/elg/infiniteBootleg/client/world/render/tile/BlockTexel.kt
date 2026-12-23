package no.elg.infiniteBootleg.client.world.render.tile

import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.world.blocks.BlockShape

/** What is drawn behind the image of a block. The shaders use the ordinals */
enum class BlockBackground {
  /** Black */
  NONE,
  SKY,
  CAVE,

  /** The upper half is sky and the lower half cave */
  SKY_ABOVE_CAVE
}

/**
 * Everything the shaders know about one block. The bit layout is read by `block_texel.glsl`, so the two must be changed together
 */
value class BlockTexel(val bits: Int) {

  constructor(
    imageLayer: Int,
    background: BlockBackground,
    shape: BlockShape,
    openEdges: Int,
    opacityIndex: Int,
    isSky: Boolean
  ) : this(
    imageLayer or
      (background.ordinal shl BACKGROUND_SHIFT) or
      (shape.ordinal shl SHAPE_SHIFT) or
      (openEdges shl EDGES_SHIFT) or
      (opacityIndex shl OPACITY_SHIFT) or
      (if (isSky) SKY_BIT else 0)
  )

  val imageLayer: Int get() = bits and IMAGE_MASK
  val background: BlockBackground get() = BlockBackground.entries[(bits ushr BACKGROUND_SHIFT) and BACKGROUND_MASK]
  val shape: BlockShape get() = BlockShape.entries[(bits ushr SHAPE_SHIFT) and SHAPE_MASK]
  val openEdges: Int get() = (bits ushr EDGES_SHIFT) and EDGES_MASK
  val opacityIndex: Int get() = (bits ushr OPACITY_SHIFT) and OPACITY_MASK
  val isSky: Boolean get() = bits and SKY_BIT != 0

  companion object {
    const val MAX_IMAGE_LAYERS = 1 shl 10
    const val MAX_OPACITIES = 1 shl 4

    const val EDGE_NORTH = 1
    const val EDGE_EAST = 2
    const val EDGE_SOUTH = 4
    const val EDGE_WEST = 8

    private const val IMAGE_MASK = MAX_IMAGE_LAYERS - 1
    private const val BACKGROUND_SHIFT = 10
    private const val BACKGROUND_MASK = 3
    private const val SHAPE_SHIFT = 12
    private const val SHAPE_MASK = 7
    private const val EDGES_SHIFT = 15
    private const val EDGES_MASK = 15
    private const val OPACITY_SHIFT = 19
    private const val OPACITY_MASK = MAX_OPACITIES - 1
    private const val SKY_BIT = 1 shl 23

    /**
     * @param isInvisible If the block itself is not drawn, true for marker blocks
     * @param isSeeThrough If the background is visible through a block that is drawn
     * @param topLightY The top light-blocking block of the column
     */
    fun backgroundOf(
      isMarker: Boolean,
      isInvisible: Boolean,
      isSeeThrough: Boolean,
      worldY: WorldCoord,
      topLightY: WorldCoord
    ): BlockBackground =
      when {
        // A falling block moves the top light block before its image has left it, half and half hides the jump
        isMarker && worldY == topLightY -> BlockBackground.SKY_ABOVE_CAVE

        isInvisible -> if (worldY > topLightY) BlockBackground.SKY else BlockBackground.CAVE

        isSeeThrough -> if (worldY >= topLightY) BlockBackground.SKY else BlockBackground.CAVE

        else -> BlockBackground.NONE
      }
  }
}
