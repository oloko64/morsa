package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import me.zhanghai.android.libarchive.Archive
import java.nio.ByteBuffer
import me.zhanghai.android.libarchive.ArchiveEntry as NativeEntry
import me.zhanghai.android.libarchive.ArchiveException as NativeException

/** libarchive only reads forward, so every pass reopens the archive from the start. */
internal class LibarchiveReader private constructor(
    private val file: ParcelFileDescriptor,
    private val displayName: String,
) : ArchiveReader {
    override var formatName = ""
        private set

    override val entries: List<ArchiveEntry> = buildList {
        scan { _, entry -> add(entry); true }
    }

    override fun extract(
        sink: OutputSink,
        selection: Set<Int>?,
        maxBytes: Long,
        progress: ProgressListener,
    ): ExtractReport {
        val plan = ExtractPlan(entries, selection)
        val last = plan.paths.keys.maxOrNull() ?: return ExtractReport(0, plan.failures)
        val total = plan.paths.keys.sumOf { entries[it].size ?: 0 }
        val buffer = ByteBuffer.allocateDirect(BUFFER_SIZE)
        var extracted = 0
        var written = 0L
        scan { archive, entry ->
            val path = plan.paths[entry.index]
            if (path != null && entry.isDirectory) {
                sink.createDirectory(path)
            } else if (path != null) {
                sink.openFile(path, entry)?.let { output ->
                    var success = false
                    try {
                        output.use {
                            written = copy(archive, it, buffer, written, maxBytes, total, progress)
                        }
                        success = true
                        extracted++
                    } finally {
                        sink.onFileFinished(path, entry, success)
                    }
                }
            }
            entry.index < last
        }
        return ExtractReport(extracted, plan.failures)
    }

    private fun copy(
        archive: Long,
        output: ParcelFileDescriptor,
        buffer: ByteBuffer,
        alreadyWritten: Long,
        maxBytes: Long,
        total: Long,
        progress: ProgressListener,
    ): Long {
        var written = alreadyWritten
        while (true) {
            if (!progress.onProgress(written, total)) throw ArchiveException.Cancelled()
            buffer.clear()
            Archive.readData(archive, buffer)
            buffer.flip()
            if (!buffer.hasRemaining()) return written
            if (buffer.remaining() > maxBytes - written) throw ArchiveException.LimitExceeded()
            written += buffer.remaining()
            while (buffer.hasRemaining()) Os.write(output.fileDescriptor, buffer)
        }
    }

    private fun scan(visit: (archive: Long, entry: ArchiveEntry) -> Boolean) {
        val archive = Archive.readNew()
        try {
            Archive.setCharset(archive, UTF_8)
            Archive.readSupportFilterAll(archive)
            Archive.readSupportFormatAll(archive)
            Archive.readSupportFormatByCode(archive, Archive.FORMAT_RAW)
            Os.lseek(file.fileDescriptor, 0, OsConstants.SEEK_SET)
            Archive.readOpenFd(archive, file.fd, BUFFER_SIZE.toLong())
            var index = 0
            while (true) {
                val native = Archive.readNextHeader(archive)
                if (native == 0L) break
                if (index == 0) checkFormat(archive)
                if (!visit(archive, toEntry(archive, native, index++))) break
            }
            if (index == 0) checkFormat(archive)
        } catch (e: NativeException) {
            throw if (Archive.format(archive) == 0) ArchiveException.Unsupported() else ArchiveException.Corrupt(e)
        } catch (e: ErrnoException) {
            throw ArchiveException.Failed("Could not read or write a file", e)
        } finally {
            Archive.free(archive)
        }
    }

    // The raw format accepts any file, so it only counts as an archive when a compression filter matched.
    private fun checkFormat(archive: Long) {
        val format = Archive.format(archive)
        val base = format and Archive.FORMAT_BASE_MASK
        val compressed = Archive.filterCode(archive, 0) != Archive.FILTER_NONE
        if (base == Archive.FORMAT_EMPTY || base == Archive.FORMAT_MTREE || (isRaw(archive) && !compressed)) {
            throw ArchiveException.Unsupported()
        }
        formatName = Archive.formatName(archive)?.decodeToString().orEmpty()
    }

    private fun isRaw(archive: Long) =
        Archive.format(archive) and Archive.FORMAT_BASE_MASK == Archive.FORMAT_RAW

    private fun toEntry(archive: Long, native: Long, index: Int): ArchiveEntry {
        val path = if (isRaw(archive)) {
            displayName.substringBeforeLast('.').ifEmpty { displayName }
        } else {
            NativeEntry.pathnameUtf8(native) ?: NativeEntry.pathname(native)?.decodeToString().orEmpty()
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

    override fun close() = file.close()

    companion object {
        private const val BUFFER_SIZE = 256 * 1024
        internal val UTF_8 = "UTF-8".encodeToByteArray()

        fun open(file: ParcelFileDescriptor, displayName: String) = LibarchiveReader(file, displayName)
    }
}
