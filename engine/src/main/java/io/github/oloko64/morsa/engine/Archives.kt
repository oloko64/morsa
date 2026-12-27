package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor

object Archives {
    private const val ZIP_AES_PASSWORD_LIMIT = 99

    /**
     * Opens an archive and takes ownership of [file], which must be seekable. [displayName] names the content
     * of single-file formats such as .gz. Opening formats without an index reads the whole archive, so [progress]
     * reports how much of the file was read.
     */
    fun open(
        file: ParcelFileDescriptor,
        displayName: String,
        password: String? = null,
        progress: ProgressListener = ProgressListener { _, _ -> true },
    ): ArchiveReader {
        try {
            val format = SevenZipNative.detect(file.fd)
            return if (format != null) {
                SevenZipReader.open(file, format, password)
            } else {
                LibarchiveReader.open(file, displayName, progress)
            }
        } catch (e: Throwable) {
            file.close()
            throw e
        }
    }

    /** zip only accepts printable ASCII. 7z accepts any text. The tar and single-file formats have no encryption. */
    fun isPasswordSupported(options: CreateOptions, password: String): Boolean = password.isNotEmpty() && when (options) {
        is SevenZipOptions -> true
        is ZipOptions -> password.all { it in ' '..'~' } &&
            (options.encryption == ZipEncryption.ZIP_CRYPTO || password.length <= ZIP_AES_PASSWORD_LIMIT)
        is TarOptions, is SingleFileOptions -> false
    }

    /** Creates an archive and takes ownership of [output], which must be empty, writable and seekable. */
    fun create(
        output: ParcelFileDescriptor,
        items: List<SourceItem>,
        options: CreateOptions,
        password: String? = null,
        progress: ProgressListener = ProgressListener { _, _ -> true },
    ) {
        if (password != null && !isPasswordSupported(options, password)) {
            output.close()
            throw ArchiveException.UnsupportedPassword()
        }
        items.groupingBy { it.path.trimEnd('/') }.eachCount().entries.find { it.value > 1 }?.let {
            output.close()
            throw ArchiveException.DuplicatePath(it.key)
        }
        when (options) {
            is SevenZipOptions -> SevenZipWriter.create(output, items, options, password, progress)
            is ZipOptions -> SevenZipWriter.create(output, items, options, password, progress)
            is TarOptions -> LibarchiveWriter.createTar(output, items, options.compression, progress)
            is SingleFileOptions -> LibarchiveWriter.createSingleFile(output, items, options.compression, progress)
        }
    }
}
