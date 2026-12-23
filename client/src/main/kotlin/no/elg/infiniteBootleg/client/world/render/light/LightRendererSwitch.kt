package no.elg.infiniteBootleg.client.world.render.light

import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.world.chunks.TexturedChunk
import no.elg.infiniteBootleg.core.world.world.World

/**
 * Call after [Settings.lightRenderer] changed: the CPU renderer bakes its light into the chunk textures and the GPU renderer must not have it there
 */
fun World.applyLightRendererToChunks() {
  readChunks { readableChunks ->
    readableChunks.values.forEach {
      it.cancelLightUpdates()
      if (Settings.legacyLightingActive) {
        it.updateAllBlockLights()
      }
      it.dirty()
    }
  }
  redrawChunkTextures()
}

/** The chunk textures are not kept up to date while [Settings.blockDataActive], so call this when they are needed again */
fun World.redrawChunkTextures() {
  if (Settings.blockDataActive) return
  readChunks { readableChunks ->
    readableChunks.values.filterIsInstance<TexturedChunk>().forEach { it.queueForRendering(prioritize = false) }
  }
}
