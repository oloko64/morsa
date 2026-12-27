package io.github.oloko64.morsa.compress

/**
 * The work as [COUNT] equal shares, and how much space each one saved. A share is not a certain file, because several
 * threads work on different places at once.
 */
internal class PieceMap private constructor(
    /** How many shares are done, with the one in progress as a fraction. */
    val done: Float,
    /** Null when the format does not report it in time. */
    val packedBytes: Long?,
    private val completed: Long,
    private val kept: List<Float>,
) {
    constructor() : this(0f, null, 0, List(COUNT) { 0f })

    /** What is left of a finished share, from 0 to 1. */
    fun keptOf(index: Int): Float {
        // No growth at all means that the size arrives late, not that everything was saved.
        return if (packedBytes == null || kept[index] <= 0) 1f else kept[index].coerceAtMost(1f)
    }

    fun advance(completed: Long, total: Long, packed: Long?): PieceMap {
        if (total <= 0) return this
        val now = maxOf(completed, this.completed)
        val bytes = listOfNotNull(packed, packedBytes).maxOrNull()
        val next = (now.toDouble() / total * COUNT).toFloat().coerceIn(done, COUNT.toFloat())
        val read = now - this.completed
        if (read == 0L || bytes == null) return PieceMap(next, bytes, now, kept)
        val ratio = (bytes - (packedBytes ?: 0)).toFloat() / read
        return PieceMap(next, bytes, now, kept.mapIndexed { i, share ->
            share + ratio * (minOf(next, i + 1f) - maxOf(done, i.toFloat())).coerceAtLeast(0f)
        })
    }

    companion object {
        const val COUNT = 182
    }
}
