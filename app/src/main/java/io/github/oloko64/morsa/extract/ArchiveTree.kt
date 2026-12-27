package io.github.oloko64.morsa.extract

import io.github.oloko64.morsa.engine.ArchiveEntry
import io.github.oloko64.morsa.engine.FailureReason

/** The folders and files of an archive in the order in which they are shown. Does not change once built. */
internal class ArchiveTree(entries: List<ArchiveEntry>) {
    class Node(
        val name: String,
        val parent: Node?,
        val isFolder: Boolean,
        val isEncrypted: Boolean = false,
        /** Why the entry can never be extracted, or null when it can. */
        val blocked: FailureReason? = null,
    ) {
        /** Position in [nodes]. Everything inside a folder comes right after it, up to [end]. */
        var id = 0
            internal set
        internal var end = 0

        /** Null for folders that only exist in the paths of other entries. */
        internal var entry: Int? = null
        internal var bytes = 0L
        internal var isSizeUnknown = false

        /** How many files, and folders without any, can be selected here. */
        internal var selectable = 0

        /** Selected by itself instead of through its content. */
        internal var isLeaf = !isFolder

        var children: List<Node> = emptyList()
            internal set

        /** For folders, the size of everything inside. Null when unknown. */
        val size: Long? get() = if (isSizeUnknown) null else bytes
        val isSelectable get() = selectable > 0
    }

    private data class FolderKey(val parent: Node, val name: String)

    val root = Node("", null, isFolder = true)
    internal val nodes = ArrayList<Node>(entries.size + 1)

    init {
        addAll(entries)
        sortAndNumber()
        addUp()
    }

    private fun addAll(entries: List<ArchiveEntry>) {
        // Archives can declare any size, and the sum of all of them has to fit.
        val maxSize = Long.MAX_VALUE / (entries.size + 1)
        val folders = HashMap<FolderKey, Node>()
        val contents = HashMap<Node, ArrayList<Node>>()

        fun add(node: Node): Node {
            contents.getOrPut(node.parent!!) { ArrayList() } += node
            return node
        }

        fun folder(parts: List<String>) = parts.fold(root) { parent, name ->
            folders.getOrPut(FolderKey(parent, name)) { add(Node(name, parent, isFolder = true)) }
        }

        for (entry in entries) {
            val parts = safeParts(entry.path)
            if (parts != null && parts.isEmpty()) continue
            val blocked = when {
                parts == null -> FailureReason.UNSAFE_PATH
                entry.isLink -> FailureReason.LINK
                else -> null
            }
            if (parts != null && entry.isDirectory && blocked == null) {
                val folder = folder(parts)
                if (folder.entry == null) folder.entry = entry.index
                continue
            }
            val parent = if (parts == null) root else folder(parts.subList(0, parts.size - 1))
            val node = add(Node(parts?.last() ?: entry.path, parent, isFolder = false, entry.isEncrypted, blocked))
            node.entry = entry.index
            node.bytes = entry.size?.coerceIn(0, maxSize) ?: 0
            node.isSizeUnknown = entry.size == null
        }
        contents.forEach { (folder, children) -> folder.children = children }
    }

    /** Null when the engine would refuse the path, empty for the root of the archive. */
    private fun safeParts(path: String): List<String>? {
        if (path.startsWith('/') || '\u0000' in path) return null
        return path.split('/').filter { it.isNotEmpty() && it != "." }.takeIf { ".." !in it }
    }

    // Neither this nor addUp is recursive, because an archive can nest folders deeper than the stack allows.
    private fun sortAndNumber() {
        val pending = arrayListOf(root)
        while (pending.isNotEmpty()) {
            val node = pending.removeAt(pending.lastIndex)
            node.id = nodes.size
            nodes += node
            if (node.children.isEmpty()) continue
            val (folders, files) = node.children.partition { it.isFolder }
            node.children = NaturalOrder.sorted(folders) { it.name } + NaturalOrder.sorted(files) { it.name }
            for (i in node.children.indices.reversed()) pending += node.children[i]
        }
    }

    private fun addUp() {
        for (node in nodes.asReversed()) {
            node.end = node.children.lastOrNull()?.end ?: (node.id + 1)
            if (node.isFolder && node.selectable == 0 && node.entry != null) node.isLeaf = true
            if (node.isLeaf && node.blocked == null) node.selectable = 1
            val parent = node.parent ?: continue
            if (node.blocked != null) continue
            parent.selectable += node.selectable
            parent.bytes += node.bytes
            parent.isSizeUnknown = parent.isSizeUnknown || node.isSizeUnknown
        }
    }
}

internal enum class Selected { NONE, SOME, ALL }

/** What the user picked in [tree]. Not thread-safe. Changing it only touches the node, what is inside and its parents. */
internal class TreeSelection(val tree: ArchiveTree) {
    private val selected = IntArray(tree.nodes.size)
    private var bytes = 0L
    private var unknownSizes = 0

    var files = 0
        private set

    /** Selected folders that have no files to select. */
    var emptyFolders = 0
        private set

    val isEmpty get() = files == 0 && emptyFolders == 0

    /** Null when the size of a selected file is unknown. */
    val size: Long? get() = if (unknownSizes > 0) null else bytes

    fun stateOf(node: ArchiveTree.Node): Selected = when (selected[node.id]) {
        0 -> Selected.NONE
        node.selectable -> Selected.ALL
        else -> Selected.SOME
    }

    fun toggle(node: ArchiveTree.Node) = set(node, stateOf(node) != Selected.ALL)

    fun clear() = set(tree.root, false)

    /** Indices of the selected entries. The entry of a folder is included when everything inside is selected. */
    fun entries(): Set<Int> = tree.nodes.asSequence().filter { stateOf(it) == Selected.ALL }.mapNotNullTo(HashSet()) { it.entry }

    private fun set(node: ArchiveTree.Node, isSelected: Boolean) {
        val before = selected[node.id]
        for (id in node.id until node.end) {
            val current = tree.nodes[id]
            val wanted = if (isSelected) current.selectable else 0
            if (selected[id] == wanted) continue
            selected[id] = wanted
            if (current.isLeaf) count(current, if (isSelected) 1 else -1)
        }
        val change = selected[node.id] - before
        generateSequence(node.parent) { it.parent }.forEach { selected[it.id] += change }
    }

    private fun count(leaf: ArchiveTree.Node, change: Int) {
        if (leaf.isFolder) emptyFolders += change else files += change
        bytes += change * leaf.bytes
        if (leaf.isSizeUnknown) unknownSizes += change
    }
}
