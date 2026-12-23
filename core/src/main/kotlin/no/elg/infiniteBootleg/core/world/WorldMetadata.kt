package no.elg.infiniteBootleg.core.world

import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.Timer
import kotlinx.coroutines.CoroutineDispatcher
import no.elg.infiniteBootleg.core.util.generateUUIDFromLong
import no.elg.infiniteBootleg.core.world.loader.WorldLoader
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.LongAdder

/**
 * Additional fields of a world not essential to the world itself.
 * This helps with the java object layout (JOL) size being below 64 bytes for better memory efficiency.
 */
data class WorldMetadata(
  val name: String,
  val seed: Long,
  var spawn: Long,
  var isTransient: Boolean,
  var isLoaded: Boolean = false,
  /**
   * 0 = not disposed, 1 = disposing, 2 = disposed
   */
  var worldDisposeState: Int = 0,
  val box2dCoroutineDispatcher: CoroutineDispatcher
) : Disposable {

  val uuid: String = generateUUIDFromLong(seed).toString()

  /**
   * @return The current folder of the world or `null` if no disk should be used
   */
  var worldFolder: FileHandle? = null
    get() {
      if (field == null) {
        field = WorldLoader.getWorldFolder(uuid)
      }
      return field
    }

  var saveTask: Timer.Task? = null
    set(value) {
      field?.cancel()
      field = value
    }

  override fun dispose() {
    saveTask = null
  }

  val chunkReads = LongAdder()
  val chunkWrites = LongAdder()
}
