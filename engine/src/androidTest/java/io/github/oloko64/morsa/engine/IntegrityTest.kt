package io.github.oloko64.morsa.engine

import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.random.Random

/** Every byte that goes in must come out, for every format and for inputs that tend to break archivers. */
@RunWith(Parameterized::class)
class IntegrityTest(private val name: String, private val options: CreateOptions, private val password: String?) {
    private val lab = Lab("integrity-$name")

    @After
    fun cleanUp() = lab.delete()

    @Test
    fun sizesAroundBufferAndBlockBoundaries() {
        val boundaries = listOf(1, 512, 4096, 10_240, 65_536, 262_144, 1_048_576)
        val sizes = (listOf(0) + boundaries.flatMap { listOf(it - 1, it, it + 1) }).distinct()
        lab.assertRoundTrip(name, sizes.associate { "size-$it" to Random(it).nextBytes(it) }, options, password)
    }

    @Test
    fun contentThatCompressesVeryWellOrNotAtAll() {
        val size = 700_001
        lab.assertRoundTrip(
            name,
            mapOf(
                "zeros" to ByteArray(size),
                "ones" to ByteArray(size) { -1 },
                "random" to Random(7).nextBytes(size),
                "cycle" to ByteArray(size) { (it % 251).toByte() },
                "mixed" to ByteArray(size).also { Random(8).nextBytes(it, size / 3, size / 2) },
                "newlines" to "a\r\nb\nc\r".repeat(size / 8).encodeToByteArray(),
            ),
            options,
            password,
        )
    }

    @Test
    fun unusualNames() {
        val names = listOf(
            "with space", " leading", "trailing ", ".hidden", "no-extension.", "a..b", "...", "-dash", "@at", "#hash",
            "quote'\"", "percent%20", "star*?", "colon:semi;", "tab\tname", "back\\slash", "ação", "ac\u0327a\u0303o",
            "日本語", "العربية", "🦭👩‍👩‍👧", "a".repeat(255), "é".repeat(127), "deep/".repeat(60) + "file",
            "${"long-directory-name".repeat(6)}/${"long-file-name".repeat(12)}",
        )
        lab.assertRoundTrip(name, names.associateWith { "content of $it".encodeToByteArray() }, options, password)
    }

    @Test
    fun manySmallFiles() {
        val files = (0 until 2_000).associate { "dir${it % 37}/file$it" to Random(it).nextBytes(it % 300) }
        lab.assertRoundTrip(name, files, options, password)
    }

    @Test
    fun randomTrees() {
        for (seed in 1..8) {
            val random = Random(seed)
            val files = (0 until random.nextInt(1, 40)).associate { i ->
                val path = List(random.nextInt(0, 4)) { "d${random.nextInt(3)}" }.plus("f$i").joinToString("/")
                val bytes = random.nextBytes(random.nextInt(0, 1 shl random.nextInt(1, 18)))
                if (random.nextBoolean()) bytes.indices.forEach { bytes[it] = (bytes[it].toInt() and 3).toByte() }
                path to bytes
            }
            lab.assertRoundTrip(name, files, options, password)
        }
    }

    @Test
    fun recompressingTwiceGivesTheSameContent() {
        val files = mapOf("a/text" to List(9_000) { "row $it" }.joinToString().encodeToByteArray(), "b" to byteArrayOf(1))
        val once = lab.roundTrip(name, files, options, password)
        lab.assertRoundTrip(name, once, options, password)
    }

    @Test
    fun sourceThatShrankIsAnError() = assertSizeMismatchFails(declared = 5_000, actual = 4_000)

    @Test
    fun sourceThatGrewIsAnError() = assertSizeMismatchFails(declared = 4_000, actual = 5_000)

    private fun assertSizeMismatchFails(declared: Long, actual: Int) {
        val source = lab.source("changing", Random(1).nextBytes(actual))
        val item = SourceItem("changing", false, declared, null, source.open)
        assertThrows(ArchiveException.SourceChanged::class.java) {
            Archives.create(lab.output(name), listOf(item), options, password)
        }
    }

    @Test
    fun twoFilesWithTheSamePathAreAnError() {
        val items = listOf(lab.source("same", byteArrayOf(1)), lab.source("same", byteArrayOf(2)))
        assertThrows(ArchiveException.DuplicatePath::class.java) {
            Archives.create(lab.output(name), items, options, password)
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun formats() = Formats.containers.map { arrayOf(it.name, it.options, it.password) }
    }
}
