package no.elg.infiniteBootleg.client.world.generator.chunk

import no.elg.infiniteBootleg.client.world.chunks.ViewableChunkImpl
import no.elg.infiniteBootleg.core.util.ChunkCoord
import no.elg.infiniteBootleg.core.world.generator.chunk.ChunkFactory
import no.elg.infiniteBootleg.core.world.world.World

class ViewableChunkFactory : ChunkFactory<ViewableChunkImpl> {

  override fun createChunk(world: World, chunkX: ChunkCoord, chunkY: ChunkCoord): ViewableChunkImpl = ViewableChunkImpl(world, chunkX, chunkY)
}
