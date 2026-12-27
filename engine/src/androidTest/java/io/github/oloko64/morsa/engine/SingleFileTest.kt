package io.github.oloko64.morsa.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.random.Random

class SingleFileTest {
    private fun gzip(content: String) =
        ByteArrayOutputStream().also { GZIPOutputStream(it).use { out -> out.write(content.encodeToByteArray()) } }.toByteArray()

    private fun extract(bytes: ByteArray): ByteArray {
        val lab = Lab("gzip-members")
        lab.file("a.gz").writeBytes(bytes)
        return lab.open("a.gz", null).use(lab::extract).files.single().second
    }

    @Test
    fun sizesAroundBufferBoundaries() {
        val sizes = listOf(0, 1, 511, 512, 65_535, 65_536, 65_537, 262_143, 262_144, 262_145, 1_048_577)
        for (format in Formats.singles) {
            val lab = Lab("single")
            for (size in sizes) {
                val bytes = Random(size).nextBytes(size)
                lab.create(format.name, mapOf("a" to bytes), format.options, null)
                val files = lab.open(format.name, null).use(lab::extract).files
                assertEquals("${format.name} $size", 1, files.size)
                assertArrayEquals("${format.name} $size", bytes, files.single().second)
            }
            lab.delete()
        }
    }

    @Test
    fun contentThatLooksLikeAnotherFormat() {
        val lab = Lab("lookalike")
        lab.create("inner.zip", mapOf("x" to byteArrayOf(1)), ZipOptions(), null)
        lab.create("inner.7z", mapOf("x" to byteArrayOf(1)), SevenZipOptions(), null)
        val contents = mapOf(
            "numbers" to (1..20_000).joinToString("\n", postfix = "\n").encodeToByteArray(),
            "words" to "one\ntwo\nthree\n".encodeToByteArray(),
            "mtree" to "#mtree\n./a type=file\n".encodeToByteArray(),
            "json" to "{\"a\": 1}\n".encodeToByteArray(),
            "one newline" to "\n".encodeToByteArray(),
            "zip" to lab.file("inner.zip").readBytes(),
            "7z" to lab.file("inner.7z").readBytes(),
        )
        for (format in Formats.singles) {
            for ((what, bytes) in contents) {
                lab.create(format.name, mapOf("a" to bytes), format.options, null)
                val files = lab.open(format.name, null).use(lab::extract).files
                assertEquals("$what in ${format.name}", listOf("a"), files.map { it.first })
                assertArrayEquals("$what in ${format.name}", bytes, files.single().second)
            }
        }
        lab.delete()
    }

    @Test
    fun gzipHasNoCreationTime() {
        val lab = Lab("gzip-time")
        for (format in (Formats.singles + Formats.containers).filter { it.name.endsWith(".gz") }) {
            lab.create(format.name, mapOf("a" to byteArrayOf(1)), format.options, null)
            assertArrayEquals(format.name, ByteArray(4), lab.file(format.name).readBytes().copyOfRange(4, 8))
        }
        lab.delete()
    }

    @Test
    fun gzipWithSeveralMembers() {
        assertEquals("onetwo", extract(gzip("one") + gzip("two")).decodeToString())
        assertEquals("one", extract(gzip("one") + ByteArray(512)).decodeToString())
    }

    @Test
    fun gzipWithDamagedSecondMember() {
        for (tail in listOf("junk".encodeToByteArray(), gzip("two").also { it[1] = 0 }, gzip("two").copyOf(12))) {
            assertThrows(ArchiveException.Corrupt::class.java) { extract(gzip("one") + tail) }
        }
    }
}
