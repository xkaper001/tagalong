package dev.xkaper.tagalong.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Android merges the strings of every module, and a repeated name silently replaces the text of another screen. */
class StringNamesTest {
    @Test fun `every string name is used by one module only`() {
        val files = File("..").walkTopDown().onEnter { it.name != "build" && !it.name.startsWith(".") || it.path == ".." }.filter { it.name.endsWith(".xml") && it.parentFile.name == "values" && "/src/main/" in it.path }.toList()
        assertTrue(files.size > 8)
        val repeated = files.flatMap { f -> Regex("<(string|plurals|array)\\s+name=\"(\\w+)\"").findAll(f.readText()).map { it.groupValues[1] + "/" + it.groupValues[2] to f.path } }
            .groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
        assertEquals(emptyMap<String, List<String>>(), repeated)
    }
}
