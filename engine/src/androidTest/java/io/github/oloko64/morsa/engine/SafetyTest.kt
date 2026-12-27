package io.github.oloko64.morsa.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class SafetyTest {
    @Test
    fun rejectsEscapingPathsAndLinks() {
        for (name in listOf("evil.tar", "evil.zip")) {
            val sink = DirectorySink(name)
            val report = TestFiles.openAsset(name).use { it.extract(sink) }
            assertEquals(name, 3, report.failures.count { it.reason == FailureReason.UNSAFE_PATH })
            assertTrue(name, report.failures.any { it.reason == FailureReason.LINK })
            assertEquals(name, "ok", sink.files().getValue("good/ok.txt").decodeToString())
            assertTrue(name, File(TestFiles.work, "extracted").list()!!.none { it.startsWith("escape") })
        }
    }

    @Test
    fun stopsAtTheSizeLimit() {
        TestFiles.openAsset("bomb.zip").use {
            assertThrows(ArchiveException.LimitExceeded::class.java) { it.extract(DirectorySink("bomb"), maxBytes = MIB) }
        }
        Archives.create(TestFiles.output("limit.tar.zst"), TestFiles.items, TarOptions(StreamCompression.Zstd()))
        TestFiles.open("limit.tar.zst").use {
            assertThrows(ArchiveException.LimitExceeded::class.java) { it.extract(DirectorySink("limit"), maxBytes = MIB) }
        }
    }

    @Test
    fun cancelsEveryEngine() {
        val cancel = ProgressListener { _, _ -> false }
        for ((name, options) in mapOf("c.7z" to SevenZipOptions(), "c.zip" to ZipOptions(threads = 4), "c.tar" to TarOptions())) {
            assertThrows(name, ArchiveException.Cancelled::class.java) {
                Archives.create(TestFiles.output(name), TestFiles.items, options, progress = cancel)
            }
            Archives.create(TestFiles.output(name), TestFiles.items, options)
            TestFiles.open(name).use {
                assertThrows(name, ArchiveException.Cancelled::class.java) {
                    it.extract(DirectorySink(name), progress = cancel)
                }
            }
        }
    }

    @Test
    fun cancelsOpeningAndReportsReadProgress() {
        Archives.create(TestFiles.output("o.tar.gz"), TestFiles.items, TarOptions(StreamCompression.Gzip()))
        assertThrows(ArchiveException.Cancelled::class.java) { TestFiles.open("o.tar.gz") { read, _ -> read == 0L } }
        var last = 0L to 0L
        TestFiles.open("o.tar.gz") { read, total -> last = read to total; true }.close()
        assertEquals(File(TestFiles.work, "archives/o.tar.gz").length(), last.second)
        assertTrue(last.first > last.second / 2)
    }

    @Test
    fun stopsEarlyOnWrongPassword() {
        val zip = ZipOptions() to ZIP_PASSWORD
        val sevenZip = SevenZipOptions(encryptHeaders = false) to PASSWORD
        for ((name, options) in mapOf("w.zip" to zip, "w.7z" to sevenZip)) {
            Archives.create(TestFiles.output(name), TestFiles.items, options.first, options.second)
            TestFiles.open(name, "wrong").use {
                assertThrows(name, ArchiveException.WrongPassword::class.java) {
                    it.extract(DirectorySink(name), stopOnWrongPassword = true)
                }
            }
            TestFiles.open(name, options.second).use {
                val report = it.extract(DirectorySink(name), stopOnWrongPassword = true)
                assertEquals(TestFiles.content.size, report.extractedFiles)
            }
        }
    }

    @Test
    fun forwardsCallerExceptions() {
        val broken = SourceItem("broken", false, 10, null) { throw IOException("gone") }
        for (options in listOf(SevenZipOptions(), ZipOptions(), TarOptions())) {
            val error = assertThrows(IOException::class.java) {
                Archives.create(TestFiles.output("broken"), listOf(broken), options)
            }
            assertEquals("gone", error.message)
        }
    }

    @Test
    fun rejectsDamagedAndUnknownFiles() {
        Archives.create(TestFiles.output("whole.7z"), TestFiles.items, SevenZipOptions())
        val whole = File(TestFiles.work, "archives/whole.7z").readBytes()
        File(TestFiles.work, "archives/cut.7z").writeBytes(whole.copyOf(whole.size / 2))
        assertThrows(ArchiveException.Corrupt::class.java) { TestFiles.open("cut.7z") }

        val flipped = whole.copyOf().also { it[whole.size / 2] = (it[whole.size / 2] + 1).toByte() }
        File(TestFiles.work, "archives/flipped.7z").writeBytes(flipped)
        TestFiles.open("flipped.7z").use {
            val report = it.extract(DirectorySink("flipped"))
            assertTrue(report.failures.any { failure -> failure.reason == FailureReason.CORRUPT })
            assertEquals(TestFiles.content.size, report.extractedFiles + report.failures.size)
        }

        for ((name, bytes) in mapOf("note.txt" to "just text".encodeToByteArray(), "nothing.gz" to ByteArray(0))) {
            File(TestFiles.work, "archives/$name").writeBytes(bytes)
            assertThrows(name, ArchiveException.Unsupported::class.java) { TestFiles.open(name) }
        }
    }

    @Test
    fun rejectsInvalidOptions() {
        val invalid = listOf(
            SevenZipOptions(SevenZipMethod.Ppmd(order = 99)) to null,
            SingleFileOptions(StreamCompression.Gzip()) to null,
            TarOptions(StreamCompression.Zstd(level = 99)) to null,
        )
        for ((options, password) in invalid) {
            assertThrows("$options", ArchiveException.InvalidOptions::class.java) {
                Archives.create(TestFiles.output("invalid"), TestFiles.items, options, password)
            }
        }
    }

    @Test
    fun rejectsPasswordsTheFormatCannotUse() {
        for ((options, password) in listOf(ZipOptions() to "sénha", ZipOptions() to "a".repeat(100), TarOptions() to "x")) {
            assertThrows("$options", ArchiveException.UnsupportedPassword::class.java) {
                Archives.create(TestFiles.output("invalid"), TestFiles.items, options, password)
            }
        }
    }

    @Test
    fun extractsOnlyTheSelection() {
        for ((name, options) in mapOf("s.7z" to SevenZipOptions(), "s.tar.xz" to TarOptions(StreamCompression.Xz()))) {
            Archives.create(TestFiles.output(name), TestFiles.items, options)
            val sink = DirectorySink(name)
            TestFiles.open(name).use { archive ->
                val target = archive.entries.single { it.path == "text.txt" }
                assertEquals(1, archive.extract(sink, setOf(target.index)).extractedFiles)
            }
            assertEquals(setOf("text.txt"), sink.files().keys)
        }
    }
}
