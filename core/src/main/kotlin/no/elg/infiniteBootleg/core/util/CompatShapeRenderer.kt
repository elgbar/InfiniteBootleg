package no.elg.infiniteBootleg.core.util

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.graphics.glutils.ShapeRenderer

class CompatShapeRenderer(maxVertices: Int = 5000) : ShapeRenderer(maxVertices, createCompatDefaultShader) {
  companion object {
    val createCompatDefaultShader: ShaderProgram by lazy {
      ShaderProgram(Gdx.files.internal("shaders/shape_renderer.vert"), Gdx.files.internal("shaders/shape_renderer.frag")).also {
        require(it.isCompiled) { "Compatibility ShapeRenderer shader failed to compile:\n${it.log}" }
      }
    }
  }
}
