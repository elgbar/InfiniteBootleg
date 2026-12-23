package no.elg.infiniteBootleg.client.console.commands

import com.badlogic.ashley.core.Entity
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.strongjoshua.console.annotation.ConsoleDoc
import com.strongjoshua.console.annotation.HiddenCommand
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import ktx.async.schedule
import no.elg.infiniteBootleg.client.inventory.container.closeContainer
import no.elg.infiniteBootleg.client.main.ClientMain
import no.elg.infiniteBootleg.client.screens.ConnectingScreen.info
import no.elg.infiniteBootleg.client.screens.HUDRenderer
import no.elg.infiniteBootleg.client.screens.MainMenuScreen
import no.elg.infiniteBootleg.client.screens.SelectWorldScreen.loadSingleplayerWorld
import no.elg.infiniteBootleg.client.screens.WorldScreen
import no.elg.infiniteBootleg.client.world.render.light.GpuTimingMode
import no.elg.infiniteBootleg.client.world.render.light.LightParityCheck
import no.elg.infiniteBootleg.client.world.render.light.applyLightRendererToChunks
import no.elg.infiniteBootleg.client.world.render.light.redrawChunkTextures
import no.elg.infiniteBootleg.client.world.render.tile.TileParityCheck
import no.elg.infiniteBootleg.client.world.world.ClientWorld
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.console.AuthoritativeOnly
import no.elg.infiniteBootleg.core.console.CallOnThreadyType
import no.elg.infiniteBootleg.core.console.CmdArgNames
import no.elg.infiniteBootleg.core.console.ExecutionThread
import no.elg.infiniteBootleg.core.console.commands.CommonCommands
import no.elg.infiniteBootleg.core.events.api.ThreadType
import no.elg.infiniteBootleg.core.inventory.container.Container
import no.elg.infiniteBootleg.core.inventory.container.Container.Companion.isElementValid
import no.elg.infiniteBootleg.core.inventory.container.ContainerOwner
import no.elg.infiniteBootleg.core.inventory.container.OwnedContainer
import no.elg.infiniteBootleg.core.inventory.container.impl.AutoSortedContainer
import no.elg.infiniteBootleg.core.inventory.container.impl.ContainerImpl
import no.elg.infiniteBootleg.core.items.ToolItem
import no.elg.infiniteBootleg.core.main.Main
import no.elg.infiniteBootleg.core.net.ServerClient.Companion.sendServerBoundPacket
import no.elg.infiniteBootleg.core.net.serverBoundClientDisconnectPacket
import no.elg.infiniteBootleg.core.util.BlockUnitF
import no.elg.infiniteBootleg.core.util.INITIAL_BRUSH_SIZE
import no.elg.infiniteBootleg.core.util.INITIAL_INTERACT_RADIUS
import no.elg.infiniteBootleg.core.util.WorldCoord
import no.elg.infiniteBootleg.core.util.asWorldSeed
import no.elg.infiniteBootleg.core.util.chunkToWorld
import no.elg.infiniteBootleg.core.util.getStaticField
import no.elg.infiniteBootleg.core.util.launchOnBox2dSuspendable
import no.elg.infiniteBootleg.core.util.stringifyCompactLoc
import no.elg.infiniteBootleg.core.util.stringifyCompactLocWithChunk
import no.elg.infiniteBootleg.core.util.toAbled
import no.elg.infiniteBootleg.core.util.worldToChunk
import no.elg.infiniteBootleg.core.world.BroadaxeToolData
import no.elg.infiniteBootleg.core.world.ContainerElement
import no.elg.infiniteBootleg.core.world.FistToolData
import no.elg.infiniteBootleg.core.world.Material
import no.elg.infiniteBootleg.core.world.PickaxeToolData
import no.elg.infiniteBootleg.core.world.ReclaimerToolData
import no.elg.infiniteBootleg.core.world.Tool
import no.elg.infiniteBootleg.core.world.blocks.Block
import no.elg.infiniteBootleg.core.world.blocks.BlockShape
import no.elg.infiniteBootleg.core.world.box2d.ChunkBody
import no.elg.infiniteBootleg.core.world.box2d.WorldBody.Companion.Y_WORLD_GRAVITY
import no.elg.infiniteBootleg.core.world.box2d.extensions.body
import no.elg.infiniteBootleg.core.world.box2d.extensions.gravity
import no.elg.infiniteBootleg.core.world.box2d.extensions.isValid
import no.elg.infiniteBootleg.core.world.box2d.extensions.makeB2Vec2
import no.elg.infiniteBootleg.core.world.box2d.extensions.position
import no.elg.infiniteBootleg.core.world.box2d.extensions.sleepingEnabled
import no.elg.infiniteBootleg.core.world.box2d.extensions.userData
import no.elg.infiniteBootleg.core.world.chunks.Chunk.Companion.CHUNK_SIZE
import no.elg.infiniteBootleg.core.world.ecs.components.LocallyControlledComponent.Companion.locallyControlledComponent
import no.elg.infiniteBootleg.core.world.ecs.components.NameComponent.Companion.idAndName
import no.elg.infiniteBootleg.core.world.ecs.components.NameComponent.Companion.nameOrUnknown
import no.elg.infiniteBootleg.core.world.ecs.components.inventory.ContainerComponent
import no.elg.infiniteBootleg.core.world.ecs.components.inventory.ContainerComponent.Companion.containerComponentOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.inventory.ContainerComponent.Companion.containerOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.inventory.ContainerComponent.Companion.ownedContainerOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.inventory.HotbarComponent.Companion.selectedItemOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.required.PositionComponent.Companion.teleport
import no.elg.infiniteBootleg.core.world.ecs.components.tags.FlyingTag.Companion.ensureFlyingStatus
import no.elg.infiniteBootleg.core.world.ecs.components.tags.FlyingTag.Companion.flying
import no.elg.infiniteBootleg.core.world.ecs.components.tags.IgnorePlaceableCheckTag.Companion.ignorePlaceableCheck
import no.elg.infiniteBootleg.core.world.render.WorldRender.Companion.MAX_ZOOM
import no.elg.infiniteBootleg.core.world.render.WorldRender.Companion.MIN_ZOOM
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

private val logger = KotlinLogging.logger {}

private const val SETTLE_MILLIS = 10_000L

@Suppress("unused")
class ClientCommands : CommonCommands() {

  private val clientWorld: ClientWorld?
    get() = ClientMain.inst().world ?: run {
      logger.error { "Failed to find the current client world" }
      null
    }

  private fun localControlledPlayer(): Set<Entity>? {
    val world = clientWorld ?: return null
    return localControlledPlayer(world)
  }

  private fun localControlledPlayer(world: ClientWorld): Set<Entity>? {
    val world = clientWorld ?: return null
    val entities = world.controlledPlayerEntities
    if (entities.isEmpty()) {
      logger.error { "There is no local, controlled, player in this world" }
      return null
    }
    return entities
  }

  @HiddenCommand
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun ga() = giveAll()

  @CmdArgNames("quantity")
  @ConsoleDoc(description = "Give one of each element to player", paramDescriptions = ["Quantity to give, default 100"])
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun giveAll(quantity: Int = 100) {
    (Tool.normalTools + Material.normalMaterials).forEach { give(it::class.simpleName!!, quantity) }
  }

  @CmdArgNames("quantity")
  @ConsoleDoc(description = "Take a number of elements from the players inventory", paramDescriptions = ["Quantity to give, default 100"])
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun takeAll(quantity: Int = Int.MAX_VALUE) {
    val container = findPlayerContainer() ?: return
    container.clear()
    logger.info { "Took all items from the players inventory" }
  }

  private fun findPlayerContainer(): Container? {
    val entities = localControlledPlayer() ?: return null
    val player = entities.first()
    val container = player.containerOrNull ?: run {
      logger.error { "Player has no container" }
      return null
    }
    return container
  }

  private fun takeOrGive(
    elementName: String,
    quantity: Int,
    task: String,
    antiTask: String,
    func: (Container, ContainerElement) -> Unit
  ) {
    val container = findPlayerContainer() ?: return
    val element: ContainerElement = ContainerElement.valueOfOrNull(elementName) ?: run {
      logger.error { "Unknown container element '$elementName'" }
      return
    }
    if (quantity < 1) {
      logger.error { "Quantity must be at least 1, use '$antiTask' command to add items" }
      return
    }
    func(container, element)
  }

  @CmdArgNames("item")
  @ConsoleDoc(description = "Give a single item to player", paramDescriptions = ["Item to give"])
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun give(elementName: String) = give(elementName, 1)

  @CmdArgNames("item")
  @ConsoleDoc(description = "Take a single item from the player", paramDescriptions = ["Item to take"])
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun take(elementName: String) = take(elementName, 1)

  @CmdArgNames("item", "quantity")
  @ConsoleDoc(description = "Give item to player", paramDescriptions = ["Item to take", "Quantity to give, default 1"])
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun take(elementName: String, quantity: Int) {
    takeOrGive(elementName, quantity, "take", "give") { container, element ->
      val notRemoved = container.remove(element, quantity.toUInt(), allowStatefulRemoval = true)
      if (notRemoved == 0u) {
        logger.info { "Took $quantity ${element.displayName} from player" }
      } else {
        logger.info {
          val taken = quantity - notRemoved.toInt()
          "Failed to take $notRemoved ${element.displayName} from player, took $taken ${element.displayName} instead"
        }
      }
    }
  }

  @CmdArgNames("item", "quantity")
  @ConsoleDoc(description = "Give item to player", paramDescriptions = ["Item to give", "Quantity to give, default 1"])
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun give(elementName: String, quantity: Int) {
    takeOrGive(elementName, quantity, "give", "take") { container, element ->
      if (!container.isElementValid(element)) {
        logger.error { "Cannot give unhandable element '$elementName'" }
        return@takeOrGive
      }
      val item = element.toItem(stock = quantity.toUInt())
      val notAdded = container.add(item)
      if (notAdded.isEmpty()) {
        logger.info { "Gave player ${item.stock} ${element.displayName}" }
      } else {
        logger.error {
          val notGiven = notAdded.sumOf { it.stock }
          val given = item.stock - notGiven
          if (given == 0u) {
            "Failed to give player ${item.stock} ${element.displayName}"
          } else {
            "Managed to give player $given ${element.displayName}, failed to find room for $notGiven ${element.displayName}"
          }
        }
      }
    }
  }

  @ConsoleDoc(description = "Clear interface cache")
  fun clearInterfaces() {
    val world = clientWorld ?: return
    val removed = world.render.interfaceManager.clearInterfaces()
    logger.info { "Cleared cache of $removed interfaces" }
  }

  @CmdArgNames("color")
  @ConsoleDoc(description = "Set the color of the sky", paramDescriptions = ["Name of color"])
  fun skyColor(colorName: String) {
    val world = world ?: return
    val skylight = world.worldTime.baseColor
    try {
      val color = getStaticField(Color::class.java, colorName.uppercase(Locale.getDefault())) as Color
      skylight.set(color)
      logger.info { "Sky color changed to ${colorName.lowercase()} ($color)" }
    } catch (e: Exception) {
      logger.error { "Unknown color '$colorName'" }
    }
  }

  @ConsoleDoc(description = "Toggle rendering of lights")
  fun lights() {
    Settings.renderLight = !Settings.renderLight
    val world = world ?: return

    world.readChunks { readableChunks ->
      readableChunks.values.forEach {
        if (Settings.legacyLightingActive) {
          it.updateAllBlockLights()
        }
        it.dirty()
      }
    }
    logger.info {
      "Lighting is now ${Settings.renderLight.toAbled()}"
    }
  }

  @ConsoleDoc(description = "Toggle between the CPU (legacy, per block) and the GPU light renderer")
  fun lightRenderer() {
    Settings.lightRenderer = when (Settings.lightRenderer) {
      Settings.LightRenderer.CPU -> Settings.LightRenderer.GPU
      Settings.LightRenderer.GPU -> Settings.LightRenderer.CPU
    }
    world?.applyLightRendererToChunks()
    logger.info { "Light renderer is now ${Settings.lightRenderer}" }
  }

  @CmdArgNames("seconds", "columns")
  @ConsoleDoc(
    description = "Measure frame times with the CPU and the GPU light renderer, in a still scene and while blocks are placed and removed at the surface. " +
      "Turns vsync, the FPS cap, the HUD and the console off while it runs. Run it again to cancel",
    paramDescriptions = ["Seconds to measure each case, default 5", "Surface columns to place blocks in under stress, 0 for none, default 16"]
  )
  @CallOnThreadyType(ExecutionThread.RENDER)
  fun lightBench(seconds: Float = 5f, columns: Int = 16) {
    val screen = ClientMain.inst().screen
    if (screen !is WorldScreen) {
      logger.error { "Not currently in a world, cannot measure its light" }
      return
    }
    val benchmark = screen.world.render.lightBenchmark
    if (benchmark.isRunning) {
      benchmark.cancel()
      return
    }
    if (!Settings.renderLight) {
      logger.error { "Lights are off, turn them on with the lights command first" }
      return
    }
    if (seconds <= 0f) {
      logger.error { "Seconds must be above 0, got $seconds" }
      return
    }
    benchmark.start(seconds, columns, screen.hud)
  }

  @ConsoleDoc(description = "Compare the light the GPU drew with the CPU light model for every drawn block, and log the largest difference. Needs a still world")
  @CallOnThreadyType(ExecutionThread.RENDER)
  fun lightParity() {
    val world = clientWorld ?: return
    LightParityCheck.start(world)
  }

  @ConsoleDoc(description = "Compare the blocks drawn from data with the chunk textures, pixel by pixel and without light, for every loaded chunk in view")
  @CallOnThreadyType(ExecutionThread.RENDER)
  fun tileParity() {
    val world = clientWorld ?: return
    TileParityCheck.run(world.render)
  }

  @ConsoleDoc(description = "Toggle between drawing the blocks from data and from chunk textures. The CPU light renderer always uses chunk textures")
  @CallOnThreadyType(ExecutionThread.RENDER)
  fun blockData() {
    Settings.drawBlocksFromData = !Settings.drawBlocksFromData
    world?.redrawChunkTextures()
    logger.info { "Drawing blocks from data is now ${Settings.drawBlocksFromData.toAbled()}" }
  }

  @CmdArgNames("mode")
  @ConsoleDoc(
    description = "Log how long the GPU spends on the light pass, the chunk layer and the light composite, once a second",
    paramDescriptions = ["off, query (the GPU's own timer, read a frame later) or finish (glFinish around each section, which slows the frame down)"]
  )
  @CallOnThreadyType(ExecutionThread.RENDER)
  fun gpuTimers(modeName: String) {
    val world = clientWorld ?: return
    val mode = GpuTimingMode.entries.firstOrNull { it.name.equals(modeName, ignoreCase = true) } ?: run {
      logger.error { "Unknown GPU timing mode '$modeName', use one of ${GpuTimingMode.entries.joinToString { it.name.lowercase() }}" }
      return
    }
    val render = world.render
    if (render.lightBenchmark.isRunning) {
      logger.error { "The light benchmark is running and controls the GPU timers" }
      return
    }
    render.gpuTimers.mode = mode
    render.gpuTimers.logEachSecond = mode != GpuTimingMode.OFF
    logger.info { "GPU timers are now ${mode.name.lowercase()}" }
  }

  @ConsoleDoc(description = "Toggle flight for player")
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun fly() {
    val entities = localControlledPlayer() ?: return
    for (entity in entities) {
      val wasFlying: Boolean = entity.flying
      entity.flying = !wasFlying
      entity.ensureFlyingStatus()
      logger.info { "Player is now ${if (wasFlying) "not " else ""}flying" }
    }
  }

  @ConsoleDoc(description = "Toggles debug rendering of Box2D objects")
  fun debBox() {
    Settings.renderBox2dDebug = !Settings.renderBox2dDebug
    logger.info {
      "Debug rendering for Box2D is now ${Settings.renderBox2dDebug.toAbled()}"
    }
  }

  @ConsoleDoc(description = "Toggle drawShapes for box2d debug rendering")
  fun drawShapes() {
    val world = clientWorld ?: return
    val box2dDebugRenderer = world.render.box2DDebugRenderer.b2DebugDraw
    val bool = !box2dDebugRenderer.drawShapes()
    box2dDebugRenderer.drawShapes(bool)
    logger.info { "Box2D debug drawShapes is ${bool.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggle drawJoints for box2d debug rendering")
  fun drawJoints() {
    val world = clientWorld ?: return
    val box2dDebugRenderer = world.render.box2DDebugRenderer.b2DebugDraw
    val bool = !box2dDebugRenderer.drawJoints()
    box2dDebugRenderer.drawJoints(bool)
    logger.info { "Box2D debug drawJoint is ${bool.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggle drawJointExtras for box2d debug rendering")
  fun drawJointExtras() {
    val world = clientWorld ?: return
    val box2dDebugRenderer = world.render.box2DDebugRenderer.b2DebugDraw
    val bool = !box2dDebugRenderer.drawJointExtras()
    box2dDebugRenderer.drawJointExtras(bool)
    logger.info { "Box2D debug drawJointExtras is ${bool.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggle drawBounds for box2d debug rendering")
  fun drawBounds() {
    val world = clientWorld ?: return
    val box2dDebugRenderer = world.render.box2DDebugRenderer.b2DebugDraw
    val bool = !box2dDebugRenderer.drawBounds()
    box2dDebugRenderer.drawBounds(bool)
    logger.info { "Box2D debug drawBounds is ${bool.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggle drawBodyNames for box2d debug rendering")
  fun drawBodyNames() {
    val world = clientWorld ?: return
    val box2dDebugRenderer = world.render.box2DDebugRenderer.b2DebugDraw
    val bool = !box2dDebugRenderer.drawBodyNames()
    box2dDebugRenderer.drawBodyNames(bool)
    logger.info { "Box2D debug drawBodyNames is ${bool.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggle drawContactFeatures for box2d debug rendering")
  fun drawContactFeatures() {
    val world = clientWorld ?: return
    val box2dDebugRenderer = world.render.box2DDebugRenderer.b2DebugDraw
    val bool = !box2dDebugRenderer.drawContactFeatures()
    box2dDebugRenderer.drawContactFeatures(bool)
    logger.info { "Box2D debug drawContactFeatures is ${bool.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggle drawContactImpulses for box2d debug rendering")
  fun drawContactImpulses() {
    val world = clientWorld ?: return
    val box2dDebugRenderer = world.render.box2DDebugRenderer.b2DebugDraw
    val bool = !box2dDebugRenderer.drawContactImpulses()
    box2dDebugRenderer.drawContactImpulses(bool)
    logger.info { "Box2D debug drawContactImpulses is ${bool.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggle drawGraphColors for box2d debug rendering")
  fun drawGraphColors() {
    val world = clientWorld ?: return
    val box2dDebugRenderer = world.render.box2DDebugRenderer.b2DebugDraw
    val bool = !box2dDebugRenderer.drawGraphColors()
    box2dDebugRenderer.drawGraphColors(bool)
    logger.info { "Box2D debug drawGraphColors is ${bool.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggle drawIslands for box2d debug rendering")
  fun drawIslands() {
    val world = clientWorld ?: return
    val box2dDebugRenderer = world.render.box2DDebugRenderer.b2DebugDraw
    val bool = !box2dDebugRenderer.drawIslands()
    box2dDebugRenderer.drawIslands(bool)
    logger.info { "Box2D debug drawIslands is ${bool.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggle drawMass for box2d debug rendering")
  fun drawMass() {
    val world = clientWorld ?: return
    val box2dDebugRenderer = world.render.box2DDebugRenderer.b2DebugDraw
    val bool = !box2dDebugRenderer.drawMass()
    box2dDebugRenderer.drawMass(bool)
    logger.info { "Box2D debug drawMass is ${bool.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggle drawFrictionImpulses for box2d debug rendering")
  fun drawFrictionImpulses() {
    val world = clientWorld ?: return
    val box2dDebugRenderer = world.render.box2DDebugRenderer.b2DebugDraw
    val bool = !box2dDebugRenderer.drawFrictionImpulses()
    box2dDebugRenderer.drawFrictionImpulses(bool)
    logger.info { "Box2D debug drawFrictionImpulses is ${bool.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggles debug rendering of chunk bounds")
  fun renderChunkBorders() {
    Settings.renderChunkBounds = !Settings.renderChunkBounds
    logger.info { "Debug rendering of chunks is now ${Settings.renderChunkBounds.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggles debug rendering of chunk updates")
  fun debChuUpd() {
    Settings.renderChunkUpdates = !Settings.renderChunkUpdates
    logger.info { "Debug rendering of chunk updates is now ${Settings.renderChunkUpdates.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggles debug rendering of block light updates")
  fun debLitUpd() {
    Settings.renderBlockLightUpdates = !Settings.renderBlockLightUpdates
    logger.info { "Debug rendering of block light updates is now ${Settings.renderBlockLightUpdates.toAbled()}" }
  }

  @ConsoleDoc(description = "Toggles debug rendering of entity lighting")
  fun debEntLit() {
    Settings.debugEntityLight = !Settings.debugEntityLight
    logger.info {
      "Debug rendering of entity light is now ${Settings.debugEntityLight.toAbled()}"
    }
    if (Settings.debugEntityLight) {
      logger.info { "A white box is rendered over the block each entity source their brightness from" }
    }
  }

  @ConsoleDoc(description = "Toggles debug rendering of block lighting")
  fun debBlkLit() {
    Settings.debugBlockLight = !Settings.debugBlockLight
    logger.info {
      "Debug rendering of block light is now ${Settings.debugBlockLight.toAbled()}"
    }
    if (Settings.debugBlockLight) {
      logger.info { "A red box is rendered over the luminescent blocks and a yellow box represents the skylight each block source their brightness from" }
    }
  }

  @ConsoleDoc(description = "Toggles debug rendering of the GPU light opacity texture")
  fun debLitOpacity() {
    Settings.debugGpuLightOpacity = !Settings.debugGpuLightOpacity
    logger.info {
      "Debug rendering of the GPU light opacity texture is now ${Settings.debugGpuLightOpacity.toAbled()}"
    }
    if (Settings.debugGpuLightOpacity) {
      logger.info { "Red is how much light each block blocks and green is open sky. Only visible with the GPU light renderer (see the lightRenderer command)" }
    }
  }

  @ConsoleDoc(description = "Toggles debug rendering of the raw GPU light, before tone mapping")
  fun debLitAccum() {
    Settings.debugGpuLightAccumulation = !Settings.debugGpuLightAccumulation
    logger.info {
      "Debug rendering of the raw GPU light is now ${Settings.debugGpuLightAccumulation.toAbled()}"
    }
    if (Settings.debugGpuLightAccumulation) {
      logger.info {
        "Black is no light, light above 1 is clipped to white. Open sky is skipped (black), the composite lights it fully. Only visible with the GPU light renderer (see the lightRenderer command)"
      }
    }
  }

  @ConsoleDoc(description = "Toggles smoothed camera movement when following a player")
  fun lerp() {
    Settings.enableCameraFollowLerp = !Settings.enableCameraFollowLerp
    logger.info {
      "Camera leap is now " + Settings.enableCameraFollowLerp.toAbled()
    }
  }

  @CmdArgNames("x", "y")
  @ConsoleDoc(description = "Teleport to given world coordinate", paramDescriptions = ["World x coordinate", "World y coordinate"])
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun tp(worldX: Float, worldY: Float) {
    val world = clientWorld ?: return
    val entities = localControlledPlayer(world) ?: return
    world.loadChunk(worldX.worldToChunk(), worldY.worldToChunk())
    world.render.lookAt(worldX, worldY) // Do not lerp when teleporting
    entities.forEach { it.teleport(worldX, worldY, killVelocity = true) }
    logger.info { "Teleported entity to ${stringifyCompactLoc(worldX, worldY)}" }
  }

  @ConsoleDoc(description = "Teleport the camera to the pointer location")
  fun lookAt() {
    val mouseLocator = ClientMain.inst().mouseLocator
    lookAt(mouseLocator.mouseWorldX, mouseLocator.mouseWorldY)
  }

  @CmdArgNames("x", "y")
  @ConsoleDoc(description = "Teleport the camera to given world coordinate", paramDescriptions = ["World x coordinate", "World y coordinate"])
  @CallOnThreadyType(ExecutionThread.RENDER)
  fun lookAt(worldX: Float, worldY: Float) {
    val clientWorld = clientWorld ?: return
    clientWorld.render.lookAt(worldX, worldY)
    logger.info { "Teleported camera to ${stringifyCompactLoc(worldX, worldY)}" }
  }

  @CmdArgNames("mode")
  @ConsoleDoc(description = "Toggle how much information to show", paramDescriptions = ["block, debug, graph, mindebug, or none"])
  fun hud(modusName: String) {
    val screen = ClientMain.inst().screen
    if (screen !is WorldScreen) {
      logger.error { "Not currently in a world, cannot change hud" }
      return
    }
    val hud: HUDRenderer = screen.hud
    val mode = when (modusName) {
      "block" -> HUDRenderer.DISPLAY_CURRENT_BLOCK
      "mindebug" -> HUDRenderer.DISPLAY_MINIMAL_DEBUG
      "debug" -> HUDRenderer.DISPLAY_DEBUG
      "graph" -> HUDRenderer.DISPLAY_GRAPH_FPS
      "none" -> HUDRenderer.DISPLAY_NOTHING
      else -> -1
    }
    if (mode < 0) {
      logger.error { "Unknown HUD modus '$modusName'" }
    } else if (mode == 0) {
      hud.displayNothing()
    } else {
      hud.toggleMode(mode)
    }
  }

  @CmdArgNames("zoom level")
  @ConsoleDoc(description = "Change the zoom level of the world camera", paramDescriptions = ["The new zoom level must be between $MIN_ZOOM and $MAX_ZOOM"])
  @CallOnThreadyType(ExecutionThread.RENDER)
  fun zoom(zoom: Float) = zoom(zoom, limit = false)

  @CmdArgNames("zoom level", "limit")
  @ConsoleDoc(
    description = "Change the zoom level of the world camera",
    paramDescriptions = ["The new zoom level must be between $MIN_ZOOM and $MAX_ZOOM (if limited)", "Whether to limit the zoom level"]
  )
  @CallOnThreadyType(ExecutionThread.RENDER)
  fun zoom(zoom: Float, limit: Boolean) {
    val clientWorld = clientWorld ?: return
    val render = clientWorld.render
    render.camera.zoom = zoom.let {
      if (limit) {
        it.coerceIn(MIN_ZOOM, MAX_ZOOM)
      } else {
        it
      }
    }
    render.update()
    logger.info { "Zoom level is now ${render.camera.zoom}" }
  }

  @ConsoleDoc(description = "Get the interaction radius for the held tool")
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun interactionRadius(): BlockUnitF {
    val entities = localControlledPlayer() ?: return INITIAL_INTERACT_RADIUS
    for (entity in entities) {
      val value = entity.selectedItemOrNull as? ToolItem<*> ?: run {
        logger.info { "Player ${entity.nameOrUnknown} is not holding a tool" }
        continue
      }
      val interactionRadius = value.data.interactionRadius
      logger.info { "Interaction size for player ${entity.nameOrUnknown} is $interactionRadius" }
      return interactionRadius
    }
    return INITIAL_INTERACT_RADIUS
  }

  @ConsoleDoc(description = "Get the brush sizes")
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun brush(): BlockUnitF {
    val entities = localControlledPlayer() ?: return INITIAL_BRUSH_SIZE
    for (entity in entities) {
      val value = entity.selectedItemOrNull as? ToolItem<*> ?: run {
        logger.info { "Player ${entity.nameOrUnknown} is not holding a tool" }
        continue
      }
      val brushSize = when (val data = value.data) {
        is PickaxeToolData -> data.brushRadius
        is ReclaimerToolData -> data.brushRadius
        is BroadaxeToolData -> data.brushMajorAxisSize
        is FistToolData -> INITIAL_BRUSH_SIZE
      }
      logger.info { "Brush size for player ${entity.nameOrUnknown} is $brushSize" }
      return brushSize
    }
    return INITIAL_BRUSH_SIZE
  }

  @CmdArgNames("size")
  @ConsoleDoc(description = "Set the brush size of the mouse", paramDescriptions = ["New brush size, positive integer"])
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun brush(newBrushSize: BlockUnitF) {
    val entities = localControlledPlayer() ?: return
    if (newBrushSize < 1) {
      logger.error { "Brush size must be at least 1" }
      return
    }
    for (entity in entities) {
      val item = entity.selectedItemOrNull as? ToolItem<*> ?: run {
        logger.info { "Player ${entity.nameOrUnknown} is not holding a tool" }
        continue
      }

      @Suppress("UNCHECKED_CAST")
      val toolData = when (val data = item.data) {
        is PickaxeToolData -> data.brushRadius = newBrushSize

        is ReclaimerToolData -> data.brushRadius = newBrushSize

        is BroadaxeToolData -> data.brushMajorAxisSize = newBrushSize

        is FistToolData -> {
          logger.error { "Cannot change brush size of hands" }
          return
        }
      }

      logger.info { "New brush size is now $newBrushSize" }
    }
  }

  @CmdArgNames("interactionRadius")
  @ConsoleDoc(description = "Set the interact radius from the player", paramDescriptions = ["New interact radius, positive integer"])
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun interactionRadius(interactionRadius: BlockUnitF) {
    val entities = localControlledPlayer() ?: return
    if (interactionRadius < 1) {
      logger.error { "Interact radius must be at least 1" }
      return
    }

    for (entity in entities) {
      val item = entity.selectedItemOrNull as? ToolItem<*> ?: run {
        logger.info { "Player ${entity.nameOrUnknown} is not holding a tool" }
        continue
      }

      @Suppress("UNCHECKED_CAST")
      val toolData = when (val data = item.data) {
        is PickaxeToolData -> data.interactionRadius = interactionRadius

        is ReclaimerToolData -> data.interactionRadius = interactionRadius

        is BroadaxeToolData -> data.interactionRadius = interactionRadius

        is FistToolData -> {
          logger.error { "Cannot change interaction radius of hands" }
          return
        }
      }

      logger.info { "New interaction radius is now $interactionRadius" }
    }
  }

  @ConsoleDoc(description = "Set the interact radius from the player")
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun instantBreak() {
    val entities = localControlledPlayer() ?: return
    for (entity in entities) {
      val locallyControlledComponent = entity.locallyControlledComponent
      locallyControlledComponent.instantBreak = !locallyControlledComponent.instantBreak
      logger.info { "Instant break for ${entity.idAndName} is now ${locallyControlledComponent.instantBreak.toAbled()}" }
    }
  }

  @ConsoleDoc(description = "Toggle whether a player can place blocks disconnected from other blocks")
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun placeCheck() {
    val entities = localControlledPlayer() ?: return
    for (entity in entities) {
      val wasIgnoring: Boolean = entity.ignorePlaceableCheck
      entity.ignorePlaceableCheck = !wasIgnoring
      logger.info { "Place check is now ${wasIgnoring.toAbled()}" }
    }
  }

  @ConsoleDoc(description = "Toggle vsync")
  @CmdArgNames("enable")
  fun vsync(enable: Boolean) {
    Gdx.graphics.setVSync(enable)
    logger.info { "VSync is now ${enable.toAbled()}" }
  }

  @ConsoleDoc(description = "Set max FPS, if < 0 there is no limit. ")
  @CmdArgNames("fps")
  fun maxFPS(fps: Int) {
    Gdx.graphics.setForegroundFPS(fps)
    logger.info { "Max foreground fps is now $fps" }
  }

  @ConsoleDoc(description = "Go back to the main menu")
  fun logout() = disconnect()

  @ConsoleDoc(description = "Go back to the main menu")
  fun quit() = disconnect()

  @ConsoleDoc(description = "Go back to the main menu")
  fun disconnect() {
    ClientMain.inst().serverClient?.sendServerBoundPacket { serverBoundClientDisconnectPacket("Disconnect command") }
    if (Main.isAuthoritative) {
      world?.save()
    }
    info = "Disconnected"
    schedule(50f / 1000f) { ClientMain.inst().screen = MainMenuScreen }
  }

  @ConsoleDoc(description = "Switch inventory of player", paramDescriptions = ["The inventory to use, can be 'autosort' or 'container'"])
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun inv(invType: String) {
    val entities = localControlledPlayer() ?: return
    val player = entities.first()
    val oldOwnedContainer = player.ownedContainerOrNull?.also { player.closeContainer() }

    val newContainer: Container = when (invType.lowercase(Locale.getDefault())) {
      "autosort", "as" -> AutoSortedContainer("Auto Sorted Inventory")

      "container", "co" -> ContainerImpl("Inventory")

      else -> {
        logger.error { "Unknown storage type '$invType'" }
        return
      }
    }

    if (oldOwnedContainer != null) {
      val oldContent = oldOwnedContainer.container.content.filterNotNull().toTypedArray()
      newContainer.add(*oldContent)
    }
    val owner = oldOwnedContainer?.owner ?: ContainerOwner.from(player)
    player.containerComponentOrNull = ContainerComponent(OwnedContainer(owner, newContainer))
    logger.info { "New inventory '${newContainer.name}' is ${newContainer::class.simpleName}" }
  }

  private fun matTest(delayMillis: Long, action: (world: ClientWorld, x: WorldCoord, y: WorldCoord) -> Unit) {
    val world = clientWorld ?: return
    val dx = 2
    val dy = -1
    val chunkXs = world.render.chunksInView.run { (horizontalStart + dx).chunkToWorld(0) until (horizontalEnd - dx).chunkToWorld(CHUNK_SIZE) }
    // This is the very top y coord of the loaded in chunks, do not add material above it, unless you want to load chunks
    val y = (world.render.chunksInView.verticalEnd + dy).chunkToWorld(CHUNK_SIZE - 1)
    world.launchOnBox2dSuspendable {
      for (x in chunkXs) {
        coroutineScope {
          action(world, x, y)
        }
        delay(delayMillis.milliseconds)
      }
      logger.info { "All blocks are placed, comparing the light in $SETTLE_MILLIS ms" }
      delay(SETTLE_MILLIS.milliseconds)
      ThreadType.RENDER.launchOrRun(::lightParity)
    }
  }

  fun torchTest(delayMillis: Long = 50) =
    matTest(delayMillis) { world, x, y ->
      world.setBlock(x, y, Material.Sand, prioritize = true)
      world.setBlock(x, y - 10, Material.Torch, prioritize = true)
    }

  fun sandTest(delayMillis: Long = 50) =
    matTest(delayMillis) { world, x, y ->
      world.setBlock(x, y, Material.Sand, prioritize = true)
    }

  fun airTest(delayMillis: Long = 50) =
    matTest(delayMillis) { world, x, y ->
      world.removeBlock(x, y, prioritize = true)
    }

  @ConsoleDoc(
    description = "Load the given world, this will load a non-transient world",
    paramDescriptions = ["Load a single player world from the given seed"]
  )
  @CmdArgNames("worldSeed")
  @CallOnThreadyType(ExecutionThread.RENDER)
  fun loadWorld(worldSeed: String) = loadWorld(worldSeed, false)

  @ConsoleDoc(
    description = "Load the given world",
    paramDescriptions = ["Load a single player world from the given seed", "Whether to force the world to be transient"]
  )
  @CmdArgNames("worldSeed", "forceTransient")
  @CallOnThreadyType(ExecutionThread.RENDER)
  fun loadWorld(worldSeed: String, forceTransient: Boolean) {
    val seed = worldSeed.asWorldSeed()

    ClientMain.inst().screen = MainMenuScreen
    loadSingleplayerWorld(worldSeed.asWorldSeed(), forceTransient = forceTransient)
  }

  @ConsoleDoc(
    description = "Find all entities in the chunk under the mouse pointer"
  )
  fun entInChunk() {
    val world = clientWorld ?: return
    val mouseLocator = ClientMain.inst().mouseLocator
    mouseLocator.update(world)
    entInChunk(mouseLocator.mouseBlockX.worldToChunk(), mouseLocator.mouseBlockY.worldToChunk())
  }

  @CallOnThreadyType(ExecutionThread.RENDER)
  fun b2dam() = b2dAtMouse()

  @CallOnThreadyType(ExecutionThread.RENDER)
  fun b2dAtMouse() {
    val world = clientWorld ?: return
    val mouseLocator = ClientMain.inst().mouseLocator
    mouseLocator.update(world)

    val worldX = mouseLocator.mouseWorldX
    val worldY = mouseLocator.mouseWorldY

    logger.info {
      "Mouse pos exact: ${stringifyCompactLoc(worldX, worldY)}, block: ${stringifyCompactLoc(mouseLocator.mouseBlockX, mouseLocator.mouseBlockY)}"
    }

    fun entityInfo(userdata: Any?): String {
      val entityName = (userdata as? Entity)?.let { "Entity ${it.idAndName}" }
      val chunkBody = (userdata as? ChunkBody)?.let { "Chunk body @ ${stringifyCompactLoc(it.chunk)}" }
      val block = (userdata as? Block)?.let { "Block @ ${stringifyCompactLocWithChunk(it)} (local ${stringifyCompactLoc(it.localX, it.localY)})" }
      return entityName ?: chunkBody ?: block ?: userdata?.toString() ?: "null"
    }

    ThreadType.PHYSICS.launchOrRun(world) {
      world.worldBody.overlapAABB(worldX - 0.5f, worldY - 0.5f, 1f, 1f) { shapeId ->
        if (shapeId.isValid) {
          logger.info { stringifyCompactLoc(shapeId.body.position) }
          logger.info { "  shape data: ${entityInfo(shapeId.userData)}" }
          logger.info { "  body data: ${entityInfo(shapeId.body.userData)}" }
        }
      }
    }
  }

  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun iam() {
    actionOnHoveringBlockEntity { worldX, worldY, block ->
      val entity = block.entity ?: let {
        logger.info { "No block entity at ${stringifyCompactLoc(worldX, worldY)}" }
        return@actionOnHoveringBlockEntity
      }
      inspect(entity)
    }
  }

  @CallOnThreadyType(ExecutionThread.PHYSICS)
  fun iam(componentName: String) {
    actionOnHoveringBlockEntity { worldX, worldY, block ->
      val entity = block.entity ?: let {
        logger.info { "No block entity at ${stringifyCompactLoc(worldX, worldY)}" }
        return@actionOnHoveringBlockEntity
      }
      inspect(entity, componentName)
    }
  }

  fun actionOnHoveringBlockEntity(action: (WorldCoord, WorldCoord, Block) -> Unit) {
    val world = clientWorld ?: return
    val mouseLocator = ClientMain.inst().mouseLocator
    mouseLocator.update(world)

    val worldX = mouseLocator.mouseBlockX
    val worldY = mouseLocator.mouseBlockY

    world.actionOnBlock(worldX, worldY, loadChunk = false) { lx, ly, maybeChunk ->
      val chunk = maybeChunk ?: let {
        logger.error { "Failed to get the chunk at ${stringifyCompactLoc(worldX, worldY)}" }
        return
      }
      val block = chunk.getBlock(lx, ly)
      action(worldX, worldY, block)
    }
  }

  @AuthoritativeOnly
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  @ConsoleDoc(
    description = "Set the vertical gravity of the world",
    paramDescriptions = ["The gravity to set, defaults to $Y_WORLD_GRAVITY"]
  )
  @CmdArgNames("gravityY")
  fun gravity(gravityY: Float = Y_WORLD_GRAVITY) {
    val world = clientWorld ?: return
    val box2dWorld = world.worldBody.box2dWorld
    // awaken all entities to make sure they act on the changed gravity
    box2dWorld.sleepingEnabled = false
    box2dWorld.gravity = makeB2Vec2(0, gravityY)
    box2dWorld.sleepingEnabled = true
    logger.info { "World Y gravity changed to $gravityY" }
  }

  @AuthoritativeOnly
  @CallOnThreadyType(ExecutionThread.PHYSICS)
  @ConsoleDoc(
    description = "Place a stair-shaped block at the given world coords",
    paramDescriptions = [
      "Material name (e.g. stone, brick, dirt)",
      "Stair orientation: NE, NW, SE, SW (the cut quadrant), or FULL for a normal block",
      "World x coordinate",
      "World y coordinate"
    ]
  )
  @CmdArgNames("material", "shape", "x", "y")
  fun placeStair(materialName: String, shapeName: String, x: WorldCoord, y: WorldCoord) {
    val world = clientWorld ?: return
    val material = Material.valueOfOrNull(materialName) ?: run {
      logger.error { "Unknown material '$materialName'" }
      return
    }
    val rawShape = runCatching { BlockShape.valueOf(shapeName.uppercase(Locale.ROOT)) }
      .getOrElse {
        runCatching { BlockShape.valueOf("STAIR_${shapeName.uppercase(Locale.ROOT)}") }.getOrNull()
      } ?: run {
      logger.error { "Unknown stair shape '$shapeName'. Use FULL, NE, NW, SE, SW (or STAIR_NE etc.)" }
      return
    }
    if (rawShape.isStair && !material.canFormStair) {
      logger.error { "Material '$materialName' cannot form a stair" }
      return
    }
    val chunkX = x.worldToChunk()
    val chunkY = y.worldToChunk()
    val chunk = world.getChunk(chunkX, chunkY, load = true) ?: run {
      logger.error { "Failed to load chunk at ${stringifyCompactLoc(chunkX, chunkY)}" }
      return
    }
    val localX = x - chunkX.chunkToWorld()
    val localY = y - chunkY.chunkToWorld()
    val block = material.createBlock(world, chunk, localX, localY, shape = rawShape) ?: run {
      logger.error { "Failed to create $material block at ${stringifyCompactLoc(x, y)}" }
      return
    }
    chunk.setBlock(localX, localY, block, updateTexture = true, prioritize = true, sendUpdatePacket = true)
    logger.info { "Placed $material with shape $rawShape at ${stringifyCompactLoc(x, y)}" }
  }
}
