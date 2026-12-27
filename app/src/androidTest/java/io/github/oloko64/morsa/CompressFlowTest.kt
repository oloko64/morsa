package io.github.oloko64.morsa

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.text.format.Formatter
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import io.github.oloko64.morsa.compress.ArchiveFormat
import io.github.oloko64.morsa.compress.Characters
import io.github.oloko64.morsa.compress.CompressState
import io.github.oloko64.morsa.compress.Draft
import io.github.oloko64.morsa.compress.PasswordGenerator
import io.github.oloko64.morsa.compress.Preset
import io.github.oloko64.morsa.compress.Profile
import io.github.oloko64.morsa.compress.level
import io.github.oloko64.morsa.compress.withLevel
import io.github.oloko64.morsa.engine.ArchiveException
import io.github.oloko64.morsa.engine.ArchiveReader
import io.github.oloko64.morsa.engine.Archives
import io.github.oloko64.morsa.engine.MIB
import io.github.oloko64.morsa.engine.SevenZipOptions
import io.github.oloko64.morsa.engine.ZipEncryption
import io.github.oloko64.morsa.engine.ZipOptions
import io.github.oloko64.morsa.settings.Picker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** Creates archives from files that another app shares. */
class CompressFlowTest : FlowTest() {
    private fun saved() = runBlocking { settings.settings.first() }

    private val savedBefore = saved()

    @Before
    fun startFromInitialSettings() = runBlocking {
        Profile.entries.forEach { settings.forget(it) }
        settings.setPicker(Picker.SYSTEM)
        settings.setVerify(true)
    }

    @After
    fun restoreSettings() = runBlocking {
        savedBefore.lastUsed.forEach { (profile, preset) ->
            settings.forget(profile)
            // The last one remembered also becomes the format to start with.
            preset.options.entries.sortedBy { it.key == preset.format }.forEach { settings.remember(profile, it.key, it.value) }
        }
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
        compress()
        find(R.string.compressed_title)
        val file = File(output, created().single())
        assertThrows(ArchiveException.PasswordRequired::class.java) { read(file) { } }
        read(file, secret) { assertEquals(listOf("secret.zip"), it.entries.map { entry -> entry.path }) }
        assertNotStored(secret)
    }

    private fun assertNotStored(secret: String) {
        val stored = File(context.dataDir.path).walk().filter { it.isFile && it.length() < 1 shl 20 }
            .filter { String(it.readBytes(), Charsets.ISO_8859_1).contains(String(secret.encodeToByteArray(), Charsets.ISO_8859_1)) }
        assertEquals(emptyList<File>(), stored.toList())
    }

    private fun clipboard(): ClipData? {
        var clip: ClipData? = null
        instrumentation.runOnMainSync { clip = context.getSystemService(ClipboardManager::class.java).primaryClip }
        return clip
    }

    /** Android 13 and later cover a corner of the screen for some seconds after something was copied. */
    private fun waitForClipboardPreview() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val preview = By.res("com.android.systemui", "clipboard_ui")
        // It only appears a moment after the copy. Without this, the wait could end before that.
        device.wait(Until.hasObject(preview), 3_000)
        assertTrue(device.wait(Until.gone(preview), TIMEOUT))
    }

    private fun copied() = clipboard()?.getItemAt(0)?.text?.toString()

    /** Waits for a generated password that is not [previous], and checks that the screen shows the one that is used. */
    private fun generated(previous: String? = null): String {
        waitUntil { draft.generatedFrom != null && draft.password != previous }
        return draft.password.also { scrollTo(it) }
    }

    @Test
    fun copiesAGeneratedPasswordThatOpensTheArchive() {
        shareOne()
        find(R.string.compress_title)
        scrollTo(R.string.password_generate).click()
        val first = generated()
        assertEquals(PasswordGenerator.LENGTH, first.length)
        assertTrue((draft.currentOptions as SevenZipOptions).encryptHeaders)

        scrollTo(R.string.password_copy).click()
        find(R.string.password_copied)
        assertEquals(first, copied())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            assertTrue(clipboard()!!.description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        }

        waitForClipboardPreview()
        scrollTo(R.string.password_new).click()
        val second = generated(first)
        assertEquals("Only a tap copies", first, copied())
        scrollTo(R.string.characters_symbols).click()
        val third = generated(second)
        assertEquals(Characters.entries.toSet(), draft.generatedFrom)

        compress()
        find(R.string.compressed_title)
        assertEquals(third, copied())
        scrollTo(third)
        scrollTo(R.string.password_copy_again)
        val file = File(output, created().single())
        assertThrows(ArchiveException.PasswordRequired::class.java) { read(file) { } }
        read(file, copied()) { assertEquals(listOf("mixed.7z"), it.entries.map { entry -> entry.path }) }
        assertNotStored(third)
        waitForClipboardPreview()
        scrollTo(R.string.done).click()
        find(R.string.home_extract)

        shareOne()
        find(R.string.compress_title)
        assertEquals("", draft.password)
        scrollTo(R.string.password_generate).click()
        generated()
        assertEquals(PasswordGenerator.initial, draft.generatedFrom)
    }

    @Test
    fun alwaysKeepsOneKindOfCharacterAndCanGoBackToTyping() {
        shareOne()
        find(R.string.compress_title)
        scrollTo(R.string.password_generate).click()
        val first = generated()
        scrollTo(R.string.characters_letters).click()
        val numbers = generated(first)
        assertTrue(numbers, numbers.all(Char::isDigit))
        scrollTo(R.string.password_weaker)
        scrollTo(R.string.characters_numbers).click()
        device.waitForIdle()
        assertEquals(setOf(Characters.NUMBERS), draft.generatedFrom)
        assertEquals(numbers, draft.password)

        scrollTo(R.string.password_remove).click()
        scrollTo(R.string.password_generate)
        assertEquals("", draft.password)
        password(0, "typed")
        password(1, "typed")
        waitUntil { draft.repeatedPassword == "typed" }
        val before = copied()
        compress()
        find(R.string.compressed_title)
        assertEquals("A typed password is not copied", before, copied())
        assertNull((compressor.state.value as CompressState.Finished).generatedPassword)
        read(File(output, created().single()), "typed") { assertEquals(1, it.entries.size) }
    }

    @Test
    fun keepsAGeneratedPasswordWhenTheJobIsCancelled() {
        share(uri("big.bin", "zeros"))
        find(R.string.compress_title)
        scrollTo(R.string.password_generate).click()
        val password = generated()
        compress()
        find(R.string.compressing)
        assertEquals(password, copied())
        find(R.string.cancel).click()
        find(R.string.compress_title)
        assertEquals(password, generated())
        assertTrue(draft.isPasswordCopied)
    }

    private val draft get() = (compressor.state.value as CompressState.Editing).draft

    private fun choose(format: ArchiveFormat, level: Int) =
        compressor.edit { it.copy(format = format, options = it.options + (format to format.initial.withLevel(level))) }

    private fun assertChosen(format: ArchiveFormat, level: Int) {
        find(R.string.compress_title)
        assertEquals(format to level, draft.format to draft.currentOptions.level)
    }

    private fun finish() {
        compress()
        find(R.string.compressed_title)
        find(R.string.done).click()
        find(R.string.home_extract)
    }

    private fun shareOne() = share(uri("mixed.7z"))

    private fun shareTwo() = share(uri("mixed.7z"), uri("secret.zip"))

    private val running get() = compressor.state.value as? CompressState.Running

    /** Cancels, because the file is 3 GiB. */
    private fun watch(change: (Draft) -> Draft, check: (CompressState.Running) -> Unit) {
        share(uri("big.bin", "zeros"))
        find(R.string.compress_title)
        compressor.edit(change)
        compress()
        waitUntil { running?.let { it.pieces.done > 1 } == true }
        check(running!!)
        scrollTo(R.string.cancel).click()
        find(R.string.compress_title)
        assertEquals(emptySet<String>(), created())
        scrollTo(R.string.cancel).click()
        find(R.string.home_extract)
    }

    @Test
    fun showsTheSizeOfTheArchiveOnlyWhereItIsKnown() {
        val sizeLabel = context.getString(R.string.in_the_archive)
        val known = listOf<(Draft) -> Draft>(
            { it.copy(format = ArchiveFormat.SEVEN_ZIP) },
            { it.copy(format = ArchiveFormat.SEVEN_ZIP, password = "secret", repeatedPassword = "secret") },
        )
        for (change in known) {
            watch(change) {
                scrollTo(sizeLabel)
                scrollTo(R.string.map_help)
                assertTrue("${it.pieces.packedBytes}", it.pieces.packedBytes!! in 1..it.originalBytes / 100)
                assertTrue("Zeros take almost no space", it.pieces.keptOf(0) < 0.01f)
            }
        }
        watch({ it.copy(format = ArchiveFormat.ZST) }) {
            scrollTo(context.getString(R.string.read_of, Formatter.formatShortFileSize(context, it.originalBytes)))
            assertFalse(device.hasObject(By.pkg(context.packageName).text(sizeLabel)))
            assertNull(it.pieces.packedBytes)
            assertEquals(1f, it.pieces.keptOf(0), 0f)
        }
    }

    @Test
    fun startsWithWhatWasUsedLastForOneFileAndForSeveral() {
        shareOne()
        assertChosen(ArchiveFormat.SEVEN_ZIP, 5)
        choose(ArchiveFormat.ZST, 9)
        finish()

        shareTwo()
        assertChosen(ArchiveFormat.SEVEN_ZIP, 5)
        choose(ArchiveFormat.TAR_ZST, 12)
        finish()

        shareOne()
        assertChosen(ArchiveFormat.ZST, 9)
        scrollTo(context.getString(R.string.format_single, "zst"))
        scrollTo(R.string.cancel).click()
        find(R.string.home_extract)

        shareTwo()
        assertChosen(ArchiveFormat.TAR_ZST, 12)
        scrollTo(R.string.cancel).click()

        find(R.string.settings).click()
        scrollTo(context.getString(R.string.last_used_level, "zst", 9))
        scrollTo(context.getString(R.string.last_used_level, "tar.zst", 12))
        scrollTo(R.string.profile_single_file)
        device.findObjects(By.pkg(context.packageName).text(context.getString(R.string.reset))).minBy { it.visibleBounds.top }.click()
        waitUntil { saved().lastUsed[Profile.SINGLE_FILE] == Preset() }
        assertEquals(ArchiveFormat.TAR_ZST, saved().lastUsed.getValue(Profile.GROUP).format)
        device.pressBack()
        find(R.string.home_extract)
    }

    @Test
    fun switchesTheProfileWhenFilesAreAddedAndKeepsChanges() {
        runBlocking {
            settings.remember(Profile.SINGLE_FILE, ArchiveFormat.ZST, ArchiveFormat.ZST.initial.withLevel(9))
            settings.remember(Profile.GROUP, ArchiveFormat.ZIP, ArchiveFormat.ZIP.initial.withLevel(3))
        }
        shareOne()
        assertChosen(ArchiveFormat.ZST, 9)
        compressor.add(listOf(uri("secret.zip")))
        waitUntil { (compressor.state.value as? CompressState.Editing)?.draft?.files == 2 }
        assertChosen(ArchiveFormat.ZIP, 3)
        compressor.remove(draft.sources.last())
        assertChosen(ArchiveFormat.ZST, 9)

        choose(ArchiveFormat.ZST, 7)
        compressor.add(listOf(uri("secret.zip")))
        waitUntil { (compressor.state.value as? CompressState.Editing)?.draft?.files == 2 }
        assertChosen(ArchiveFormat.TAR_ZST, 7)
    }

    @Test
    fun remembersOnlyFinishedArchivesAndNothingUnsafe() {
        share(uri("report.bin", "changing"))
        find(R.string.compress_title)
        choose(ArchiveFormat.ZST, 9)
        compress()
        find(R.string.compress_verification_failed)
        find(R.string.back_to_options).click()
        find(R.string.compress_title)
        scrollTo(R.string.cancel).click()
        find(R.string.home_extract)
        assertEquals(Preset(), saved().lastUsed[Profile.SINGLE_FILE])

        shareOne()
        find(R.string.compress_title)
        val zipCrypto = ZipOptions(level = 9, encryption = ZipEncryption.ZIP_CRYPTO)
        compressor.edit {
            it.copy(
                format = ArchiveFormat.ZIP, options = it.options + (ArchiveFormat.ZIP to zipCrypto), customName = "once",
                splitBytes = 100 * MIB, verify = false, password = "secret", repeatedPassword = "secret",
            )
        }
        finish()
        shareOne()
        assertChosen(ArchiveFormat.ZIP, 9)
        assertEquals(zipCrypto.copy(encryption = ZipEncryption.AES_256), draft.currentOptions)
        assertEquals(listOf(null, null, true, "", ""), draft.run { listOf(customName, splitBytes, verify, password, repeatedPassword) })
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
