package io.github.oloko64.morsa.engine

internal object SevenZipNative {
    init {
        System.loadLibrary("morsa7z")
    }

    interface ExtractCallback {
        fun openOutput(index: Int): Int
        fun onResult(index: Int, result: Int)
        fun onProgress(completed: Long, total: Long): Boolean
    }

    interface CreateCallback {
        fun openVolume(index: Int): Int
        fun openInput(index: Int): Int
        fun onSourceChanged(index: Int)
        fun onPacked(bytes: Long)
        fun onProgress(completed: Long, total: Long): Boolean
    }

    object Status {
        const val OK = 0
        const val UNSUPPORTED = 1
        const val CORRUPT = 2
        const val PASSWORD_REQUIRED = 3
        const val WRONG_PASSWORD = 4
        const val CANCELLED = 5
        const val LIMIT_EXCEEDED = 6
        const val IO_ERROR = 7
        const val OUT_OF_MEMORY = 8
        const val INVALID_OPTIONS = 9
        const val TRUNCATED = 11
    }

    object Flag {
        const val DIRECTORY = 1
        const val ENCRYPTED = 2
        const val LINK = 4
    }

    external fun detect(fds: IntArray): String?
    external fun open(fds: IntArray, names: Array<String>?, first: Int, password: String?, handleOut: LongArray): Int
    external fun close(handle: Long)
    external fun isDamaged(handle: Long): Boolean
    external fun isIncomplete(handle: Long): Boolean
    external fun count(handle: Long): Int
    external fun list(handle: Long, paths: Array<String?>, sizes: LongArray, times: LongArray, flags: IntArray)
    external fun extract(handle: Long, indices: IntArray, password: String?, maxBytes: Long, callback: ExtractCallback): Int
    external fun create(
        volumeBytes: Long,
        format: String,
        optionNames: Array<String>,
        optionValues: Array<String>,
        paths: Array<String>,
        directories: BooleanArray,
        sizes: LongArray,
        times: LongArray,
        password: String?,
        callback: CreateCallback,
    ): Int

    fun check(status: Int) {
        throw when (status) {
            Status.OK -> return
            Status.UNSUPPORTED -> ArchiveException.Unsupported()
            Status.CORRUPT, Status.TRUNCATED -> ArchiveException.Corrupt()
            Status.PASSWORD_REQUIRED -> ArchiveException.PasswordRequired()
            Status.WRONG_PASSWORD -> ArchiveException.WrongPassword()
            Status.CANCELLED -> ArchiveException.Cancelled()
            Status.LIMIT_EXCEEDED -> ArchiveException.LimitExceeded()
            Status.IO_ERROR -> ArchiveException.Failed("Could not read or write a file")
            Status.OUT_OF_MEMORY -> ArchiveException.InsufficientMemory()
            Status.INVALID_OPTIONS -> ArchiveException.InvalidOptions()
            else -> ArchiveException.Failed("7-Zip failed with status $status")
        }
    }
}
