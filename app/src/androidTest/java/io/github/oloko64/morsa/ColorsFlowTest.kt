package io.github.oloko64.morsa

import android.os.Build
import androidx.compose.ui.graphics.toArgb
import androidx.test.uiautomator.By
import io.github.oloko64.morsa.settings.Colors
import io.github.oloko64.morsa.settings.Theme
import io.github.oloko64.morsa.ui.scheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ColorsFlowTest : FlowTest() {
    private fun saved() = runBlocking { settings.settings.first() }

    private val savedBefore = saved()

    @Before
    fun useDarkTheme() = runBlocking { settings.setTheme(Theme.DARK) }

    @After
    fun restore() = runBlocking {
        settings.setTheme(savedBefore.theme)
        settings.setColors(savedBefore.colors)
    }

    private fun background(): Int {
        val screen = instrumentation.uiAutomation.takeScreenshot()
        return screen.getPixel(4, screen.height / 2)
    }

    private fun waitFor(colors: Colors) = waitUntil { background() == colors.scheme(dark = true).surfaceContainer.toArgb() }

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
        assertEquals(Colors.BLUE_YELLOW.scheme(dark = true).surfaceContainer.toArgb(), background())
    }

    @Test
    fun offersTheWallpaperOnlyWhereTheSystemSupportsIt() {
        runBlocking { settings.setColors(Colors.TEAL) }
        find(R.string.settings).click()
        scrollTo(R.string.setting_colors).click()
        scrollTo(R.string.colors_morsa)
        val wallpaper = device.hasObject(By.pkg(context.packageName).text(context.getString(R.string.colors_wallpaper)))
        assertEquals(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S, wallpaper)
    }
}
