package io.github.oloko64.morsa.extract

import kotlin.math.max

/** Protects against archives that expand to an unreasonable size. */
internal object SizePolicy {
    private const val GIB = 1L shl 30
    private const val SUSPICIOUS_RATIO = 200
    const val RESERVED_BYTES = 100L shl 20

    fun suspiciousAbove(archiveBytes: Long): Long = max(GIB, archiveBytes * SUSPICIOUS_RATIO)

    fun isSuspicious(archiveBytes: Long, contentBytes: Long): Boolean = contentBytes > suspiciousAbove(archiveBytes)

    fun usable(availableBytes: Long?): Long = max(0, (availableBytes ?: Long.MAX_VALUE) - RESERVED_BYTES)

    /** An archive with known sizes may never write more than it declared. */
    fun limit(archiveBytes: Long, contentBytes: Long?, availableBytes: Long?, allowLarge: Boolean): Long =
        minOf(
            usable(availableBytes),
            contentBytes ?: if (allowLarge) Long.MAX_VALUE else suspiciousAbove(archiveBytes),
        )
}
