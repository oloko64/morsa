package io.github.oloko64.morsa.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EntryPathTest {
    @Test
    fun keepsNormalPaths() {
        assertEquals("a/b.txt", EntryPath.sanitize("a/b.txt"))
        assertEquals("..a/b..", EntryPath.sanitize("..a/b.."))
    }

    @Test
    fun cleansRedundantParts() {
        assertEquals("a/b", EntryPath.sanitize("./a//./b/"))
        assertEquals("", EntryPath.sanitize("./"))
    }

    @Test
    fun rejectsPathsThatEscape() {
        listOf("/etc/passwd", "../a", "a/../../b", "a/..", "..", "a\u0000b").forEach {
            assertNull(it, EntryPath.sanitize(it))
        }
    }
}
