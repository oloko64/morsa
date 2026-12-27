package io.github.oloko64.morsa.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FixtureTest {
    private fun extract(name: String, password: String? = null): Pair<ExtractReport, Map<String, ByteArray>> {
        val sink = DirectorySink(name)
        val report = TestFiles.openAsset(name, password).use { it.extract(sink) }
        return report to sink.files()
    }

    private fun assertSizes(name: String, expected: Map<String, Int>, password: String? = null) {
        val (report, files) = extract(name, password)
        assertEquals(expected, files.mapValues { it.value.size })
        assertTrue(report.failures.all { it.reason == FailureReason.LINK })
    }

    @Test
    fun rar4() = assertSizes("rar4.rar", mapOf("test.txt" to 20, "testdir/test.txt" to 20))

    @Test
    fun rar5() = assertSizes("rar5.rar", mapOf("test.bin" to 1200))

    @Test
    fun rar5UnicodeNames() = assertSizes("rar5-unicode.rar", mapOf("👋🌎.txt" to 13))

    @Test
    fun rar4EncryptedHeaders() {
        val name = "rar4-encrypted-headers.rar"
        assertThrows(ArchiveException.PasswordRequired::class.java) { TestFiles.openAsset(name) }
        assertSizes(name, mapOf("foo.txt" to 16, "bar.txt" to 16), "12345678")
    }

    @Test
    fun rarWrongPasswordOnlyFailsEncryptedEntries() {
        for (name in listOf("rar4-encrypted.rar", "rar5-encrypted.rar")) {
            val (report, _) = extract(name, "wrong")
            assertEquals(name, 2, report.extractedFiles)
            assertEquals(name, setOf("b.txt", "d.txt"), report.failures.map { it.entry.path }.toSet())
            assertTrue(name, report.failures.all { it.reason == FailureReason.WRONG_PASSWORD })
        }
    }

    @Test
    fun cab() = assertSizes("cab.cab", mapOf("empty" to 0, "dir1/file1" to 60, "dir2/file2" to 78))

    @Test
    fun lha() = assertSizes("lha.lzh", mapOf("file1" to 60, "file2" to 78))

    @Test
    fun rpm() = assertSizes("rpm.rpm", mapOf("etc/file1" to 6, "etc/file2" to 6, "etc/file3" to 6))

    @Test
    fun isoCpioXar() {
        for (name in listOf("iso.iso", "cpio.cpio", "xar.xar")) {
            val (report, files) = extract(name)
            assertEquals(name, emptyList<EntryFailure>(), report.failures)
            assertEquals(name, setOf("hello.txt", "dir/numbers.txt"), files.keys)
            assertEquals(name, "hello morsa\n", files.getValue("hello.txt").decodeToString())
            assertEquals(name, 5000, files.getValue("dir/numbers.txt").decodeToString().lines().size - 1)
        }
    }

    @Test
    fun arAndDeb() {
        assertEquals("hello morsa\n", extract("ar.ar").second.getValue("hello.txt").decodeToString())
        assertEquals(setOf("debian-binary", "data.tar.xz"), extract("deb.deb").second.keys)
    }
}
