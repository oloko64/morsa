package io.github.oloko64.morsa.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ComponentTest {
    private val assets = File("src/main/assets/licenses")
    private val sevenZipDocs = File("../third_party/7zip/DOC")
    private val spaces = Regex("\\s+")

    @Test
    fun everyLicenseFileExistsAndIsUsed() {
        val used = (thirdParty + morsaLicense).flatMap { it.texts.toList() }.toSet()
        assertEquals(assets.list().orEmpty().toSet(), used)
    }

    @Test
    fun copiedLicensesMatchTheBundledSources() {
        val copies = mapOf(
            "7zip.txt" to File(sevenZipDocs, "License.txt"),
            "lgpl-2.1.txt" to File(sevenZipDocs, "copying.txt"),
            "unrar.txt" to File(sevenZipDocs, "unRarLicense.txt"),
            "morsa.txt" to File("../LICENSE"),
        )
        copies.forEach { (copy, original) -> assertEquals(original.readText(), File(assets, copy).readText()) }
    }

    @Test
    fun namedVersionsMatchTheBundledOnes() {
        val sevenZipVersion = Regex("#define MY_VERSION_NUMBERS \"(.+)\"")
            .find(File("../third_party/7zip/C/7zVersion.h").readText())!!.groupValues[1]
        assertEquals("7-Zip $sevenZipVersion", sevenZip.name)
        val libarchive = Regex("libarchive = \"(.+)\"").find(File("../gradle/libs.versions.toml").readText())!!.groupValues[1]
        assertTrue(thirdParty.any { it.name == "libarchive-android $libarchive" })
    }

    @Test
    fun reflowingKeepsEveryWord() {
        assets.listFiles().orEmpty().forEach { file ->
            val text = file.readText()
            assertEquals(text.trim().split(spaces), paragraphs(text).joinToString("\n").split(spaces))
        }
    }

    @Test
    fun reflowingJoinsFullLinesAndKeepsLists() {
        val text = "Copyright 2026 A\nCopyright 2026 B\n\nThis is a line that\nwas wrapped.\n1. One\n * Two"
        assertEquals(
            listOf("Copyright 2026 A\nCopyright 2026 B", "This is a line that was wrapped.\n1. One\n* Two"),
            paragraphs(text),
        )
    }
}
