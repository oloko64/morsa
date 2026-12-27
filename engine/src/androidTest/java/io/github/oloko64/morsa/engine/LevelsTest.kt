package io.github.oloko64.morsa.engine

import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.random.Random

/** Every level of every method, because each level can select a different encoder. */
@RunWith(Parameterized::class)
class LevelsTest(@Suppress("unused") private val name: String, private val options: List<CreateOptions>) {
    @Test
    fun everyLevelKeepsTheContent() {
        val lab = Lab("levels")
        val files = mapOf(
            "text" to List(12_000) { "entry ${it * 31 % 977} value ${it % 13}\n" }.joinToString("").encodeToByteArray(),
            "random" to Random(5).nextBytes(150_000),
            "zeros" to ByteArray(300_000),
        )
        options.forEach { lab.assertRoundTrip("levels", files, it, null) }
        lab.delete()
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun methods(): List<Array<Any>> = listOf(
            arrayOf("7z lzma2", (0..9).map { SevenZipOptions(level = it) }),
            arrayOf("7z lzma", (1..9).map { SevenZipOptions(SevenZipMethod.Lzma(), it) }),
            arrayOf("7z ppmd", (1..9).map { SevenZipOptions(SevenZipMethod.Ppmd(), it) }),
            arrayOf("7z bzip2", (1..9).map { SevenZipOptions(SevenZipMethod.Bzip2, it) }),
            arrayOf("7z deflate", (1..9).map { SevenZipOptions(SevenZipMethod.Deflate(), it) }),
            arrayOf("zip deflate", (0..9).map { ZipOptions(level = it) }),
            arrayOf("zip deflate64", (1..9).map { ZipOptions(ZipMethod.Deflate64(), it) }),
            arrayOf("zip bzip2", (1..9).map { ZipOptions(ZipMethod.Bzip2, it) }),
            arrayOf("zip lzma", (1..9).map { ZipOptions(ZipMethod.Lzma(), it) }),
            arrayOf("zip ppmd", (1..9).map { ZipOptions(ZipMethod.Ppmd(), it) }),
            arrayOf("gzip", (1..9).map { TarOptions(StreamCompression.Gzip(it)) }),
            arrayOf("bzip2", (1..9).map { TarOptions(StreamCompression.Bzip2(it)) }),
            arrayOf("xz", (0..9).map { TarOptions(StreamCompression.Xz(it)) }),
            arrayOf("zstd", (1..19).map { TarOptions(StreamCompression.Zstd(it)) }),
            arrayOf("lz4", (1..9).map { TarOptions(StreamCompression.Lz4(it)) }),
        )
    }
}
