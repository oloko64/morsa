package io.github.oloko64.morsa.extract

import io.github.oloko64.morsa.engine.ArchiveEntry
import io.github.oloko64.morsa.engine.FailureReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class ArchiveTreeTest {
    private fun entry(index: Int, path: String, size: Long? = 1, isLink: Boolean = false, isEncrypted: Boolean = false) =
        ArchiveEntry(index, path, path.endsWith('/'), size, null, isEncrypted, isLink)

    private fun entries(vararg paths: String) = paths.mapIndexed { i, path -> entry(i, path) }

    private fun tree(vararg paths: String) = ArchiveTree(entries(*paths))

    private fun ArchiveTree.at(path: String) = path.split('/').fold(root) { node, name -> node.children.first { it.name == name } }

    private val ArchiveTree.Node.names get() = children.map { it.name }

    @Test
    fun showsFoldersThatOnlyExistInPaths() {
        val tree = tree("a/b/c.txt", "d.txt")
        assertEquals(listOf("a", "d.txt"), tree.root.names)
        assertTrue(tree.at("a/b").isFolder)
        assertEquals(listOf("c.txt"), tree.at("a/b").names)
        assertEquals(tree.at("a"), tree.at("a/b").parent)
    }

    @Test
    fun joinsAFolderEntryWithItsContentInAnyOrder() {
        for (tree in listOf(tree("a/", "a/b.txt"), tree("a/b.txt", "a/"), tree("./a//b.txt", "a/", "a/", "./"))) {
            assertEquals(listOf("a"), tree.root.names)
            assertEquals(listOf("b.txt"), tree.at("a").names)
        }
    }

    @Test
    fun listsFoldersFirstInNaturalOrder() {
        val tree = tree("b.txt", "File 10", "file 2", "file 02", "z/", "Água", "ave", "B/x", "a/x", "_", "1", "file")
        assertEquals(
            listOf("a", "B", "z", "1", "_", "Água", "ave", "b.txt", "file", "file 02", "file 2", "File 10"),
            tree.root.names,
        )
    }

    @Test
    fun blocksUnsafePathsAtTheRoot() {
        val tree = tree("../up.txt", "/etc/passwd", "a/../../b", "good/ok.txt", "nul\u0000", "../dir/")
        val blocked = tree.root.children.filter { it.blocked == FailureReason.UNSAFE_PATH }
        assertEquals(setOf("../up.txt", "/etc/passwd", "a/../../b", "nul\u0000", "../dir/"), blocked.map { it.name }.toSet())
        assertEquals(6, tree.root.children.size)
        val selection = TreeSelection(tree)
        blocked.forEach {
            assertFalse(it.isSelectable || it.isFolder)
            selection.toggle(it)
        }
        assertTrue(selection.isEmpty)
        selection.toggle(tree.root)
        assertEquals(setOf(3), selection.entries())
        assertEquals(Selected.ALL, selection.stateOf(tree.root))
    }

    @Test
    fun blocksLinksWhereTheyAre() {
        val tree = ArchiveTree(listOf(entry(0, "a/link", isLink = true), entry(1, "a/b.txt"), entry(2, "c/link", isLink = true)))
        assertEquals(FailureReason.LINK, tree.at("a/link").blocked)
        assertEquals(1L, tree.at("a").size)
        assertFalse(tree.at("c").isSelectable)
        val selection = TreeSelection(tree)
        selection.toggle(tree.at("c"))
        assertEquals(Selected.NONE, selection.stateOf(tree.at("c")))
        selection.toggle(tree.at("a"))
        assertEquals(setOf(1), selection.entries())
        assertEquals(Selected.ALL, selection.stateOf(tree.at("a")))
    }

    @Test
    fun selectsDuplicatesIndependently() {
        val tree = tree("a/x.txt", "a/x.txt", "a", "a/x.txt/y")
        val (first, second) = tree.at("a").children.filter { !it.isFolder }
        assertEquals("x.txt", first.name)
        assertEquals("x.txt", second.name)
        assertEquals(listOf("a", "a"), tree.root.names)
        val selection = TreeSelection(tree)
        selection.toggle(second)
        assertEquals(Selected.NONE, selection.stateOf(first))
        assertEquals(setOf(1), selection.entries())
    }

    @Test
    fun marksFoldersAsPartlySelected() {
        val tree = tree("a/", "a/b/", "a/b/1", "a/b/2", "a/c", "d")
        val selection = TreeSelection(tree)
        fun states() = listOf("a", "a/b", "a/b/1", "a/b/2", "a/c", "d").map { selection.stateOf(tree.at(it)) }

        selection.toggle(tree.at("a/b/1"))
        assertEquals(listOf(Selected.SOME, Selected.SOME, Selected.ALL, Selected.NONE, Selected.NONE, Selected.NONE), states())
        assertEquals(setOf(2), selection.entries())
        selection.toggle(tree.at("a/b/2"))
        assertEquals(listOf(Selected.SOME, Selected.ALL, Selected.ALL, Selected.ALL, Selected.NONE, Selected.NONE), states())
        assertEquals(setOf(1, 2, 3), selection.entries())
        selection.toggle(tree.at("a"))
        assertEquals(listOf(Selected.ALL, Selected.ALL, Selected.ALL, Selected.ALL, Selected.ALL, Selected.NONE), states())
        assertEquals(setOf(0, 1, 2, 3, 4), selection.entries())
        assertEquals(3, selection.files)
        selection.toggle(tree.at("a/b"))
        assertEquals(listOf(Selected.SOME, Selected.NONE, Selected.NONE, Selected.NONE, Selected.ALL, Selected.NONE), states())
        selection.clear()
        assertTrue(selection.isEmpty)
        assertEquals(Selected.NONE, selection.stateOf(tree.root))
        assertEquals(0L, selection.size)
    }

    @Test
    fun selectsEmptyFolders() {
        val tree = tree("a/empty/", "a/b.txt")
        val selection = TreeSelection(tree)
        selection.toggle(tree.at("a/b.txt"))
        assertEquals(Selected.SOME, selection.stateOf(tree.at("a")))
        selection.clear()
        selection.toggle(tree.at("a/empty"))
        assertEquals(setOf(0), selection.entries())
        assertEquals(0, selection.files)
        assertEquals(1, selection.emptyFolders)
        assertEquals(0L, selection.size)
    }

    @Test
    fun addsUpSizes() {
        val tree = ArchiveTree(listOf(entry(0, "a/1", 10), entry(1, "a/b/2", 5), entry(2, "a/b/3", null), entry(3, "c", 7)))
        assertNull(tree.at("a").size)
        assertNull(tree.at("a/b/3").size)
        assertEquals(10L, tree.at("a/1").size)
        val selection = TreeSelection(tree)
        selection.toggle(tree.at("a/b/3"))
        assertNull(selection.size)
        selection.toggle(tree.root)
        assertNull(selection.size)
        assertEquals(4, selection.files)
        selection.toggle(tree.at("a/b/3"))
        assertEquals(22L, selection.size)
    }

    @Test
    fun survivesAbsurdSizes() {
        val tree = ArchiveTree(List(3) { entry(it, "$it", Long.MAX_VALUE) })
        val selection = TreeSelection(tree)
        selection.toggle(tree.root)
        assertTrue(selection.size!! > Long.MAX_VALUE / 2)
        selection.toggle(tree.root)
        assertEquals(0L, selection.size)
    }

    @Test
    fun keepsTheEncryptionMark() {
        val tree = ArchiveTree(listOf(entry(0, "a", isEncrypted = true), entry(1, "b")))
        assertEquals(listOf(true, false), tree.root.children.map { it.isEncrypted })
    }

    @Test
    fun survivesVeryDeepFolders() {
        val tree = tree("a/".repeat(20_000) + "x")
        val selection = TreeSelection(tree)
        selection.toggle(tree.root)
        assertEquals(setOf(0), selection.entries())
    }

    @Test
    fun handlesFiftyThousandEntriesQuickly() {
        val entries = List(50_000) { entry(it, "top/folder ${it % 500}/sub/file $it.txt") }
        lateinit var tree: ArchiveTree
        val building = measureTime { tree = ArchiveTree(entries) }
        assertTrue("Building took $building", building < 5.seconds)
        val selection = TreeSelection(tree)
        val file = tree.at("top/folder 0/sub/file 0.txt")
        val tapping = measureTime { repeat(100_001) { selection.toggle(file) } }
        assertTrue("Tapping took $tapping", tapping < 2.seconds)
        assertEquals(setOf(0), selection.entries())
        selection.toggle(tree.root)
        assertEquals(50_000, selection.entries().size)
        assertEquals(50_000L, selection.size)
    }

    private fun layoutOf(entries: List<ArchiveEntry>, vararg paths: String): OutputLayout {
        val tree = ArchiveTree(entries)
        val selection = TreeSelection(tree)
        paths.forEach { selection.toggle(tree.at(it)) }
        val chosen = selection.entries()
        return OutputLayout.of("mixed.7z", entries.filter { it.index in chosen })
    }

    @Test
    fun aSelectionKeepsTheFoldersOfTheArchive() {
        val entries = entries("empty/", "trip/", "trip/photos/", "trip/photos/1.jpg", "trip/numbers.txt", "top.txt")
        for (path in listOf("trip", "trip/numbers.txt", "trip/photos", "trip/photos/1.jpg")) {
            val layout = layoutOf(entries, path)
            assertEquals("trip", layout.root)
            assertFalse(layout.isSingleFile)
            assertEquals("trip/numbers.txt", layout.resolve("trip/numbers.txt"))
        }
        val single = layoutOf(entries, "top.txt")
        assertTrue(single.isSingleFile)
        assertEquals("top.txt", single.root)
        assertEquals("mixed/trip/numbers.txt", layoutOf(entries, "top.txt", "trip/numbers.txt").resolve("trip/numbers.txt"))
        assertEquals("empty", layoutOf(entries, "empty").root)
    }
}
