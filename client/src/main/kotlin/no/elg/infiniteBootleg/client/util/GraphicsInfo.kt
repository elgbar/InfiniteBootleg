package no.elg.infiniteBootleg.client.util

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.utils.BufferUtils
import io.github.oshai.kotlinlogging.KotlinLogging
import no.elg.infiniteBootleg.client.world.render.light.GpuTimer
import no.elg.infiniteBootleg.core.Settings
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL33

private val logger = KotlinLogging.logger {}

/**
 * Must be called on the render thread while the window's own framebuffer is bound, the sample count is read from whatever is bound
 */
fun logGraphicsInfo() {
  val gl = Gdx.gl
  val graphics = Gdx.graphics
  // 16 ints, as some drivers write more than one value for glGetIntegerv
  val samples = BufferUtils.newIntBuffer(16)
  gl.glGetIntegerv(GL20.GL_SAMPLES, samples)
  logger.info {
    "OpenGL ${gl.glGetString(GL20.GL_VERSION)} | GLSL ${gl.glGetString(GL20.GL_SHADING_LANGUAGE_VERSION)} | " +
      "${gl.glGetString(GL20.GL_VENDOR)} | ${gl.glGetString(GL20.GL_RENDERER)}"
  }
  logger.info {
    "Back buffer ${graphics.backBufferWidth} x ${graphics.backBufferHeight} px, logical ${graphics.width} x ${graphics.height} | " +
      "MSAA samples: asked for ${Settings.msaa}, got ${samples.get(0)} | display ${graphics.displayMode.refreshRate} Hz | " +
      "GPU timer query bits: ${GpuTimer.timerQueryBits()}"
  }
}
