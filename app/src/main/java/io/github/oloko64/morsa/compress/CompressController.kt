package io.github.oloko64.morsa.compress

import android.content.Context
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import io.github.oloko64.morsa.R
import io.github.oloko64.morsa.engine.ArchiveException
import io.github.oloko64.morsa.engine.ArchiveReader
import io.github.oloko64.morsa.engine.ArchiveVolume
import io.github.oloko64.morsa.engine.Archives
import io.github.oloko64.morsa.engine.CreateOptions
import io.github.oloko64.morsa.engine.ProgressListener
import io.github.oloko64.morsa.engine.SourceItem
import io.github.oloko64.morsa.engine.VerificationFailed
import io.github.oloko64.morsa.engine.VolumeNames
import io.github.oloko64.morsa.engine.verifyAgainst
import io.github.oloko64.morsa.extract.destinationFor
import io.github.oloko64.morsa.job.Job
import io.github.oloko64.morsa.job.JobService
import io.github.oloko64.morsa.job.JobStatus
import io.github.oloko64.morsa.job.UriAccess
import io.github.oloko64.morsa.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** Owns the archive being created, independently of any screen. All work runs one task at a time in the background. */
internal class CompressController(private val context: Context, private val settings: SettingsRepository) : Job {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val mutableState = MutableStateFlow<CompressState>(CompressState.Idle)
    val state: StateFlow<CompressState> = mutableState.asStateFlow()

    private var nextSource = 0L

    @Volatile
    private var cancelled = false

    override val isBusy get() = state.value.let { it is CompressState.Running || it is CompressState.Collecting }

    override val status = state.map { state ->
        when (state) {
            is CompressState.Running -> JobStatus.Running(
                context.getString(if (state.phase == Phase.COMPRESSING) R.string.compressing_title else R.string.verifying_title, state.name),
                state.fraction,
            )
            is CompressState.Finished -> JobStatus.Stopped(context.getString(R.string.compressed_title), state.location)
            is CompressState.Failed -> JobStatus.Stopped(context.getString(R.string.compress_failed_title), state.path)
            else -> JobStatus.Stopped(null, null)
        }
    }

    init {
        scope.launch {
            SourceCollector.folder(context).deleteRecursively()
            deletePartialArchives()
        }
    }

    /** Starts a new archive, or adds to the one being prepared. */
    fun add(files: List<Uri>, folder: Uri? = null) {
        if (isBusy || files.isEmpty() && folder == null) return
        val draft = (state.value as? CompressState.Editing)?.draft
        cancelled = false
        mutableState.value = CompressState.Collecting(0)
        scope.launch {
            val collector = SourceCollector(context) { found ->
                mutableState.value = CompressState.Collecting(found)
                !cancelled
            }
            val added = mutableListOf<Source>()
            try {
                files.distinct().forEach { added += collector.file(nextSource++, it) }
                folder?.let { added += collector.folder(nextSource++, it) }
                mutableState.value = CompressState.Editing(draft?.withSources(draft.sources + added) ?: newDraft(added))
            } catch (e: Exception) {
                added.forEach(Source::release)
                mutableState.value = when {
                    e !is ArchiveException.Cancelled -> CompressState.Failed(CompressProblem.CANNOT_READ, (e as? UnreadableSource)?.path?.ifEmpty { null }, draft)
                    draft != null -> CompressState.Editing(draft)
                    else -> CompressState.Idle
                }
            }
        }
    }

    private suspend fun newDraft(sources: List<Source>): Draft {
        val saved = settings.settings.first()
        val preset = saved.lastUsed.getValue(profileOf(sources))
        return Draft(
            sources = sources,
            format = preset.format,
            options = preset.options,
            lastUsed = saved.lastUsed,
            customName = null,
            folder = saved.folder,
            folderLabel = destinationFor(context, saved.folder).label,
            splitBytes = null,
            verify = saved.verify,
            memoryBudget = MemoryEstimate.budget(context),
        )
    }

    fun edit(change: (Draft) -> Draft) {
        mutableState.update { if (it is CompressState.Editing) CompressState.Editing(change(it.draft)) else it }
    }

    fun remove(source: Source) {
        source.release()
        val rest = (state.value as? CompressState.Editing)?.draft?.sources?.filter { it.id != source.id } ?: return
        if (rest.isEmpty()) close() else edit { it.withSources(rest) }
    }

    fun chooseFolder(folder: Uri) {
        scope.launch {
            val label = destinationFor(context, folder).label
            edit { it.copy(folder = folder, folderLabel = label) }
        }
    }

    fun resetOptions() = edit { it.copy(options = it.options + (it.format to it.format.initial)) }

    private suspend fun remember(draft: Draft) {
        try {
            settings.remember(draft.profile, draft.format, draft.currentOptions)
        } catch (e: IOException) {
            // The archive is complete, so this must not make the job fail.
            Log.w("Morsa", "Could not save the last used options", e)
        }
    }

    fun backToOptions() {
        val draft = (state.value as? CompressState.Failed)?.draft
        if (draft == null) close() else mutableState.value = CompressState.Editing(draft)
    }

    fun start() {
        val draft = (state.value as? CompressState.Editing)?.draft ?: return
        cancelled = false
        mutableState.value = CompressState.Running(fileName(draft), draft.bytes)
        val (folders, files) = draft.sources.partition { it.isFolder }
        JobService.start(
            context,
            listOf(
                UriAccess(files.map { it.origin }, isFolder = false),
                UriAccess(folders.map { it.origin }, isFolder = true),
                UriAccess(listOfNotNull(draft.folder), isFolder = true, canWrite = true),
            ),
        )
        scope.launch { run(draft) }
    }

    override fun cancel() {
        cancelled = true
        mutableState.update { if (it is CompressState.Running) it.copy(isCancelling = true) else it }
    }

    fun close() {
        if (isBusy) return
        val draft = when (val now = state.value) {
            is CompressState.Editing -> now.draft
            is CompressState.Failed -> now.draft
            else -> null
        }
        mutableState.value = CompressState.Idle
        draft?.sources?.forEach(Source::release)
    }

    private fun baseName(draft: Draft) = context.getString(R.string.default_archive_name).let { draft.name(it).ifBlank { it } }

    private fun fileName(draft: Draft) = "${baseName(draft)}.${draft.format.extension}"

    private suspend fun run(draft: Draft) {
        val wakeLock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Morsa:compress")
        wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS)
        var output: ArchiveOutput? = null
        try {
            output = ArchiveOutput.open(context, draft.folder, baseName(draft), draft.format.extension, draft.splitBytes?.let { VolumeNames::nameOf })
            val result = create(draft, output)
            remember(draft)
            draft.sources.forEach(Source::release)
            mutableState.value = result
        } catch (e: Throwable) {
            val failure = if (e is ArchiveException.Cancelled) null else problemOf(e, draft)
            output?.let(::discard)
            mutableState.value = failure ?: CompressState.Editing(draft)
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private fun create(draft: Draft, output: ArchiveOutput): CompressState.Finished {
        val items = draft.sources.toItems(context)
        val password = draft.password.takeIf { draft.format.hasEncryption && it.isNotEmpty() }
        val options = MemoryEstimate.withThreads(
            draft.currentOptions, MemoryEstimate.budget(context), Runtime.getRuntime().availableProcessors(),
        )
        write(output, draft.splitBytes, items, options, password)
        if (draft.verify) {
            mutableState.update { if (it is CompressState.Running) it.copy(phase = Phase.VERIFYING, fraction = null, millisLeft = null) else it }
            read(output, fileName(draft), password).use { reader ->
                reader.verifyAgainst(items, draft.format.isSingleFile, Updates(Phase.VERIFYING))
            }
        }
        if (cancelled) throw ArchiveException.Cancelled()
        val committed = output.commit()
        return CompressState.Finished(
            location = if (draft.folder == null) committed.location else "${draft.folderLabel}/${committed.location}",
            parts = committed.parts,
            files = draft.files,
            originalBytes = draft.bytes,
            archiveBytes = committed.bytes,
            isVerified = draft.verify,
            viewIntent = committed.viewIntent,
            generatedPassword = password.takeIf { draft.generatedFrom != null },
        )
    }

    private fun write(output: ArchiveOutput, splitBytes: Long?, items: List<SourceItem>, options: CreateOptions, password: String?) =
        if (splitBytes == null) {
            Archives.create(output.openPart(0), items, options, password, Updates(Phase.COMPRESSING))
        } else {
            Archives.createSplit(splitBytes, output::openPart, items, options, password, Updates(Phase.COMPRESSING))
        }

    private fun read(output: ArchiveOutput, name: String, password: String?): ArchiveReader {
        val parts = output.readParts()
        val volumes = parts.mapIndexed { i, part -> ArchiveVolume(if (parts.size == 1) name else VolumeNames.nameOf(name, i), part) }
        return Archives.open(volumes, name, password) { _, _ -> !cancelled }
    }

    private fun discard(output: ArchiveOutput) {
        try {
            output.discard()
        } catch (e: Exception) {
            Log.w("Morsa", "Could not delete the incomplete archive", e)
        }
    }

    private fun problemOf(error: Throwable, draft: Draft): CompressState.Failed {
        val chain = generateSequence(error) { it.cause }
        val unreadable = chain.firstNotNullOfOrNull { it as? UnreadableSource }
        val problem = when {
            unreadable != null -> CompressProblem.CANNOT_READ
            // The rest can only come from reading the new archive back.
            error is VerificationFailed || error is ArchiveException.Corrupt || error is ArchiveException.Unsupported ||
                error is ArchiveException.WrongPassword || error is ArchiveException.PasswordRequired ||
                error is ArchiveException.MissingVolume -> CompressProblem.VERIFICATION_FAILED
            error is ArchiveException.SourceChanged -> CompressProblem.SOURCE_CHANGED
            error is ArchiveException.InvalidOptions || error is ArchiveException.UnsupportedPassword -> CompressProblem.INVALID_OPTIONS
            error is ArchiveException.InsufficientMemory || error is OutOfMemoryError -> CompressProblem.NO_MEMORY
            isFull(draft.folder) -> CompressProblem.NO_SPACE
            else -> CompressProblem.CANNOT_WRITE
        }
        Log.w("Morsa", "Could not create the archive", error)
        val path = unreadable?.path ?: (error as? ArchiveException.SourceChanged)?.path
        return CompressState.Failed(problem, path, draft)
    }

    private fun isFull(folder: Uri?): Boolean {
        val staged = context.cacheDir.usableSpace
        val available = destinationFor(context, folder).availableBytes() ?: staged
        return minOf(available, staged) < FULL_BELOW_BYTES
    }

    /** Shows the progress of one phase, but not every call of the engine. */
    private inner class Updates(private val phase: Phase) : ProgressListener {
        private val timeLeft = TimeLeft(SystemClock::elapsedRealtime)
        private var last = 0L
        private var packed: Long? = null

        override fun onPacked(bytes: Long) {
            packed = bytes
        }

        override fun onProgress(completed: Long, total: Long): Boolean {
            val now = SystemClock.elapsedRealtime()
            if (now - last >= UPDATE_INTERVAL_MS || completed >= total) {
                last = now
                val fraction = if (total > 0) (completed.toDouble() / total).toFloat().coerceIn(0f, 1f) else null
                val left = fraction?.let(timeLeft::after)
                mutableState.update {
                    if (it !is CompressState.Running) return@update it
                    val pieces = if (phase == Phase.COMPRESSING) it.pieces.advance(completed, total, packed) else it.pieces
                    it.copy(fraction = fraction, millisLeft = left, pieces = pieces)
                }
            }
            return !cancelled
        }
    }

    private companion object {
        const val UPDATE_INTERVAL_MS = 100L
        const val WAKE_LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L
        const val FULL_BELOW_BYTES = 16L shl 20
    }
}
