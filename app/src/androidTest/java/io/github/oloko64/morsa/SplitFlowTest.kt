package io.github.oloko64.morsa

import android.content.Intent
import android.net.Uri
import io.github.oloko64.morsa.compress.ArchiveFormat
import io.github.oloko64.morsa.compress.CompressState
import io.github.oloko64.morsa.engine.KIB
import io.github.oloko64.morsa.extract.ExtractState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Archives that consist of several files. */
class SplitFlowTest : FlowTest() {
    private fun share(activity: String, vararg uris: Uri) = context.startActivity(
        Intent(Intent.ACTION_SEND_MULTIPLE).setType("application/octet-stream")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(*uris))
            .setClassName(context.packageName, "io.github.oloko64.morsa.$activity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    @Test
    fun createsPartsThatNeverMixWithExistingOnes() {
        for (format in listOf(ArchiveFormat.SEVEN_ZIP, ArchiveFormat.ZIP, ArchiveFormat.TAR_ZST)) {
            repeat(2) { round ->
                share("CompressActivity", uri("a.bin", "random"))
                find(R.string.compress_title)
                compressor.edit { it.copy(format = format, splitBytes = 64 * KIB, customName = "morsa split") }
                waitUntil { (compressor.state.value as CompressState.Editing).draft.splitBytes != null }
                compressor.start()
                find(R.string.compressed_title)
                find(context.resources.getQuantityString(R.plurals.split_result, 5, 5))
                find(R.string.verified)
                find(R.string.done).click()
                find(R.string.home_extract)
                val base = "morsa split${if (round == 0) "" else " (1)"}.${format.extension}"
                val parts = (1..5).map { "$base.00$it" }
                assertTrue("${created()}", created().containsAll(parts))
                assertEquals(List(4) { 64 * KIB }, parts.take(4).map { File(output, it).length() })
            }
        }
        assertEquals(30, created().size)
    }

    @Test
    fun asksForTheMissingPartsAndContinues() {
        view("desktop.7z.002")
        find(R.string.parts_title)
        find("desktop.7z.001")
        share("MainActivity", uri("desktop.7z.001"))
        waitUntil { (extractor.state.value as? ExtractState.PartsNeeded)?.missing?.isEmpty() == true }
        share("MainActivity", uri("desktop.7z.003"), uri("desktop.7z.001"))
        find(R.string.extract).click()
        find(R.string.finished_title)
        val folder = created().single()
        assertTrue(folder, !folder.contains(".7z"))
        assertTrue(File(output, folder).walk().any { it.isFile })
    }

    @Test
    fun opensAllPartsAtOnceInAnyOrder() {
        listOf(
            listOf("desktop.zip.003", "desktop.zip.001", "desktop.zip.002"),
            listOf("volumes5.part2.rar", "volumes5.part3.rar", "volumes5.part1.rar"),
            listOf("spanned.zip", "spanned.z01"),
        ).forEach { names ->
            share("MainActivity", *names.map { uri(it) }.toTypedArray())
            find(R.string.extract).click()
            find(R.string.finished_title)
            find(R.string.done).click()
            find(R.string.home_extract)
        }
        assertEquals(3, created().size)
    }

    @Test
    fun refusesFilesOfDifferentArchives() {
        share("MainActivity", uri("mixed.7z"), uri("secret.zip"))
        find(R.string.problem_mixed_archives)
    }

    @Test
    fun aNumberAtTheEndOfTheNameDoesNotMakeAPart() {
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri("mixed.7z/backup.2023", "named"), "application/octet-stream")
                .setClassName(context, MainActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        findFiles(4)
        find(R.string.extract)
    }
}
