package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import android.system.Os
import java.io.Closeable
import java.nio.ByteBuffer

/** Writes a stream into files of [volumeBytes], which are opened when they are needed. */
internal class ArchiveOutput(
    private val volumeBytes: Long,
    private val openVolume: (Int) -> ParcelFileDescriptor,
) : Closeable {
    private var file: ParcelFileDescriptor? = null
    private var index = 0
    private var remaining = 0L
    var written = 0L
        private set

    fun write(data: ByteBuffer) {
        val end = data.limit()
        while (data.position() < end) {
            if (remaining == 0L) openNext()
            data.limit(minOf(end.toLong(), data.position() + remaining).toInt())
            val count = Os.write(file!!.fileDescriptor, data)
            remaining -= count
            written += count
            data.limit(end)
        }
    }

    private fun openNext() {
        close()
        file = openVolume(index++)
        remaining = volumeBytes
    }

    override fun close() {
        file?.close()
        file = null
    }
}
