package io.github.oloko64.morsa.compress

import android.content.Intent
import android.net.Uri
import io.github.oloko64.morsa.engine.CreateOptions

internal sealed interface CompressState {
    data object Idle : CompressState

    /** Listing the chosen files. */
    data class Collecting(val files: Int) : CompressState

    data class Editing(val draft: Draft) : CompressState

    data class Running(val name: String, val phase: Phase, val fraction: Float?, val isCancelling: Boolean) : CompressState

    data class Finished(
        val location: String,
        val parts: Int,
        val files: Int,
        val originalBytes: Long,
        val archiveBytes: Long,
        val isVerified: Boolean,
        val viewIntent: Intent,
    ) : CompressState

    /** [path] is the file that caused the problem. [draft] is null when there is nothing to go back to. */
    data class Failed(val problem: CompressProblem, val path: String?, val draft: Draft?) : CompressState
}

internal enum class Phase { COMPRESSING, VERIFYING }

internal enum class CompressProblem {
    CANNOT_READ, SOURCE_CHANGED, CANNOT_WRITE, NO_SPACE, NO_MEMORY, INVALID_OPTIONS, VERIFICATION_FAILED,
}

private const val MAX_PARTS = 500

/** Everything the user can still change before compressing. Nothing here is stored, so the password is not either. */
internal data class Draft(
    val sources: List<Source>,
    val format: ArchiveFormat,
    val options: Map<ArchiveFormat, CreateOptions>,
    /** What was used last, to start from when the profile changes. */
    val lastUsed: Map<Profile, Preset>,
    /** Null while the user has not typed a name. */
    val customName: String?,
    val folder: Uri?,
    val folderLabel: String,
    val splitBytes: Long?,
    val verify: Boolean,
    val memoryBudget: Long,
    val password: String = "",
    val repeatedPassword: String = "",
) {
    val files get() = sources.sumOf { it.files }
    val bytes get() = sources.sumOf { it.bytes }
    val currentOptions get() = options[format] ?: format.initial
    /** Each part stays open while the archive is written, and Android limits how many files an app can open. */
    val hasTooManyParts get() = splitBytes != null && bytes / splitBytes >= MAX_PARTS
    val profile get() = profileOf(sources)
    private val preset get() = Preset(format, options)

    fun isAvailable(format: ArchiveFormat) = !format.isSingleFile || profile == Profile.SINGLE_FILE

    /** Choices that the user already changed are kept as far as they fit. */
    fun withSources(sources: List<Source>): Draft {
        val next = profileOf(sources)
        val preset = when {
            next == profile -> preset
            preset == lastUsed[profile] -> lastUsed.getValue(next)
            next == Profile.GROUP -> preset.forGroup()
            else -> preset
        }
        return copy(sources = sources, format = preset.format, options = preset.options)
    }

    /** Without the extension of the archive. */
    fun name(fallback: String): String {
        customName?.let { return it }
        val source = sources.singleOrNull() ?: return fallback
        // Single-file formats do not store the name, so the extension has to stay visible.
        return if (source.isFolder || format.isSingleFile) source.name else source.name.substringBeforeLast('.').ifEmpty { source.name }
    }

    // The password must not end up in a log.
    override fun toString() = "Draft(${sources.size} sources, $format)"
}

internal fun profileOf(sources: List<Source>) =
    if (sources.size == 1 && !sources[0].isFolder) Profile.SINGLE_FILE else Profile.GROUP
