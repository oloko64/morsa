package io.github.oloko64.morsa

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import io.github.oloko64.morsa.compress.ArchiveFormat
import io.github.oloko64.morsa.compress.CompressState
import io.github.oloko64.morsa.compress.level
import io.github.oloko64.morsa.compress.withLevel
import io.github.oloko64.morsa.engine.ArchiveException
import io.github.oloko64.morsa.engine.ArchiveReader
import io.github.oloko64.morsa.engine.Archives
import io.github.oloko64.morsa.settings.Picker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.regex.Pattern
import kotlin.random.Random

/** Creates archives from files that another app shares. */
class CompressFlowTest : FlowTest() {
    private fun saved() = runBlocking { settings.settings.first() }

    private val savedBefore = saved()

    @Before
    fun startFromInitialSettings() = runBlocking {
        settings.resetOptions()
        settings.setFormat(ArchiveFormat.SEVEN_ZIP)
        settings.setPicker(Picker.SYSTEM)
        settings.setVerify(true)
    }

    @After
    fun restoreSettings() = runBlocking {
        settings.resetOptions()
        savedBefore.options.forEach { (format, options) -> settings.saveOptions(format, options) }
        settings.setFormat(savedBefore.format)
        settings.setPicker(savedBefore.picker)
        settings.setVerify(savedBefore.verify)
    }

    private fun share(vararg uris: Uri) = context.startActivity(
        Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).setType("application/octet-stream")
            .setClassName(context.packageName, "io.github.oloko64.morsa.CompressActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .apply {
                if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0])
                else putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(*uris))
            },
    )

    private fun scrollTo(text: Int): UiObject2 {
        val target = By.pkg(context.packageName).text(context.getString(text))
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
        error("No \"${context.getString(text)}\"")
    }

    private fun labels() = try {
        device.findObjects(By.pkg(context.packageName).text(Pattern.compile(".+"))).map { it.text to it.visibleBounds }
    } catch (_: StaleObjectException) {
        null
    }

    private fun compress() {
        scrollTo(R.string.compress).click()
    }

    private fun <T> read(file: File, password: String? = null, block: (ArchiveReader) -> T): T =
        Archives.open(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY), file.name, password).use(block)

    private fun asset(name: String) = instrumentation.context.assets.open(name).use { it.readBytes() }

    private fun password(index: Int, text: String) {
        scrollTo(if (index == 0) R.string.password_optional else R.string.password_repeat)
        val field = By.pkg(context.packageName).clazz("android.widget.EditText")
            .hasDescendant(By.text(context.getString(if (index == 0) R.string.password_optional else R.string.password_repeat)))
        checkNotNull(device.wait(Until.findObject(field), TIMEOUT)).text = text
    }

    @Test
    fun compressesSharedFilesAndChecksTheResult() {
        share(uri("mixed.7z"), uri("trip.tar.zst", "pipe"))
        find(R.string.compress_title)
        findFiles(2)
        compress()
        find(R.string.compressed_title)
        find(R.string.verified)
        val file = File(output, created().single())
        assertTrue(file.name, file.name.endsWith(".7z"))
        read(file) { reader ->
            assertEquals(
                mapOf("mixed.7z" to asset("mixed.7z").size.toLong(), "trip.tar.zst" to asset("trip.tar.zst").size.toLong()),
                reader.entries.associate { it.path to it.size },
            )
        }
        find(R.string.done).click()
        find(R.string.home_extract)
        assertEquals(emptyList<String>(), File(context.cacheDir, "outgoing").list().orEmpty().toList())
    }

    @Test
    fun protectsNamesWithThePasswordAndNeverStoresIt() {
        val secret = "Sénha-Única-93"
        share(uri("secret.zip"))
        find(R.string.compress_title)
        password(0, secret)
        password(1, "different")
        scrollTo(R.string.password_mismatch)
        assertFalse(scrollTo(R.string.compress).parent.isEnabled && scrollTo(R.string.compress).isEnabled)
        password(1, secret)
        scrollTo(R.string.advanced_show).click()
        scrollTo(R.string.save_as_default).click()
        scrollTo(R.string.saved_as_default)
        compress()
        find(R.string.compressed_title)
        val file = File(output, created().single())
        assertThrows(ArchiveException.PasswordRequired::class.java) { read(file) { } }
        read(file, secret) { assertEquals(listOf("secret.zip"), it.entries.map { entry -> entry.path }) }
        val stored = File(context.dataDir.path).walk().filter { it.isFile && it.length() < 1 shl 20 }
            .filter { String(it.readBytes(), Charsets.ISO_8859_1).contains(String(secret.encodeToByteArray(), Charsets.ISO_8859_1)) }
        assertEquals(emptyList<File>(), stored.toList())
    }

    @Test
    fun remembersTheDefaultsOfEachFormatUntilTheyAreReset() {
        share(uri("mixed.7z"))
        find(R.string.compress_title)
        compressor.edit { it.copy(options = it.options + (it.format to it.currentOptions.withLevel(9))) }
        scrollTo(R.string.advanced_show).click()
        scrollTo(R.string.save_as_default).click()
        waitUntil { saved().options.keys == setOf(ArchiveFormat.SEVEN_ZIP) }
        scrollTo(R.string.cancel).click()

        share(uri("mixed.7z"))
        find(R.string.compress_title)
        val draft = (compressor.state.value as CompressState.Editing).draft
        assertEquals(9, draft.currentOptions.level)
        assertEquals(5, draft.copy(format = ArchiveFormat.ZIP).currentOptions.level)
        scrollTo(R.string.cancel).click()

        find(R.string.settings).click()
        scrollTo(R.string.reset).click()
        scrollTo(R.string.setting_defaults_none)
        assertTrue(saved().options.isEmpty())
        device.pressBack()
        find(R.string.home_extract)
    }

    @Test
    fun neverOverwritesAnArchive() {
        repeat(2) {
            share(uri("mixed.7z"))
            find(R.string.compress_title)
            compress()
            find(R.string.compressed_title)
            find(R.string.done).click()
            find(R.string.home_extract)
        }
        assertEquals(2, created().size)
        assertTrue("${created()}", created().any { it.endsWith("(1).7z") })
    }

    @Test
    fun deletesAnArchiveThatDoesNotMatchTheOriginals() {
        share(uri("report.bin", "changing"))
        find(R.string.compress_title)
        compress()
        find(R.string.compress_verification_failed)
        assertEquals(emptySet<String>(), created())
        find(R.string.back_to_options).click()
        find(R.string.compress_title)
    }

    @Test
    fun explainsWhichFileCouldNotBeRead() {
        share(uri("mixed.7z", "flaky"))
        find(R.string.compress_title)
        compress()
        find(R.string.compress_cannot_read)
        find("mixed.7z")
        assertEquals(emptySet<String>(), created())
    }

    @Test
    fun cancelsCleanlyAndReturnsToTheOptions() {
        share(uri("big.bin", "zeros"))
        find(R.string.compress_title)
        compress()
        find(R.string.compressing)
        waitUntil { created().isNotEmpty() }
        find(R.string.cancel).click()
        find(R.string.compress_title)
        assertEquals(emptySet<String>(), created())
    }

    /** Runs only on the emulator, because the picker shows the files of whoever owns the phone. */
    @Test
    fun compressesAFolderFromThePickerAfterTheScreenIsGone() {
        assumeTrue(isEmulator && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        val folder = File(output.parentFile, "morsa-source").apply { mkdirs() }
        try {
            val content = Random(7).nextBytes(400_000)
            repeat(150) { File(folder, "sub ${it % 3}/file $it.bin").apply { parentFile!!.mkdirs() }.writeBytes(content) }
            File(folder, "empty").mkdirs()
            find(R.string.home_compress_folder).click()
            tapInDownloads(folder.name)
            useThisFolder()
            find(R.string.compress_title)
            findFiles(150)
            compressor.edit { it.copy(format = ArchiveFormat.TAR_XZ) }
            compress()
            waitUntil { compressor.isBusy }
            context.getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
            Thread.sleep(500)
            assertTrue("Finished too early to prove anything", compressor.isBusy)
            waitUntil(60_000) { !compressor.isBusy }
            val finished = compressor.state.value
            assertTrue("$finished", finished is CompressState.Finished && finished.isVerified)
            read(File(output, "morsa-source.tar.xz")) { reader ->
                assertEquals(150, reader.entries.count { !it.isDirectory })
                assertTrue(reader.entries.any { it.path.trimEnd('/') == "morsa-source/empty" && it.isDirectory })
            }
        } finally {
            folder.deleteRecursively()
        }
    }

    /** Runs only on the emulator, for the same reason. */
    @Test
    fun savesToTheFolderChosenInTheSettings() {
        assumeTrue(isEmulator && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        val folder = File(output.parentFile, "morsa-tree").apply { mkdirs() }
        val tree = DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:Download/morsa-tree")
        try {
            File(folder, "notes").mkdirs()
            File(folder, "notes/a.txt").writeText("a")
            find(R.string.settings).click()
            scrollTo(R.string.change_folder).click()
            tapInDownloads(folder.name)
            useThisFolder()
            find("Download/morsa-tree")
            waitUntil { saved().folder == tree }
            scrollTo(R.string.done).click()
            repeat(2) {
                find(R.string.home_extract)
                compressor.add(emptyList(), tree)
                find(R.string.compress_title)
                compress()
                find(R.string.compressed_title)
                findContaining("Download/morsa-tree/morsa-tree")
                find(R.string.done).click()
            }
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, "primary:Download/morsa-tree")
            val names = context.contentResolver.query(children, arrayOf("_display_name", "document_id"), null, null, null)!!.use {
                buildMap { while (it.moveToNext()) put(it.getString(0), it.getString(1)) }
            }
            assertEquals(setOf("notes", "morsa-tree.7z", "morsa-tree (1).7z"), names.keys)
            val archive = DocumentsContract.buildDocumentUriUsingTree(tree, names.getValue("morsa-tree.7z"))
            Archives.open(context.contentResolver.openFileDescriptor(archive, "r")!!, "morsa-tree.7z").use { reader ->
                assertEquals(setOf("morsa-tree", "morsa-tree/notes", "morsa-tree/notes/a.txt"), reader.entries.map { it.path }.toSet())
            }
            (names - "notes").values.forEach {
                DocumentsContract.deleteDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, it))
            }
        } finally {
            runBlocking { settings.setFolder(null) }
            folder.deleteRecursively()
        }
    }
}
