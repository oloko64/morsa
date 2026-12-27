package io.github.oloko64.morsa.engine

internal class SevenZipReader private constructor(
    private val handle: Long,
    override val formatName: String,
    private val password: String?,
) : ArchiveReader {
    private var closed = false

    override val entries: List<ArchiveEntry> = readEntries()

    private fun readEntries(): List<ArchiveEntry> {
        val count = SevenZipNative.count(handle)
        val paths = arrayOfNulls<String>(count)
        val sizes = LongArray(count)
        val times = LongArray(count)
        val flags = IntArray(count)
        SevenZipNative.list(handle, paths, sizes, times, flags)
        val visible = if (formatName == "Xar" && paths.lastOrNull() == XAR_CATALOG) count - 1 else count
        return List(visible) { i ->
            ArchiveEntry(
                index = i,
                path = paths[i].orEmpty(),
                isDirectory = flags[i] and SevenZipNative.Flag.DIRECTORY != 0,
                size = sizes[i].takeIf { it >= 0 },
                modifiedMillis = times[i].takeIf { it >= 0 },
                isEncrypted = flags[i] and SevenZipNative.Flag.ENCRYPTED != 0,
                isLink = flags[i] and SevenZipNative.Flag.LINK != 0,
            )
        }
    }

    override fun extract(
        sink: OutputSink,
        selection: Set<Int>?,
        maxBytes: Long,
        stopOnWrongPassword: Boolean,
        progress: ProgressListener,
    ): ExtractReport {
        check(!closed) { "Archive is closed" }
        val plan = ExtractPlan(entries, selection)
        if (plan.paths.isEmpty()) return ExtractReport(0, plan.failures, SevenZipNative.isDamaged(handle))
        var extracted = 0
        var openIndex = -1
        var passwordConfirmed = false
        val callback = object : SevenZipNative.ExtractCallback {
            override fun openOutput(index: Int): Int {
                val path = plan.paths[index] ?: return -1
                val entry = entries[index]
                if (entry.isDirectory) {
                    sink.createDirectory(path)
                    return -1
                }
                val file = sink.openFile(path, entry) ?: return -1
                openIndex = index
                return file.detachFd()
            }

            override fun onResult(index: Int, result: Int) {
                val entry = entries[index]
                val reason = failureReason(result, entry)
                if (reason == null) extracted++ else plan.failures += EntryFailure(entry, reason)
                if (openIndex == index) sink.onFileFinished(plan.paths.getValue(index), entry, reason == null)
                openIndex = -1
                if (reason == FailureReason.WRONG_PASSWORD && stopOnWrongPassword && !passwordConfirmed) {
                    throw ArchiveException.WrongPassword()
                }
                if (reason == null && entry.isEncrypted && entry.size != 0L) passwordConfirmed = true
            }

            override fun onProgress(completed: Long, total: Long) = progress.onProgress(completed, total)
        }
        SevenZipNative.check(
            SevenZipNative.extract(handle, plan.paths.keys.toIntArray(), password, maxBytes, callback)
        )
        return ExtractReport(extracted, plan.failures, SevenZipNative.isDamaged(handle))
    }

    override fun close() {
        if (closed) return
        closed = true
        SevenZipNative.close(handle)
    }

    companion object {
        // 7-Zip appends the XAR table of contents as if it were a file.
        private const val XAR_CATALOG = "[TOC].xml"
        private const val RESULT_OK = 0
        private const val RESULT_UNSUPPORTED_METHOD = 1
        private const val RESULT_WRONG_PASSWORD = 9

        // Decrypting with a wrong password usually shows up as corrupt data.
        private fun failureReason(result: Int, entry: ArchiveEntry) = when {
            result == RESULT_OK -> null
            result == RESULT_UNSUPPORTED_METHOD -> FailureReason.UNSUPPORTED_METHOD
            result == RESULT_WRONG_PASSWORD || entry.isEncrypted -> FailureReason.WRONG_PASSWORD
            else -> FailureReason.CORRUPT
        }

        /** With [names], the archive finds its parts by name, starting at the part with index [first]. */
        fun open(
            input: ArchiveInput,
            format: String,
            password: String?,
            names: List<String>? = null,
            first: Int = 0,
        ): SevenZipReader {
            val handle = LongArray(1)
            val partMayBeMissing = input.isSplit && (names != null || input.lastPartMayBeMissing)
            val status = SevenZipNative.open(input.detachFds(), names?.toTypedArray(), first, password, handle)
            if (status == SevenZipNative.Status.TRUNCATED && partMayBeMissing) throw ArchiveException.MissingVolume()
            SevenZipNative.check(status)
            if (partMayBeMissing && SevenZipNative.isIncomplete(handle[0])) {
                SevenZipNative.close(handle[0])
                throw ArchiveException.MissingVolume()
            }
            return SevenZipReader(handle[0], format, password)
        }
    }
}
