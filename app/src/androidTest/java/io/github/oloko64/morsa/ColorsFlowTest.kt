package io.github.oloko64.morsa

import android.os.Build
import androidx.compose.ui.graphics.toArgb
import androidx.test.uiautomator.By
import io.github.oloko64.morsa.settings.Colors
import io.github.oloko64.morsa.ui.scheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class ColorsFlowTest : FlowTest() {
    private fun saved() = runBlocking { settings.settings.first() }

    private val savedBefore = saved()

    @After
    fun restore() = runBlocking { settings.setColors(savedBefore.colors) }

    private fun background(): Int {
        val screen = instrumentation.uiAutomation.takeScreenshot()
        return screen.getPixel(4, screen.height / 2)
    }

    /** Works in both themes, because changing the theme restarts the screen, which can lose a tap. */
    private fun waitFor(colors: Colors) {
        val expected = listOf(true, false).map { colors.scheme(it).surfaceContainer.toArgb() }
        waitUntil { background() in expected }
    }

    @Test
    fun changesTheColorsOfTheAppRightAway() {
        runBlocking { settings.setColors(Colors.MORSA) }
        waitFor(Colors.MORSA)
        find(R.string.settings).click()
        scrollTo(R.string.setting_colors).click()

        for ((name, colors) in listOf(
            R.string.colors_green to Colors.GREEN,
            R.string.colors_pink to Colors.PINK,
            R.string.colors_blue_yellow to Colors.BLUE_YELLOW,
        )) {
            scrollTo(name).click()
            waitFor(colors)
            assertEquals(colors, saved().colors)
        }

        device.pressBack()
        find(R.string.home_extract)
        waitFor(Colors.BLUE_YELLOW)
    }

    @Test
    fun offersTheWallpaperOnlyWhereTheSystemSupportsIt() {
        runBlocking { settings.setColors(Colors.TEAL) }
        waitFor(Colors.TEAL)
        find(R.string.settings).click()
        scrollTo(R.string.setting_colors).click()
        scrollTo(R.string.colors_morsa)
        val wallpaper = device.hasObject(By.pkg(context.packageName).text(context.getString(R.string.colors_wallpaper)))
        assertEquals(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S, wallpaper)
    }
}
