package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException

class VerifierTest {
    private val stored = ZipOptions(ZipMethod.Store)

    private fun create(name: String, options: CreateOptions, items: List<SourceItem> = TestFiles.items, password: String? = null) =
        Archives.create(TestFiles.output(name), items, options, password)

    private fun verify(name: String, items: List<SourceItem> = TestFiles.items, password: String? = null, singleFile: Boolean = false) =
        TestFiles.open(name, password).use { it.verifyAgainst(items, singleFile) }

    private fun file(path: String, content: ByteArray): SourceItem {
        val file = File(TestFiles.work, "verify/${path.hashCode()}-${content.size}").apply { parentFile!!.mkdirs() }
        file.writeBytes(content)
        return TestFiles.item(file, path)
    }

    @Test
    fun acceptsWhatWasJustCreated() {
        val tar = listOf(StreamCompression.None, StreamCompression.Gzip(), StreamCompression.Zstd()).map(::TarOptions)
        (tar + ZipOptions() + SevenZipOptions()).forEachIndexed { i, options ->
            create("verify-$i", options)
            verify("verify-$i")
        }
        create("verify-secret.7z", SevenZipOptions(), password = PASSWORD)
        verify("verify-secret.7z", password = PASSWORD)
        create("verify-secret.zip", ZipOptions(), password = ZIP_PASSWORD)
        verify("verify-secret.zip", password = ZIP_PASSWORD)
    }

    @Test
    fun acceptsFormatsWithoutNames() {
        val item = TestFiles.items.first { it.path == "text.txt" }
        create("verify.gz", SingleFileOptions(StreamCompression.Gzip()), listOf(item))
        verify("verify.gz", listOf(item), singleFile = true)
        assertThrows(VerificationFailed::class.java) {
            verify("verify.gz", listOf(file("text.txt", "other".encodeToByteArray())), singleFile = true)
        }
    }

    /** Tar has no checksum of the content, so only this comparison can notice the damage. */
    @Test
    fun noticesASingleDamagedByteInEveryFormat() {
        val marker = "find me 0123456789".encodeToByteArray()
        val items = listOf(file("a.txt", ByteArray(5_000) { 'a'.code.toByte() } + marker), file("b.txt", "b".encodeToByteArray()))
        listOf(TarOptions(), stored, SevenZipOptions(SevenZipMethod.Store)).forEachIndexed { i, options ->
            val name = "damaged-$i"
            create(name, options, items)
            verify(name, items)
            val archive = File(TestFiles.work, "archives/$name")
            val bytes = archive.readBytes()
            val position = String(bytes, Charsets.ISO_8859_1).indexOf(String(marker, Charsets.ISO_8859_1))
            bytes[position + 3] = 'X'.code.toByte()
            archive.writeBytes(bytes)
            assertThrows("$options", VerificationFailed::class.java) { verify(name, items) }
        }
    }

    @Test
    fun noticesMissingExtraAndDifferentFiles() {
        val one = file("one", byteArrayOf(1))
        val two = file("two", byteArrayOf(2))
        create("two.tar", TarOptions(), listOf(one, two))
        verify("two.tar", listOf(one, two))
        listOf(
            listOf(one),
            listOf(one, two, file("three", byteArrayOf(3))),
            listOf(one, file("two", byteArrayOf(9))),
            listOf(one, file("two", byteArrayOf(2, 2))),
            listOf(one, file("two", ByteArray(0))),
            listOf(one, SourceItem("two", true, 0, null) { error("not a file") }),
        ).forEach { items -> assertThrows(VerificationFailed::class.java) { verify("two.tar", items) } }
    }

    @Test
    fun stopsWhenAnOriginalCannotBeReadOrTheUserCancels() {
        create("unreadable.tar", TarOptions())
        val items = TestFiles.items.map { SourceItem(it.path, it.isDirectory, it.size, null) { throw IOException("gone") } }
        val error = assertThrows(Exception::class.java) { verify("unreadable.tar", items) }
        assertEquals(true, generateSequence<Throwable>(error) { it.cause }.any { it.message == "gone" })
        assertThrows(ArchiveException.Cancelled::class.java) {
            TestFiles.open("unreadable.tar").use { it.verifyAgainst(TestFiles.items) { _, _ -> false } }
        }
    }

    @Test
    fun reportsAnOriginalThatBreaksInTheMiddle() {
        val content = ByteArray(2_000_000) { it.toByte() }
        val item = file("big", content)
        create("breaks.tar", TarOptions(), listOf(item))
        val writeOnly = SourceItem("big", false, item.size, null) {
            ParcelFileDescriptor.open(File(TestFiles.work, "verify/unused").apply { writeText("") }, ParcelFileDescriptor.MODE_WRITE_ONLY)
        }
        assertThrows(ArchiveException.Failed::class.java) { verify("breaks.tar", listOf(writeOnly)) }
    }
}
