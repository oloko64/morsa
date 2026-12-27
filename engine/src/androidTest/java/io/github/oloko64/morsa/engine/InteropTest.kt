package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import android.os.ParcelFileDescriptor.MODE_CREATE
import android.os.ParcelFileDescriptor.MODE_READ_WRITE
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** Exports archives for scripts/verify-interop.sh, which opens them with independent desktop tools. */
class InteropTest {
    @Test
    fun exportArchives() {
        val target = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        assumeNotNull(target)
        val directory = File(target, "interop").apply { deleteRecursively(); mkdirs() }
        val files = mapOf(
            "text.txt" to List(20_000) { "line $it\n" }.joinToString("").encodeToByteArray(),
            "random.bin" to Random(11).nextBytes(400_000),
            "empty" to ByteArray(0),
            "folder/ação 🦭.txt" to "olá".encodeToByteArray(),
            "folder/${"long".repeat(40)}.txt" to "long name".encodeToByteArray(),
        )
        val lab = Lab("interop")
        fun export(name: String, content: Map<String, ByteArray>, options: CreateOptions, password: String? = null) {
            lab.create(name, content, options, password)
            lab.file(name).copyTo(File(directory, name))
        }
        val methods = mapOf(
            "lzma2" to SevenZipMethod.Lzma2(), "lzma" to SevenZipMethod.Lzma(), "ppmd" to SevenZipMethod.Ppmd(),
            "bzip2" to SevenZipMethod.Bzip2, "deflate" to SevenZipMethod.Deflate(), "store" to SevenZipMethod.Store,
        )
        methods.forEach { (name, method) -> export("$name.7z", files, SevenZipOptions(method)) }
        export("encrypted-headers.7z", files, SevenZipOptions(), INTEROP_PASSWORD)
        export("encrypted-content.7z", files, SevenZipOptions(encryptHeaders = false), INTEROP_PASSWORD)
        val zipMethods = mapOf(
            "deflate" to ZipMethod.Deflate(), "deflate64" to ZipMethod.Deflate64(), "bzip2" to ZipMethod.Bzip2,
            "lzma" to ZipMethod.Lzma(), "ppmd" to ZipMethod.Ppmd(), "store" to ZipMethod.Store,
        )
        zipMethods.forEach { (name, method) -> export("$name.zip", files, ZipOptions(method)) }
        ZipEncryption.entries.forEach {
            export("encrypted-${it.name.lowercase()}.zip", files, ZipOptions(encryption = it), INTEROP_PASSWORD)
        }
        val streams = mapOf(
            "gz" to StreamCompression.Gzip(), "bz2" to StreamCompression.Bzip2(), "xz" to StreamCompression.Xz(),
            "zst" to StreamCompression.Zstd(), "lz4" to StreamCompression.Lz4(),
        )
        export("plain.tar", files, TarOptions())
        streams.forEach { (extension, compression) ->
            export("archive.tar.$extension", files, TarOptions(compression))
            export("text.txt.$extension", files.filterKeys { it == "text.txt" }, SingleFileOptions(compression))
        }
        File(directory, "SHA256SUMS").writeText(
            files.map { (path, bytes) -> "${sha256(bytes)}  $path\n" }.joinToString(""),
        )
        lab.delete()
    }

    /** These go to a folder of their own, because each part would otherwise be taken for an archive. */
    @Test
    fun exportSplitArchives() {
        val target = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        assumeNotNull(target)
        val directory = File(target, "interop-split").apply { deleteRecursively(); mkdirs() }
        val files = mapOf(
            "text.txt" to List(20_000) { "line $it\n" }.joinToString("").encodeToByteArray(),
            "random.bin" to Random(12).nextBytes(400_000),
            "folder/ação 🦭.txt" to "olá".encodeToByteArray(),
        )
        val lab = Lab("interop-split")
        fun export(name: String, content: Map<String, ByteArray>, options: CreateOptions, password: String? = null) {
            val items = content.map { (path, bytes) -> lab.source(path, bytes) }
            val openVolume = { index: Int ->
                ParcelFileDescriptor.open(File(directory, VolumeNames.nameOf(name, index)), MODE_READ_WRITE or MODE_CREATE)
            }
            Archives.createSplit(100_000, openVolume, items, options, password)
        }
        export("plain.7z", files, SevenZipOptions())
        export("encrypted-headers.7z", files, SevenZipOptions(), INTEROP_PASSWORD)
        export("plain.zip", files, ZipOptions())
        export("store.zip", files, ZipOptions(ZipMethod.Store, threads = 4))
        export("encrypted.zip", files, ZipOptions(), INTEROP_PASSWORD)
        export("plain.tar", files, TarOptions())
        export("archive.tar.zst", files, TarOptions(StreamCompression.Zstd()))
        export("random.bin.xz", files.filterKeys { it == "random.bin" }, SingleFileOptions(StreamCompression.Xz()))
        File(directory, "SHA256SUMS").writeText(files.map { (path, bytes) -> "${sha256(bytes)}  $path\n" }.joinToString(""))
        lab.delete()
    }

    private companion object {
        const val INTEROP_PASSWORD = "interop-test"
    }
}
