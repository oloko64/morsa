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
import io.github.oloko64.morsa.engine.ProgressListener
import java.io.Closeable
import java.io.File
import java.io.IOException

/** An archive picked by the user, readable at any position. */
internal class ArchiveSource private constructor(
    val name: String,
    private val file: ParcelFileDescriptor,
    private val copy: File?,
) : Closeable {
    val size: Long = file.statSize

    fun open(): ParcelFileDescriptor = file.dup()

    override fun close() {
        file.close()
        copy?.delete()
    }

    companion object {
        private fun copies(context: Context) = File(context.cacheDir, "incoming")

        fun deleteOldCopies(context: Context) {
            copies(context).deleteRecursively()
        }

        fun open(context: Context, uri: Uri, progress: ProgressListener): ArchiveSource {
            // Another app could otherwise make Morsa read its own private files.
            // The part before @ is a user id, which Android ignores when it looks up the app.
            val owner = uri.authority?.substringAfterLast('@').orEmpty()
            if (uri.scheme != ContentResolver.SCHEME_CONTENT || owner.startsWith(context.packageName)) {
                throw IOException("Unsupported address: ${uri.scheme}")
            }
            val (name, size) = describe(context, uri)
            val file = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("Could not open $name")
            if (isSeekable(file)) return ArchiveSource(name, file, null)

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
                return ArchiveSource(name, ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY), copy)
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
