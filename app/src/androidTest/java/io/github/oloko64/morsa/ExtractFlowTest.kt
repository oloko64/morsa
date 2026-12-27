package io.github.oloko64.morsa

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.DocumentsContract
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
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

    private val isEmulator = Build.HARDWARE == "ranchu"

    private fun created() = output.list().orEmpty().toSet() - before

    @Before
    fun prepare() {
        device.wakeUp()
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName, Manifest.permission.WRITE_EXTERNAL_STORAGE,
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        // Android blocks starting screens from the background, which another app left in front would cause.
        // The system sometimes drops the request right after another app was opened, so it is repeated once.
        val home = By.pkg(context.packageName).text("Choose archive")
        repeat(2) {
            if (!device.hasObject(home)) {
                device.executeShellCommand("am start -W --user current -n ${context.packageName}/.MainActivity")
                device.wait(Until.hasObject(home), 5_000)
            }
        }
        find("Choose archive")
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

    private fun assertTrip(folder: File) = assertTrip { File(folder, it).readText() }

    private fun assertTrip(read: (String) -> String) {
        assertEquals("olá\n", read("fotos ação/nota 🦭.txt"))
        assertEquals((1..20_000).joinToString("") { "$it\n" }, read("numbers.txt"))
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
        val systemApp = device.executeShellCommand("pm list packages --user ${Process.myUid() / 100_000} documentsui").lines()
            .map { it.removePrefix("package:").trim() }.first { it.endsWith(".documentsui") && ".overlay." !in it }
        view("mixed.7z")
        find("Extract").click()
        find("Open folder").click()
        waitUntil { device.currentPackageName != context.packageName }
        if (device.currentPackageName != systemApp) {
            // Android asks which app to use when there are several, so the system one is opened by name here.
            device.waitForIdle()
            device.pressBack()
            find("Open folder")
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
            find("Choose archive").click()
            tapInDownloads(archive.name)
            find("Change").click()
            tapInDownloads(folder.name)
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

    private fun tap(vararg selectors: BySelector) {
        val end = System.currentTimeMillis() + TIMEOUT
        while (!tapFirst(*selectors)) {
            assertTrue("None of ${selectors.toList()} in ${visibleLabels()}", System.currentTimeMillis() < end)
            Thread.sleep(50)
        }
    }

    private fun tapFirst(vararg selectors: BySelector): Boolean = try {
        val found = selectors.firstNotNullOfOrNull { device.findObject(it) }
        found?.click()
        device.waitForIdle()
        found != null
    } catch (_: StaleObjectException) {
        // The list was redrawn between finding and tapping.
        false
    }

    private fun visibleLabels() = try {
        device.findObjects(By.pkg(Pattern.compile(".*documentsui"))).mapNotNull { it.text ?: it.contentDescription }
    } catch (_: StaleObjectException) {
        emptyList()
    }

    /**
     * The picker may open anywhere, with its side menu open or closed. It is reached through the phone storage, because
     * the folder picker does not list Downloads in that menu.
     */
    private fun tapInDownloads(name: String) {
        val target = By.text(name)
        val storage = By.res("android:id/title").text(Build.MODEL)
        val downloads = By.res("android:id/title").text(Environment.DIRECTORY_DOWNLOADS)
        val end = System.currentTimeMillis() + 2 * TIMEOUT
        while (device.hasObject(storage) || !device.hasObject(target)) {
            assertTrue("\"$name\" is not in ${visibleLabels()}", System.currentTimeMillis() < end)
            if (!tapFirst(storage, downloads, By.desc("Show roots"))) Thread.sleep(50)
        }
        tap(target)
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
        assumeTrue("Needs 4 GB of free space", output.parentFile!!.usableSpace > 4L shl 30)
        view("huge.7z")
        findContaining("expands to")
        find("Extract").click()
        find("Extracting…")
        waitUntil { created().isNotEmpty() && notifications.activeNotifications.any { it.isOngoing } }
        device.pressHome()
        Thread.sleep(500)
        assertTrue("Stopped in the background", extractor.isBusy)
        // Android 10 delays screens that apps open within 5 seconds of pressing Home, but not those opened by the shell.
        device.executeShellCommand(
            "am start --user ${Process.myUid() / 100_000} -n ${context.packageName}/.MainActivity " +
                "-a ${Intent.ACTION_VIEW} -t application/octet-stream -d ${uri("mixed.7z")}",
        )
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
        find("Partly extracted")
        findContaining("4 items were not extracted")
        val top = File(output, created().single())
        assertEquals(listOf("ok.txt"), top.walk().filter { it.isFile }.map { it.name }.toList())
        assertFalse(File(output.parentFile, "escape.txt").exists())
    }

    @Test
    fun warnsThatFilesMayBeMissingFromACutOffArchive() {
        view("truncated.zip")
        find("Extract").click()
        find("Partly extracted")
        findContaining("Some files may be missing")
        assertEquals(setOf("part0.txt", "part1.txt"), File(output, created().single()).list().orEmpty().toSet())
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
