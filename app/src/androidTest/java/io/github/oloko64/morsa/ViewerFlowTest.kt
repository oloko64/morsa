package io.github.oloko64.morsa

import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Looks inside archives and extracts only some of their content. */
class ViewerFlowTest : FlowTest() {
    private fun findSelected(files: Int) =
        findContaining(context.resources.getQuantityString(R.plurals.viewer_files_selected, files, files))

    private fun browse(name: String) {
        view(name)
        find(R.string.viewer_open).click()
        find(R.string.viewer_nothing_selected)
    }

    private fun tapDescription(description: String) {
        val control = By.pkg(context.packageName).desc(description)
        checkNotNull(device.wait(Until.findObject(control), TIMEOUT)) { "No \"$description\"" }.click()
    }

    private fun assertGone(text: String) =
        assertTrue("\"$text\" is shown", device.wait(Until.gone(By.pkg(context.packageName).text(text)), TIMEOUT))

    private fun extractSelected() {
        find(R.string.viewer_extract).click()
        find(R.string.finished_title)
    }

    private fun createdFiles() = created().flatMap { name ->
        File(output, name).walk().filter { it.isFile }.map { it.relativeTo(output).path }
    }

    @Test
    fun extractsOnlyTheSelectedFile() {
        browse("mixed.7z")
        findContaining("Download/Morsa")
        find("trip").click()
        find("numbers.txt").click()
        findSelected(1)
        extractSelected()
        val folder = created().single()
        assertTrue(folder, folder.startsWith("trip"))
        assertEquals(listOf("$folder/numbers.txt"), createdFiles())
        assertEquals(20_000, File(output, "$folder/numbers.txt").readLines().size)
        assertEquals(listOf("numbers.txt"), File(output, folder).list().orEmpty().toList())
    }

    @Test
    fun extractsASelectedFolderWithEverythingInside() {
        browse("mixed.7z")
        tapDescription(context.getString(R.string.viewer_select, "trip"))
        findSelected(2)
        extractSelected()
        val folder = File(output, created().single())
        assertTrue(folder.name, folder.name.startsWith("trip"))
        assertTrip(folder)
        assertEquals(2, createdFiles().size)
    }

    @Test
    fun selectsEverythingAndClears() {
        browse("mixed.7z")
        tapDescription(context.getString(R.string.viewer_select_all))
        findSelected(4)
        find("top.txt").click()
        findSelected(3)
        find(R.string.viewer_clear).click()
        find(R.string.viewer_nothing_selected)
        assertFalse(find(R.string.viewer_extract).isEnabledInParents())
    }

    private fun UiObject2.isEnabledInParents() =
        generateSequence(this) { it.parent }.takeWhile { it.applicationPackage == context.packageName }.all { it.isEnabled }

    @Test
    fun asksForThePasswordAndKeepsTheSelection() {
        browse("secret.zip")
        find("trip").click()
        find("numbers.txt").click()
        findSelected(1)
        find(R.string.viewer_extract).click()
        find(R.string.password_title)
        typePassword("wrong")
        find(R.string.password_wrong)
        assertEquals(emptySet<String>(), created())
        typePassword("secret")
        find(R.string.finished_title)
        val folder = created().single()
        assertEquals(listOf("$folder/numbers.txt"), createdFiles())
        assertEquals(20_000, File(output, "$folder/numbers.txt").readLines().size)
    }

    @Test
    fun asksForAPasswordOnlyWhenTheSelectionNeedsIt() {
        browse("half-secret.zip")
        find("docs").click()
        find("open.txt").click()
        extractSelected()
        assertEquals("open\n", File(output, createdFiles().single()).readText())
    }

    @Test
    fun goesUpWithBackAndKeepsTheSelection() {
        browse("mixed.7z")
        find("trip").click()
        find("fotos ação").click()
        find("nota 🦭.txt").click()
        findSelected(1)
        device.pressBack()
        find("numbers.txt")
        device.pressBack()
        find("top.txt")
        device.pressBack()
        find(R.string.viewer_extract_all)
        find(R.string.viewer_open).click()
        findSelected(1)
        device.pressBack()
        find(R.string.viewer_open)
        device.pressBack()
        find(R.string.home_extract)
        assertEquals(emptySet<String>(), created())
    }

    @Test
    fun keepsTheFolderAndTheSelectionWhenTheScreenTurns() {
        browse("mixed.7z")
        find("trip").click()
        find("numbers.txt").click()
        findSelected(1)
        val before = device.displayRotation
        try {
            if (device.isNaturalOrientation) device.setOrientationLeft() else device.setOrientationNatural()
            waitUntil { device.displayRotation != before }
            device.waitForIdle()
            findSelected(1)
            find("numbers.txt")
            assertGone("top.txt")
        } finally {
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
        extractSelected()
        assertEquals(1, createdFiles().size)
    }

    @Test
    fun showsUnsafeEntriesAsBlockedAndLeavesThemOut() {
        browse("evil.zip")
        find("../escape.txt").click()
        find("/absolute.txt")
        find(R.string.viewer_blocked_link)
        find(R.string.viewer_nothing_selected)
        tapDescription(context.getString(R.string.viewer_select_all))
        findSelected(1)
        extractSelected()
        assertEquals(listOf("ok.txt"), createdFiles().map { it.substringAfterLast('/') })
        assertFalse(File(output.parentFile, "escape.txt").exists())
    }

    @Test
    fun cancellingReturnsToTheArchiveWithNothingSelected() {
        assumeTrue("Needs 4 GB of free space", output.parentFile!!.usableSpace > 4L shl 30)
        browse("huge.7z")
        find("zeros.bin").click()
        find(R.string.viewer_extract).click()
        waitUntil { created().isNotEmpty() }
        find(R.string.cancel).click()
        find(R.string.extract)
        assertEquals(emptySet<String>(), created())
        find(R.string.viewer_open).click()
        find(R.string.viewer_nothing_selected)
    }
}
