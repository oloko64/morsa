package io.github.oloko64.morsa.compress

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import io.github.oloko64.morsa.engine.ArchiveException
import io.github.oloko64.morsa.engine.SourceItem
import io.github.oloko64.morsa.extract.Names
import io.github.oloko64.morsa.extract.isForeign
import java.io.File
import java.io.IOException

/** A file or folder chosen by the user, with everything inside it. */
internal class Source(val id: Long, val name: String, val isFolder: Boolean, val entries: List<Entry>, val origin: Uri, private val copy: File?) {
    /** [path] is relative to the source and empty for the source itself. */
    class Entry(val path: String, val uri: Uri, val isDirectory: Boolean, val size: Long, val modifiedMillis: Long?)

    val files = entries.count { !it.isDirectory }
    val bytes = entries.sumOf { it.size }

    fun release() {
        copy?.delete()
    }
}

internal class UnreadableSource(val path: String, cause: Throwable? = null) : IOException("Could not read $path", cause)

internal class SourceCollector(private val context: Context, private val onProgress: (files: Int) -> Boolean) {
    private val resolver = context.contentResolver
    private var found = 0

    fun file(id: Long, uri: Uri): Source {
        if (!isForeign(context, uri)) throw UnreadableSource(uri.lastPathSegment.orEmpty())
        var name = uri.lastPathSegment.orEmpty().substringAfterLast('/').ifEmpty { "file" }
        var declared: Long? = null
        var modified: Long? = null
        reading(name) {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    fun column(column: String) = cursor.getColumnIndex(column).takeIf { it >= 0 && !cursor.isNull(it) }
                    column(OpenableColumns.DISPLAY_NAME)?.let { name = cursor.getString(it) }
                    declared = column(OpenableColumns.SIZE)?.let(cursor::getLong)
                    modified = column(Document.COLUMN_LAST_MODIFIED)?.let(cursor::getLong)
                }
            }
        }
        val file = reading(name) { resolver.openFileDescriptor(uri, "r") } ?: throw UnreadableSource(name)
        // The real size is safer than the declared one. Streams have none.
        val size = file.statSize.takeIf { it >= 0 } ?: declared
        report()
        if (size != null) {
            file.close()
            return Source(id, clean(name), false, listOf(Source.Entry("", uri, false, size, modified)), uri, null)
        }
        val copy = copy(name, file)
        return Source(id, clean(name), false, listOf(Source.Entry("", Uri.fromFile(copy), false, copy.length(), modified)), uri, copy)
    }

    /** The archive needs the size of each file before it is read. */
    private fun copy(name: String, file: ParcelFileDescriptor): File {
        val copy = File.createTempFile("source", null, folder(context).apply { mkdirs() })
        try {
            reading(name) {
                ParcelFileDescriptor.AutoCloseInputStream(file).use { input ->
                    copy.outputStream().use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            if (!onProgress(found)) throw ArchiveException.Cancelled()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
            return copy
        } catch (e: Throwable) {
            copy.delete()
            throw e
        }
    }

    fun folder(id: Long, tree: Uri): Source {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val entries = mutableListOf<Source.Entry>()
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(tree, root)
        val name = reading("") {
            resolver.query(rootUri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } ?: throw UnreadableSource(tree.lastPathSegment.orEmpty())
        entries += Source.Entry("", rootUri, true, 0, null)
        val pending = ArrayDeque(listOf("" to root))
        while (pending.isNotEmpty()) {
            val (path, document) = pending.removeFirst()
            children(tree, document, path, name).forEach { (entry, id) ->
                entries += entry
                if (entry.isDirectory) pending += entry.path to id
            }
        }
        return Source(id, clean(name), true, entries, tree, null)
    }

    private fun children(tree: Uri, document: String, parent: String, root: String): List<Pair<Source.Entry, String>> {
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
        val label = "$root/$parent".trimEnd('/')
        val children = mutableListOf<Pair<Source.Entry, String>>()
        val taken = HashSet<String>()
        reading(label) {
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, document)
            val cursor = resolver.query(uri, columns, null, null, null) ?: throw UnreadableSource(label)
            cursor.use {
                while (cursor.moveToNext()) {
                    if (!report()) throw ArchiveException.Cancelled()
                    val id = cursor.getString(0)
                    val name = Names.unique(clean(cursor.getString(1)), taken::contains).also(taken::add)
                    val isDirectory = cursor.getString(2) == Document.MIME_TYPE_DIR
                    val file = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    val size = when {
                        isDirectory -> 0
                        cursor.isNull(3) -> sizeOf(file, "$label/$name")
                        else -> cursor.getLong(3)
                    }
                    val modified = if (cursor.isNull(4)) null else cursor.getLong(4)
                    val path = if (parent.isEmpty()) name else "$parent/$name"
                    children += Source.Entry(path, file, isDirectory, size, modified) to id
                }
            }
        }
        return children
    }

    private fun sizeOf(uri: Uri, name: String): Long =
        resolver.openFileDescriptor(uri, "r")?.use { it.statSize }?.takeIf { it >= 0 } ?: throw UnreadableSource(name)

    private fun report(): Boolean = onProgress(++found)

    private fun <T> reading(name: String, block: () -> T): T = try {
        block()
    } catch (e: ArchiveException) {
        throw e
    } catch (e: UnreadableSource) {
        throw e
    } catch (e: Exception) {
        throw UnreadableSource(name, e)
    }

    companion object {
        fun folder(context: Context) = File(context.cacheDir, "outgoing")

        private fun clean(name: String) = name.replace('/', '_').replace('\u0000', '_').let {
            if (it.isEmpty() || it == "." || it == "..") "_" else it
        }
    }
}

/** Two sources with the same name get different paths. */
internal fun List<Source>.toItems(context: Context): List<SourceItem> {
    val taken = HashSet<String>()
    return flatMap { source ->
        val root = Names.unique(source.name, taken::contains).also(taken::add)
        source.entries.map { entry ->
            val path = if (entry.path.isEmpty()) root else "$root/${entry.path}"
            SourceItem(path, entry.isDirectory, entry.size, entry.modifiedMillis) {
                try {
                    context.contentResolver.openFileDescriptor(entry.uri, "r")
                } catch (e: Exception) {
                    throw UnreadableSource(path, e)
                } ?: throw UnreadableSource(path)
            }
        }
    }
}
