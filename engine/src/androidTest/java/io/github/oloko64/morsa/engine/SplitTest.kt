package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import android.os.ParcelFileDescriptor.MODE_READ_ONLY
import android.os.ParcelFileDescriptor.MODE_READ_WRITE
import android.system.ErrnoException
import android.system.Os
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import kotlin.random.Random

class SplitTest {
    private val lab = Lab("split")
    private val parts = lab.file("parts").apply { mkdirs() }
    private val content = mapOf(
        "random" to Random(21).nextBytes(600_000),
        "text" to List(9_000) { "line $it of the document\n" }.joinToString("").encodeToByteArray(),
        "empty" to ByteArray(0),
        "dir/ação 🦭" to "tiny".encodeToByteArray(),
    )
    private val formats = Formats.containers + Formats.singles + listOf(
        Format("content.7z", SevenZipOptions(encryptHeaders = false), PASSWORD),
        Format("store.7z", SevenZipOptions(SevenZipMethod.Store)),
        Format("store.zip", ZipOptions(ZipMethod.Store, threads = 4)),
        Format("crypto.zip", ZipOptions(encryption = ZipEncryption.ZIP_CRYPTO), ZIP_PASSWORD),
    )

    @After
    fun cleanUp() {
        val leaked = openFiles()
        lab.delete()
        assertEquals("open files", emptyList<String>(), leaked)
    }

    private fun openFiles() = File("/proc/self/fd").list()!!.mapNotNull {
        try {
            Os.readlink("/proc/self/fd/$it")
        } catch (_: ErrnoException) {
            null
        }
    }.filter { "/engine-tests/split" in it }

    private fun format(name: String) = formats.first { it.name == name }

    private fun contentOf(format: Format) = if (format in Formats.singles) content.filterKeys { it == "random" } else content

    private fun openPart(name: String, index: Int): ParcelFileDescriptor {
        val file = File(parts, VolumeNames.nameOf(name, index))
        assertTrue("$file was opened twice", file.createNewFile())
        return ParcelFileDescriptor.open(file, MODE_READ_WRITE)
    }

    private fun sources(files: Map<String, ByteArray>) = files.map { (path, bytes) -> lab.source(path, bytes) }

    private fun clearParts() = parts.listFiles()!!.forEach(File::delete)

    private fun create(format: Format, files: Map<String, ByteArray>, volumeBytes: Long): List<File> {
        clearParts()
        var count = 0
        val openVolume = { index: Int ->
            assertEquals(count++, index)
            openPart(format.name, index)
        }
        Archives.createSplit(volumeBytes, openVolume, sources(files), format.options, format.password)
        val created = List(count) { File(parts, VolumeNames.nameOf(format.name, it)) }
        val sizes = created.map(File::length)
        assertTrue("${format.name}: $sizes", sizes.dropLast(1).all { it == volumeBytes } && sizes.last() in 1..volumeBytes)
        return created
    }

    private fun open(
        files: List<File>,
        password: String? = null,
        progress: ProgressListener = ProgressListener { _, _ -> true },
    ) = Archives.open(
        files.map { ArchiveVolume(it.name, ParcelFileDescriptor.open(it, MODE_READ_ONLY)) }, "random.xz", password, progress,
    )

    private fun assertContent(label: String, expected: Map<String, ByteArray>, actual: Extraction) {
        assertEquals(label, emptyList<EntryFailure>(), actual.report.failures)
        assertEquals(label, false, actual.report.archiveDamaged)
        assertEquals(label, expected.keys, actual.files.map { it.first }.toSet())
        actual.files.forEach { (path, bytes) -> assertTrue("$label: $path changed", bytes.contentEquals(expected[path])) }
    }

    /** Returns null when the damage was reported, or did not touch any content. */
    private fun silentDamage(files: List<File>, format: Format, expected: Map<String, ByteArray>): String? {
        val result = try {
            open(files, format.password).use(lab::extract)
        } catch (_: ArchiveException) {
            return null
        }
        if (result.report.failures.isNotEmpty() || result.report.archiveDamaged) return null
        val actual = result.files.toMap()
        val lost = expected.filter { (path, bytes) -> !bytes.contentEquals(actual[path]) }.keys
        return if (lost.isEmpty()) null else "$lost lost without an error"
    }

    @Test
    fun archiveSizesAroundVolumeBoundaries() {
        for (format in formats) {
            val files = contentOf(format)
            lab.create(format.name, files, format.options, format.password)
            val whole = lab.file(format.name).readBytes()
            val size = whole.size.toLong()
            val half = size / 2
            for (volumeBytes in listOf(size - 1, size, size + 1, half - 1, half, half + 1, size / 3, 64 * KIB)) {
                val label = "${format.name} of $size in $volumeBytes"
                val created = create(format, files, volumeBytes)
                // Random keys and salts can change the size of an encrypted archive by a few bytes.
                if (format.password == null) {
                    assertTrue(label, whole.contentEquals(created.map(File::readBytes).reduce(ByteArray::plus)))
                }
                assertContent(label, files, open(created, format.password).use(lab::extract))
                assertContent(label, files, open(created.shuffled(Random(1)), format.password).use(lab::extract))
            }
        }
    }

    @Test
    fun manyParts() {
        val files = List(12) { "file$it" to Random(it).nextBytes(1_000_000 + it) }.toMap()
        for (format in listOf("encrypted.7z", "store.zip", "a.tar.zst").map(::format)) {
            val created = create(format, files, 64 * KIB)
            assertTrue(created.size > 180)
            assertContent(format.name, files, open(created, format.password).use(lab::extract))
        }
    }

    @Test
    fun missingPartsAreReported() {
        for (format in formats) {
            val created = create(format, contentOf(format), 64 * KIB)
            assertTrue(created.size > 3)
            for (files in created.map { created - it } + listOf(created.take(1), created.dropLast(2))) {
                val label = "${format.name}: ${files.map(File::getName)} of ${created.size}"
                assertThrows(label, ArchiveException.MissingVolume::class.java) {
                    open(files, format.password).use(lab::extract)
                }
            }
        }
    }

    @Test
    fun truncatedPartsAreReported() {
        val problems = mutableListOf<String>()
        for (format in formats) {
            val files = contentOf(format)
            val created = create(format, files, 64 * KIB)
            for (part in created) {
                val whole = part.readBytes()
                for (cut in listOf(1, 512, 1024, whole.size / 2, whole.size - 1, whole.size).filter { it in 1..whole.size }) {
                    part.writeBytes(whole.copyOf(whole.size - cut))
                    silentDamage(created, format, files)?.let { problems += "${part.name} without $cut bytes: $it" }
                }
                part.writeBytes(whole)
            }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    @Test
    fun tarCutExactlyBetweenFiles() {
        val files = List(4) { "file$it" to Random(it).nextBytes((64 * KIB).toInt() - 512) }.toMap()
        val created = create(format("plain.tar"), files, 64 * KIB)
        assertEquals(5, created.size)
        assertContent("whole", files, open(created).use(lab::extract))
        for (count in 1..4) {
            assertThrows("$count", ArchiveException.MissingVolume::class.java) { open(created.take(count)) }
        }
    }

    @Test
    fun cancelsAndClosesEveryFile() {
        for (format in formats) {
            clearParts()
            assertThrows(format.name, ArchiveException.Cancelled::class.java) {
                Archives.createSplit(
                    64 * KIB, { openPart(format.name, it) }, sources(contentOf(format)), format.options, format.password,
                ) { completed, _ -> completed == 0L }
            }
            assertEquals(format.name, emptyList<String>(), openFiles())
            val created = create(format, contentOf(format), 64 * KIB)
            assertThrows(format.name, ArchiveException.Cancelled::class.java) {
                open(created, format.password).use { it.extract(DirectorySink("cancel"), progress = { _, _ -> false }) }
            }
            assertEquals(format.name, emptyList<String>(), openFiles())
        }
    }

    @Test
    fun cancelsOpeningAndReportsReadProgress() {
        val created = create(format("a.tar.gz"), content, 64 * KIB)
        assertThrows(ArchiveException.Cancelled::class.java) { open(created) { read, _ -> read == 0L } }
        var last = 0L to 0L
        open(created) { read, total -> last = read to total; true }.close()
        assertEquals(created.sumOf(File::length), last.second)
        assertTrue(last.first > last.second / 2)
    }

    @Test
    fun forwardsCallerExceptionsAndClosesEveryFile() {
        for (format in formats) {
            clearParts()
            val openVolume = { index: Int -> if (index == 2) throw IOException("no space") else openPart(format.name, index) }
            val error = assertThrows(format.name, IOException::class.java) {
                Archives.createSplit(64 * KIB, openVolume, sources(contentOf(format)), format.options, format.password)
            }
            assertEquals(format.name, "no space", error.message)
            assertEquals(format.name, emptyList<String>(), openFiles())
        }
    }

    @Test
    fun rejectsInvalidRequestsBeforeOpeningParts() {
        fun create(volumeBytes: Long, options: CreateOptions, password: String? = null, items: List<SourceItem> = sources(content)) =
            Archives.createSplit(volumeBytes, { throw AssertionError("part $it was opened") }, items, options, password)
        for (volumeBytes in listOf(-1, 0, 1, 64 * KIB - 1)) {
            assertThrows(ArchiveException.InvalidOptions::class.java) { create(volumeBytes, SevenZipOptions()) }
        }
        assertThrows(ArchiveException.UnsupportedPassword::class.java) { create(64 * KIB, TarOptions(), "x") }
        assertThrows(ArchiveException.InvalidOptions::class.java) {
            create(64 * KIB, SingleFileOptions(StreamCompression.Xz()))
        }
        assertThrows(ArchiveException.DuplicatePath::class.java) {
            create(64 * KIB, ZipOptions(), items = List(2) { lab.source("same", ByteArray(1)) })
        }
    }

    @Test
    fun rejectsPartsOfDifferentArchives() {
        val created = create(formats.first(), content, 64 * KIB)
        val other = created[1].copyTo(File(parts, "other.7z.002"))
        assertThrows(IllegalArgumentException::class.java) { open(listOf(created[0], other)) }
        assertThrows(IllegalArgumentException::class.java) { open(emptyList()) }
    }

    @Test
    fun wrongPasswords() {
        fun created(name: String) = create(format(name), content, 64 * KIB)
        assertThrows(ArchiveException.PasswordRequired::class.java) { open(created("encrypted.7z")) }
        assertThrows(ArchiveException.WrongPassword::class.java) { open(created("encrypted.7z"), "wrong") }
        for (name in listOf("content.7z", "encrypted.zip")) {
            open(created(name), "wrong").use {
                assertThrows(name, ArchiveException.WrongPassword::class.java) {
                    it.extract(DirectorySink("password"), stopOnWrongPassword = true)
                }
            }
        }
    }

    @Test
    fun ordinaryArchivesOpenAsSetsOfOne() {
        for (format in formats) {
            lab.create(format.name, contentOf(format), format.options, format.password)
            assertContent(format.name, contentOf(format), open(listOf(lab.file(format.name)), format.password).use(lab::extract))
        }
    }

    private fun assets(names: List<String>): List<File> {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        return names.map { name ->
            File(parts, name).also { file -> assets.open(name).use { input -> file.outputStream().use(input::copyTo) } }
        }
    }

    // The RAR sets were written by a script that follows the format description, and checked with unrar.
    private val rarFixtures = listOf(
        listOf("volumes4.rar", "volumes4.r00", "volumes4.r01"),
        listOf("volumes5.part1.rar", "volumes5.part2.rar", "volumes5.part3.rar"),
    )
    private val fixtures = rarFixtures + listOf(
        listOf("desktop.7z.001", "desktop.7z.002", "desktop.7z.003"),
        listOf("desktop.zip.001", "desktop.zip.002", "desktop.zip.003"),
        listOf("spanned.z01", "spanned.zip"),
    )
    private val fixtureHashes = mapOf(
        "first.txt" to sha256(List(120) { "line $it of the first file\n" }.joinToString("").encodeToByteArray()),
        "dir/second.bin" to "9a88f7b6e1d4945c7272af634801a49de71ee4399f7af44e70bb49c03c83a973",
        "third.txt" to sha256("the third file is alone in the last part\n".encodeToByteArray()),
    )

    private fun fixtureProblem(files: List<File>): String? {
        val result = try {
            open(files).use(lab::extract)
        } catch (e: ArchiveException) {
            return e.javaClass.simpleName
        }
        val actual = result.files.toMap().mapValues { sha256(it.value) }
        return when {
            result.report.failures.isNotEmpty() -> "failures"
            result.report.archiveDamaged -> "damaged"
            fixtureHashes.any { (path, hash) -> actual[path] != hash } -> SILENT
            else -> null
        }
    }

    @Test
    fun opensSetsMadeByOtherPrograms() {
        for (names in fixtures) {
            val files = assets(names)
            assertNull("$names", fixtureProblem(files))
            assertNull("$names", fixtureProblem(files.reversed()))
        }
    }

    @Test
    fun incompleteSetsMadeByOtherProgramsAreReported() {
        for (names in fixtures) {
            val files = assets(names)
            for (missing in files) assertEquals("$names without $missing", "MissingVolume", fixtureProblem(files - missing))
            for (part in files) {
                val whole = part.readBytes()
                for (length in 0 until whole.size step maxOf(1, whole.size / 150)) {
                    part.writeBytes(whole.copyOf(length))
                    val problem = fixtureProblem(files)
                    assertTrue("$part cut to $length of ${whole.size}: $problem", problem != null && problem != SILENT)
                }
                part.writeBytes(whole)
            }
        }
    }

    @Test
    fun loneRarPartOpenedAsAWholeArchiveIsDamaged() {
        for (file in assets(rarFixtures.flatten())) {
            val archive = Archives.open(ParcelFileDescriptor.open(file, MODE_READ_ONLY), file.name)
            assertTrue(file.name, archive.use(lab::extract).report.archiveDamaged)
        }
    }

    @Test
    fun rejectsUnsafePathsInSets() {
        for (name in listOf("evil.tar", "evil.zip")) {
            val bytes = assets(listOf(name)).single().readBytes()
            val cut = bytes.toList().chunked(bytes.size / 3).mapIndexed { i, part ->
                File(parts, VolumeNames.nameOf(name, i)).apply { writeBytes(part.toByteArray()) }
            }
            val report = open(cut).use(lab::extract).report
            assertEquals(name, 3, report.failures.count { it.reason == FailureReason.UNSAFE_PATH })
            assertTrue(name, report.failures.any { it.reason == FailureReason.LINK })
        }
    }

    private companion object {
        const val SILENT = "silent loss"
    }
}
