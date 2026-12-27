package io.github.oloko64.morsa.extract

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import io.github.oloko64.morsa.R
import io.github.oloko64.morsa.engine.ArchiveEntry
import io.github.oloko64.morsa.engine.ArchiveException
import io.github.oloko64.morsa.engine.ArchiveReader
import io.github.oloko64.morsa.engine.FailureReason
import io.github.oloko64.morsa.engine.OutputSink
import io.github.oloko64.morsa.engine.ProgressListener
import io.github.oloko64.morsa.job.Job
import io.github.oloko64.morsa.job.JobService
import io.github.oloko64.morsa.job.JobStatus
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

/**
 * Owns the archive being extracted, independently of any screen. All work runs one task at a time on a background
 * thread; the public functions only queue it.
 */
internal class ExtractController(private val context: Context, private val settings: SettingsRepository) : Job {
    private class Session(var source: ArchiveSource) {
        var reader: ArchiveReader? = null
        var password: String? = null
        var startAfterPassword = false
        var allowLarge = false

        /** What the current job extracts, or null for everything. */
        var chosen: Set<Int>? = null

        /** What is marked in the viewer. Its tree is built once and outlives the reader, which a password replaces. */
        var selection: TreeSelection? = null
    }

    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val mutableState = MutableStateFlow<ExtractState>(ExtractState.Idle)
    val state: StateFlow<ExtractState> = mutableState.asStateFlow()

    private var session: Session? = null
    private var destination: Destination = DownloadDestination()

    @Volatile
    private var cancelled = false

    override val isBusy: Boolean
        get() = state.value.let { it is ExtractState.Running || it is ExtractState.Opening }

    override val status = state.map { state ->
        when (state) {
            is ExtractState.Running -> JobStatus.Running(context.getString(R.string.extracting_title, state.name), state.fraction)
            is ExtractState.Finished -> JobStatus.Stopped(
                context.getString(
                    when {
                        state.location == null -> R.string.finished_nothing
                        state.isDamaged || state.skipped.isNotEmpty() -> R.string.finished_partly
                        else -> R.string.finished_title
                    },
                ),
                state.location ?: state.name,
            )
            is ExtractState.Failed -> JobStatus.Stopped(context.getString(R.string.failed_title), state.name)
            is ExtractState.PasswordNeeded -> JobStatus.Stopped(context.getString(R.string.password_title), state.name)
            else -> JobStatus.Stopped(null, null)
        }
    }

    init {
        scope.launch { ArchiveSource.deleteOldCopies(context) }
    }

    /** Returns false when another archive is still being processed. */
    fun open(uris: List<Uri>): Boolean {
        if (isBusy) return false
        cancelled = false
        mutableState.value = ExtractState.Opening(null)
        scope.launch {
            closeSession()
            guard {
                destination = destinationFor(context, settings.settings.first().folder)
                val opened = Session(ArchiveSource.open(context, uris, openingProgress()))
                session = opened
                load(opened)
            }
        }
        return true
    }

    fun addParts(uris: List<Uri>) {
        if (state.value !is ExtractState.PartsNeeded || uris.isEmpty()) return
        cancelled = false
        mutableState.value = ExtractState.Opening(null)
        scope.launch {
            val current = session ?: return@launch
            guard {
                current.source = current.source.plus(context, uris, openingProgress())
                load(current)
            }
        }
    }

    fun submitPassword(password: String) {
        if (state.value !is ExtractState.PasswordNeeded) return
        cancelled = false
        mutableState.value = ExtractState.Opening(null)
        scope.launch {
            val current = session ?: return@launch
            guard {
                current.password = password
                current.reader?.close()
                current.reader = null
                load(current)
            }
        }
    }

    fun chooseFolder(tree: Uri) {
        scope.launch {
            val current = session ?: return@launch
            guard {
                destination = destinationFor(context, tree)
                showReady(current)
            }
        }
    }

    fun browse() {
        scope.launch {
            val current = session ?: return@launch
            guard {
                val ready = state.value as? ExtractState.Ready ?: return@guard
                val reader = current.reader ?: return@guard
                val selection = current.selection ?: TreeSelection(ArchiveTree(reader.entries)).also { current.selection = it }
                val usable = SizePolicy.usable(destination.availableBytes())
                // The user may have started or closed something while the tree was being built.
                mutableState.compareAndSet(ready, ExtractState.Browsing(ready, selection.tree.root, selection, usable))
            }
        }
    }

    /** Must be called on the main thread, like everything else that changes what the viewer shows. */
    fun enter(folder: ArchiveTree.Node) = changeView { it.at(folder) }

    fun goUp() = changeView { view ->
        view.folder.parent?.let(view::at) ?: view.ready.copy(hasSelection = !view.selection.isEmpty)
    }

    fun toggle(node: ArchiveTree.Node) = changeView { view ->
        view.selection.toggle(node)
        view.at(view.folder)
    }

    fun clearSelection() = changeView { view ->
        view.selection.clear()
        view.at(view.folder)
    }

    private fun changeView(change: (ExtractState.Browsing) -> ExtractState) {
        val now = state.value as? ExtractState.Browsing ?: return
        mutableState.compareAndSet(now, change(now))
    }

    /** Null outside the viewer, where everything is extracted. */
    fun selectedEntries(): Set<Int>? = (state.value as? ExtractState.Browsing)?.selection?.entries()

    /** Extracts the entries in [selection], or everything when null. After a failure it repeats what had failed. */
    fun start(allowLarge: Boolean = false, selection: Set<Int>? = null) {
        val before = state.value
        val name = when (before) {
            is ExtractState.Ready -> before.name
            is ExtractState.Browsing -> before.ready.name
            is ExtractState.Failed -> before.name ?: return
            else -> return
        }
        if (selection?.isEmpty() == true) return
        cancelled = false
        mutableState.value = ExtractState.Running(name, null, null, isCancelling = false)
        JobService.start(context)
        scope.launch {
            val current = session ?: return@launch
            current.allowLarge = allowLarge
            if (before !is ExtractState.Failed) current.chosen = selection
            guard { extract(current) }
        }
    }

    override fun cancel() {
        cancelled = true
        mutableState.update { if (it is ExtractState.Running) it.copy(isCancelling = true) else it }
    }

    fun close() {
        if (isBusy) return
        mutableState.value = ExtractState.Idle
        scope.launch { closeSession() }
    }

    private fun closeSession() {
        session?.run {
            reader?.close()
            source.close()
        }
        session = null
    }

    private fun load(current: Session) {
        val reader = current.source.open(current.password, openingProgress())
        current.reader = reader
        if (current.startAfterPassword) {
            current.startAfterPassword = false
            mutableState.value = ExtractState.Running(current.source.name, null, null, isCancelling = false)
            JobService.start(context)
            extract(current)
        } else {
            showReady(current)
        }
    }

    private fun showReady(current: Session) {
        val reader = current.reader ?: return
        val content = contentBytes(reader.entries)
        mutableState.value = ExtractState.Ready(
            name = current.source.name,
            format = reader.formatName,
            files = reader.entries.count { !it.isDirectory },
            contentBytes = content,
            isEncrypted = current.password != null || reader.entries.any { it.isEncrypted },
            isSuspicious = content != null && SizePolicy.isSuspicious(current.source.size, content),
            destination = destination.label,
            hasSpace = content == null || content <= SizePolicy.usable(destination.availableBytes()),
            hasSelection = current.selection?.isEmpty == false,
        )
    }

    private fun contentBytes(entries: List<ArchiveEntry>): Long? {
        val files = entries.filterNot { it.isDirectory || it.isLink }
        return if (files.any { it.size == null }) null else files.sumOf { it.size ?: 0 }
    }

    private fun extract(current: Session) {
        val reader = current.reader ?: return
        val chosen = current.chosen
        val entries = if (chosen == null) reader.entries else reader.entries.filter { it.index in chosen }
        if (current.password == null && entries.any { it.isEncrypted }) throw ArchiveException.PasswordRequired()

        val name = current.source.name
        val content = contentBytes(entries)
        val available = destination.availableBytes()
        val limit = SizePolicy.limit(current.source.size, content, available, current.allowLarge)
        val wakeLock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Morsa:extract")
        wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS)
        var output: Output? = null
        try {
            val target = writing { destination.open(OutputLayout.of(name, entries)) }
            output = target
            val report = reader.extract(
                sink = ReportingSink(target),
                selection = chosen,
                maxBytes = limit,
                stopOnWrongPassword = true,
                progress = throttled { fraction ->
                    mutableState.update { if (it is ExtractState.Running) it.copy(fraction = fraction) else it }
                },
            )
            val isEmpty = report.extractedFiles == 0 && (report.failures.isNotEmpty() || report.archiveDamaged)
            if (isEmpty) discard(target)
            if (isEmpty && report.failures.all { it.reason == FailureReason.CORRUPT }) {
                mutableState.value = ExtractState.Failed(name, Problem.DAMAGED)
                return
            }
            forgetSelection(current)
            mutableState.value = ExtractState.Finished(
                name = name,
                files = report.extractedFiles,
                location = if (isEmpty) null else target.label,
                viewIntent = if (isEmpty) null else target.viewIntent,
                skipped = report.failures.map { Skipped(it.entry.path, it.reason) },
                isDamaged = report.archiveDamaged,
            )
        } catch (e: Throwable) {
            output?.let(::discard)
            if (e is ArchiveException.LimitExceeded) {
                val problem = when {
                    limit == SizePolicy.usable(available) -> Problem.NO_SPACE
                    content == null -> Problem.TOO_LARGE
                    else -> Problem.MISLEADING_SIZE
                }
                mutableState.value = ExtractState.Failed(name, problem)
                return
            }
            throw e
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private fun forgetSelection(current: Session) {
        current.chosen = null
        current.selection = current.selection?.let { TreeSelection(it.tree) }
    }

    private fun discard(output: Output) {
        try {
            output.discard()
        } catch (e: Exception) {
            Log.w("Morsa", "Could not delete partial output", e)
        }
    }

    private inner class ReportingSink(private val output: Output) : OutputSink {
        private var lastUpdate = 0L

        override fun createDirectory(path: String) = writing { output.createDirectory(path) }

        override fun openFile(path: String, entry: ArchiveEntry): ParcelFileDescriptor? {
            val now = SystemClock.elapsedRealtime()
            if (now - lastUpdate >= UPDATE_INTERVAL_MS) {
                lastUpdate = now
                mutableState.update { if (it is ExtractState.Running) it.copy(currentFile = path) else it }
            }
            return writing { output.openFile(path, entry) }
        }

        override fun onFileFinished(path: String, entry: ArchiveEntry, success: Boolean) =
            output.onFileFinished(path, entry, success)
    }

    private class WriteException(cause: Exception) : IOException(cause)

    private fun <T> writing(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw WriteException(e)
    } catch (e: SecurityException) {
        throw WriteException(e)
    } catch (e: IllegalArgumentException) {
        throw WriteException(e)
    }

    private fun openingProgress() = throttled { fraction ->
        mutableState.update { if (it is ExtractState.Opening) ExtractState.Opening(fraction) else it }
    }

    private fun throttled(update: (Float?) -> Unit): ProgressListener {
        var last = 0L
        return ProgressListener { completed, total ->
            val now = SystemClock.elapsedRealtime()
            if (now - last >= UPDATE_INTERVAL_MS) {
                last = now
                update(if (total > 0) (completed.toDouble() / total).toFloat().coerceIn(0f, 1f) else null)
            }
            !cancelled
        }
    }

    private inline fun guard(block: () -> Unit) {
        val name = session?.source?.name
        try {
            block()
        } catch (_: ArchiveException.Cancelled) {
            val current = session
            if (current?.reader != null && state.value is ExtractState.Running) {
                forgetSelection(current)
                showReady(current)
            } else {
                closeSession()
                mutableState.value = ExtractState.Idle
            }
        } catch (_: ArchiveException.MissingVolume) {
            session?.source?.let { mutableState.value = ExtractState.PartsNeeded(it.name, it.missing) }
        } catch (_: ArchiveException.PasswordRequired) {
            askPassword(wasWrong = false)
        } catch (_: ArchiveException.WrongPassword) {
            askPassword(wasWrong = true)
        } catch (_: OutOfMemoryError) {
            mutableState.value = ExtractState.Failed(name, Problem.NO_MEMORY)
        } catch (e: Exception) {
            mutableState.value = ExtractState.Failed(session?.source?.name ?: name, problemOf(e))
        }
    }

    private fun askPassword(wasWrong: Boolean) {
        val current = session ?: return
        current.startAfterPassword = current.startAfterPassword || state.value is ExtractState.Running
        current.password = null
        mutableState.value = ExtractState.PasswordNeeded(current.source.name, wasWrong)
    }

    private fun problemOf(error: Exception): Problem = when (error) {
        is ArchiveException.Unsupported -> Problem.NOT_AN_ARCHIVE
        is MixedArchives -> Problem.MIXED_ARCHIVES
        is ArchiveException.Corrupt -> Problem.DAMAGED
        is ArchiveException.InsufficientMemory -> Problem.NO_MEMORY
        is WriteException -> Problem.CANNOT_WRITE
        else -> when {
            state.value !is ExtractState.Running -> Problem.CANNOT_READ
            SizePolicy.usable(destination.availableBytes()) == 0L -> Problem.NO_SPACE
            else -> Problem.CANNOT_WRITE
        }
    }

    private companion object {
        const val UPDATE_INTERVAL_MS = 100L
        const val WAKE_LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L
    }
}
