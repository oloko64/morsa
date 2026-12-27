package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import java.io.IOException

data class ArchiveEntry(
    val index: Int,
    val path: String,
    val isDirectory: Boolean,
    val size: Long?,
    val modifiedMillis: Long?,
    val isEncrypted: Boolean,
    val isLink: Boolean,
)

class SourceItem(
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val modifiedMillis: Long?,
    val open: () -> ParcelFileDescriptor,
)

/** Receives extracted content. Paths are relative and never escape the destination. */
interface OutputSink {
    fun createDirectory(path: String)

    /** Returns null to skip the entry. The engine closes the returned descriptor. */
    fun openFile(path: String, entry: ArchiveEntry): ParcelFileDescriptor?

    fun onFileFinished(path: String, entry: ArchiveEntry, success: Boolean) {}
}

fun interface ProgressListener {
    /** Returns false to cancel. [total] is 0 when unknown. */
    fun onProgress(completed: Long, total: Long): Boolean
}

enum class FailureReason { UNSAFE_PATH, LINK, UNSUPPORTED_METHOD, CORRUPT, WRONG_PASSWORD }

data class EntryFailure(val entry: ArchiveEntry, val reason: FailureReason)

data class ExtractReport(val extractedFiles: Int, val failures: List<EntryFailure>)

sealed class ArchiveException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class Unsupported : ArchiveException("Unsupported archive format")
    class Corrupt(cause: Throwable? = null) : ArchiveException("Archive is corrupt", cause)
    class PasswordRequired : ArchiveException("Archive requires a password")
    class WrongPassword : ArchiveException("Wrong password")
    class UnsupportedPassword : ArchiveException("The format does not support this password")
    class Cancelled : ArchiveException("Operation cancelled")
    class LimitExceeded : ArchiveException("Extracted size exceeds the limit")
    class InvalidOptions(cause: Throwable? = null) : ArchiveException("Invalid compression options", cause)
    class InsufficientMemory : ArchiveException("Not enough memory for these options")
    class Failed(message: String, cause: Throwable? = null) : ArchiveException(message, cause)
}
