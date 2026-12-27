package io.github.oloko64.morsa.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeNamesTest {
    private fun assertResolves(names: List<String>, archiveName: String, sorted: List<String>, missing: List<String> = emptyList()) {
        val set = VolumeNames.resolve(names)
        assertEquals(archiveName, set.archiveName)
        assertEquals(sorted, set.order.map(names::get))
        assertEquals(missing, set.missing)
    }

    @Test
    fun recognizesParts() {
        listOf(
            "a.7z.001", "a.zip.002", "a.tar.zst.999", "a.7z.1000", "a.b c.7z.010", "a.part1.rar", "a.part01.rar",
            "a.part123.rar", "A.PART2.RAR", "a.r00", "a.r99", "a.s00", "A.R01", "a.z01", "a.z100", "A.Z02",
        ).forEach { assertTrue(it, VolumeNames.isVolume(it)) }
        listOf(
            "a.7z", "a.zip", "a.rar", "a.7z.000", "a.7z.01", "a.part0.rar", "a.part.rar", "a.part1.zip", "a.r0", "a.z00",
            "a.z1", ".001", "001", "", "a", "a.7z.001.txt", "a.1234567", "a.mp3",
        ).forEach { assertFalse(it, VolumeNames.isVolume(it)) }
    }

    @Test
    fun namesParts() {
        assertEquals("photos.7z.001", VolumeNames.nameOf("photos.7z", 0))
        assertEquals("photos.7z.010", VolumeNames.nameOf("photos.7z", 9))
        assertEquals("photos.7z.999", VolumeNames.nameOf("photos.7z", 998))
        assertEquals("photos.7z.1000", VolumeNames.nameOf("photos.7z", 999))
    }

    @Test
    fun namesAndResolvesAgree() {
        val names = List(1_100) { VolumeNames.nameOf("a.tar.xz", it) }
        assertResolves(names.shuffled(kotlin.random.Random(1)), "a.tar.xz", names)
        assertEquals(listOf("a.tar.xz.999"), VolumeNames.resolve(names - "a.tar.xz.999").missing)
    }

    @Test
    fun ordersEveryStyle() {
        assertResolves(listOf("a.7z.003", "a.7z.001", "a.7z.002"), "a.7z", listOf("a.7z.001", "a.7z.002", "a.7z.003"))
        assertResolves(listOf("a.part10.rar") + (1..9).map { "a.part$it.rar" }, "a.rar", (1..10).map { "a.part$it.rar" })
        assertResolves(listOf("a.r01", "a.rar", "a.r00"), "a.rar", listOf("a.rar", "a.r00", "a.r01"))
        val long = listOf("a.rar") + (0..99).map { "a.r${it.toString().padStart(2, '0')}" } + "a.s00"
        assertResolves(long.reversed(), "a.rar", long)
        assertResolves(listOf("a.zip", "a.z02", "a.z01"), "a.zip", listOf("a.z01", "a.z02", "a.zip"))
        assertResolves(listOf("A.7Z.002", "a.7z.001"), "A.7Z", listOf("a.7z.001", "A.7Z.002"))
    }

    @Test
    fun resolvesSingleNames() {
        for (name in listOf("a.7z", "a.rar", "a.zip", "whatever")) assertResolves(listOf(name), name, listOf(name))
        assertResolves(listOf("a.7z.001"), "a.7z", listOf("a.7z.001"))
        assertResolves(listOf("a.7z.003"), "a.7z", listOf("a.7z.003"), listOf("a.7z.001", "a.7z.002"))
        assertResolves(listOf("a.part1.rar"), "a.rar", listOf("a.part1.rar"))
    }

    @Test
    fun listsMissingParts() {
        assertEquals(listOf("a.7z.002"), VolumeNames.resolve(listOf("a.7z.001", "a.7z.003")).missing)
        assertEquals(listOf("a.part01.rar"), VolumeNames.resolve(listOf("a.part02.rar", "a.part10.rar")).missing.take(1))
        assertEquals(listOf("a.part8.rar"), VolumeNames.resolve((1..11).minus(8).map { "a.part$it.rar" }).missing)
        assertEquals(listOf("a.rar", "a.r01"), VolumeNames.resolve(listOf("a.r00", "a.r02")).missing)
        assertEquals(listOf("A.RAR"), VolumeNames.resolve(listOf("A.R00")).missing)
        assertEquals(listOf("a.r99"), VolumeNames.resolve(listOf("a.rar") + (0..98).map { "a.r${it.toString().padStart(2, '0')}" } + "a.s00").missing)
        assertEquals(listOf("a.z01", "a.zip"), VolumeNames.resolve(listOf("a.z02")).missing)
        assertEquals(listOf("A.ZIP"), VolumeNames.resolve(listOf("A.Z01")).missing)
    }

    @Test
    fun rejectsNamesOfDifferentArchives() {
        listOf(
            emptyList(),
            listOf("a.7z.001", "b.7z.002"),
            listOf("a.7z.001", "a.zip.002"),
            listOf("a.7z.001", "a.7z"),
            listOf("a.part1.rar", "a.rar"),
            listOf("a.part1.rar", "a.r00"),
            listOf("a.rar", "b.r00"),
            listOf("a.zip", "a.r00"),
            listOf("a.7z", "b.7z"),
            listOf("a.7z.001", "a.7z.001"),
            listOf("a.part1.rar", "a.part01.rar"),
        ).forEach { assertThrows("$it", IllegalArgumentException::class.java) { VolumeNames.resolve(it) } }
    }
}
