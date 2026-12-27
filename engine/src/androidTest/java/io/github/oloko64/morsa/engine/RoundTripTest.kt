package io.github.oloko64.morsa.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File

@RunWith(Parameterized::class)
class RoundTripTest(private val name: String, private val options: CreateOptions, private val password: String?) {
    @Test
    fun extractsWhatWasCompressed() {
        val single = options is SingleFileOptions
        val items = if (single) TestFiles.items.filter { it.path == "text.txt" } else TestFiles.items
        val expected = if (single) {
            mapOf(name.substringBeforeLast('.') to TestFiles.content.getValue("text.txt"))
        } else {
            TestFiles.content
        }
        Archives.create(TestFiles.output(name), items, options, password)

        val sink = DirectorySink(name)
        TestFiles.open(name, password).use { archive ->
            val report = archive.extract(sink)
            assertEquals(emptyList<EntryFailure>(), report.failures)
            assertEquals(expected.size, report.extractedFiles)
            if (!single) {
                archive.entries.forEach { assertEquals(it.path, TestFiles.MODIFIED, it.modifiedMillis) }
                TestFiles.directories.forEach { assertTrue(it, File(sink.root, it).isDirectory) }
            }
        }
        val actual = sink.files()
        assertEquals(expected.keys, actual.keys)
        expected.forEach { (path, bytes) -> assertArrayEquals(path, bytes, actual[path]) }
    }

    @Test
    fun protectsEncryptedContent() {
        if (password == null) return
        Archives.create(TestFiles.output(name), TestFiles.items, options, password)
        if (options is SevenZipOptions && options.encryptHeaders) {
            assertThrows(ArchiveException.PasswordRequired::class.java) { TestFiles.open(name) }
            assertThrows(ArchiveException.WrongPassword::class.java) { TestFiles.open(name, "wrong") }
            return
        }
        TestFiles.open(name).use {
            assertTrue(it.entries.any(ArchiveEntry::isEncrypted))
            assertThrows(ArchiveException.PasswordRequired::class.java) { it.extract(DirectorySink("$name-none")) }
        }
        TestFiles.open(name, "wrong").use { archive ->
            val report = archive.extract(DirectorySink("$name-wrong"))
            assertEquals(setOf(FailureReason.WRONG_PASSWORD), report.failures.map { it.reason }.toSet())
            assertEquals(TestFiles.content.size, report.extractedFiles + report.failures.size)
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any?>> = buildList {
            fun case(name: String, options: CreateOptions, password: String? = null) =
                add(arrayOf<Any?>(name, options, password))

            case("default.7z", SevenZipOptions())
            case("lzma2-tuned.7z", SevenZipOptions(SevenZipMethod.Lzma2(4 * MIB, 128), 9, SolidMode.Blocks(8 * MIB), 4))
            case("lzma.7z", SevenZipOptions(SevenZipMethod.Lzma()))
            case("ppmd.7z", SevenZipOptions(SevenZipMethod.Ppmd(32 * MIB, 8)))
            case("bzip2.7z", SevenZipOptions(SevenZipMethod.Bzip2, solid = SolidMode.Off))
            case("deflate.7z", SevenZipOptions(SevenZipMethod.Deflate(64)))
            case("store.7z", SevenZipOptions(SevenZipMethod.Store))
            case("encrypted-headers.7z", SevenZipOptions(), PASSWORD)
            case("encrypted-content.7z", SevenZipOptions(encryptHeaders = false), PASSWORD)

            case("default.zip", ZipOptions())
            case("deflate-threads.zip", ZipOptions(ZipMethod.Deflate(128), 9, 4))
            case("deflate64.zip", ZipOptions(ZipMethod.Deflate64()))
            case("bzip2.zip", ZipOptions(ZipMethod.Bzip2))
            case("lzma.zip", ZipOptions(ZipMethod.Lzma(4 * MIB, 64)))
            case("ppmd.zip", ZipOptions(ZipMethod.Ppmd()))
            case("store.zip", ZipOptions(ZipMethod.Store))
            ZipEncryption.entries.filter { it != ZipEncryption.ZIP_CRYPTO }
                .forEach { case("${it.name.lowercase()}.zip", ZipOptions(encryption = it), ZIP_PASSWORD) }
            case("zip_crypto.zip", ZipOptions(encryption = ZipEncryption.ZIP_CRYPTO), ZIP_PASSWORD)

            case("plain.tar", TarOptions())
            val streams = mapOf(
                "gz" to StreamCompression.Gzip(9),
                "bz2" to StreamCompression.Bzip2(),
                "xz" to StreamCompression.Xz(threads = 2),
                "zst" to StreamCompression.Zstd(19, 24, 2),
                "lz4" to StreamCompression.Lz4(9, Lz4BlockSize.KIB_256, blockChecksum = true),
            )
            streams.forEach { (extension, compression) ->
                case("archive.tar.$extension", TarOptions(compression))
                case("single.txt.$extension", SingleFileOptions(compression))
            }
        }
    }
}
