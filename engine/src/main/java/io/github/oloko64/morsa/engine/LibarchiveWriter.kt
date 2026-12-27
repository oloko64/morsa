package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import me.zhanghai.android.libarchive.Archive
import java.nio.ByteBuffer
import me.zhanghai.android.libarchive.ArchiveEntry as NativeEntry
import me.zhanghai.android.libarchive.ArchiveException as NativeException

internal object LibarchiveWriter {
    private const val BUFFER_SIZE = 256 * 1024
    private const val FILE_MODE = 420 // 0644
    private const val DIRECTORY_MODE = 493 // 0755
    private val EMPTY_LZ4_FRAME = byteArrayOf(
        0x04, 0x22, 0x4D, 0x18, 0x64, 0x40, 0xA7.toByte(), 0, 0, 0, 0, 0x05, 0x5D, 0xCC.toByte(), 0x02,
    )

    // GNU tar headers keep names byte for byte. libarchive normalizes accents when it reads pax headers.
    fun createTar(
        output: ArchiveOutput,
        items: List<SourceItem>,
        compression: StreamCompression,
        progress: ProgressListener,
    ) = create(output, items, compression, progress, Archive::writeSetFormatGnutar)

    fun createSingleFile(
        output: ArchiveOutput,
        items: List<SourceItem>,
        compression: StreamCompression,
        progress: ProgressListener,
    ) {
        if (items.size != 1 || items[0].isDirectory || compression == StreamCompression.None) {
            throw ArchiveException.InvalidOptions()
        }
        if (compression is StreamCompression.Lz4 && items[0].size == 0L) {
            createEmptyLz4(output, items[0])
        } else {
            create(output, items, compression, progress, Archive::writeSetFormatRaw)
        }
    }

    // libarchive crashes when an lz4 stream ends without any data.
    private fun createEmptyLz4(output: ArchiveOutput, item: SourceItem) {
        item.open().use { input -> requireEnd(input, item) }
        output.write(ByteBuffer.wrap(EMPTY_LZ4_FRAME))
    }

    private fun requireEnd(input: ParcelFileDescriptor, item: SourceItem) {
        if (Os.read(input.fileDescriptor, ByteBuffer.allocateDirect(1)) != 0) {
            throw ArchiveException.SourceChanged(item.path)
        }
    }

    private fun create(
        output: ArchiveOutput,
        items: List<SourceItem>,
        compression: StreamCompression,
        progress: ProgressListener,
        setFormat: (Long) -> Unit,
    ) {
        val archive = Archive.writeNew()
        var failure: Throwable? = null
        var finished = false
        try {
            Archive.setCharset(archive, LibarchiveReader.UTF_8)
            try {
                setFormat(archive)
                addFilter(archive, compression)
                Archive.writeSetBytesInLastBlock(archive, 1)
            } catch (e: NativeException) {
                throw ArchiveException.InvalidOptions(e)
            }
            Archive.writeSetBytesPerBlock(archive, BUFFER_SIZE)
            Archive.writeOpen<Any?>(archive, null, null, { _, _, data ->
                try {
                    output.write(data)
                } catch (e: Throwable) {
                    // libarchive replaces exceptions from callbacks with its own.
                    failure = e
                    throw NativeException(Archive.ERRNO_FATAL, e.message, e)
                }
            }, null)
            // xz and zstd compress large blocks in the background, so their output comes much later than the input.
            val isPackedKnown = compression !is StreamCompression.Xz && compression !is StreamCompression.Zstd
            val total = items.sumOf { if (it.isDirectory) 0 else it.size }
            fun report(completed: Long): Boolean {
                if (isPackedKnown) progress.onPacked(output.written)
                return progress.onProgress(completed, total)
            }
            writeItems(archive, items, ::report)
            report(total)
            Archive.writeClose(archive)
            finished = true
            // Closing wrote the last block.
            report(total)
        } catch (e: NativeException) {
            throw when (val cause = failure) {
                null -> ArchiveException.Failed(e.message ?: "libarchive failed", e)
                is ErrnoException -> ArchiveException.Failed("Could not read or write a file", cause)
                else -> cause
            }
        } catch (e: ErrnoException) {
            throw ArchiveException.Failed("Could not read or write a file", e)
        } finally {
            // Without this, freeing the archive would pad the unfinished entry up to its declared size.
            if (!finished) ignoreErrors { Archive.writeFail(archive) }
            ignoreErrors { Archive.free(archive) }
        }
    }

    private inline fun ignoreErrors(block: () -> Unit) {
        try {
            block()
        } catch (_: NativeException) {
        }
    }

    private fun writeItems(archive: Long, items: List<SourceItem>, report: (completed: Long) -> Boolean) {
        val buffer = ByteBuffer.allocateDirect(BUFFER_SIZE)
        var completed = 0L
        for (item in items) {
            writeHeader(archive, item)
            if (item.isDirectory) continue
            var remaining = item.size
            item.open().use { input ->
                while (remaining > 0) {
                    if (!report(completed)) throw ArchiveException.Cancelled()
                    buffer.clear().limit(minOf(remaining, BUFFER_SIZE.toLong()).toInt())
                    val count = Os.read(input.fileDescriptor, buffer)
                    if (count <= 0) throw ArchiveException.SourceChanged(item.path)
                    buffer.flip()
                    while (buffer.hasRemaining()) Archive.writeData(archive, buffer)
                    remaining -= count
                    completed += count
                }
                requireEnd(input, item)
            }
        }
    }

    private fun writeHeader(archive: Long, item: SourceItem) {
        val entry = NativeEntry.new2(archive)
        try {
            NativeEntry.setPathname(entry, item.path.encodeToByteArray())
            NativeEntry.setFiletype(entry, if (item.isDirectory) NativeEntry.AE_IFDIR else NativeEntry.AE_IFREG)
            NativeEntry.setPerm(entry, if (item.isDirectory) DIRECTORY_MODE else FILE_MODE)
            NativeEntry.setSize(entry, if (item.isDirectory) 0 else item.size)
            item.modifiedMillis?.let { NativeEntry.setMtime(entry, it / 1000, 0) }
            Archive.writeHeader(archive, entry)
        } finally {
            NativeEntry.free(entry)
        }
    }

    private fun addFilter(archive: Long, compression: StreamCompression) {
        fun option(module: String, name: String, value: Any?) = Archive.writeSetFilterOption(
            archive, module.encodeToByteArray(), name.encodeToByteArray(), value?.toString()?.encodeToByteArray(),
        )
        when (compression) {
            StreamCompression.None -> Archive.writeAddFilterNone(archive)
            is StreamCompression.Gzip -> {
                Archive.writeAddFilterGzip(archive)
                option("gzip", "compression-level", compression.level)
                // Leaves out the creation time, so the same input always gives the same archive.
                option("gzip", "timestamp", null)
            }
            is StreamCompression.Bzip2 -> {
                Archive.writeAddFilterBzip2(archive)
                option("bzip2", "compression-level", compression.level)
            }
            is StreamCompression.Xz -> {
                Archive.writeAddFilterXz(archive)
                option("xz", "compression-level", compression.level)
                option("xz", "threads", compression.threads ?: 1)
            }
            is StreamCompression.Zstd -> {
                Archive.writeAddFilterZstd(archive)
                option("zstd", "compression-level", compression.level)
                compression.longDistanceWindowLog?.let { option("zstd", "long", it) }
                option("zstd", "threads", compression.threads ?: 1)
            }
            is StreamCompression.Lz4 -> {
                Archive.writeAddFilterLz4(archive)
                option("lz4", "compression-level", compression.level)
                option("lz4", "block-size", compression.blockSize.code)
                option("lz4", "stream-checksum", if (compression.streamChecksum) 1 else null)
                option("lz4", "block-checksum", if (compression.blockChecksum) 1 else null)
            }
        }
    }
}
