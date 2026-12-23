package no.elg.infiniteBootleg.client.screens.hud

import com.badlogic.gdx.box2d.structs.b2DebugDraw
import com.badlogic.gdx.scenes.scene2d.Stage
import kotlinx.coroutines.withContext
import ktx.scene2d.Scene2dDsl
import ktx.scene2d.vis.visTable
import no.elg.infiniteBootleg.client.main.ClientMain
import no.elg.infiniteBootleg.client.util.IBVisWindow
import no.elg.infiniteBootleg.client.util.ibVisWindowClosed
import no.elg.infiniteBootleg.client.util.setIBDefaults
import no.elg.infiniteBootleg.client.world.render.FuturePositionRenderer
import no.elg.infiniteBootleg.client.world.world.ClientWorld
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.events.api.EventManager
import no.elg.infiniteBootleg.core.events.api.EventsTracker
import no.elg.infiniteBootleg.core.inventory.container.InterfaceId
import no.elg.infiniteBootleg.core.util.INITIAL_INSTANT_BREAK
import no.elg.infiniteBootleg.core.util.launchOnAsyncSuspendable
import no.elg.infiniteBootleg.core.world.chunks.Chunk
import no.elg.infiniteBootleg.core.world.chunks.TexturedChunk
import no.elg.infiniteBootleg.core.world.ecs.components.LocallyControlledComponent.Companion.locallyControlledComponentOrNull
import no.elg.infiniteBootleg.core.world.ecs.components.tags.IgnorePlaceableCheckTag.Companion.ignorePlaceableCheck
import no.elg.infiniteBootleg.core.world.render.WorldRender.Companion.MAX_ZOOM

const val DEBUG_MENU_ID: InterfaceId = "Debug Menu"

fun Stage.addDebugOverlay(world: ClientWorld, staffMenu: IBVisWindow): IBVisWindow {
  val debugWindows = mutableListOf<IBVisWindow>()
  val onAnyElementChanged: MutableList<suspend () -> Unit> = mutableListOf()
  debugWindows += staffMenu
  val debugMenu = world.ibVisWindowClosed(DEBUG_MENU_ID) {
    closeOnEscape()

    visTable {
      setIBDefaults()

      @Scene2dDsl
      fun sep() = aSeparator()

      section {
        toggleableDebugButton(
          "General debug",
          "Handles whether to log debug messages and\nsmaller debug features without a dedicated debug option",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = Settings::debug,
          onToggle = ClientMain.inst().console.exec::debug
        )
        toggleableDebugButton(
          "Render chunks borders",
          "Render an outline around each chunk",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = Settings::renderChunkBounds,
          onToggle = ClientMain.inst().console.exec::renderChunkBorders
        )
        toggleableDebugButton(
          "Render chunk updates",
          """Flash a chunk when a chunks texture changes
            |* Yellow - Chunk is prioritized for rendering
            |* Red    - Chunk is not prioritized for rendering
          """.trimMargin(),
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = Settings::renderChunkUpdates,
          onToggle = ClientMain.inst().console.exec::debChuUpd
        )
        toggleableDebugButton(
          "Render entity markers",
          "Render entity block markers, a block to connect entities which represent a block as a temporary marker in the block world",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::debugEntityMarkerBlocks
        )
      }

      section {
        toggleableDebugButton(
          "Render invisible blocks",
          "Render invisible blocks (e.g., air and doors) as cute little clouds",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::renderInvisibleBlocks
        )
        toggleableDebugButton(
          "Validate families",
          "Whether entity families should be validated. If invalid the entity will not be added to the entity engine",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::validateEntityFamilies
        )
        toggleableDebugButton(
          "Render top block changes",
          "Render changes to the top block of a chunk column",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::renderTopBlockChanges
        )

        toggleableDebugButton(
          "UI debug",
          "Toggles debugging for scene 2d",
          onAnyElementChanged = onAnyElementChanged,
          // cant use property here, as kotlin no longer support accessing methods named the same as the synthetic property
          booleanGetter = { this@addDebugOverlay.isDebugAll },
          onToggle = { this@addDebugOverlay.isDebugAll = !this@addDebugOverlay.isDebugAll }
        )
      }

      // Lights
      section {
        toggleableDebugButton(
          "Render entity lighting",
          "Render a small dot at the block the entity's light level is calculated from",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = Settings::debugEntityLight,
          onToggle = ClientMain.inst().console.exec::debEntLit
        )
        toggleableDebugButton(
          "Render block lighting",
          """Render an overlay which displays which blocks the light level of the block under the mouse is calculated. 
              |A red overlay denotes a luminescent block, while a yellow overlay denotes the skylight is the source of the light.
          """.trimMargin(),
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = Settings::debugBlockLight,
          onToggle = ClientMain.inst().console.exec::debBlkLit
        )
        toggleableDebugButton(
          "Render light updates",
          "Render a small dot over blocks with new lighting",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = Settings::renderBlockLightUpdates,
          onToggle = ClientMain.inst().console.exec::debLitUpd
        )
        toggleableDebugButton(
          "Render lights",
          "Whether to render light at all. Will break lighting information if the world is updated with this off",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = Settings::renderLight,
          onToggle = ClientMain.inst().console.exec::lights
        )
      }
      section {
        toggleableDebugButton(
          "Recalculate lights",
          "Recalulate all lights in the world and re-render the chunks",
          "toggle-menu-button",
          onAnyElementChanged,
          { false },
          {
            world.recalculateLights()
          }
        )
        toggleableDebugButton(
          "Recalculate topblock lights",
          "Recalulate the top most block in the world",
          "toggle-menu-button",
          onAnyElementChanged,
          { false },
          {
            world.render.chunkColumnsInView.forEach {
              launchOnAsyncSuspendable {
                for (localX in 0 until Chunk.CHUNK_SIZE) {
                  world.getChunkColumn(it).updateTopBlockWithoutHint(localX)
                }
              }
            }
          }
        )
        toggleableDebugButton(
          "Render all chunks",
          "Re-render the texture of all loaded chunks in the world",
          "toggle-menu-button",
          onAnyElementChanged,
          { false },
          {
            world.readChunks { readableChunks ->
              readableChunks.values.filterIsInstance<TexturedChunk>().forEach { it.queueForRendering(false) }
            }
          }
        )
        toggleableDebugButton(
          "Show staff creator",
          "Show the staff creator overlay",
          "toggle-menu-button",
          onAnyElementChanged,
          { false },
          {
            staffMenu.show(this@addDebugOverlay, true)
            staffMenu.toFront()
          }
        )
      }
      section {
        toggleableDebugButton(
          "Render leaf decay",
          "Render each block checked for leaf decay",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::renderLeafDecay
        )
        toggleableDebugButton(
          "Render closest block to chunk",
          "Render which block in the current players chunk is closes to the block pointed at",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::renderClosestBlockToPlayerChunk
        )
        toggleableDebugButton(
          "Render top block",
          """Render top blocks in chunk columns. 
            |Solid = green, 
            |light = blue 
            |both = cyan
          """.trimMargin(),
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::renderTopBlocks
        )
        toggleableDebugButton(
          "Render grounded touching block",
          """Render the blocks the player is touching
            | Colors are combined when touching with multiple parts
            |* Red = touching with arms
            |* Blue = touching with feet
            |* Green = touching with a hole detector
          """.trimMargin(),
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::renderGroundedTouchingBlocks
        )
      }

      section {
        toggleableDebugButton(
          "Render pos difference",
          """Render the difference between ashley, server, and box2d position
            |* Red = ashley position
            |* Green = last sent server position
            |* Blue = box2d position
          """.trimMargin(),
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::renderEntityPosDifference
        )
        floatSpinner("light intens. mul.", Settings::lightIntensityMultiplier, 0f, 10f, 0.1f, 1, onAnyElementChanged) { it ->
          Settings.lightIntensityMultiplier = it
          world.recalculateLights()
        }
        toggleableDebugButton(
          "Light intensity compensation",
          "If the color of the light should be compensated based on the 'energy' of the light, which is the intensity before color is applied.",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::lightColorEnergyCompensation
        ) {
          world.recalculateLights()
        }
        toggleableDebugButton(
          "Light occlusion",
          "Toggle whether light occlusion is enabled",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::lightOcclusion
        ) {
          world.recalculateLights()
        }
      }
      section {
        toggleableDebugButton(
          "Render entities at mouse AABB",
          "Render an outline of the Axis Aligned Bounding Box of where an entity is considered to be at.",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::debugEntityAtMouseInputEvent
        )

        toggleableDebugButton(
          "GPU light renderer",
          "Render light on the GPU instead of the legacy per-block CPU light. The CPU light is kept to compare results",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = { Settings.lightRenderer == Settings.LightRenderer.GPU },
          onToggle = ClientMain.inst().console.exec::lightRenderer
        )

        toggleableDebugButton(
          "Render GPU light opacity",
          "Render the opacity texture the GPU light is calculated from. Red is how much light a block blocks, green is open sky. Only visible with the GPU light renderer",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::debugGpuLightOpacity
        )

        toggleableDebugButton(
          "Render raw GPU light",
          "Render the GPU light of every subcell before tone mapping, without the world. Black is no light, light above 1 is clipped to white. Open sky is skipped (black), the composite lights it fully. Only visible with the GPU light renderer",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::debugGpuLightAccumulation
        )
      }
      section {
        toggleableDebugButton(
          "GPU light pass every frame",
          "Calculate the GPU light every frame, also when nothing it is made from changed. If the light changes when this is turned on, the light was stale. Only used by the GPU light renderer",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::gpuLightAlwaysAccumulate
        )
        toggleableDebugButton(
          "Draw blocks from data",
          "Draw the blocks straight from the world's data instead of from chunk textures. The CPU light renderer always uses chunk textures",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = Settings::drawBlocksFromData,
          onToggle = ClientMain.inst().console.exec::blockData
        )
        // Room for 2 more
      }

      sep()
      // Future positions renderers
      section {
        toggleableDebugButton(
          "Render future positions",
          "Render the N future position of spell entities",
          onAnyElementChanged = onAnyElementChanged,
          property = FuturePositionRenderer::enabled
        )
        toggleableDebugButton(
          "Check collisions",
          "Will stop rendering if a point is inside a block",
          onAnyElementChanged = onAnyElementChanged,
          property = FuturePositionRenderer::collisionCheck
        )

        intSpinner(
          name = "Number of steps",
          srcValueGetter = FuturePositionRenderer::numberOfStepsToSee,
          min = 1f,
          max = 256f,
          step = 8f,
          decimals = 0,
          onAnyElementChanged = onAnyElementChanged,
          onChange = FuturePositionRenderer::numberOfStepsToSee::set
        )
      }

      sep()
      // Player related debug controls
      section {
        suspendedToggleableDebugButton(
          "Ignore place check",
          "Whether to ignore the placeable check when placing blocks. This is useful for debugging and building",
          onAnyElementChanged = onAnyElementChanged,
          onToggle = ClientMain.inst().console.exec::placeCheck,
          booleanGetter = {
            withContext(world.box2dCoroutineDispatcher) {
              world.controlledPlayerEntities.any { it.ignorePlaceableCheck }
            }
          }
        )
        suspendedToggleableDebugButton(
          "Instant break",
          "Whether to instantly break blocks instead of slowly mining them",
          onAnyElementChanged = onAnyElementChanged,
          onToggle = ClientMain.inst().console.exec::instantBreak,
          booleanGetter = {
            withContext(world.box2dCoroutineDispatcher) {
              world.controlledPlayerEntities.map { it.locallyControlledComponentOrNull }.firstOrNull()?.instantBreak ?: INITIAL_INSTANT_BREAK
            }
          }
        )
        suspendedFloatSpinner(
          name = "Brush size",
          min = 1f,
          max = 64f,
          step = 0.25f,
          decimals = 2,
          onAnyElementChanged = onAnyElementChanged,
          onChange = ClientMain.inst().console.exec::brush,
          srcValueGetter = {
            withContext(world.box2dCoroutineDispatcher) {
              ClientMain.inst().console.exec.brush().coerceAtLeast(1f)
            }
          }
        )
        suspendedFloatSpinner(
          name = "Reach radius",
          min = 1f,
          max = 512f,
          step = 1f,
          decimals = 0,
          onAnyElementChanged = onAnyElementChanged,
          onChange = ClientMain.inst().console.exec::interactionRadius,
          srcValueGetter = {
            withContext(world.box2dCoroutineDispatcher) {
              ClientMain.inst().console.exec.interactionRadius().coerceAtLeast(1f)
            }
          }
        )
      }

      section {
        val zoomValueGetter: () -> Float = { ClientMain.inst().world?.render?.camera?.zoom ?: 1f }
        floatSlider("Zoom", zoomValueGetter, 0.1f, MAX_ZOOM * 5, 0.1f, onAnyElementChanged) {
          val clientWorld = ClientMain.inst().world ?: return@floatSlider
          clientWorld.render.camera.zoom = it
          clientWorld.render.update()
        }
        intSpinner(
          name = "Max chunks to render each frame",
          srcValueGetter = Settings::chunksToRenderEachFrame,
          min = 1,
          max = Int.MAX_VALUE,
          step = 1,
          decimals = 0,
          onAnyElementChanged = onAnyElementChanged,
          onChange = Settings::chunksToRenderEachFrame::set
        )
      }
      sep()

      val box2dDebug: b2DebugDraw = world.render.box2DDebugRenderer.b2DebugDraw
      section {
        toggleableDebugButton(
          "Debug Box2D",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = Settings::renderBox2dDebug,
          onToggle = ClientMain.inst().console.exec::debBox
        )
        toggleableDebugButton(
          "Box2D draw shapes",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = box2dDebug::drawShapes,
          onToggle = ClientMain.inst().console.exec::drawShapes
        )
        toggleableDebugButton(
          "Box2D draw bounds",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = box2dDebug::drawBounds,
          onToggle = ClientMain.inst().console.exec::drawBounds
        )
        toggleableDebugButton(
          "Box2D draw islands",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = box2dDebug::drawIslands,
          onToggle = ClientMain.inst().console.exec::drawIslands
        )
      }
      section {
        toggleableDebugButton(
          "Box2D draw mass",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = box2dDebug::drawMass,
          onToggle = ClientMain.inst().console.exec::drawMass
        )
      }
      // These buttons does not do anything, but are here for future use
//      section {
//        toggleableDebugButton(
//          "Box2D draw joints",
//          onAnyElementChanged = onAnyElementChanged,
//          booleanGetter = box2dDebug::drawJoints,
//          onToggle = ClientMain.inst().console.exec::drawJoints
//        )
//        toggleableDebugButton(
//          "Box2D draw joints extra",
//          onAnyElementChanged = onAnyElementChanged,
//          booleanGetter = box2dDebug::drawJointExtras,
//          onToggle = ClientMain.inst().console.exec::drawJointExtras
//        )
//        toggleableDebugButton(
//          "Box2D draw drawBodyNames",
//          onAnyElementChanged = onAnyElementChanged,
//          booleanGetter = box2dDebug::drawBodyNames,
//          onToggle = ClientMain.inst().console.exec::drawBodyNames
//        )
//        toggleableDebugButton(
//          "Box2D draw contactFeatures",
//          onAnyElementChanged = onAnyElementChanged,
//          booleanGetter = box2dDebug::drawContactFeatures,
//          onToggle = ClientMain.inst().console.exec::drawContactFeatures
//        )
//        toggleableDebugButton(
//          "Box2D draw graphColors",
//          onAnyElementChanged = onAnyElementChanged,
//          booleanGetter = box2dDebug::drawGraphColors,
//          onToggle = ClientMain.inst().console.exec::drawGraphColors
//        )
//        toggleableDebugButton(
//          "Box2D draw frictionImpulses",
//          onAnyElementChanged = onAnyElementChanged,
//          booleanGetter = box2dDebug::drawFrictionImpulses,
//          onToggle = ClientMain.inst().console.exec::drawFrictionImpulses
//        )
//        toggleableDebugButton(
//          "Box2D draw contactImpulses",
//          onAnyElementChanged = onAnyElementChanged,
//          booleanGetter = box2dDebug::drawContactImpulses,
//          onToggle = ClientMain.inst().console.exec::drawContactImpulses
//        )
//      }
      sep()
      section {
        toggleableDebugButton("Vsync", onAnyElementChanged = onAnyElementChanged, booleanGetter = Settings::vsync, onToggle = { Settings.vsync = !Settings.vsync })
        intSpinner("Max FPS", Settings::foregroundFPS, 0, 512, 1, 0, onAnyElementChanged, Settings::foregroundFPS::set)
        val oneDayInSeconds = 86400f
        floatSpinner("Save every (sec)", Settings::savePeriodSeconds, 1f, oneDayInSeconds, 1f, 0, onAnyElementChanged, Settings::savePeriodSeconds::set)
      }
      sep()
      section {
        toggleableDebugButton(
          "Log packets",
          "Log packets between client and server",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::logPackets
        )
        toggleableDebugButton(
          "Log persistence",
          "Log files saved to and loaded from disk",
          onAnyElementChanged = onAnyElementChanged,
          property = Settings::logPersistence
        )
      }
      // Event tracker
      section {
        toggleableDebugButton(
          "Log events",
          "Whether to log when anything event related happens",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = EventManager::isLoggingAnyEvents,
          onToggle = ClientMain.inst().console.exec::trackEvents
        )
        toggleableDebugButton(
          "Log events dispatched",
          "Whether to log when an event is dispatched",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = EventManager::isLoggingEventsDispatched,
          onToggle = {
            EventManager.getOrCreateEventsTracker().also { it.log = it.log xor EventsTracker.LOG_EVENTS_DISPATCHED }
          }
        )
        toggleableDebugButton(
          "Log listeners change",
          "Whether to log when an event is listener is registered",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = EventManager::isLoggingEventListenersChange,
          onToggle = {
            EventManager.getOrCreateEventsTracker().also { it.log = it.log xor EventsTracker.LOG_EVENT_LISTENERS_CHANGE }
          }
        )
        toggleableDebugButton(
          "Log events listened to",
          "Whether to log when an event is listened to. This is very spammy",
          onAnyElementChanged = onAnyElementChanged,
          booleanGetter = EventManager::isLoggingEventsListenedTo,
          onToggle = {
            EventManager.getOrCreateEventsTracker().also { it.log = it.log xor EventsTracker.LOG_EVENTS_LISTENED_TO }
          }
        )
      }
    }
    pack()
  }.also { debugWindows += it }
  return debugMenu
}
