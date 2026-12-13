package no.elg.infiniteBootleg.core.world.loader.chunk

import no.elg.infiniteBootleg.core.world.chunks.Chunk

value class LoadedChunk(val chunk: Chunk?, val isNewlyGenerated: Boolean)
