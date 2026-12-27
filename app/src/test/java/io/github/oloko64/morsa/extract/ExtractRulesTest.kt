package io.github.oloko64.morsa.extract

import io.github.oloko64.morsa.engine.ArchiveEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractRulesTest {
    private fun layout(vararg paths: String, name: String = "photos.tar.gz") = OutputLayout.of(
        name,
        paths.mapIndexed { i, path -> ArchiveEntry(i, path, path.endsWith('/'), 1, null, isEncrypted = false, isLink = false) },
    )

    @Test
    fun severalItemsGoIntoAFolderNamedAfterTheArchive() {
        val layout = layout("a.txt", "b/c.txt")
        assertEquals("photos", layout.root)
        assertEquals("photos/b/c.txt", layout.resolve("b/c.txt"))
    }

    @Test
    fun aSingleTopFolderIsNotNestedAgain() {
        for (layout in listOf(layout("trip/", "trip/a.txt"), layout("./trip/a.txt", "trip/b/c.txt"))) {
            assertEquals("trip", layout.root)
            assertFalse(layout.isSingleFile)
            assertEquals("trip/a.txt", layout.resolve("trip/a.txt"))
        }
    }

    @Test
    fun aSingleFileIsExtractedDirectly() {
        val layout = layout("notes.txt")
        assertTrue(layout.isSingleFile)
        assertEquals("notes.txt", layout.root)
    }

    @Test
    fun duplicateTopFilesDoNotCountAsASingleFile() {
        assertEquals("photos", layout("a.txt", "a.txt").root)
        assertEquals("photos", layout("a", "a/b").root)
    }

    @Test
    fun unsafeEntriesDoNotInfluenceTheLayout() {
        assertEquals("notes.txt", layout("../evil", "/evil", "notes.txt").root)
    }

    @Test
    fun removesArchiveSuffixes() {
        mapOf(
            "a.tar.gz" to "a", "a.tgz" to "a", "a.b.7z" to "a.b", "A.ZIP" to "A", "a.tar.zst" to "a", "plain" to "plain",
            ".zip" to ".zip",
        ).forEach { (name, expected) -> assertEquals(expected, Names.withoutArchiveSuffix(name)) }
    }

    @Test
    fun sanitizesNames() {
        assertEquals("a_b_c_", Names.sanitize("a:b*c?"))
        assertEquals("_", Names.sanitize("..."))
        assertEquals(".hidden", Names.sanitize(".hidden"))
        val long = Names.sanitize("🦭".repeat(200) + ".jpeg")
        assertTrue(long.encodeToByteArray().size <= 240)
        assertTrue(long.endsWith("🦭.jpeg"))
    }

    @Test
    fun picksFreeNames() {
        val taken = setOf("a.txt", "a (1).txt", "folder")
        assertEquals("a (2).txt", Names.unique("a.txt", taken::contains))
        assertEquals("folder (1)", Names.unique("folder", taken::contains))
        assertEquals("b", Names.unique("b", taken::contains))
    }

    @Test
    fun limitsSizes() {
        val mib = 1L shl 20
        val gib = 1L shl 30
        assertEquals(5 * mib, SizePolicy.limit(mib, 5 * mib, 10 * gib, allowLarge = false))
        assertEquals(gib, SizePolicy.limit(mib, null, 10 * gib, allowLarge = false))
        assertEquals(10 * gib - 100 * mib, SizePolicy.limit(mib, null, 10 * gib, allowLarge = true))
        assertEquals(100 * mib, SizePolicy.limit(mib, 5 * gib, 200 * mib, allowLarge = true))
        assertTrue(SizePolicy.isSuspicious(mib, 2 * gib))
        assertFalse(SizePolicy.isSuspicious(100 * mib, 2 * gib))
        assertEquals(0L, SizePolicy.usable(mib))
    }
}
