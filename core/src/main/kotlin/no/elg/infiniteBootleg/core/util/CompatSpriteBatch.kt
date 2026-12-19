package no.elg.infiniteBootleg.core.util

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.glutils.ShaderProgram

class CompatSpriteBatch(size: Int = 1000) : SpriteBatch(size, createCompatDefaultShader) {
  companion object {
    val createCompatDefaultShader: ShaderProgram by lazy {
      ShaderProgram(Gdx.files.internal("shaders/sprite_batch.vert"), Gdx.files.internal("shaders/sprite_batch.frag")).also {
        require(it.isCompiled) { "Compatibility SpriteBatch shader failed to compile:\n${it.log}" }
      }
    }
  }
}
