package no.elg.infiniteBootleg.client.world.render.tile

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.blocks.BlockLight
import no.elg.infiniteBootleg.core.world.blocks.BlockShape

object WorldShaders {

  private const val SHADER_FOLDER = "shaders/"
  private const val GENERATED_CONSTANTS = "generated_constants.glsl"
  private val INCLUDE = Regex("""^#include "(.+)"$""", RegexOption.MULTILINE)

  /** GLSL has no include of its own, so `#include "file"` lines are replaced with the file here */
  internal fun resolveIncludes(source: String, read: (String) -> String): String = INCLUDE.replace(source) { match -> read(match.groupValues[1]) }

  private fun read(file: String): String =
    if (file == GENERATED_CONSTANTS) {
      generateConstants()
    } else {
      resolveIncludes(Gdx.files.internal(SHADER_FOLDER + file).readString(Charsets.UTF_8.name()), ::read)
    }

  private fun generateConstants(): String {
    val uints = BlockShape.entries.associate { "SHAPE_${it.name}" to it.ordinal } +
      BlockBackground.entries.associate { "BACKGROUND_${it.name}" to it.ordinal } +
      mapOf(
        "NO_IMAGE" to BlockImages.NO_IMAGE,
        "EDGE_NORTH" to BlockTexel.EDGE_NORTH,
        "EDGE_EAST" to BlockTexel.EDGE_EAST,
        "EDGE_SOUTH" to BlockTexel.EDGE_SOUTH,
        "EDGE_WEST" to BlockTexel.EDGE_WEST,
        "IMAGE_MASK" to BlockTexel.IMAGE_MASK,
        "BACKGROUND_SHIFT" to BlockTexel.BACKGROUND_SHIFT,
        "BACKGROUND_MASK" to BlockTexel.BACKGROUND_MASK,
        "SHAPE_SHIFT" to BlockTexel.SHAPE_SHIFT,
        "SHAPE_MASK" to BlockTexel.SHAPE_MASK,
        "EDGES_SHIFT" to BlockTexel.EDGES_SHIFT,
        "EDGES_MASK" to BlockTexel.EDGES_MASK,
        "OPACITY_SHIFT" to BlockTexel.OPACITY_SHIFT,
        "OPACITY_MASK" to BlockTexel.OPACITY_MASK,
        "SKY_BIT" to BlockTexel.SKY_BIT
      )
    val ints = mapOf(
      "SKY_LAYER" to BlockImages.SKY_LAYER,
      "CAVE_LAYER" to BlockImages.CAVE_LAYER,
      "MAX_OPACITIES" to BlockTexel.MAX_OPACITIES,
      "BLOCK_PIXELS" to Block.BLOCK_TEXTURE_SIZE,
      "LIGHT_RESOLUTION" to BlockLight.LIGHT_RESOLUTION,
      "LIGHT_CELL_PIXELS" to Block.BLOCK_TEXTURE_SIZE / BlockLight.LIGHT_RESOLUTION
    )
    return (uints.map { (name, value) -> "const uint $name = ${value}u;" } + ints.map { (name, value) -> "const int $name = $value;" }).joinToString("\n")
  }

  fun load(vertexFile: String, fragmentFile: String): ShaderProgram {
    val shader = ShaderProgram(read(vertexFile), read(fragmentFile))
    require(shader.isCompiled) { "Shader $vertexFile with $fragmentFile failed to compile:\n${shader.log}" }
    return shader
  }
}
