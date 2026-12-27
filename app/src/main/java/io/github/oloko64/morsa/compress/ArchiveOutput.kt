package io.github.oloko64.morsa.compress

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.ParcelFileDescriptor.MODE_CREATE
import android.os.ParcelFileDescriptor.MODE_READ_ONLY
import android.os.ParcelFileDescriptor.MODE_READ_WRITE
import android.os.ParcelFileDescriptor.MODE_TRUNCATE
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.Os
import io.github.oloko64.morsa.extract.Names
import io.github.oloko64.morsa.extract.STORAGE_AUTHORITY
import io.github.oloko64.morsa.extract.folderIntent
import java.io.File
import java.io.IOException

/** Suffix of an archive that is not complete yet. */
private const val PARTIAL_SUFFIX = ".morsa-part"

/**
 * Where a new archive is written. It has a temporary name until [commit], so an incomplete archive is never taken for a
 * finished one. A split archive has several parts.
 */
internal interface ArchiveOutput {
    fun openPart(index: Int): ParcelFileDescriptor

    fun readParts(): List<ParcelFileDescriptor>

    fun commit(): Committed

    /** Deletes everything that was written. */
    fun discard()

    class Committed(val location: String, val viewIntent: Intent, val parts: Int, val bytes: Long)

    companion object {
        /** [partName] names the parts of a split archive; null means one file. */
        fun open(context: Context, folder: Uri?, base: String, extension: String, partName: ((String, Int) -> String)?): ArchiveOutput {
            val names = PartNames(Names.sanitize(base), extension, partName)
            return when {
                folder == null -> FileOutput(names)
                folder.authority == STORAGE_AUTHORITY -> DocumentOutput(context, folder, names)
                else -> StagedOutput(context, folder, names)
            }
        }
    }
}

internal class PartNames(private val base: String, private val extension: String, private val partName: ((String, Int) -> String)?) {
    /** Picks an archive name of which no part exists yet. */
    fun choose(parts: Int, taken: (String) -> Boolean): List<String> =
        generateSequence(0) { it + 1 }.map { n -> of(if (n == 0) base else "$base ($n)", parts) }.first { it.none(taken) }

    private fun of(base: String, parts: Int): List<String> {
        val name = "$base.$extension"
        return if (partName == null || parts == 1) listOf(name) else List(parts) { partName(name, it) }
    }

    val temporary = "$base.$extension"
}

private fun sync(file: ParcelFileDescriptor) = file.use { Os.fsync(it.fileDescriptor) }

internal val downloads: File
    get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Morsa")

private val partialName = Regex(""".+\.morsa-part[0-9]+""")

/** Removes what an interrupted job left behind. */
internal fun deletePartialArchives() {
    downloads.listFiles { file -> file.isFile && partialName.matches(file.name) }?.forEach(File::delete)
}

private class FileOutput(private val names: PartNames) : ArchiveOutput {
    private val parts = mutableListOf<File>()

    override fun openPart(index: Int): ParcelFileDescriptor {
        if (!downloads.isDirectory && !downloads.mkdirs()) throw IOException("Could not create $downloads")
        val name = "${names.temporary}$PARTIAL_SUFFIX${index + 1}"
        val file = File(downloads, Names.unique(name) { File(downloads, it).exists() })
        if (!file.createNewFile()) throw IOException("Could not create $file")
        parts += file
        return ParcelFileDescriptor.open(file, MODE_READ_WRITE)
    }

    override fun readParts() = parts.map { ParcelFileDescriptor.open(it, MODE_READ_ONLY) }

    override fun commit(): ArchiveOutput.Committed {
        readParts().forEach(::sync)
        val bytes = parts.sumOf { it.length() }
        val finals = names.choose(parts.size) { File(downloads, it).exists() }.map { File(downloads, it) }
        finals.forEachIndexed { i, final ->
            if (!parts[i].renameTo(final)) throw IOException("Could not rename ${parts[i]}")
            parts[i] = final
        }
        return ArchiveOutput.Committed(
            "Download/Morsa/${finals.first().name}",
            folderIntent(STORAGE_AUTHORITY, "primary:${Environment.DIRECTORY_DOWNLOADS}/${downloads.name}"),
            parts.size,
            bytes,
        )
    }

    override fun discard() {
        parts.forEach(File::delete)
    }
}

private class DocumentFolder(context: Context, private val tree: Uri) {
    val resolver = context.contentResolver
    val uri: Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    val viewIntent = folderIntent(tree.authority, DocumentsContract.getTreeDocumentId(tree))

    // A generic type stops providers from appending an extension of their own.
    fun create(name: String): Uri = DocumentsContract.createDocument(resolver, uri, "application/octet-stream", name)
        ?: throw IOException("Could not create $name")

    fun open(file: Uri, mode: String) = resolver.openFileDescriptor(file, mode) ?: throw IOException("Could not open $file")

    fun names(): Set<String> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return resolver.query(children, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0).lowercase()) }
        }.orEmpty()
    }

    fun nameOf(file: Uri): String = resolver.query(file, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: file.lastPathSegment.orEmpty()

    fun delete(file: Uri) {
        DocumentsContract.deleteDocument(resolver, file)
    }
}

/** Writes to a folder on the phone or a memory card. */
private class DocumentOutput(context: Context, tree: Uri, private val names: PartNames) : ArchiveOutput {
    private val folder = DocumentFolder(context, tree)
    private val parts = mutableListOf<Uri>()

    override fun openPart(index: Int): ParcelFileDescriptor {
        val part = folder.create("${names.temporary}$PARTIAL_SUFFIX${index + 1}")
        parts += part
        return folder.open(part, "rw")
    }

    override fun readParts() = parts.map { folder.open(it, "r") }

    override fun commit(): ArchiveOutput.Committed {
        val bytes = readParts().sumOf { it.use(ParcelFileDescriptor::getStatSize) }
        readParts().forEach(::sync)
        val taken = folder.names()
        names.choose(parts.size) { it.lowercase() in taken }.forEachIndexed { i, name ->
            parts[i] = DocumentsContract.renameDocument(folder.resolver, parts[i], name) ?: throw IOException("Could not rename to $name")
        }
        return ArchiveOutput.Committed(folder.nameOf(parts.first()), folder.viewIntent, parts.size, bytes)
    }

    override fun discard() = parts.forEach(folder::delete)
}

/** Builds the archive in the app cache first, because cloud folders can neither seek nor rename reliably. */
private class StagedOutput(context: Context, tree: Uri, private val names: PartNames) : ArchiveOutput {
    private val folder = DocumentFolder(context, tree)
    private val staging = SourceCollector.folder(context)
    private val parts = mutableListOf<File>()
    private val uploaded = mutableListOf<Uri>()

    override fun openPart(index: Int): ParcelFileDescriptor {
        staging.mkdirs()
        val part = File.createTempFile("archive", null, staging)
        parts += part
        return ParcelFileDescriptor.open(part, MODE_READ_WRITE or MODE_CREATE or MODE_TRUNCATE)
    }

    override fun readParts() = parts.map { ParcelFileDescriptor.open(it, MODE_READ_ONLY) }

    override fun commit(): ArchiveOutput.Committed {
        val taken = folder.names()
        names.choose(parts.size) { it.lowercase() in taken }.forEachIndexed { i, name ->
            val target = folder.create(name)
            uploaded += target
            parts[i].inputStream().use { input ->
                (folder.resolver.openOutputStream(target, "w") ?: throw IOException("Could not open $name")).use(input::copyTo)
            }
            if (!isSame(parts[i], target)) throw IOException("$name was not stored correctly")
        }
        val bytes = parts.sumOf { it.length() }
        parts.forEach(File::delete)
        return ArchiveOutput.Committed(folder.nameOf(uploaded.first()), folder.viewIntent, parts.size, bytes)
    }

    private fun isSame(file: File, uri: Uri): Boolean {
        val stored = folder.resolver.openInputStream(uri) ?: return false
        return stored.buffered(BUFFER).use { actual ->
            file.inputStream().buffered(BUFFER).use { expected ->
                var byte: Int
                do {
                    byte = expected.read()
                    if (byte != actual.read()) return false
                } while (byte >= 0)
                true
            }
        }
    }

    override fun discard() {
        parts.forEach(File::delete)
        uploaded.forEach(folder::delete)
    }

    private companion object {
        const val BUFFER = 256 * 1024
    }
}
