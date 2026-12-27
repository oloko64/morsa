package io.github.oloko64.morsa

import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.DocumentsContract
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import io.github.oloko64.morsa.extract.ExtractState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class ExtractFlowTest : FlowTest() {
    @Test
    fun extractsIntoAFolderNamedAfterTheArchive() {
        view("mixed.7z")
        findFiles(4)
        find("Download/Morsa")
        find(R.string.extract).click()
        find(R.string.finished_title)
        find(R.string.open_folder)
        val folder = File(output, created().single())
        assertTrue(folder.name, folder.name.startsWith("mixed"))
        assertTrip(File(folder, "trip"))
        assertEquals("top\n", File(folder, "top.txt").readText())
        assertEquals("hid\n", File(folder, ".hidden").readText())
        assertTrue(File(folder, "empty").isDirectory)
    }

    @Test
    fun opensTheFolderInTheSystemFileApp() {
        val systemApp = device.executeShellCommand("pm list packages --user ${Process.myUid() / 100_000} documentsui").lines()
            .map { it.removePrefix("package:").trim() }.first { it.endsWith(".documentsui") && ".overlay." !in it }
        view("mixed.7z")
        find(R.string.extract).click()
        find(R.string.open_folder).click()
        waitUntil { device.currentPackageName != context.packageName }
        if (device.currentPackageName != systemApp) {
            // Android asks which app to use when there are several, so the system one is opened by name here.
            device.waitForIdle()
            device.pressBack()
            find(R.string.open_folder)
            val folder = checkNotNull((extractor.state.value as ExtractState.Finished).viewIntent)
            context.startActivity(Intent(folder).setPackage(systemApp))
        }
        val shown = device.wait(Until.hasObject(By.pkg(systemApp).text("top.txt")), TIMEOUT)
        assertTrue("Folder is not shown, ${device.currentPackageName} is in front", shown)
    }

    /** Runs only on the emulator, because the picker shows the files of whoever owns the phone. */
    @Test
    fun picksTheArchiveAndTheFolderInTheSystemPicker() {
        assumeTrue(isEmulator && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        val downloads = checkNotNull(output.parentFile)
        val archive = File(downloads, "morsa-picker.7z")
        val folder = File(downloads, "morsa-picked").apply { mkdirs() }
        try {
            archive.outputStream().use { instrumentation.context.assets.open("mixed.7z").copyTo(it) }
            find(R.string.home_extract).click()
            tapInDownloads(archive.name)
            find(R.string.change_folder).click()
            tapInDownloads(folder.name)
            useThisFolder()
            find("Download/morsa-picked")
            repeat(2) {
                find(R.string.extract).click()
                find(R.string.finished_title)
                findContaining("Download/morsa-picked/morsa-picker")
                if (it == 0) extractor.chooseFolder(pickedTree())
            }
            val results = folder.listFiles().orEmpty()
            assertEquals(2, results.size)
            results.forEach { result ->
                // Files created through the picker belong to the system, so they can only be read through it.
                assertTrip { path ->
                    val file = pickedDocument("/${result.name}/trip/$path")
                    checkNotNull(context.contentResolver.openInputStream(file)).use { it.reader().readText() }
                }
            }
            assertEquals(emptySet<String>(), created())
        } finally {
            archive.delete()
            if (!folder.delete()) DocumentsContract.deleteDocument(context.contentResolver, pickedDocument(""))
        }
    }

    private fun pickedDocument(path: String) =
        DocumentsContract.buildDocumentUriUsingTree(pickedTree(), "primary:Download/morsa-picked$path")

    private fun pickedTree() =
        DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:Download/morsa-picked")

    @Test
    fun acceptsSharedStreamsThatAreNotSeekable() {
        context.startActivity(
            Intent(Intent.ACTION_SEND).setType("application/octet-stream")
                .putExtra(Intent.EXTRA_STREAM, uri("mixed.7z", "pipe"))
                .setClassName(context, MainActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        find(R.string.extract).click()
        find(R.string.finished_title)
        assertTrip(File(output, "${created().single()}/trip"))
        find(R.string.done).click()
        find(R.string.home_extract)
        waitUntil { File(context.cacheDir, "incoming").list().orEmpty().isEmpty() }
    }

    @Test
    fun keepsASingleTopFolderAndNeverOverwrites() {
        repeat(2) {
            view("trip.tar.zst")
            find(R.string.extract).click()
            find(R.string.finished_title)
            find(R.string.done).click()
            find(R.string.home_extract)
        }
        val names = created()
        assertEquals(2, names.size)
        assertTrue("$names", names.any { it.startsWith("trip (") })
        names.forEach { assertTrip(File(output, it)) }
    }

    @Test
    fun extractsASingleFileDirectly() {
        view("numbers.txt.xz")
        findFiles(1)
        find(R.string.extract).click()
        find(R.string.finished_title)
        val file = File(output, created().single())
        assertTrue(file.isFile && file.name.startsWith("numbers"))
        assertEquals(20_000, file.readLines().size)
    }

    @Test
    fun asksForThePasswordOfEncryptedHeadersAndRetries() {
        view("secret-headers.7z")
        find(R.string.password_title)
        typePassword("wrong")
        findContaining(R.string.password_wrong)
        typePassword("segredo-ç")
        find(R.string.extract).click()
        find(R.string.finished_title)
        assertTrip(File(output, "${created().single()}/trip"))
    }

    @Test
    fun asksForThePasswordOfEncryptedContentAndLeavesNothingBehindWhenWrong() {
        view("secret.zip")
        findContaining(R.string.encrypted)
        find(R.string.extract).click()
        find(R.string.password_title)
        typePassword("wrong")
        findContaining(R.string.password_wrong)
        assertEquals(emptySet<String>(), created())
        typePassword("secret")
        find(R.string.finished_title)
        assertTrip(File(output, "${created().single()}/trip"))
    }

    @Test
    fun warnsAboutHugeContentKeepsWorkingInTheBackgroundAndCancelsCleanly() {
        val notifications = context.getSystemService(NotificationManager::class.java)
        assumeTrue("Needs 4 GB of free space", output.parentFile!!.usableSpace > 4L shl 30)
        view("huge.7z")
        findContaining(context.getString(R.string.warning_large, "|").substringBefore("|"))
        find(R.string.extract).click()
        find(R.string.extracting)
        waitUntil { created().isNotEmpty() && notifications.activeNotifications.any { it.isOngoing } }
        device.pressHome()
        Thread.sleep(500)
        assertTrue("Stopped in the background", extractor.isBusy)
        // Android 10 delays screens that apps open within 5 seconds of pressing Home, but not those opened by the shell.
        device.executeShellCommand(
            "am start --user ${Process.myUid() / 100_000} -n ${context.packageName}/.MainActivity " +
                "-a ${Intent.ACTION_VIEW} -t application/octet-stream -d ${uri("mixed.7z")}",
        )
        find(R.string.cancel).click()
        find(R.string.extract)
        find("huge.7z")
        assertEquals(emptySet<String>(), created())
        waitUntil { notifications.activeNotifications.none { it.isOngoing } }
    }

    @Test
    fun reportsUnsafeEntries() {
        view("evil.zip")
        find(R.string.extract).click()
        find(R.string.finished_partly)
        find(context.resources.getQuantityString(R.plurals.skipped_count, 4, 4))
        val top = File(output, created().single())
        assertEquals(listOf("ok.txt"), top.walk().filter { it.isFile }.map { it.name }.toList())
        assertFalse(File(output.parentFile, "escape.txt").exists())
    }

    @Test
    fun warnsThatFilesMayBeMissingFromACutOffArchive() {
        view("truncated.zip")
        find(R.string.extract).click()
        find(R.string.finished_partly)
        find(R.string.warning_damaged)
        assertEquals(setOf("part0.txt", "part1.txt"), File(output, created().single()).list().orEmpty().toSet())
    }

    @Test
    fun explainsWhatIsNotAnArchive() {
        view("not-an-archive.bin")
        find(R.string.problem_not_archive)
        find(R.string.close).click()
        find(R.string.home_extract)
    }
}
