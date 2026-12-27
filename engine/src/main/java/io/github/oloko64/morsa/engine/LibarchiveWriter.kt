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

    fun createTar(
        output: ParcelFileDescriptor,
        items: List<SourceItem>,
        compression: StreamCompression,
        progress: ProgressListener,
    ) = create(output, items, compression, progress, Archive::writeSetFormatPaxRestricted)

    fun createSingleFile(
        output: ParcelFileDescriptor,
        items: List<SourceItem>,
        compression: StreamCompression,
        progress: ProgressListener,
    ) {
        if (items.size != 1 || items[0].isDirectory || compression == StreamCompression.None) {
            output.close()
            throw ArchiveException.InvalidOptions()
        }
        create(output, items, compression, progress, Archive::writeSetFormatRaw)
    }

    private fun create(
        output: ParcelFileDescriptor,
        items: List<SourceItem>,
        compression: StreamCompression,
        progress: ProgressListener,
        setFormat: (Long) -> Unit,
    ) = output.use {
        val archive = Archive.writeNew()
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
            Archive.writeOpenFd(archive, output.fd)
            writeItems(archive, items, progress)
            Archive.writeClose(archive)
            finished = true
        } catch (e: NativeException) {
            throw ArchiveException.Failed(e.message ?: "libarchive failed", e)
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

    private fun writeItems(archive: Long, items: List<SourceItem>, progress: ProgressListener) {
        val total = items.sumOf { if (it.isDirectory) 0 else it.size }
        val buffer = ByteBuffer.allocateDirect(BUFFER_SIZE)
        var completed = 0L
        for (item in items) {
            writeHeader(archive, item)
            if (item.isDirectory) continue
            var remaining = item.size
            item.open().use { input ->
                while (remaining > 0) {
                    if (!progress.onProgress(completed, total)) throw ArchiveException.Cancelled()
                    buffer.clear().limit(minOf(remaining, BUFFER_SIZE.toLong()).toInt())
                    val count = Os.read(input.fileDescriptor, buffer)
                    if (count <= 0) throw ArchiveException.Failed("${item.path} changed while it was being read")
                    buffer.flip()
                    while (buffer.hasRemaining()) Archive.writeData(archive, buffer)
                    remaining -= count
                    completed += count
                }
            }
        }
        progress.onProgress(completed, total)
    }

    private fun writeHeader(archive: Long, item: SourceItem) {
        val entry = NativeEntry.new2(archive)
        try {
            NativeEntry.setPathnameUtf8(entry, item.path)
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
            }
            is StreamCompression.Bzip2 -> {
                Archive.writeAddFilterBzip2(archive)
                option("bzip2", "compression-level", compression.level)
            }
            is StreamCompression.Xz -> {
                Archive.writeAddFilterXz(archive)
                option("xz", "compression-level", compression.level)
                option("xz", "threads", compression.threads)
            }
            is StreamCompression.Zstd -> {
                Archive.writeAddFilterZstd(archive)
                option("zstd", "compression-level", compression.level)
                compression.longDistanceWindowLog?.let { option("zstd", "long", it) }
                option("zstd", "threads", compression.threads)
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
