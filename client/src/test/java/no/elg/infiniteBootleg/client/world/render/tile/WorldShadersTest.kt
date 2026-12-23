package no.elg.infiniteBootleg.client.world.render.tile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class WorldShadersTest {

  @Test
  @DisplayName("an include line is replaced with the file it names, and everything else is kept")
  fun includeIsReplaced() {
    val source = "#version 330 core\n\n#include \"part.glsl\"\nvoid main() {}\n"
    val resolved = WorldShaders.resolveIncludes(source) { file -> "// $file \$1" }
    assertEquals("#version 330 core\n\n// part.glsl \$1\nvoid main() {}\n", resolved)
  }
}
