package no.elg.infiniteBootleg.client.world.render.tile

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.glutils.ShaderProgram

object WorldShaders {

  private const val SHADER_FOLDER = "shaders/"
  private val INCLUDE = Regex("""^#include "(.+)"$""", RegexOption.MULTILINE)

  /** GLSL has no include of its own, so `#include "file"` lines are replaced with the file here */
  internal fun resolveIncludes(source: String, read: (String) -> String): String = INCLUDE.replace(source) { match -> read(match.groupValues[1]) }

  private fun read(file: String): String = Gdx.files.internal(SHADER_FOLDER + file).readString(Charsets.UTF_8.name())

  fun load(vertexFile: String, fragmentFile: String): ShaderProgram {
    val shader = ShaderProgram(resolveIncludes(read(vertexFile), ::read), resolveIncludes(read(fragmentFile), ::read))
    require(shader.isCompiled) { "Shader $vertexFile with $fragmentFile failed to compile:\n${shader.log}" }
    return shader
  }
}
