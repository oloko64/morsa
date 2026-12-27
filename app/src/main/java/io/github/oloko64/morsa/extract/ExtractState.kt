package io.github.oloko64.morsa.extract

import android.content.Intent
import io.github.oloko64.morsa.engine.FailureReason

internal sealed interface ExtractState {
    data object Idle : ExtractState

    /** [fraction] is null when the size is unknown. */
    data class Opening(val fraction: Float?) : ExtractState

    data class PasswordNeeded(val name: String, val wasWrong: Boolean) : ExtractState

    /** A part of a split archive was not chosen. [missing] holds the names that are known. */
    data class PartsNeeded(val name: String, val missing: List<String>) : ExtractState

    data class Ready(
        val name: String,
        val format: String,
        val files: Int,
        val contentBytes: Long?,
        val isEncrypted: Boolean,
        val isSuspicious: Boolean,
        val destination: String,
        val hasSpace: Boolean,
        /** Something is still selected in the viewer. */
        val hasSelection: Boolean,
    ) : ExtractState

    /** [selection] changes in place, so this is not a data class: every change is published as a new instance. */
    class Browsing(
        val ready: Ready,
        val folder: ArchiveTree.Node,
        val selection: TreeSelection,
        val usableBytes: Long,
    ) : ExtractState {
        fun at(folder: ArchiveTree.Node) = Browsing(ready, folder, selection, usableBytes)
    }

    data class Running(val name: String, val fraction: Float?, val currentFile: String?, val isCancelling: Boolean) :
        ExtractState

    data class Finished(
        val name: String,
        val files: Int,
        /** Null when nothing was extracted. */
        val location: String?,
        val viewIntent: Intent?,
        val skipped: List<Skipped>,
        /** The archive is incomplete, so files may be missing without being listed in [skipped]. */
        val isDamaged: Boolean,
    ) : ExtractState

    data class Failed(val name: String?, val problem: Problem) : ExtractState
}

internal data class Skipped(val path: String, val reason: FailureReason)

internal enum class Problem {
    NOT_AN_ARCHIVE, MIXED_ARCHIVES, DAMAGED, CANNOT_READ, CANNOT_WRITE, NO_SPACE, NO_MEMORY,

    /** The user may choose to continue. */
    TOO_LARGE,

    /** The archive wrote more than it declared. */
    MISLEADING_SIZE,
}
