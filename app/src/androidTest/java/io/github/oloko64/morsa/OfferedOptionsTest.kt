package io.github.oloko64.morsa

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import io.github.oloko64.morsa.compress.ArchiveFormat
import io.github.oloko64.morsa.compress.Choices
import io.github.oloko64.morsa.compress.withLevel
import io.github.oloko64.morsa.engine.Archives
import io.github.oloko64.morsa.engine.CreateOptions
import io.github.oloko64.morsa.engine.Lz4BlockSize
import io.github.oloko64.morsa.engine.SevenZipMethod
import io.github.oloko64.morsa.engine.SevenZipOptions
import io.github.oloko64.morsa.engine.SingleFileOptions
import io.github.oloko64.morsa.engine.SourceItem
import io.github.oloko64.morsa.engine.StreamCompression
import io.github.oloko64.morsa.engine.TarOptions
import io.github.oloko64.morsa.engine.ZipEncryption
import io.github.oloko64.morsa.engine.ZipMethod
import io.github.oloko64.morsa.engine.ZipOptions
import io.github.oloko64.morsa.engine.verifyAgainst
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Everything that the screens let people choose must produce an archive that opens again. */
class OfferedOptionsTest {
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "options-test")

    private fun offered(): List<Pair<ArchiveFormat, CreateOptions>> = buildList {
        ArchiveFormat.entries.forEach { format ->
            (Choices.levels(format.initial) ?: 1..1).forEach { add(format to format.initial.withLevel(it)) }
        }
        val sevenZip = SevenZipOptions(threads = 2)
        val sevenZipMethods = Choices.sevenZipMethods +
            Choices.dictionaries.flatMap { listOf(SevenZipMethod.Lzma2(it), SevenZipMethod.Lzma(it)) } +
            Choices.lzmaWords.flatMap { listOf(SevenZipMethod.Lzma2(wordSize = it), SevenZipMethod.Lzma(wordSize = it)) } +
            Choices.deflateWords.map { SevenZipMethod.Deflate(it) } +
            Choices.ppmdMemory.map { SevenZipMethod.Ppmd(it) } + Choices.sevenZipOrders.map { SevenZipMethod.Ppmd(order = it) }
        sevenZipMethods.forEach { add(ArchiveFormat.SEVEN_ZIP to sevenZip.copy(method = it)) }
        Choices.solids.forEach { add(ArchiveFormat.SEVEN_ZIP to sevenZip.copy(solid = it, encryptHeaders = false)) }
        val zip = ZipOptions(threads = 2)
        val zipMethods = Choices.zipMethods + Choices.dictionaries.map { ZipMethod.Lzma(it) } +
            Choices.lzmaWords.map { ZipMethod.Lzma(wordSize = it) } + Choices.deflateWords.map { ZipMethod.Deflate(it) } +
            Choices.deflate64Words.map { ZipMethod.Deflate64(it) } + Choices.ppmdMemory.map { ZipMethod.Ppmd(it) } +
            Choices.zipOrders.map { ZipMethod.Ppmd(order = it) }
        zipMethods.forEach { add(ArchiveFormat.ZIP to zip.copy(method = it)) }
        ZipEncryption.entries.forEach { add(ArchiveFormat.ZIP to zip.copy(encryption = it)) }
        Choices.threads.forEach {
            add(ArchiveFormat.SEVEN_ZIP to sevenZip.copy(threads = it))
            add(ArchiveFormat.TAR_XZ to TarOptions(StreamCompression.Xz(3, it)))
            add(ArchiveFormat.ZST to SingleFileOptions(StreamCompression.Zstd(3, Choices.LONG_WINDOW_LOG, it)))
            add(ArchiveFormat.TAR_ZST to TarOptions(StreamCompression.Zstd(3, threads = it)))
        }
        Lz4BlockSize.entries.forEach { add(ArchiveFormat.TAR_LZ4 to TarOptions(StreamCompression.Lz4(1, it, false, true))) }
    }

    @Test
    fun everyOfferedOptionWorks() {
        folder.mkdirs()
        try {
            val files = listOf("a.txt" to List(3_000) { "line $it\n" }.joinToString(""), "b.txt" to "b").map { (name, text) ->
                val file = File(folder, name).apply { writeText(text) }
                SourceItem(name, false, file.length(), null) { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) }
            }
            val failures = offered().mapNotNull { (format, options) ->
                val items = if (format.isSingleFile) files.take(1) else files
                val password = if (format.hasEncryption) "password" else null
                val archive = File(folder, "result.${format.extension}").apply { delete() }
                try {
                    val mode = ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE
                    Archives.create(ParcelFileDescriptor.open(archive, mode), items, options, password)
                    Archives.open(ParcelFileDescriptor.open(archive, ParcelFileDescriptor.MODE_READ_ONLY), archive.name, password)
                        .use { it.verifyAgainst(items, format.isSingleFile) }
                    null
                } catch (e: Exception) {
                    "$options: $e"
                }
            }
            assertEquals("", failures.joinToString("\n"))
        } finally {
            folder.deleteRecursively()
        }
    }
}
