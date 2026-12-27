package io.github.oloko64.morsa.extract

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import io.github.oloko64.morsa.engine.ArchiveEntry
import io.github.oloko64.morsa.engine.OutputSink
import java.io.File
import java.io.IOException

internal interface Destination {
    /** A path that people can recognise in their file app. */
    val label: String

    /** Null when the storage does not report it. */
    fun availableBytes(): Long?

    fun open(layout: OutputLayout): Output
}

internal interface Output : OutputSink {
    val label: String

    /** Opens the result in a file app. */
    val viewIntent: Intent?

    /** Deletes everything that this output created. */
    fun discard()
}

internal const val STORAGE_AUTHORITY = "com.android.externalstorage.documents"

/**
 * Grants no access to [documentId]: Morsa may not hold any itself, and the system file app does not need it. Clearing the
 * task makes a file app that is already open show this folder instead of the one it showed before.
 */
internal fun folderIntent(authority: String?, documentId: String) = Intent(Intent.ACTION_VIEW)
    .setDataAndType(DocumentsContract.buildDocumentUri(authority, documentId), Document.MIME_TYPE_DIR)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

/** Null means Download/Morsa. */
internal fun destinationFor(context: Context, folder: Uri?): Destination =
    if (folder == null) DownloadDestination() else TreeDestination(context, folder)

/** Apps may create files in Download through plain paths without any permission since Android 11. */
internal class DownloadDestination : Destination {
    private val base = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Morsa")
    override val label = "Download/Morsa"

    override fun availableBytes(): Long = StatFs(Environment.getExternalStorageDirectory().path).availableBytes

    override fun open(layout: OutputLayout): Output = FileOutput(layout)

    private inner class FileOutput(private val layout: OutputLayout) : Output {
        private val created: File
        private val directories = HashMap<String, File>()
        private val files = HashMap<Int, File>()

        init {
            if (!base.isDirectory && !base.mkdirs()) throw IOException("Could not create $base")
            created = File(base, Names.unique(Names.sanitize(layout.root)) { File(base, it).exists() })
            if (!layout.isSingleFile) {
                if (!created.mkdir()) throw IOException("Could not create $created")
                directories[layout.root] = created
            }
        }

        override val label = "${this@DownloadDestination.label}/${created.name}"

        override val viewIntent: Intent
            get() {
                val folder = if (layout.isSingleFile) "" else "/${created.name}"
                val id = "primary:${Environment.DIRECTORY_DOWNLOADS}/${base.name}$folder"
                return folderIntent(STORAGE_AUTHORITY, id)
            }

        override fun createDirectory(path: String) {
            directory(layout.resolve(path))
        }

        override fun openFile(path: String, entry: ArchiveEntry): ParcelFileDescriptor {
            val target = layout.resolve(path)
            val file = if (layout.isSingleFile) {
                created
            } else {
                val parent = directory(target.substringBeforeLast('/', ""))
                val name = Names.sanitize(target.substringAfterLast('/'))
                File(parent, Names.unique(name) { File(parent, it).exists() })
            }
            if (!file.createNewFile()) throw IOException("Could not create $file")
            files[entry.index] = file
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_WRITE_ONLY)
        }

        override fun onFileFinished(path: String, entry: ArchiveEntry, success: Boolean) {
            val file = files.remove(entry.index) ?: return
            if (success) entry.modifiedMillis?.let(file::setLastModified) else file.delete()
        }

        private fun directory(path: String): File = directories.getOrPut(path) {
            val parent = directory(path.substringBeforeLast('/', ""))
            val name = Names.sanitize(path.substringAfterLast('/'))
            val existing = File(parent, name)
            if (existing.isDirectory) return@getOrPut existing
            File(parent, Names.unique(name) { File(parent, it).exists() })
                .also { if (!it.mkdir()) throw IOException("Could not create $it") }
        }

        override fun discard() {
            created.deleteRecursively()
        }
    }
}

/** Writes to a folder that the user chose in the system picker. The provider picks a free name when one is taken. */
internal class TreeDestination(private val context: Context, private val tree: Uri) : Destination {
    private val resolver = context.contentResolver
    private val base: Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    private val isPrimaryStorage =
        tree.authority == STORAGE_AUTHORITY && DocumentsContract.getTreeDocumentId(tree).startsWith("primary:")

    override val label: String = if (tree.authority == STORAGE_AUTHORITY) {
        DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifEmpty { displayName(base) }
    } else {
        displayName(base)
    }

    override fun availableBytes(): Long? =
        if (isPrimaryStorage) StatFs(Environment.getExternalStorageDirectory().path).availableBytes else null

    override fun open(layout: OutputLayout): Output = TreeOutput(layout)

    private fun displayName(uri: Uri): String = try {
        resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        // The folder may be gone. That matters when something is written to it, not when it is only named.
        Log.w("Morsa", "Could not read the name of the folder", e)
        null
    } ?: uri.lastPathSegment.orEmpty()

    private inner class TreeOutput(private val layout: OutputLayout) : Output {
        private var created: Uri? = null
        private val directories = HashMap<String, Uri>()
        private val files = HashMap<Int, Uri>()

        init {
            if (!layout.isSingleFile) directories[layout.root] = create(base, Document.MIME_TYPE_DIR, layout.root)
        }

        override val label: String
            get() = "${this@TreeDestination.label}/${created?.let(::displayName) ?: layout.root}"

        override val viewIntent: Intent
            get() {
                val folder = if (layout.isSingleFile) base else created ?: base
                return folderIntent(tree.authority, DocumentsContract.getDocumentId(folder))
            }

        private fun create(parent: Uri, type: String, name: String): Uri {
            val uri = DocumentsContract.createDocument(resolver, parent, type, Names.sanitize(name))
                ?: throw IOException("Could not create $name")
            if (created == null) created = uri
            return uri
        }

        override fun createDirectory(path: String) {
            directory(layout.resolve(path))
        }

        override fun openFile(path: String, entry: ArchiveEntry): ParcelFileDescriptor {
            val target = layout.resolve(path)
            val parent = if (layout.isSingleFile) base else directory(target.substringBeforeLast('/', ""))
            // A generic type stops providers from appending an extension of their own.
            val uri = create(parent, "application/octet-stream", target.substringAfterLast('/'))
            files[entry.index] = uri
            return resolver.openFileDescriptor(uri, "w") ?: throw IOException("Could not open $target")
        }

        override fun onFileFinished(path: String, entry: ArchiveEntry, success: Boolean) {
            val uri = files.remove(entry.index) ?: return
            if (!success) DocumentsContract.deleteDocument(resolver, uri)
        }

        private fun directory(path: String): Uri = directories.getOrPut(path) {
            create(directory(path.substringBeforeLast('/', "")), Document.MIME_TYPE_DIR, path.substringAfterLast('/'))
        }

        override fun discard() {
            created?.let { DocumentsContract.deleteDocument(resolver, it) }
        }
    }
}
