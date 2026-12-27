package io.github.oloko64.morsa.engine

import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * Decodes gzip and verifies the checksum and size of every member. libarchive does neither, so it would
 * extract damaged content without an error. [source] returns null at the end of the file.
 */
internal class GzipDecoder(private val source: () -> ByteBuffer?) : AutoCloseable {
    private val inflater = Inflater(true)
    private val crc = CRC32()
    private var input: ByteBuffer? = null
    private var insideMember = false
    private var membersRead = 0

    /** Returns the number of bytes written to [output], or -1 at the end. */
    fun read(output: ByteArray): Int {
        while (true) {
            if (!insideMember && !startMember()) return -1
            val count = try {
                inflater.inflate(output)
            } catch (e: DataFormatException) {
                throw IOException("Invalid gzip data", e)
            }
            if (count > 0) {
                crc.update(output, 0, count)
                return count
            }
            when {
                inflater.finished() -> finishMember()
                inflater.needsInput() -> feedInflater()
                else -> throw IOException("Invalid gzip data")
            }
        }
    }

    private fun feedInflater() {
        val chunk = chunk() ?: throw IOException("Unexpected end of gzip data")
        val bytes = ByteArray(chunk.remaining()).also(chunk::get)
        inflater.setInput(bytes)
        lastInput = bytes
    }

    private var lastInput = ByteArray(0)

    private fun startMember(): Boolean {
        var first = nextByte()
        if (membersRead > 0) while (first == 0) first = nextByte()
        if (first < 0 && membersRead > 0) return false
        if (first != 0x1F || requireByte() != 0x8B || requireByte() != 8) throw IOException("Invalid gzip header")
        val flags = requireByte()
        repeat(6) { requireByte() }
        if (flags and 0x04 != 0) repeat(requireByte() or (requireByte() shl 8)) { requireByte() }
        if (flags and 0x08 != 0) skipText()
        if (flags and 0x10 != 0) skipText()
        if (flags and 0x02 != 0) repeat(2) { requireByte() }
        inflater.reset()
        crc.reset()
        insideMember = true
        return true
    }

    private fun finishMember() {
        val unread = inflater.remaining
        val size = inflater.bytesWritten
        val rest = ByteBuffer.allocate(unread + (input?.remaining() ?: 0))
        rest.put(lastInput, lastInput.size - unread, unread)
        input?.let(rest::put)
        rest.flip()
        input = rest
        if (requireInt() != crc.value) throw IOException("Wrong gzip checksum")
        if (requireInt() != size and 0xFFFFFFFFL) throw IOException("Wrong gzip size")
        insideMember = false
        membersRead++
    }

    private fun skipText() {
        while (requireByte() != 0) Unit
    }

    private fun requireInt() = (0 until 4).fold(0L) { value, i -> value or (requireByte().toLong() shl (8 * i)) }

    private fun requireByte() = nextByte().also { if (it < 0) throw IOException("Unexpected end of gzip data") }

    private fun nextByte(): Int = chunk()?.get()?.toInt()?.and(0xFF) ?: -1

    private fun chunk(): ByteBuffer? {
        if (input?.hasRemaining() != true) input = source()
        return input
    }

    override fun close() = inflater.end()
}
