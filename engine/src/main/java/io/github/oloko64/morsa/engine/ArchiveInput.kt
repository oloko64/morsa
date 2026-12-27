package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import android.system.Os
import java.io.Closeable
import java.nio.ByteBuffer

/** Reads one file, or the parts of a split archive as if they were a single file. */
internal class ArchiveInput(private val files: List<ParcelFileDescriptor>, val isSplit: Boolean) : Closeable {
    private val sizes = files.map { it.statSize }
    private val starts = sizes.runningFold(0L, Long::plus)
    val size = starts.last()

    /** The last part is usually shorter than the others, so a full one suggests that more should follow. */
    val lastPartMayBeMissing = isSplit && sizes.all { it == sizes[0] }

    val hasUnevenParts = isSplit && (sizes.dropLast(1).any { it != sizes[0] } || sizes.last() > sizes[0])

    fun fds() = IntArray(files.size) { files[it].fd }

    fun detachFds() = IntArray(files.size) { files[it].detachFd() }

    /** Reads from a single part, so the result can be shorter than the buffer. Returns 0 at the end. */
    fun read(buffer: ByteBuffer, position: Long): Int {
        if (!isSplit) return Os.pread(files[0].fileDescriptor, buffer, position)
        if (position >= size) return 0
        val part = starts.binarySearch(position).let { if (it >= 0) starts.lastIndexOf(starts[it]) else -it - 2 }
        buffer.limit(minOf(buffer.limit().toLong(), buffer.position() + starts[part + 1] - position).toInt())
        return Os.pread(files[part].fileDescriptor, buffer, position - starts[part])
    }

    override fun close() = files.forEach(ParcelFileDescriptor::close)
}
