package io.github.oloko64.morsa.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

/** The size that is reported while an archive is created must belong to the data that was read so far. */
class PackedSizeTest {
    private val lab = Lab("packed")

    private val files by lazy {
        val random = Random(3)
        val words = List(4000) { String(CharArray(random.nextInt(2, 10)) { 'a' + random.nextInt(26) }) }
        fun text() = buildString { while (length < PIECE) append(words.random(random)).append(' ') }.take(PIECE).encodeToByteArray()
        // The same mix everywhere, because threads work on several places at once.
        List(8) { lab.source("$it", ByteArrayOutputStream().apply { repeat(16) { write(text()); write(random.nextBytes(PIECE)) } }.toByteArray()) }
    }

    @After
    fun cleanUp() = lab.delete()

    private class Recorder : ProgressListener {
        val sizes = mutableListOf<Long>()
        var atHalf = 0L

        override fun onPacked(bytes: Long) {
            sizes += bytes
        }

        override fun onProgress(completed: Long, total: Long): Boolean {
            if (completed <= total / 2) atHalf = sizes.lastOrNull() ?: 0
            return true
        }
    }

    private fun create(name: String, options: CreateOptions, password: String? = null) =
        Recorder().also { Archives.create(lab.output(name), files, options, password, it) }

    private fun assertInStep(name: String, options: CreateOptions, password: String? = null) {
        val recorder = create(name, options, password)
        val size = lab.file(name).length()
        assertEquals("$name went back", recorder.sizes.sorted(), recorder.sizes)
        assertTrue("$name: ${recorder.sizes.last()} of $size", recorder.sizes.last() in size * 98 / 100..size)
        assertTrue("$name: ${recorder.atHalf} of $size at half", recorder.atHalf in size / 5..size * 7 / 10)
    }

    @Test
    fun followsSevenZip() {
        val method = SevenZipMethod.Lzma2(MIB)
        assertInStep("one.7z", SevenZipOptions(method, 1, threads = 1))
        assertInStep("four.7z", SevenZipOptions(method, 1, threads = 4))
        assertInStep("encrypted.7z", SevenZipOptions(method, 1, threads = 4), PASSWORD)
        assertInStep("files.7z", SevenZipOptions(method, 1, SolidMode.Off, threads = 4))
    }

    @Test
    fun followsZip() {
        assertInStep("one.zip", ZipOptions(level = 1, threads = 1))
        assertInStep("four.zip", ZipOptions(level = 1, threads = 4))
        assertInStep("encrypted.zip", ZipOptions(level = 1, threads = 4), ZIP_PASSWORD)
    }

    @Test
    fun followsTar() {
        assertInStep("a.tar", TarOptions())
        assertInStep("a.tar.gz", TarOptions(StreamCompression.Gzip(1)))
        assertInStep("a.tar.bz2", TarOptions(StreamCompression.Bzip2(1)))
        assertInStep("a.tar.lz4", TarOptions(StreamCompression.Lz4()))
    }

    @Test
    fun staysSilentWhereTheSizeIsLate() {
        assertEquals(emptyList<Long>(), create("a.tar.xz", TarOptions(StreamCompression.Xz(1, 4))).sizes)
        assertEquals(emptyList<Long>(), create("a.tar.zst", TarOptions(StreamCompression.Zstd(1, threads = 4))).sizes)
    }

    private companion object {
        const val PIECE = 64 shl 10
    }
}
