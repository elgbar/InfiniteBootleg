package no.elg.infiniteBootleg.client.world.render.tile

import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.utils.Disposable

/** One quad with corners from 0,0 to 1,1 in `a_position` */
class RegionQuad : Disposable {

  private val mesh = Mesh(
    true,
    CORNERS.size / COMPONENTS,
    0,
    VertexAttribute(VertexAttributes.Usage.Position, COMPONENTS, "a_position")
  ).also {
    it.setVertices(CORNERS)
  }

  /** The shader must be bound */
  fun draw(shader: ShaderProgram) = mesh.render(shader, GL20.GL_TRIANGLE_STRIP)

  override fun dispose() = mesh.dispose()

  companion object {
    private const val COMPONENTS = 2
    private val CORNERS = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
  }
}
