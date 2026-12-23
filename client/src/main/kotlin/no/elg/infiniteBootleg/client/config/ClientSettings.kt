package no.elg.infiniteBootleg.client.config

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration
import no.elg.infiniteBootleg.core.config.PlatformConfig

class ClientSettings(override val config: Lwjgl3ApplicationConfiguration) : PlatformConfig<Lwjgl3ApplicationConfiguration> {

  var backgroundFPS: Int = 20
    set(value) {
      field = value.coerceAtLeast(1)
      config.setIdleFPS(field)
    }
}
