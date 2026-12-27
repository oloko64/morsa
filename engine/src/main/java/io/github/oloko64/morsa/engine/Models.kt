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

/** One part of a split archive. The engine takes ownership of [file], which must be seekable. */
class ArchiveVolume(val name: String, val file: ParcelFileDescriptor)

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

    /**
     * How large the archive is with everything up to the next [onProgress]. Only called while creating one, and never
     * for formats where the size is known too late to be useful.
     */
    fun onPacked(bytes: Long) {}
}

enum class FailureReason { UNSAFE_PATH, LINK, UNSUPPORTED_METHOD, CORRUPT, WRONG_PASSWORD }

data class EntryFailure(val entry: ArchiveEntry, val reason: FailureReason)

/** [archiveDamaged] means that the archive itself is incomplete, so files may be missing from its list. */
data class ExtractReport(
    val extractedFiles: Int,
    val failures: List<EntryFailure>,
    val archiveDamaged: Boolean = false,
)

sealed class ArchiveException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class Unsupported : ArchiveException("Unsupported archive format")
    class Corrupt(cause: Throwable? = null) : ArchiveException("Archive is corrupt", cause)
    /** A part of a split archive was not given. */
    class MissingVolume : ArchiveException("A part of the archive is missing")
    class PasswordRequired : ArchiveException("Archive requires a password")
    class WrongPassword : ArchiveException("Wrong password")
    class UnsupportedPassword : ArchiveException("The format does not support this password")
    class SourceChanged(val path: String) : ArchiveException("$path changed while it was being read")
    class DuplicatePath(path: String) : ArchiveException("More than one file is named $path")
    class Cancelled : ArchiveException("Operation cancelled")
    class LimitExceeded : ArchiveException("Extracted size exceeds the limit")
    class InvalidOptions(cause: Throwable? = null) : ArchiveException("Invalid compression options", cause)
    class InsufficientMemory : ArchiveException("Not enough memory for these options")
    class Failed(message: String, cause: Throwable? = null) : ArchiveException(message, cause)
}
