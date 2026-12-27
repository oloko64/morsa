package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.nio.ByteBuffer
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Sizes above 4 GiB overflow 32-bit fields. Content is streamed through pipes, so it never reaches storage. */
@RunWith(Parameterized::class)
class LargeFileTest(private val name: String, private val options: CreateOptions) {
    private val size = 4L * 1024 * MIB + 12_345

    @Test
    fun fileLargerThan4GiB() {
        val lab = Lab("large")
        val threads = Executors.newFixedThreadPool(2)
        try {
            val item = SourceItem("large", false, size, null) {
                val (read, write) = ParcelFileDescriptor.createPipe()
                threads.execute {
                    ParcelFileDescriptor.AutoCloseOutputStream(write).use { output ->
                        var position = 0L
                        while (position < size) {
                            val block = block(position)
                            val count = minOf(size - position, block.size.toLong()).toInt()
                            output.write(block, 0, count)
                            position += count
                        }
                    }
                }
                read
            }
            Archives.create(lab.output(name), listOf(item), options)

            lab.open(name, null).use { archive ->
                assertEquals(size, archive.entries.single().size)
                var mismatch = threads.submit(Callable { -1L to 0L })
                val report = archive.extract(object : OutputSink {
                    override fun createDirectory(path: String) = Unit
                    override fun openFile(path: String, entry: ArchiveEntry): ParcelFileDescriptor {
                        val (read, write) = ParcelFileDescriptor.createPipe()
                        mismatch = threads.submit(Callable { compare(read) })
                        return write
                    }
                })
                assertEquals(1, report.extractedFiles)
                assertEquals(emptyList<EntryFailure>(), report.failures)
                assertEquals("first wrong block to length", -1L to size, mismatch.get(1, TimeUnit.MINUTES))
            }
        } finally {
            threads.shutdownNow()
            lab.delete()
        }
    }

    // Each block starts with its own position, so lost, repeated and reordered blocks are all visible.
    private fun block(position: Long): ByteArray =
        ByteArray(BLOCK).also { ByteBuffer.wrap(it).putLong(position).putLong(position * 31) }

    private fun compare(read: ParcelFileDescriptor): Pair<Long, Long> {
        var firstWrong = -1L
        var position = 0L
        ParcelFileDescriptor.AutoCloseInputStream(read).use { input ->
            val actual = ByteArray(BLOCK)
            while (true) {
                val count = input.readNBytesCompat(actual)
                if (count == 0) break
                val expected = block(position)
                if (firstWrong < 0 && (0 until count).any { actual[it] != expected[it] }) firstWrong = position
                position += count
            }
        }
        return firstWrong to position
    }

    private fun java.io.InputStream.readNBytesCompat(buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val count = read(buffer, total, buffer.size - total)
            if (count < 0) break
            total += count
        }
        return total
    }

    companion object {
        private const val BLOCK = 1024 * 1024

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun formats(): List<Array<Any>> = listOf(
            arrayOf("large.7z", SevenZipOptions(level = 1)),
            arrayOf("large.zip", ZipOptions(level = 1)),
            arrayOf("large.tar.zst", TarOptions(StreamCompression.Zstd(1))),
        )
    }
}
