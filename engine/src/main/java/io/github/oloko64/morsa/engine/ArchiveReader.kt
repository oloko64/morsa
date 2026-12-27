package io.github.oloko64.morsa.engine

import java.io.Closeable

/** Not thread-safe. */
interface ArchiveReader : Closeable {
    val formatName: String
    val entries: List<ArchiveEntry>

    /**
     * Extracts the entries in [selection], or all of them when null. Entries with unsafe paths and links are
     * never extracted; they are listed in the report.
     *
     * With [stopOnWrongPassword], throws [ArchiveException.WrongPassword] when an encrypted entry fails before any
     * other encrypted entry succeeded. Damaged encrypted data looks the same as a wrong password.
     */
    fun extract(
        sink: OutputSink,
        selection: Set<Int>? = null,
        maxBytes: Long = Long.MAX_VALUE,
        stopOnWrongPassword: Boolean = false,
        progress: ProgressListener = ProgressListener { _, _ -> true },
    ): ExtractReport
}

internal class ExtractPlan(entries: List<ArchiveEntry>, selection: Set<Int>?) {
    val failures = mutableListOf<EntryFailure>()
    val paths: Map<Int, String>

    init {
        val accepted = sortedMapOf<Int, String>()
        for (entry in entries) {
            if (selection != null && entry.index !in selection) continue
            val path = EntryPath.sanitize(entry.path)
            when {
                path == null -> failures += EntryFailure(entry, FailureReason.UNSAFE_PATH)
                entry.isLink -> failures += EntryFailure(entry, FailureReason.LINK)
                path.isNotEmpty() -> accepted[entry.index] = path
            }
        }
        paths = accepted
    }
}
