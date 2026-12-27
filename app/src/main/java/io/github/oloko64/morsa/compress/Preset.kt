package io.github.oloko64.morsa.compress

import io.github.oloko64.morsa.engine.CreateOptions

/** The last choices are kept separately for each of these. */
internal enum class Profile {
    SINGLE_FILE,

    /** A folder, or more than one file. */
    GROUP,
}

/** The format used last, and the options used last with each format. */
internal data class Preset(
    val format: ArchiveFormat = ArchiveFormat.SEVEN_ZIP,
    val options: Map<ArchiveFormat, CreateOptions> = emptyMap(),
) {
    /** Replaces a format that holds one file by the tar with the same compression. */
    fun forGroup(): Preset {
        val tar = when (format) {
            ArchiveFormat.GZ -> ArchiveFormat.TAR_GZ
            ArchiveFormat.XZ -> ArchiveFormat.TAR_XZ
            ArchiveFormat.ZST -> ArchiveFormat.TAR_ZST
            else -> return this
        }
        val stream = (options[format] ?: format.initial).stream ?: return copy(format = tar)
        return Preset(tar, options + (tar to tar.initial.withStream(stream)))
    }
}
