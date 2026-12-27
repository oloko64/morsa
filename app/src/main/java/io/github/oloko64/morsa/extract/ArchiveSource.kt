package io.github.oloko64.morsa.extract

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import io.github.oloko64.morsa.engine.ArchiveException
import io.github.oloko64.morsa.engine.ArchiveReader
import io.github.oloko64.morsa.engine.ArchiveVolume
import io.github.oloko64.morsa.engine.Archives
import io.github.oloko64.morsa.engine.ProgressListener
import io.github.oloko64.morsa.engine.VolumeNames
import io.github.oloko64.morsa.engine.VolumeSet
import java.io.Closeable
import java.io.File
import java.io.IOException

/**
 * Another app could otherwise make Morsa read its own private files. The part of the authority before @ is a user id,
 * which Android ignores when it looks up the app.
 */
internal fun isForeign(context: Context, uri: Uri): Boolean =
    uri.scheme == ContentResolver.SCHEME_CONTENT && uri.authority?.substringAfterLast('@')?.startsWith(context.packageName) == false

/** The files of an archive picked by the user, readable at any position. Most archives have one; split ones have several. */
internal class ArchiveSource private constructor(private val parts: List<Part>) : Closeable {
    private class Part(val name: String, val file: ParcelFileDescriptor, val copy: File?) : Closeable {
        override fun close() {
            file.close()
            copy?.delete()
        }
    }

    private val volumes: VolumeSet = VolumeNames.resolve(parts.map { it.name })
    val name get() = volumes.archiveName
    val size: Long = parts.sumOf { it.file.statSize }

    /** Names of absent parts. More may be absent, because the number of parts is not known. */
    val missing get() = volumes.missing

    fun open(password: String?, progress: ProgressListener): ArchiveReader {
        val only = parts.singleOrNull()
        if (only != null && missing.isNotEmpty() && ENDS_WITH_NUMBER.containsMatchIn(only.name)) {
            // The number may also be a year or a version of an archive that is complete.
            try {
                return Archives.open(only.file.dup(), only.name, password, progress)
            } catch (_: ArchiveException.Unsupported) {
                throw ArchiveException.MissingVolume()
            } catch (_: ArchiveException.Corrupt) {
                throw ArchiveException.MissingVolume()
            }
        }
        return Archives.open(parts.map { ArchiveVolume(it.name, it.file.dup()) }, name, password, progress)
    }

    /** Takes over the parts of this source. A part that was chosen twice is only used once. */
    fun plus(context: Context, uris: List<Uri>, progress: ProgressListener): ArchiveSource =
        openParts(context, uris, progress).let { added ->
            val (used, repeated) = added.partition { new -> parts.none { it.name.equals(new.name, ignoreCase = true) } }
            repeated.forEach(Part::close)
            try {
                ArchiveSource(parts + used)
            } catch (e: IllegalArgumentException) {
                used.forEach(Part::close)
                throw MixedArchives(e)
            }
        }

    override fun close() = parts.forEach(Part::close)

    companion object {
        private val ENDS_WITH_NUMBER = Regex("""\.[0-9]+$""")

        private fun copies(context: Context) = File(context.cacheDir, "incoming")

        fun deleteOldCopies(context: Context) {
            copies(context).deleteRecursively()
        }

        fun open(context: Context, uris: List<Uri>, progress: ProgressListener): ArchiveSource {
            val parts = openParts(context, uris, progress)
            try {
                return ArchiveSource(parts)
            } catch (e: IllegalArgumentException) {
                parts.forEach(Part::close)
                throw MixedArchives(e)
            }
        }

        private fun openParts(context: Context, uris: List<Uri>, progress: ProgressListener): List<Part> {
            val parts = mutableListOf<Part>()
            try {
                uris.forEach { parts += openPart(context, it, progress) }
                return parts
            } catch (e: Throwable) {
                parts.forEach(Part::close)
                throw e
            }
        }

        private fun openPart(context: Context, uri: Uri, progress: ProgressListener): Part {
            if (!isForeign(context, uri)) throw IOException("Unsupported address: ${uri.scheme}")
            val (name, size) = describe(context, uri)
            val file = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("Could not open $name")
            if (isSeekable(file)) return Part(name, file, null)

            val folder = copies(context).apply { mkdirs() }
            val copy = File.createTempFile("archive", null, folder)
            try {
                ParcelFileDescriptor.AutoCloseInputStream(file).use { input ->
                    copy.outputStream().use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var copied = 0L
                        while (true) {
                            if (!progress.onProgress(copied, size)) throw ArchiveException.Cancelled()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            copied += count
                        }
                    }
                }
                return Part(name, ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY), copy)
            } catch (e: Throwable) {
                copy.delete()
                throw e
            }
        }

        private fun describe(context: Context, uri: Uri): Pair<String, Long> {
            val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(cursor::getString)
                    val size = cursor.getColumnIndex(OpenableColumns.SIZE)
                        .takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong)
                    if (name != null) return name to (size ?: 0)
                }
            }
            return uri.lastPathSegment.orEmpty().substringAfterLast('/').ifEmpty { "archive" } to 0
        }

        private fun isSeekable(file: ParcelFileDescriptor) = try {
            Os.lseek(file.fileDescriptor, 0, OsConstants.SEEK_CUR)
            true
        } catch (_: ErrnoException) {
            false
        }
    }
}

/** The chosen files do not belong to a single archive. */
internal class MixedArchives(cause: Throwable) : IOException(cause)
