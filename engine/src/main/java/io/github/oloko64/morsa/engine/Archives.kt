package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Archives {
    private const val ZIP_AES_PASSWORD_LIMIT = 99
    private const val MIN_VOLUME_BYTES = 64 * KIB
    private const val RAR = "Rar"
    private const val RAR5 = "Rar5"
    private const val ZIP = "zip"
    private const val ZIP_END_SIZE = 22
    private const val ZIP_END_SIGNATURE = 0x06054B50
    private const val ZIP_END_DISK_OFFSET = 4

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
    ): ArchiveReader = ArchiveInput(listOf(file), isSplit = false).closeOnFailure { input ->
        when (val format = SevenZipNative.detect(input.fds())) {
            null -> LibarchiveReader.open(input, displayName, progress)
            // Lets 7-Zip notice that a lone part of a set is not the whole archive.
            RAR, RAR5 -> SevenZipReader.open(input, format, password, listOf(displayName))
            else -> SevenZipReader.open(input, format, password)
        }
    }

    /**
     * Opens a split archive and takes ownership of the files in [volumes]. RAR and .z01 sets find their parts by
     * name, so the names must be the original ones. Throws [ArchiveException.MissingVolume] when a part is missing.
     *
     * A missing last part only shows in the content. Formats without an end mark, such as ar, lha and RAR before
     * version 3, look complete when the set was cut exactly between two files.
     */
    fun open(
        volumes: List<ArchiveVolume>,
        displayName: String,
        password: String? = null,
        progress: ProgressListener = ProgressListener { _, _ -> true },
    ): ArchiveReader {
        require(volumes.isNotEmpty()) { "No parts" }
        return ArchiveInput(volumes.map { it.file }, isSplit = true).closeOnFailure {
            val set = VolumeNames.resolve(volumes.map { it.name })
            if (set.missing.isNotEmpty()) throw ArchiveException.MissingVolume()
            val ordered = set.order.map(volumes::get)
            val style = VolumeNames.styleOf(ordered.map { it.name })
            val parts = ArchiveInput(ordered.map { it.file }, isSplit = true)
            val format = SevenZipNative.detect(parts.fds())
            val findsPartsByName = when (format) {
                RAR, RAR5 -> style in setOf(VolumeStyle.RAR, VolumeStyle.OLD_RAR, VolumeStyle.WHOLE)
                ZIP -> style in setOf(VolumeStyle.SPANNED_ZIP, VolumeStyle.WHOLE)
                else -> false
            }
            when {
                findsPartsByName -> {
                    val first = if (format == ZIP) ordered.lastIndex else 0
                    SevenZipReader.open(parts, format!!, password, ordered.map { it.name }, first)
                }
                format == null && isEndOfSpannedZip(parts) -> throw ArchiveException.MissingVolume()
                style == VolumeStyle.WHOLE -> open(ordered.single().file, displayName, password, progress)
                style != VolumeStyle.RAW -> throw ArchiveException.Unsupported()
                format == null -> LibarchiveReader.open(parts, displayName, progress)
                else -> SevenZipReader.open(parts, format, password)
            }
        }
    }

    /** The last part of a .z01 set has an ordinary name and starts in the middle of the data. */
    private fun isEndOfSpannedZip(input: ArchiveInput): Boolean {
        val end = ByteBuffer.allocate(ZIP_END_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        if (input.size < ZIP_END_SIZE || input.read(end, input.size - ZIP_END_SIZE) != ZIP_END_SIZE) return false
        return end.getInt(0) == ZIP_END_SIGNATURE && end.getShort(ZIP_END_DISK_OFFSET) != 0.toShort()
    }

    private inline fun ArchiveInput.closeOnFailure(open: (ArchiveInput) -> ArchiveReader): ArchiveReader =
        try {
            open(this)
        } catch (e: Throwable) {
            close()
            throw e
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
    ) = output.use { write(Long.MAX_VALUE, { output }, items, options, password, progress) }

    /**
     * Creates an archive as a plain sequence of bytes cut into parts of exactly [volumeBytes], except for the last
     * one. [openVolume] receives 0, 1, 2... and returns an empty, writable and seekable file, which the engine closes.
     * 7z and zip keep every part open until the end. After a failure, the caller deletes the parts.
     */
    fun createSplit(
        volumeBytes: Long,
        openVolume: (index: Int) -> ParcelFileDescriptor,
        items: List<SourceItem>,
        options: CreateOptions,
        password: String? = null,
        progress: ProgressListener = ProgressListener { _, _ -> true },
    ) {
        if (volumeBytes < MIN_VOLUME_BYTES) throw ArchiveException.InvalidOptions()
        write(volumeBytes, openVolume, items, options, password, progress)
    }

    private fun write(
        volumeBytes: Long,
        openVolume: (Int) -> ParcelFileDescriptor,
        items: List<SourceItem>,
        options: CreateOptions,
        password: String?,
        progress: ProgressListener,
    ) {
        if (password != null && !isPasswordSupported(options, password)) throw ArchiveException.UnsupportedPassword()
        items.groupingBy { it.path.trimEnd('/') }.eachCount().entries.find { it.value > 1 }?.let {
            throw ArchiveException.DuplicatePath(it.key)
        }
        when (options) {
            is SevenZipOptions -> SevenZipWriter.create(volumeBytes, openVolume, items, options, password, progress)
            is ZipOptions -> SevenZipWriter.create(volumeBytes, openVolume, items, options, password, progress)
            is TarOptions -> ArchiveOutput(volumeBytes, openVolume).use {
                LibarchiveWriter.createTar(it, items, options.compression, progress)
            }
            is SingleFileOptions -> ArchiveOutput(volumeBytes, openVolume).use {
                LibarchiveWriter.createSingleFile(it, items, options.compression, progress)
            }
        }
    }
}
