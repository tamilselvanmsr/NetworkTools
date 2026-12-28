package io.github.tamilselvanmsr.networktools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What only the build of a release would complain about otherwise. */
class ResourcesTest {
    private val res = File("src/main/res").takeIf { it.isDirectory } ?: File("app/src/main/res")

    @Test
    fun `no layout uses an id twice`() {
        val layouts = res.listFiles { file -> file.name.startsWith("layout") }.orEmpty().flatMap { it.listFiles().orEmpty().toList() }
        assertTrue(layouts.isNotEmpty())
        for (layout in layouts) {
            val ids = Regex("""android:id="@(?:\+|android:)?id/([^"]+)"""").findAll(layout.readText()).map { it.groupValues[1] }.toList()
            assertEquals(layout.name, ids.distinct(), ids)
        }
    }
}
