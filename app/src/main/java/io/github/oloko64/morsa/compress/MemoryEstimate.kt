package io.github.oloko64.morsa.compress

import android.app.ActivityManager
import android.content.Context
import io.github.oloko64.morsa.engine.CreateOptions
import io.github.oloko64.morsa.engine.MIB
import io.github.oloko64.morsa.engine.SevenZipMethod
import io.github.oloko64.morsa.engine.SevenZipOptions
import io.github.oloko64.morsa.engine.StreamCompression
import io.github.oloko64.morsa.engine.ZipMethod
import io.github.oloko64.morsa.engine.ZipOptions
import kotlin.math.max
import kotlin.math.min

internal enum class MemoryVerdict { FINE, TIGHT, TOO_MUCH }

/** Approximate memory in bytes. The LZMA formula follows the one in the 7-Zip desktop app. */
internal object MemoryEstimate {
    private val xzMib = listOf(3, 9, 17, 32, 48, 94, 94, 186, 370, 674)
    private val xzDictionaryMib = listOf(1, 1, 2, 4, 4, 8, 8, 16, 32, 64)

    fun budget(context: Context): Long {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        return max(64 * MIB, min(memory.availMem - memory.threshold, memory.totalMem / 2))
    }

    fun verdict(options: CreateOptions, budget: Long, processors: Int): MemoryVerdict {
        val needed = toCreate(withThreads(options, budget, processors))
        return when {
            needed > budget -> MemoryVerdict.TOO_MUCH
            needed > budget / 2 -> MemoryVerdict.TIGHT
            else -> MemoryVerdict.FINE
        }
    }

    /**
     * Replaces automatic threads with the highest number that uses at most half of [budget]. Using every
     * processor can take several gigabytes with a large dictionary or a high level.
     */
    fun withThreads(options: CreateOptions, budget: Long, processors: Int): CreateOptions {
        fun fit(copy: (Int) -> CreateOptions): CreateOptions =
            copy((processors downTo 2).firstOrNull { toCreate(copy(it)) <= budget / 2 } ?: 1)
        return when (options) {
            is SevenZipOptions -> if (options.threads == null) fit { options.copy(threads = it) } else options
            is ZipOptions -> if (options.threads == null) fit { options.copy(threads = it) } else options
            else -> when (val stream = options.stream) {
                is StreamCompression.Xz -> if (stream.threads == null) fit { options.withStream(stream.copy(threads = it)) } else options
                is StreamCompression.Zstd -> if (stream.threads == null) fit { options.withStream(stream.copy(threads = it)) } else options
                else -> options
            }
        }
    }

    fun toCreate(options: CreateOptions): Long = when (options) {
        is SevenZipOptions -> {
            val threads = options.threads ?: 1
            when (val method = options.method) {
                is SevenZipMethod.Lzma2 -> lzma(method.dictionaryBytes, options.level, threads, chunks = true)
                is SevenZipMethod.Lzma -> lzma(method.dictionaryBytes, options.level, threads, chunks = false)
                is SevenZipMethod.Ppmd -> method.memoryBytes + 2 * MIB
                is SevenZipMethod.Deflate -> 4 * MIB
                SevenZipMethod.Bzip2 -> 10 * MIB * threads
                SevenZipMethod.Store -> MIB
            }
        }
        is ZipOptions -> {
            val threads = options.threads ?: 1
            when (val method = options.method) {
                is ZipMethod.Lzma -> {
                    val perFile = if (threads > 1 && options.level >= 5) 2 else 1
                    val files = max(1, threads / perFile)
                    files * lzma(method.dictionaryBytes, options.level, perFile, chunks = false) + fileBuffers(files)
                }
                is ZipMethod.Ppmd -> threads * (method.memoryBytes + 2 * MIB) + fileBuffers(threads)
                is ZipMethod.Deflate, is ZipMethod.Deflate64 -> threads * 4 * MIB + fileBuffers(threads)
                ZipMethod.Bzip2 -> threads * 10 * MIB + fileBuffers(threads)
                ZipMethod.Store -> MIB
            }
        }
        else -> stream(options.stream)
    }

    fun toExtract(options: CreateOptions): Long = when (options) {
        is SevenZipOptions -> when (val method = options.method) {
            is SevenZipMethod.Lzma2 -> method.dictionaryBytes + 2 * MIB
            is SevenZipMethod.Lzma -> method.dictionaryBytes + 2 * MIB
            is SevenZipMethod.Ppmd -> method.memoryBytes + 2 * MIB
            else -> 7 * MIB
        }
        is ZipOptions -> when (val method = options.method) {
            is ZipMethod.Lzma -> method.dictionaryBytes + 2 * MIB
            is ZipMethod.Ppmd -> method.memoryBytes + 2 * MIB
            else -> 7 * MIB
        }
        else -> when (val stream = options.stream) {
            is StreamCompression.Xz -> (xzDictionaryMib[stream.level] + 1) * MIB
            is StreamCompression.Zstd -> stream.longDistanceWindowLog?.let { 1L shl it } ?: (8 * MIB)
            is StreamCompression.Lz4 -> 8 * MIB
            is StreamCompression.Bzip2 -> 4 * MIB
            else -> MIB
        }
    }

    private fun fileBuffers(files: Int) = if (files > 1) files * 64 * MIB else 0

    private fun lzma(dictionary: Long, level: Int, threads: Int, chunks: Boolean): Long {
        val slow = level >= 5
        var hash = java.lang.Long.highestOneBit(max(1, dictionary - 1)) * 2 - 1
        hash = hash shr 1
        if (hash >= 1 shl 24) hash = hash shr 1
        hash = (hash or 0xFFFF or (if (slow) 0 else 0x3FFFF)) + 1
        var encoder = hash * 4 + dictionary * (if (slow) 8 else 4) + 2 * MIB
        val threadsPerBlock = if (threads > 1 && slow) 2 else 1
        if (threadsPerBlock == 2) encoder += 6 * MIB
        val blocks = threads / threadsPerBlock
        if (!chunks || blocks <= 1) {
            val window = dictionary + 65_536 + (threadsPerBlock - 1) * MIB
            return encoder + window + window / 2
        }
        val chunk = max((dictionary * 4).coerceIn(MIB, 256 * MIB), dictionary)
        return blocks * (encoder + chunk) + (blocks + blocks / 8 + 1) * chunk
    }

    private fun stream(stream: StreamCompression?): Long = when (stream) {
        is StreamCompression.Gzip -> MIB
        is StreamCompression.Bzip2 -> 8 * MIB
        is StreamCompression.Xz -> {
            val threads = stream.threads ?: 1
            val blocks = if (threads > 1) xzDictionaryMib[stream.level] * 6 * MIB else 0
            threads * (xzMib[stream.level] * MIB + blocks)
        }
        is StreamCompression.Zstd -> zstd(stream.level, stream.threads ?: 1, stream.longDistanceWindowLog)
        is StreamCompression.Lz4 -> 16 * MIB
        StreamCompression.None, null -> MIB
    }

    /** Fitted to measurements of zstd with 1 to 8 threads. Threads work on sections, which grow with the level. */
    private fun zstd(level: Int, threads: Int, longWindowLog: Int?): Long {
        val worker = when {
            level <= 2 -> 10
            level <= 4 -> 18
            level <= 8 -> 26
            level <= 9 -> 42
            level <= 12 -> 72
            level <= 15 -> 100
            level <= 17 -> 125
            else -> 145
        }
        val shared = when {
            level <= 8 -> 40
            level <= 17 -> 64
            else -> 112
        }
        val longWorker = when {
            longWindowLog == null || level <= 9 -> 0
            level <= 15 -> 16
            else -> 72
        }
        return (threads * (worker + longWorker) + shared) * MIB + (longWindowLog?.let { 1L shl it } ?: 0)
    }
}
