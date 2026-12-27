package io.github.oloko64.morsa.extract

import io.github.oloko64.morsa.engine.ArchiveEntry

/**
 * Decides what is created in the destination, so that one archive never scatters files over it. An archive with a
 * single file or folder at the top keeps it. Everything else goes into a folder named after the archive.
 */
internal data class OutputLayout(val root: String, val isSingleFile: Boolean, private val wrap: Boolean) {
    fun resolve(path: String): String = if (wrap) "$root/$path" else path

    companion object {
        fun of(archiveName: String, entries: List<ArchiveEntry>): OutputLayout {
            // Only what the engine will extract counts: it skips links and unsafe paths.
            val paths = entries.filterNot { it.isLink || it.path.startsWith('/') }.map { it.path.split('/').filter { part -> part.isNotEmpty() && part != "." } to it }
                .filter { (parts, _) -> parts.isNotEmpty() && ".." !in parts }
            val top = paths.map { (parts, _) -> parts.first() }.distinct().singleOrNull()
            val single = paths.singleOrNull()?.takeIf { (parts, entry) -> parts.size == 1 && !entry.isDirectory }
            return when {
                top == null || (single == null && paths.any { (parts, entry) -> parts.size == 1 && !entry.isDirectory }) ->
                    OutputLayout(Names.sanitize(Names.withoutArchiveSuffix(archiveName)), isSingleFile = false, wrap = true)
                else -> OutputLayout(top, isSingleFile = single != null, wrap = false)
            }
        }
    }
}
