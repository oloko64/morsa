package io.github.oloko64.morsa

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.annotation.StringRes
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import java.io.File
import java.util.regex.Pattern

/** Opens archives as another app would and goes through the real screens. Only deletes files that it created. */
abstract class FlowTest {
    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val context = instrumentation.targetContext
    protected val device = UiDevice.getInstance(instrumentation)
    private val app = context.applicationContext as MorsaApplication
    internal val extractor = app.extractor
    internal val compressor = app.compressor
    internal val settings = app.settings
    protected val output = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Morsa")
    private val outputExisted = output.exists()
    private val before = output.list().orEmpty().toSet()

    protected val isEmulator = Build.HARDWARE == "ranchu"

    protected fun created() = output.list().orEmpty().toSet() - before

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
        val home = By.pkg(context.packageName).text(context.getString(R.string.home_extract))
        repeat(2) {
            if (!device.hasObject(home)) {
                device.executeShellCommand("am start -W --user current -n ${context.packageName}/.MainActivity")
                device.wait(Until.hasObject(home), 5_000)
            }
        }
        find(R.string.home_extract)
    }

    @After
    fun cleanUp() {
        app.jobs.forEach { it.cancel() }
        waitUntil { app.jobs.none { it.isBusy } }
        extractor.close()
        compressor.close()
        created().forEach { File(output, it).deleteRecursively() }
        if (!outputExisted) output.delete()
    }

    protected fun waitUntil(timeout: Long = TIMEOUT, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (!condition()) {
            assertTrue("Timed out", System.currentTimeMillis() < end)
            Thread.sleep(50)
        }
    }

    protected fun find(@StringRes text: Int) = find(context.getString(text))

    protected fun findContaining(@StringRes text: Int) = findContaining(context.getString(text))

    protected fun findFiles(count: Int) =
        findContaining(context.resources.getQuantityString(R.plurals.file_count, count, count))

    protected fun find(text: String): UiObject2 =
        checkNotNull(device.wait(Until.findObject(By.pkg(context.packageName).text(text)), TIMEOUT)) { "No \"$text\"" }

    protected fun findContaining(text: String): UiObject2 = checkNotNull(
        device.wait(Until.findObject(By.pkg(context.packageName).textContains(text)), TIMEOUT),
    ) { "No \"$text\"" }

    protected fun scrollTo(@StringRes text: Int) = scrollTo(context.getString(text))

    protected fun scrollTo(text: String): UiObject2 {
        val target = By.pkg(context.packageName).text(text)
        val end = System.currentTimeMillis() + 3 * TIMEOUT
        var direction = Direction.DOWN
        while (System.currentTimeMillis() < end) {
            device.waitForIdle()
            device.findObject(target)?.let { return it }
            val list = device.findObject(By.pkg(context.packageName).scrollable(true)) ?: continue
            // A swipe that starts at the bottom edge would leave the app.
            list.setGestureMargins(device.displayWidth / 6, device.displayHeight / 6, device.displayWidth / 6, device.displayHeight / 6)
            // What scroll() returns is not reliable with Compose, so the end is where nothing moves any more.
            val before = labels()
            list.scroll(direction, 0.5f)
            device.waitForIdle()
            if (labels() == before) direction = if (direction == Direction.DOWN) Direction.UP else Direction.DOWN
        }
        error("No \"$text\"")
    }

    private fun labels() = try {
        device.findObjects(By.pkg(context.packageName).text(Pattern.compile(".+"))).map { it.text to it.visibleBounds }
    } catch (_: StaleObjectException) {
        null
    }

    protected fun uri(name: String, kind: String = "file") = Uri.parse("content://test.morsa.files/$kind/$name")

    protected fun view(name: String) = context.startActivity(
        Intent(Intent.ACTION_VIEW).setDataAndType(uri(name), "application/octet-stream")
            .setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    protected fun typePassword(password: String) {
        val field = By.pkg(context.packageName).clazz("android.widget.EditText")
        checkNotNull(device.wait(Until.findObject(field), TIMEOUT)).text = password
        find(R.string.password_continue).click()
    }

    protected fun tap(vararg selectors: BySelector) {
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
    protected fun tapInDownloads(name: String) {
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

    protected fun useThisFolder() {
        tap(By.text(Pattern.compile("use this folder", Pattern.CASE_INSENSITIVE)))
        tap(By.text(Pattern.compile("allow", Pattern.CASE_INSENSITIVE)))
    }

    protected fun assertTrip(folder: File) = assertTrip { File(folder, it).readText() }

    protected fun assertTrip(read: (String) -> String) {
        assertEquals("olá\n", read("fotos ação/nota 🦭.txt"))
        assertEquals((1..20_000).joinToString("") { "$it\n" }, read("numbers.txt"))
    }

    protected companion object {
        const val TIMEOUT = 15_000L
    }
}
