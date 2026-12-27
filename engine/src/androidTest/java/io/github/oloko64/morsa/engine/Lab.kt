package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import android.os.ParcelFileDescriptor.MODE_CREATE
import android.os.ParcelFileDescriptor.MODE_READ_ONLY
import android.os.ParcelFileDescriptor.MODE_READ_WRITE
import android.os.ParcelFileDescriptor.MODE_TRUNCATE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.io.File
import java.security.MessageDigest

internal class Format(
    val name: String,
    val options: CreateOptions,
    val password: String? = null,
    val detectsDamage: Boolean = true,
)

internal object Formats {
    val containers = listOf(
        Format("plain.7z", SevenZipOptions()),
        Format("encrypted.7z", SevenZipOptions(), PASSWORD),
        Format("ppmd.7z", SevenZipOptions(SevenZipMethod.Ppmd())),
        Format("plain.zip", ZipOptions()),
        Format("encrypted.zip", ZipOptions(), ZIP_PASSWORD),
        // tar only protects its headers, so damaged content cannot be detected.
        Format("plain.tar", TarOptions(), detectsDamage = false),
        Format("a.tar.gz", TarOptions(StreamCompression.Gzip())),
        Format("a.tar.bz2", TarOptions(StreamCompression.Bzip2())),
        Format("a.tar.xz", TarOptions(StreamCompression.Xz(threads = 2))),
        Format("a.tar.zst", TarOptions(StreamCompression.Zstd(threads = 2))),
        Format("a.tar.lz4", TarOptions(StreamCompression.Lz4())),
    )
    val singles = listOf(
        Format("a.gz", SingleFileOptions(StreamCompression.Gzip())),
        Format("a.bz2", SingleFileOptions(StreamCompression.Bzip2())),
        Format("a.xz", SingleFileOptions(StreamCompression.Xz())),
        Format("a.zst", SingleFileOptions(StreamCompression.Zstd())),
        Format("a.lz4", SingleFileOptions(StreamCompression.Lz4())),
    )
}

internal class Lab(name: String) {
    private val root = File(TestFiles.work, name).apply { deleteRecursively(); mkdirs() }
    private var sources = 0

    fun delete() {
        root.deleteRecursively()
    }

    fun file(name: String) = File(root, name)

    fun output(name: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(name), MODE_READ_WRITE or MODE_CREATE or MODE_TRUNCATE)

    fun open(name: String, password: String?) =
        Archives.open(ParcelFileDescriptor.open(file(name), MODE_READ_ONLY), name, password)

    fun source(path: String, bytes: ByteArray): SourceItem {
        val file = File(root, "source-${sources++}").apply { writeBytes(bytes) }
        return SourceItem(path, false, bytes.size.toLong(), TestFiles.MODIFIED) {
            ParcelFileDescriptor.open(file, MODE_READ_ONLY)
        }
    }

    fun create(name: String, files: Map<String, ByteArray>, options: CreateOptions, password: String?) {
        Archives.create(output(name), files.map { (path, bytes) -> source(path, bytes) }, options, password)
        root.listFiles { file -> file.name.startsWith("source-") }!!.forEach(File::delete)
    }

    /** Extracted files are stored by entry index, so odd names and collisions cannot hide a problem. */
    fun extract(archive: ArchiveReader): Extraction {
        val directory = File(root, "out").apply { deleteRecursively(); mkdirs() }
        val finished = mutableListOf<Pair<Int, String>>()
        val report = archive.extract(object : OutputSink {
            override fun createDirectory(path: String) = Unit
            override fun openFile(path: String, entry: ArchiveEntry) = ParcelFileDescriptor.open(
                File(directory, entry.index.toString()), MODE_READ_WRITE or MODE_CREATE or MODE_TRUNCATE,
            )
            override fun onFileFinished(path: String, entry: ArchiveEntry, success: Boolean) {
                if (success) finished += entry.index to path
            }
        })
        return Extraction(report, finished.map { (index, path) -> path to File(directory, index.toString()).readBytes() })
    }

    fun roundTrip(
        name: String,
        files: Map<String, ByteArray>,
        options: CreateOptions,
        password: String?,
    ): Map<String, ByteArray> {
        create(name, files, options, password)
        val result = open(name, password).use(::extract)
        assertEquals(emptyList<EntryFailure>(), result.report.failures)
        assertEquals(files.size, result.files.size)
        return result.files.toMap()
    }

    fun assertRoundTrip(name: String, files: Map<String, ByteArray>, options: CreateOptions, password: String?) {
        val actual = roundTrip(name, files, options, password)
        assertEquals(files.keys, actual.keys)
        files.forEach { (path, bytes) -> assertTrue("$name: $path changed", bytes.contentEquals(actual[path])) }
    }
}

internal class Extraction(val report: ExtractReport, val files: List<Pair<String, ByteArray>>)

internal fun sha256(bytes: ByteArray) =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
