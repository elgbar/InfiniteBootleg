package no.elg.infiniteBootleg.client.main

import com.badlogic.ashley.core.Entity
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.InputMultiplexer
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics
import com.badlogic.gdx.graphics.GL20
import com.kotcrab.vis.ui.VisUI
import io.github.oshai.kotlinlogging.KotlinLogging
import no.elg.infiniteBootleg.client.assets.InfAssetsImpl
import no.elg.infiniteBootleg.client.assets.InfAssetsImpl.Companion.CLEAR_COLOR_A
import no.elg.infiniteBootleg.client.assets.InfAssetsImpl.Companion.CLEAR_COLOR_B
import no.elg.infiniteBootleg.client.assets.InfAssetsImpl.Companion.CLEAR_COLOR_G
import no.elg.infiniteBootleg.client.assets.InfAssetsImpl.Companion.CLEAR_COLOR_R
import no.elg.infiniteBootleg.client.config.ClientSettings
import no.elg.infiniteBootleg.client.console.InGameConsoleHandler
import no.elg.infiniteBootleg.client.console.commands.ClientCommands
import no.elg.infiniteBootleg.client.input.GlobalInputListener
import no.elg.infiniteBootleg.client.input.MouseLocator
import no.elg.infiniteBootleg.client.net.ClientPacketSender
import no.elg.infiniteBootleg.client.screens.AbstractScreen
import no.elg.infiniteBootleg.client.screens.MainMenuScreen
import no.elg.infiniteBootleg.client.screens.NoopScreen
import no.elg.infiniteBootleg.client.screens.ScreenRenderer
import no.elg.infiniteBootleg.client.screens.WorldScreen
import no.elg.infiniteBootleg.client.util.logGraphicsInfo
import no.elg.infiniteBootleg.client.world.chunks.TexturedChunkImpl
import no.elg.infiniteBootleg.client.world.generator.chunk.TexturedChunkFactory
import no.elg.infiniteBootleg.client.world.world.ClientWorld
import no.elg.infiniteBootleg.client.world.world.ServerClientWorld
import no.elg.infiniteBootleg.client.world.world.SinglePlayerWorld
import no.elg.infiniteBootleg.core.args.ProgramArgs
import no.elg.infiniteBootleg.core.assets.InfAssets
import no.elg.infiniteBootleg.core.config.PlatformConfig
import no.elg.infiniteBootleg.core.main.CommonMain
import no.elg.infiniteBootleg.core.main.Main
import no.elg.infiniteBootleg.core.net.ServerClient
import no.elg.infiniteBootleg.core.util.FailureWatchdog
import no.elg.infiniteBootleg.core.world.generator.chunk.ChunkFactory
import java.awt.Toolkit
import java.lang.System.console
import java.time.Instant

private val logger = KotlinLogging.logger {}

class ClientMain(progArgs: ProgramArgs, startTime: Instant, config: Lwjgl3ApplicationConfiguration) : CommonMain<InGameConsoleHandler>(progArgs, startTime) {
  val inputMultiplexer: InputMultiplexer = InputMultiplexer()

  val assets: InfAssets = InfAssetsImpl()

  val config: ClientSettings = ClientSettings(config)

  override val packetSender: ClientPacketSender get() = ClientPacketSender

  override val chunkFactory: ChunkFactory<TexturedChunkImpl> = TexturedChunkFactory()

  lateinit var screenRenderer: ScreenRenderer
    private set

  override val exec: ClientCommands get() = console.exec

  var screen: AbstractScreen = NoopScreen() // Dummy value
    set(value) {
      field.hide()
      field = value

      // clean up any mess the previous screen have made
      inputMultiplexer.clear()
      inputMultiplexer.addProcessor(GlobalInputListener)
      Gdx.input.setOnscreenKeyboardVisible(false)
      logger.debug { "Loading new screen ${value.javaClass.simpleName}" }
      updateStatus(world)
      console.isVisible = false

      value.tryCreate()
      value.show()
      value.resize(Gdx.graphics.width, Gdx.graphics.height)
    }

  /**
   * @return If the player is singleplayer
   */
  override var isSingleplayer = false
    private set

  /**
   * @return If the client is connected to a server
   */
  override var isMultiplayer = false
    private set

//  override fun isAuthorizedToChange(entity: Entity): Boolean = super.isAuthorizedToChange(entity) || entity.id == serverClient?.entityId

  val mouseLocator: MouseLocator = MouseLocator()

  /**
   * @return Either the world we're connected to or the singleplayer world, whichever is more
   * correct. If the client is not in a world null will be returned
   */
  override val world: ClientWorld? get() = worldScreen?.world

  private val worldScreen: WorldScreen? get() = screen as? WorldScreen
  val serverClient: ServerClient? get() = (world as? ServerClientWorld)?.serverClient

  private val watchdog = FailureWatchdog("render")

  init {
    check(!Main.isServer) { "Cannot create client main as a server!" }
  }

  override fun createConsole(): InGameConsoleHandler = InGameConsoleHandler()

  override fun create() {
    VisUI.load(if (scale > 1) VisUI.SkinScale.X2 else VisUI.SkinScale.X1)
    super.create()
    logGraphicsInfo()
    assets.loadAssets()
    // must load VisUI first
    Gdx.input.inputProcessor = inputMultiplexer
    logger.info {
      """Controls:
  WASD to control the player
  T to teleport player to current mouse pos
  Apostrophe (') to open console (type help for help)"""
    }
    screenRenderer = ScreenRenderer()
    screen = MainMenuScreen

    Runtime.getRuntime().addShutdownHook(
      Thread {
        if (Main.isClient) {
          serverClient?.dispose()
        }
      }
    )
    afterCreate()
  }

  override fun resize(rawWidth: Int, rawHeight: Int) {
    val width = rawWidth.coerceAtLeast(1)
    val height = rawHeight.coerceAtLeast(1)
    logger.trace { "Resizing client to $width x $height" }
    screen.resize(width, height)
    console.resize(width, height)
    screenRenderer.resize(width, height)
  }

  override fun render() {
    if (Main.isServer) {
      return
    }
    Gdx.gl.glClearColor(CLEAR_COLOR_R, CLEAR_COLOR_G, CLEAR_COLOR_B, CLEAR_COLOR_A)
    Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
    world?.let(mouseLocator::update)
    watchdog.watch(screen) {
      screen.render(Gdx.graphics.deltaTime)
    }
  }

  override fun dispose() {
    super.dispose()
    screen.dispose()
    screenRenderer.dispose()
    VisUI.dispose()
  }

  fun updateStatus(world: ClientWorld?) {
    isSingleplayer = world is SinglePlayerWorld
    isMultiplayer = world is ServerClientWorld
    logger.trace { "World status updated: Multiplayer? $isMultiplayer, Singleplayer? $isSingleplayer" }
  }

  override fun isAuthorizedToChange(entity: Entity): Boolean = world?.isAuthorizedToChange(entity) ?: Main.isAuthoritative

  fun shouldNotIgnoreWorldInput(): Boolean = !shouldIgnoreWorldInput()

  fun shouldIgnoreWorldInput(): Boolean {
    val debugMenuVisible = worldScreen?.isAnyDebugMenuVisible ?: false
    val consoleVisible = console.isVisible
    val containerVisible = world?.render?.interfaceManager?.areAnyOpen() ?: false
    return consoleVisible || debugMenuVisible || containerVisible
  }

  companion object {
    /** Only use this when a server is present  */
    val scale = if (Toolkit.getDefaultToolkit().screenSize.width > 2560) 2 else 1

    fun inst(): ClientMain = Main.inst() as? ClientMain ?: throw IllegalStateException("Cannot get client main as a server")

  }
}
