package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread

/** The archive does not contain exactly what was put into it. */
class VerificationFailed(path: String) : ArchiveException("$path is missing from the archive or differs from the original")

/**
 * Compares everything in this archive with the original [items], byte by byte and without writing to storage. Throws
 * [VerificationFailed] on any difference. Set [singleFile] for formats without file names, such as .gz.
 */
fun ArchiveReader.verifyAgainst(
    items: List<SourceItem>,
    singleFile: Boolean = false,
    progress: ProgressListener = ProgressListener { _, _ -> true },
) {
    val expected = items.associateByTo(HashMap()) { EntryPath.sanitize(it.path) ?: throw VerificationFailed(it.path) }
    var current: Comparison? = null
    val sink = object : OutputSink {
        override fun createDirectory(path: String) {
            if (expected.remove(path)?.isDirectory != true) throw VerificationFailed(path)
        }

        override fun openFile(path: String, entry: ArchiveEntry): ParcelFileDescriptor {
            val item = if (singleFile) expected.values.singleOrNull() else expected[path]
            if (item == null || item.isDirectory) throw VerificationFailed(path)
            expected.remove(EntryPath.sanitize(item.path))
            return Comparison(item).also { current = it }.output
        }

        override fun onFileFinished(path: String, entry: ArchiveEntry, success: Boolean) {
            val same = current?.isSame()
            current = null
            if (!success || same != true) throw VerificationFailed(path)
        }
    }
    try {
        val report = extract(sink, progress = progress)
        report.failures.firstOrNull()?.let { throw VerificationFailed(it.entry.path) }
        if (report.archiveDamaged) throw VerificationFailed(formatName)
        expected.keys.firstOrNull()?.let { throw VerificationFailed(it) }
    } finally {
        current?.isSame()
    }
}

private class Comparison(private val item: SourceItem) {
    private val result = CompletableFuture<Boolean>()
    val output: ParcelFileDescriptor

    init {
        val original = ParcelFileDescriptor.AutoCloseInputStream(item.open())
        val (input, output) = try {
            ParcelFileDescriptor.createPipe()
        } catch (e: Throwable) {
            original.close()
            throw e
        }
        this.output = output
        thread(name = "verify") {
            try {
                ParcelFileDescriptor.AutoCloseInputStream(input).use { extracted ->
                    val same = original.use { matches(it, extracted) }
                    // The engine would otherwise block on a full pipe.
                    val rest = ByteArray(BUFFER_SIZE)
                    while (extracted.read(rest) >= 0) Unit
                    result.complete(same)
                }
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        }
    }

    fun isSame(): Boolean = try {
        result.get()
    } catch (e: java.util.concurrent.ExecutionException) {
        throw ArchiveException.Failed("Could not read ${item.path}", e.cause)
    }

    private fun matches(original: InputStream, extracted: InputStream): Boolean {
        val expected = ByteArray(BUFFER_SIZE)
        val actual = ByteArray(BUFFER_SIZE)
        while (true) {
            val count = fill(original, expected)
            if (fill(extracted, actual) != count) return false
            if (count == 0) return true
            for (i in 0 until count) if (expected[i] != actual[i]) return false
        }
    }

    private fun fill(input: InputStream, buffer: ByteArray): Int {
        var filled = 0
        while (filled < buffer.size) {
            val count = input.read(buffer, filled, buffer.size - filled)
            if (count < 0) break
            filled += count
        }
        return filled
    }

    private companion object {
        const val BUFFER_SIZE = 128 * 1024
    }
}
