package io.github.oloko64.morsa.compress

import kotlin.math.exp

/** Estimates how long the current step still takes. [clock] returns milliseconds. */
internal class TimeLeft(private val clock: () -> Long) {
    private val start = clock()
    private var last = start
    private var lastFraction = 0f
    private var speed = 0.0

    /** Returns milliseconds, or null while it is too early to tell. */
    fun after(fraction: Float): Long? {
        val now = clock()
        val elapsed = now - last
        if (elapsed > 0) {
            val current = (fraction - lastFraction).coerceAtLeast(0f) / elapsed.toDouble()
            // Follows the plain average at first, and later the recent speed.
            val weight = maxOf(1 - exp(-elapsed / MEMORY_MS), elapsed.toDouble() / (now - start))
            speed += weight * (current - speed)
            last = now
            lastFraction = maxOf(fraction, lastFraction)
        }
        if (now - start < MIN_ELAPSED_MS || fraction < MIN_FRACTION || speed <= 0) return null
        return ((1 - fraction) / speed).toLong()
    }

    private companion object {
        const val MEMORY_MS = 20_000.0
        const val MIN_ELAPSED_MS = 5_000L
        const val MIN_FRACTION = 0.03f
    }
}
