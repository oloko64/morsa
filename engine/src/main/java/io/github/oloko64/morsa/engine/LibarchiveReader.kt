package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import me.zhanghai.android.libarchive.Archive
import java.io.IOException
import java.nio.ByteBuffer
import me.zhanghai.android.libarchive.ArchiveEntry as NativeEntry
import me.zhanghai.android.libarchive.ArchiveException as NativeException

/** libarchive only reads forward, so every pass reopens the archive from the start. */
internal class LibarchiveReader private constructor(
    private val file: ArchiveInput,
    private val displayName: String,
    openProgress: ProgressListener,
) : ArchiveReader {
    private val fileSize = file.size

    // Nothing else reveals a damaged part in the middle when the format has no checksums.
    private var isDamaged = false

    override var formatName = ""
        private set

    override val entries: List<ArchiveEntry> = mutableListOf<ArchiveEntry>().also { found ->
        scan(openProgress) { _, entry, _ -> found.add(entry) }
    }

    override fun extract(
        sink: OutputSink,
        selection: Set<Int>?,
        maxBytes: Long,
        stopOnWrongPassword: Boolean,
        progress: ProgressListener,
    ): ExtractReport {
        val plan = ExtractPlan(entries, selection)
        val last = plan.paths.keys.maxOrNull() ?: return ExtractReport(0, plan.failures, isDamaged)
        val buffer = ByteBuffer.allocateDirect(BUFFER_SIZE)
        var extracted = 0
        var written = 0L
        scan(progress) { archive, entry, input ->
            val path = plan.paths[entry.index]
            if (path != null && entry.isDirectory) {
                sink.createDirectory(path)
            } else if (path != null) {
                sink.openFile(path, entry)?.let { output ->
                    var success = false
                    try {
                        output.use {
                            if (entry.size != 0L) written = copy(archive, input, it, buffer, written, maxBytes)
                        }
                        success = true
                        extracted++
                    } finally {
                        sink.onFileFinished(path, entry, success)
                    }
                }
            }
            // Reading to the end lets the compression format verify its last checksum.
            entry.index < last || last == entries.lastIndex
        }
        return ExtractReport(extracted, plan.failures, isDamaged)
    }

    private fun copy(
        archive: Long,
        input: Input,
        output: ParcelFileDescriptor,
        buffer: ByteBuffer,
        alreadyWritten: Long,
        maxBytes: Long,
    ): Long {
        var written = alreadyWritten
        while (true) {
            buffer.clear()
            Archive.readData(archive, buffer)
            input.throwFailure()
            buffer.flip()
            if (!buffer.hasRemaining()) return written
            if (buffer.remaining() > maxBytes - written) throw ArchiveException.LimitExceeded()
            written += buffer.remaining()
            while (buffer.hasRemaining()) Os.write(output.fileDescriptor, buffer)
        }
    }

    private fun scan(progress: ProgressListener, visit: (archive: Long, entry: ArchiveEntry, input: Input) -> Boolean) {
        val archive = Archive.readNew()
        val input = Input(progress)
        try {
            Archive.setCharset(archive, UTF_8)
            Archive.readSupportFilterAll(archive)
            FORMATS.forEach { Archive.readSupportFormatByCode(archive, it) }
            Archive.readSetReadCallback<Any?>(archive) { _, _ -> input.read() }
            if (!input.isGzip) {
                Archive.readSetSkipCallback<Any?>(archive) { _, _, request -> input.skip(request) }
                Archive.readSetSeekCallback<Any?>(archive) { _, _, offset, whence -> input.seek(offset, whence) }
            }
            // Without this, libarchive stops at the first empty tar block and ignores everything after it.
            Archive.readSetFormatOption(
                archive, "tar".encodeToByteArray(), "read_concatenated_archives".encodeToByteArray(), "1".encodeToByteArray(),
            )
            // readOpen1 crashes when no callback data was set, even though the callbacks do not use it.
            Archive.readSetCallbackData<Any?>(archive, null)
            Archive.readOpen1(archive)
            var index = 0
            while (true) {
                val native = Archive.readNextHeader(archive)
                if (native == 0L) {
                    if (file.isSplit) requireTarEnd(archive)
                    break
                }
                if (index == 0) checkFormat(archive, input)
                if (!visit(archive, toEntry(archive, native, index++), input)) break
            }
            input.throwFailure()
            if (index == 0) {
                checkFormat(archive, input)
                if (isEmptyStream(archive)) visit(archive, emptyFile(), input)
            }
        } catch (e: NativeException) {
            // A cut-off bzip2 block hides the format of its content.
            val isCompressedPart = file.isSplit && Archive.filterCode(archive, 0) != Archive.FILTER_NONE
            val isUnknown = Archive.format(archive) == 0 && !isCompressedPart
            val failure = input.failure ?: if (isUnknown) ArchiveException.Unsupported() else ArchiveException.Corrupt(e)
            throw if (failure is ArchiveException.Corrupt && input.reachedEnd) endOfInput(failure) else failure
        } catch (e: ErrnoException) {
            throw ArchiveException.Failed("Could not read or write a file", e)
        } finally {
            Archive.free(archive)
            input.close()
        }
    }

    private fun endOfInput(cause: ArchiveException.Corrupt) =
        if (file.lastPartMayBeMissing) ArchiveException.MissingVolume() else cause

    /** A tar that was cut exactly between two files looks complete, except for the empty blocks at its end. */
    private fun requireTarEnd(archive: Long) {
        if (Archive.format(archive) and Archive.FORMAT_BASE_MASK != Archive.FORMAT_TAR) return
        if (Archive.filterBytes(archive, 0) - Archive.readHeaderPosition(archive) < TAR_END_SIZE) {
            throw endOfInput(ArchiveException.Corrupt())
        }
    }

    private inner class Input(private val progress: ProgressListener) : AutoCloseable {
        private val buffer = ByteBuffer.allocateDirect(BUFFER_SIZE)
        private var position = 0L
        private val gzip = if (startsWithGzipMagic()) GzipDecoder(::readFile) else null
        private val gzipOutput = if (gzip != null) ByteArray(BUFFER_SIZE) else ByteArray(0)
        private val gzipBuffer = ByteBuffer.allocateDirect(gzipOutput.size)
        val isGzip get() = gzip != null
        val reachedEnd get() = position >= fileSize

        /** libarchive replaces exceptions from callbacks with its own, so the original is kept here. */
        var failure: ArchiveException? = null
            private set

        fun read(): ByteBuffer? {
            if (gzip == null) return readFile()
            val count = try {
                gzip.read(gzipOutput)
            } catch (e: NativeException) {
                throw e
            } catch (e: IOException) {
                fail(ArchiveException.Corrupt(e))
            }
            if (count < 0) return null
            gzipBuffer.clear()
            gzipBuffer.put(gzipOutput, 0, count).flip()
            return gzipBuffer
        }

        /** libarchive can treat a failed read as the end of the file, so its result alone is not enough. */
        fun throwFailure() {
            failure?.let { throw it }
        }

        override fun close() {
            gzip?.close()
        }

        private fun startsWithGzipMagic(): Boolean {
            val head = ByteArray(2)
            val buffer = ByteBuffer.wrap(head)
            while (buffer.hasRemaining() && file.read(buffer, buffer.position().toLong()) > 0) buffer.limit(head.size)
            return !buffer.hasRemaining() &&
                head[0] == 0x1F.toByte() && head[1] == 0x8B.toByte()
        }

        private fun readFile(): ByteBuffer? {
            if (!progress.onProgress(position, fileSize)) fail(ArchiveException.Cancelled())
            buffer.clear()
            val count = try {
                file.read(buffer, position)
            } catch (e: ErrnoException) {
                fail(ArchiveException.Failed("Could not read the archive", e))
            }
            if (count <= 0) return null
            position += count
            buffer.flip()
            return buffer
        }

        fun skip(request: Long): Long {
            val skipped = request.coerceIn(0, maxOf(0, fileSize - position))
            position += skipped
            return skipped
        }

        fun seek(offset: Long, whence: Int): Long {
            position = when (whence) {
                OsConstants.SEEK_CUR -> position + offset
                OsConstants.SEEK_END -> fileSize + offset
                else -> offset
            }
            return position
        }

        private fun fail(cause: ArchiveException): Nothing {
            failure = cause
            throw NativeException(Archive.ERRNO_FATAL, cause.message, cause)
        }
    }

    // The raw format accepts any file, so it only counts as an archive when a compression filter matched.
    private fun checkFormat(archive: Long, input: Input) {
        val format = Archive.format(archive)
        val base = format and Archive.FORMAT_BASE_MASK
        val compressed = input.isGzip || Archive.filterCode(archive, 0) != Archive.FILTER_NONE
        if ((base == Archive.FORMAT_EMPTY && !compressed) || base == Archive.FORMAT_MTREE || (isRaw(archive) && !compressed)) {
            throw ArchiveException.Unsupported()
        }
        isDamaged = !compressed && file.hasUnevenParts
        formatName = Archive.formatName(archive)?.decodeToString().orEmpty()
    }

    private fun isEmptyStream(archive: Long) =
        Archive.format(archive) and Archive.FORMAT_BASE_MASK == Archive.FORMAT_EMPTY

    private fun emptyFile() = ArchiveEntry(0, contentName(), false, 0, null, isEncrypted = false, isLink = false)

    private fun contentName() = displayName.substringBeforeLast('.').ifEmpty { displayName }

    private fun isRaw(archive: Long) =
        Archive.format(archive) and Archive.FORMAT_BASE_MASK == Archive.FORMAT_RAW

    private fun toEntry(archive: Long, native: Long, index: Int): ArchiveEntry {
        val path = if (isRaw(archive)) {
            contentName()
        } else {
            pathname(native)
        }
        return ArchiveEntry(
            index = index,
            path = path,
            isDirectory = NativeEntry.filetype(native) == NativeEntry.AE_IFDIR,
            size = if (NativeEntry.sizeIsSet(native)) NativeEntry.size(native) else null,
            modifiedMillis = if (NativeEntry.mtimeIsSet(native)) NativeEntry.mtime(native) * 1000 else null,
            isEncrypted = NativeEntry.isEncrypted(native),
            isLink = NativeEntry.hardlinkIsSet(native) || NativeEntry.filetype(native) == NativeEntry.AE_IFLNK,
        )
    }

    // The UTF-8 getter normalizes accents, which can turn two different names into the same one.
    private fun pathname(native: Long): String {
        val bytes = NativeEntry.pathname(native)
        return try {
            bytes?.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            null
        } ?: NativeEntry.pathnameUtf8(native) ?: bytes?.decodeToString().orEmpty()
    }

    override fun close() = file.close()

    companion object {
        private const val BUFFER_SIZE = 256 * 1024
        private const val TAR_END_SIZE = 1024

        // mtree is left out because it claims plain text files. The formats that 7-Zip reads are left out so that
        // a compressed zip file is extracted as that file instead of its content.
        private val FORMATS = intArrayOf(
            Archive.FORMAT_TAR,
            Archive.FORMAT_CPIO,
            Archive.FORMAT_AR,
            Archive.FORMAT_CAB,
            Archive.FORMAT_ISO9660,
            Archive.FORMAT_LHA,
            Archive.FORMAT_EMPTY,
            Archive.FORMAT_RAW,
        )
        internal val UTF_8 = "UTF-8".encodeToByteArray()

        fun open(file: ArchiveInput, displayName: String, progress: ProgressListener) =
            LibarchiveReader(file, displayName, progress)
    }
}
