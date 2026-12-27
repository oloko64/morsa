package io.github.oloko64.morsa.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.random.Random

/** A damaged archive must never be reported as extracted successfully with wrong or missing content. */
@RunWith(Parameterized::class)
class CorruptionTest(private val name: String) {
    private val format = (Formats.containers + Formats.singles).first { it.name == name }
    private val lab = Lab("corruption-$name")
    private val files = if (format in Formats.singles) {
        mapOf("a" to text(1_500) + Random(3).nextBytes(20_000))
    } else {
        mapOf("text" to text(1_500), "random" to Random(3).nextBytes(20_000), "dir/small" to "tiny".encodeToByteArray())
    }
    private val hashes = files.values.map(::sha256).toSet()
    private val whole: ByteArray

    init {
        lab.create(name, files, format.options, format.password)
        whole = lab.file(name).readBytes()
    }

    @After
    fun cleanUp() = lab.delete()

    @Test
    fun flippedBits() {
        val positions = (0 until minOf(64, whole.size)) + (maxOf(0, whole.size - 160) until whole.size) +
            (1..200).map { (whole.size.toLong() * it / 201).toInt() }
        check(positions.distinct().map { position ->
            "bit flip at $position of ${whole.size}" to
                whole.copyOf().also { it[position] = (it[position].toInt() xor (1 shl position % 8)).toByte() }
        })
    }

    @Test
    fun overwrittenBlocks() = check((0 until 40).map { i ->
        val start = (whole.size.toLong() * i / 40).toInt()
        "zeroed block at $start of ${whole.size}" to
            whole.copyOf().also { it.fill(0, start, minOf(start + 512, whole.size)) }
    }.filterNot { it.second.contentEquals(whole) })

    @Test
    fun truncatedFiles() {
        val lengths = (1..80).map { (whole.size.toLong() * it / 81).toInt() } + (1..20).map { whole.size - it }
        check(lengths.distinct().filter { it > 0 }.map { "cut to $it of ${whole.size}" to whole.copyOf(it) })
    }

    private fun check(damaged: List<Pair<String, ByteArray>>) =
        assertEquals("", damaged.mapNotNull { (what, bytes) -> silentDamage(bytes)?.let { "$what: $it" } }.joinToString("\n"))

    private fun silentDamage(bytes: ByteArray): String? {
        lab.file(name).writeBytes(bytes)
        val result = try {
            lab.open(name, format.password).use(lab::extract)
        } catch (_: ArchiveException) {
            return null
        }
        val wrong = result.files.filter { sha256(it.second) !in hashes }
        return when {
            wrong.isNotEmpty() && format.detectsDamage -> "wrong content reported as good: ${wrong.map { it.first }}"
            result.report.failures.isEmpty() && !result.report.archiveDamaged && result.files.size < files.size ->
                "only ${result.files.size} of ${files.size} files, without an error"
            else -> null
        }
    }

    private fun text(lines: Int) = List(lines) { "line $it of the document\n" }.joinToString("").encodeToByteArray()

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun formats() = (Formats.containers + Formats.singles).map { it.name }
    }
}
