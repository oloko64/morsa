package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import android.os.ParcelFileDescriptor.MODE_CREATE
import android.os.ParcelFileDescriptor.MODE_READ_ONLY
import android.os.ParcelFileDescriptor.MODE_READ_WRITE
import android.os.ParcelFileDescriptor.MODE_TRUNCATE
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.random.Random

internal const val PASSWORD = "sénha-🔑-123"
internal const val ZIP_PASSWORD = "zip pass-123!"

internal object TestFiles {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets
    val work = File(context.filesDir, "engine-tests")
    const val MODIFIED = 1_700_000_000_000L

    val content: Map<String, ByteArray> = mapOf(
        "text.txt" to List(40_000) { "line $it\n" }.joinToString("").encodeToByteArray(),
        "random.bin" to Random(42).nextBytes(1_500_000),
        "empty" to ByteArray(0),
        "sub/ação/arquivo secreto.txt" to "olá".encodeToByteArray(),
        "sub/emoji 🦭.txt" to "walrus".encodeToByteArray(),
    )
    val directories = listOf("sub", "sub/ação", "empty dir")

    val items: List<SourceItem> by lazy {
        val root = File(work, "source").apply { deleteRecursively() }
        directories.forEach { File(root, it).mkdirs() }
        content.forEach { (path, bytes) -> File(root, path).writeBytes(bytes) }
        directories.map { item(File(root, it), it) } + content.keys.map { item(File(root, it), it) }
    }

    fun item(file: File, path: String) =
        SourceItem(path, file.isDirectory, file.length(), MODIFIED) { ParcelFileDescriptor.open(file, MODE_READ_ONLY) }

    fun output(name: String): ParcelFileDescriptor {
        val file = File(work, "archives/$name").apply { parentFile!!.mkdirs() }
        return ParcelFileDescriptor.open(file, MODE_READ_WRITE or MODE_CREATE or MODE_TRUNCATE)
    }

    fun open(name: String, password: String? = null, progress: ProgressListener = ProgressListener { _, _ -> true }) =
        Archives.open(ParcelFileDescriptor.open(File(work, "archives/$name"), MODE_READ_ONLY), name, password, progress)

    fun openAsset(name: String, password: String? = null): ArchiveReader {
        val file = File(work, "assets/$name").apply { parentFile!!.mkdirs() }
        assets.open(name).use { input -> file.outputStream().use(input::copyTo) }
        return Archives.open(ParcelFileDescriptor.open(file, MODE_READ_ONLY), name, password)
    }
}

internal class DirectorySink(name: String) : OutputSink {
    val root = File(TestFiles.work, "extracted/$name").apply { deleteRecursively(); mkdirs() }

    override fun createDirectory(path: String) {
        File(root, path).mkdirs()
    }

    override fun openFile(path: String, entry: ArchiveEntry): ParcelFileDescriptor {
        val file = File(root, path).apply { parentFile!!.mkdirs() }
        return ParcelFileDescriptor.open(file, MODE_READ_WRITE or MODE_CREATE or MODE_TRUNCATE)
    }

    fun files(): Map<String, ByteArray> =
        root.walk().filter { it.isFile }.associate { it.relativeTo(root).path to it.readBytes() }
}
