package io.github.oloko64.morsa

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import io.github.oloko64.morsa.extract.ExtractState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.regex.Pattern

/** Opens archives as another app would and goes through the real screens. Only deletes files that it created. */
class ExtractFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val extractor = (context.applicationContext as MorsaApplication).extractor
    private val output = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Morsa")
    private val outputExisted = output.exists()
    private val before = output.list().orEmpty().toSet()

    private fun created() = output.list().orEmpty().toSet() - before

    @Before
    fun prepare() {
        device.wakeUp()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @After
    fun cleanUp() {
        extractor.cancel()
        waitUntil { !extractor.isBusy }
        extractor.close()
        created().forEach { File(output, it).deleteRecursively() }
        if (!outputExisted) output.delete()
    }

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + TIMEOUT
        while (!condition()) {
            assertTrue("Timed out", System.currentTimeMillis() < end)
            Thread.sleep(50)
        }
    }

    private fun find(text: String): UiObject2 =
        checkNotNull(device.wait(Until.findObject(By.pkg(context.packageName).text(text)), TIMEOUT)) { "No \"$text\"" }

    private fun findContaining(text: String): UiObject2 = checkNotNull(
        device.wait(Until.findObject(By.pkg(context.packageName).textContains(text)), TIMEOUT),
    ) { "No \"$text\"" }

    private fun uri(name: String, kind: String = "file") = Uri.parse("content://test.morsa.files/$kind/$name")

    private fun view(name: String) = context.startActivity(
        Intent(Intent.ACTION_VIEW).setDataAndType(uri(name), "application/octet-stream")
            .setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    private fun typePassword(password: String) {
        val field = By.pkg(context.packageName).clazz("android.widget.EditText")
        checkNotNull(device.wait(Until.findObject(field), TIMEOUT)).text = password
        find("Continue").click()
    }

    private fun assertTrip(folder: File) {
        assertEquals("olá\n", File(folder, "fotos ação/nota 🦭.txt").readText())
        assertEquals(20_000, File(folder, "numbers.txt").readLines().size)
    }

    @Test
    fun extractsIntoAFolderNamedAfterTheArchive() {
        view("mixed.7z")
        findContaining("4 files")
        find("Download/Morsa")
        find("Extract").click()
        find("Extracted")
        find("Open folder")
        val folder = File(output, created().single())
        assertTrue(folder.name, folder.name.startsWith("mixed"))
        assertTrip(File(folder, "trip"))
        assertEquals("top\n", File(folder, "top.txt").readText())
        assertEquals("hid\n", File(folder, ".hidden").readText())
        assertTrue(File(folder, "empty").isDirectory)
    }

    @Test
    fun opensTheFolderInTheSystemFileApp() {
        view("mixed.7z")
        find("Extract").click()
        find("Open folder").click()
        waitUntil { device.currentPackageName != context.packageName }
        device.waitForIdle()
        device.pressBack()
        find("Open folder")

        // Android asks which app to use when there are several, so the system one is opened by name here.
        val folder = checkNotNull((extractor.state.value as ExtractState.Finished).viewIntent)
        val systemApp = device.executeShellCommand("pm list packages --user current documentsui").lines()
            .map { it.removePrefix("package:").trim() }.first { it.endsWith(".documentsui") && ".overlay." !in it }
        context.startActivity(Intent(folder).setPackage(systemApp).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val shown = device.wait(Until.hasObject(By.pkg(systemApp).text("top.txt")), TIMEOUT)
        assertTrue("Folder is not shown, ${device.currentPackageName} is in front", shown)
        device.pressBack()
    }

    /** Runs only on the emulator, because the picker shows the files of whoever owns the phone. */
    @Test
    fun picksTheArchiveAndTheFolderInTheSystemPicker() {
        assumeTrue(Build.HARDWARE == "ranchu")
        val downloads = checkNotNull(output.parentFile)
        val archive = File(downloads, "morsa-picker.7z")
        val folder = File(downloads, "morsa-picked").apply { mkdirs() }
        try {
            archive.outputStream().use { instrumentation.context.assets.open("mixed.7z").copyTo(it) }
            context.startActivity(
                checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
            find("Choose archive").click()
            openDownloads()
            tap(By.text(archive.name))
            find("Change").click()
            openDownloads()
            tap(By.text(folder.name))
            tap(By.text(Pattern.compile("use this folder", Pattern.CASE_INSENSITIVE)))
            tap(By.text(Pattern.compile("allow", Pattern.CASE_INSENSITIVE)))
            find("Download/morsa-picked")
            repeat(2) {
                find("Extract").click()
                find("Extracted")
                findContaining("Download/morsa-picked/morsa-picker")
                if (it == 0) extractor.chooseFolder(pickedTree())
            }
            val results = folder.listFiles().orEmpty()
            assertEquals(2, results.size)
            results.forEach { assertTrip(File(it, "trip")) }
            assertEquals(emptySet<String>(), created())
        } finally {
            archive.delete()
            folder.deleteRecursively()
        }
    }

    private fun pickedTree() =
        DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:Download/morsa-picked")

    private fun tap(selector: BySelector) =
        checkNotNull(device.wait(Until.findObject(selector), TIMEOUT)) { "No $selector" }.click()

    private fun openDownloads() {
        tap(By.desc("Show roots"))
        tap(By.res("android:id/title").text("Downloads"))
    }

    @Test
    fun acceptsSharedStreamsThatAreNotSeekable() {
        context.startActivity(
            Intent(Intent.ACTION_SEND).setType("application/octet-stream")
                .putExtra(Intent.EXTRA_STREAM, uri("mixed.7z", "pipe"))
                .setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        find("Extract").click()
        find("Extracted")
        assertTrip(File(output, "${created().single()}/trip"))
        find("Done").click()
        find("Choose archive")
        waitUntil { File(context.cacheDir, "incoming").list().orEmpty().isEmpty() }
    }

    @Test
    fun keepsASingleTopFolderAndNeverOverwrites() {
        repeat(2) {
            view("trip.tar.zst")
            find("Extract").click()
            find("Extracted")
            find("Done").click()
            find("Choose archive")
        }
        val names = created()
        assertEquals(2, names.size)
        assertTrue("$names", names.any { it.startsWith("trip (") })
        names.forEach { assertTrip(File(output, it)) }
    }

    @Test
    fun extractsASingleFileDirectly() {
        view("numbers.txt.xz")
        findContaining("1 file")
        find("Extract").click()
        find("Extracted")
        val file = File(output, created().single())
        assertTrue(file.isFile && file.name.startsWith("numbers"))
        assertEquals(20_000, file.readLines().size)
    }

    @Test
    fun asksForThePasswordOfEncryptedHeadersAndRetries() {
        view("secret-headers.7z")
        find("Password needed")
        typePassword("wrong")
        findContaining("Wrong password")
        typePassword("segredo-ç")
        find("Extract").click()
        find("Extracted")
        assertTrip(File(output, "${created().single()}/trip"))
    }

    @Test
    fun asksForThePasswordOfEncryptedContentAndLeavesNothingBehindWhenWrong() {
        view("secret.zip")
        findContaining("encrypted")
        find("Extract").click()
        find("Password needed")
        typePassword("wrong")
        findContaining("Wrong password")
        assertEquals(emptySet<String>(), created())
        typePassword("secret")
        find("Extracted")
        assertTrip(File(output, "${created().single()}/trip"))
    }

    @Test
    fun warnsAboutHugeContentKeepsWorkingInTheBackgroundAndCancelsCleanly() {
        val notifications = context.getSystemService(NotificationManager::class.java)
        view("huge.7z")
        findContaining("expands to")
        find("Extract").click()
        find("Extracting…")
        waitUntil { created().isNotEmpty() && notifications.activeNotifications.any { it.isOngoing } }
        device.pressHome()
        Thread.sleep(500)
        assertTrue("Stopped in the background", extractor.isBusy)
        view("mixed.7z")
        find("Cancel").click()
        find("Extract")
        find("huge.7z")
        assertEquals(emptySet<String>(), created())
        waitUntil { notifications.activeNotifications.none { it.isOngoing } }
    }

    @Test
    fun reportsUnsafeEntries() {
        view("evil.zip")
        find("Extract").click()
        find("Extracted")
        findContaining("4 items were not extracted")
        val top = File(output, created().single())
        assertEquals(listOf("ok.txt"), top.walk().filter { it.isFile }.map { it.name }.toList())
        assertFalse(File(output.parentFile, "escape.txt").exists())
    }

    @Test
    fun explainsWhatIsNotAnArchive() {
        view("not-an-archive.bin")
        findContaining("not an archive")
        find("Close").click()
        find("Choose archive")
    }

    private companion object {
        const val TIMEOUT = 15_000L
    }
}
