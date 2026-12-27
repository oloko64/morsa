package io.github.oloko64.morsa.compress

import io.github.oloko64.morsa.engine.CreateOptions
import io.github.oloko64.morsa.engine.Lz4BlockSize
import io.github.oloko64.morsa.engine.MIB
import io.github.oloko64.morsa.engine.SevenZipMethod
import io.github.oloko64.morsa.engine.SevenZipOptions
import io.github.oloko64.morsa.engine.SolidMode
import io.github.oloko64.morsa.engine.StreamCompression
import io.github.oloko64.morsa.engine.TarOptions
import io.github.oloko64.morsa.engine.ZipEncryption
import io.github.oloko64.morsa.engine.ZipMethod
import io.github.oloko64.morsa.engine.ZipOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressRulesTest {
    private fun assertKept(format: ArchiveFormat, options: CreateOptions) =
        assertEquals(options, OptionsCodec.decode(format, OptionsCodec.encode(options)))

    @Test
    fun storedOptionsComeBackUnchanged() {
        ArchiveFormat.entries.forEach { format ->
            assertKept(format, format.initial)
            Choices.levels(format.initial)?.forEach { assertKept(format, format.initial.withLevel(it)) }
        }
        val sevenZip = SevenZipOptions()
        Choices.sevenZipMethods.forEach { assertKept(ArchiveFormat.SEVEN_ZIP, sevenZip.withMethod(it)) }
        Choices.dictionaries.forEach { assertKept(ArchiveFormat.SEVEN_ZIP, sevenZip.copy(method = SevenZipMethod.Lzma2(it, 273))) }
        Choices.solids.forEach { assertKept(ArchiveFormat.SEVEN_ZIP, sevenZip.copy(solid = it, threads = 4, encryptHeaders = false)) }
        assertKept(ArchiveFormat.SEVEN_ZIP, sevenZip.copy(method = SevenZipMethod.Ppmd(64 * MIB, 32)))
        Choices.zipMethods.forEach { assertKept(ArchiveFormat.ZIP, ZipOptions().withMethod(it)) }
        ZipEncryption.entries.forEach { assertKept(ArchiveFormat.ZIP, ZipOptions(encryption = it)) }
        assertKept(ArchiveFormat.ZIP, ZipOptions(ZipMethod.Deflate64(257), 9, 8))
        assertKept(ArchiveFormat.TAR_XZ, TarOptions(StreamCompression.Xz(9, 4)))
        assertKept(ArchiveFormat.TAR_ZST, TarOptions(StreamCompression.Zstd(19, Choices.LONG_WINDOW_LOG, 2)))
        Lz4BlockSize.entries.forEach {
            assertKept(ArchiveFormat.TAR_LZ4, TarOptions(StreamCompression.Lz4(9, it, streamChecksum = false, blockChecksum = true)))
        }
    }

    @Test
    fun unusableStoredOptionsBecomeTheInitialOnes() {
        val broken = listOf(
            "", "garbage", ";;=;", "level=99;method=77;threads=-1", "dictionary=3;word=5;order=1000;memory=0;solid=7",
            "level=x;threads=999999999999;encryption=NONE;headers=maybe;block=BIG",
        )
        ArchiveFormat.entries.forEach { format ->
            broken.forEach { assertEquals("$format \"$it\"", format.initial, OptionsCodec.decode(format, it)) }
        }
    }

    @Test
    fun levelMovesTheDictionary() {
        val strongest = SevenZipOptions().withLevel(9) as SevenZipOptions
        assertEquals(SevenZipMethod.Lzma2(64 * MIB), strongest.method)
        assertEquals(SevenZipOptions(), strongest.withLevel(5))
        assertEquals(1L * MIB, ((SevenZipOptions().withLevel(1) as SevenZipOptions).method as SevenZipMethod.Lzma2).dictionaryBytes)
    }

    /** Worked out by hand from the formula in CompressDialog.cpp of 7-Zip. */
    @Test
    fun memoryEstimates() {
        fun mib(options: CreateOptions) = MemoryEstimate.toCreate(options) / MIB
        assertEquals(186L, mib(SevenZipOptions(threads = 1)))
        assertEquals(193L, mib(SevenZipOptions(threads = 2)))
        assertEquals(1248L, mib(SevenZipOptions(threads = 8)))
        assertTrue(MemoryEstimate.toExtract(SevenZipOptions()) in 16 * MIB..20 * MIB)
    }

    @Test
    fun automaticThreadsFitInMemory() {
        ArchiveFormat.entries.forEach { format ->
            (Choices.levels(format.initial) ?: 1..1).forEach { level ->
                val options = format.initial.withLevel(level)
                val chosen = MemoryEstimate.withThreads(options, 4096 * MIB, 8)
                assertTrue("$chosen", MemoryEstimate.toCreate(chosen) <= 2048 * MIB)
            }
        }
        val small = MemoryEstimate.withThreads(SevenZipOptions(), 300 * MIB, 8) as SevenZipOptions
        assertEquals(1, small.threads)
        assertEquals(3, (MemoryEstimate.withThreads(SevenZipOptions(threads = 3), 300 * MIB, 8) as SevenZipOptions).threads)
        val huge = SevenZipOptions(SevenZipMethod.Lzma2(256 * MIB), solid = SolidMode.Off)
        assertEquals(MemoryVerdict.TOO_MUCH, MemoryEstimate.verdict(huge, 1024 * MIB, 8))
        assertEquals(MemoryVerdict.FINE, MemoryEstimate.verdict(SevenZipOptions(), 2048 * MIB, 8))
    }

    @Test
    fun archiveNamesAvoidEveryPartThatExists() {
        val whole = PartNames("trip", "7z", null)
        assertEquals(listOf("trip.7z"), whole.choose(1) { false })
        assertEquals(listOf("trip (2).7z"), whole.choose(1) { it in setOf("trip.7z", "trip (1).7z") })
        val split = PartNames("trip", "7z") { name, index -> "$name.00${index + 1}" }
        assertEquals(listOf("trip.7z.001", "trip.7z.002"), split.choose(2) { false })
        assertEquals(listOf("trip (1).7z.001", "trip (1).7z.002"), split.choose(2) { it == "trip.7z.002" })
        assertEquals(listOf("trip.7z"), split.choose(1) { it == "trip.7z.001" })
    }
}
