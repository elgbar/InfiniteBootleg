package no.elg.infiniteBootleg.server

import com.badlogic.ashley.core.Entity
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.backends.headless.HeadlessApplicationConfiguration
import io.github.oshai.kotlinlogging.KotlinLogging
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.args.ProgramArgs
import no.elg.infiniteBootleg.core.events.WorldLoadedEvent
import no.elg.infiniteBootleg.core.events.api.EventManager
import no.elg.infiniteBootleg.core.main.CommonMain
import no.elg.infiniteBootleg.core.main.Main
import no.elg.infiniteBootleg.core.net.clientBoundDisconnectPlayerPacket
import no.elg.infiniteBootleg.core.world.generator.chunk.PerlinChunkGenerator
import no.elg.infiniteBootleg.core.world.world.World
import no.elg.infiniteBootleg.server.config.ServerSettings
import no.elg.infiniteBootleg.server.console.HeadlessGameConsoleHandler
import no.elg.infiniteBootleg.server.net.NettyServer
import no.elg.infiniteBootleg.server.net.ServerPacketSender
import no.elg.infiniteBootleg.server.world.ServerWorld
import java.time.Instant

private val logger = KotlinLogging.logger {}

/**
 * @author Elg
 */
class ServerMain(progArgs: ProgramArgs, startTime: Instant, config: HeadlessApplicationConfiguration) : CommonMain<HeadlessGameConsoleHandler>(progArgs, startTime) {

  override lateinit var packetSender: ServerPacketSender
    private set
  override val isSingleplayer: Boolean
    get() = false
  override val isMultiplayer: Boolean
    get() = true

  val config: ServerSettings = ServerSettings(config)

  lateinit var serverWorld: ServerWorld
    private set

  override fun isAuthorizedToChange(entity: Entity): Boolean = true

  override fun render() {
    serverWorld.render.render()
  }

  override fun createConsole(): HeadlessGameConsoleHandler = HeadlessGameConsoleHandler()

  override fun create() {
    super.create()

    // TODO load world name from some config
    serverWorld = ServerWorld(PerlinChunkGenerator(Settings.worldSeed), Settings.worldSeed, "Server World")
    serverWorld.initialize()

    packetSender = ServerPacketSender(serverWorld)

    // Add shutdown hook after the lateinit fields have been initialized
    val onShutdown = Runnable {
      packetSender.broadcast(clientBoundDisconnectPlayerPacket("Server closed"))
      dispose()
    }
    Runtime.getRuntime().addShutdownHook(Thread(onShutdown))

    val serverThread: Thread = Thread.ofPlatform()
      .name("Server")
      .daemon()
      .priority(Thread.MAX_PRIORITY)
      .uncaughtExceptionHandler { thread, e ->
        try {
          logger.error(e) { "Unhandled exception interruption received on thread $thread" }
        } finally {
          Gdx.app.exit()
        }
      }
      .unstarted {
        try {
          NettyServer().start()
        } catch (e: InterruptedException) {
          logger.warn(e) { "Server interruption received" }
        } finally {
          Gdx.app.exit()
        }
      }

    EventManager.oneShotListener { event: WorldLoadedEvent ->
      if (event.world === world) {
        logger.info { "Server world is ready, starting server thread" }
        serverThread.start()
      }
    }
    afterCreate()
  }

  override val world: World? get() = if (::serverWorld.isInitialized) serverWorld else null

  override fun dispose() {
    super.dispose()
    serverWorld.dispose()
  }

  companion object {

    fun inst(): ServerMain = Main.inst() as? ServerMain ?: throw IllegalStateException("Cannot get server main as a client")
  }
}
