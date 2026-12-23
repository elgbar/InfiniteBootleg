package no.elg.infiniteBootleg.client.world.chunks

import no.elg.infiniteBootleg.core.util.ChunkCoord
import no.elg.infiniteBootleg.core.world.chunks.ChunkImpl
import no.elg.infiniteBootleg.core.world.chunks.ViewableChunk
import no.elg.infiniteBootleg.core.world.world.World

class ViewableChunkImpl(world: World, chunkX: ChunkCoord, chunkY: ChunkCoord) :
  ChunkImpl(world, chunkX, chunkY),
  ViewableChunk {

  override var lastViewedTick: Long = 0
    private set

  override fun view() {
    lastViewedTick = world.tick
  }
}
