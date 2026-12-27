package io.github.oloko64.morsa

import android.graphics.Color
import io.github.oloko64.morsa.settings.Theme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeFlowTest : FlowTest() {
    private fun saved() = runBlocking { settings.settings.first().theme }

    private val savedBefore = saved()

    @After
    fun restoreTheme() = runBlocking { settings.setTheme(savedBefore) }

    private fun isDark(): Boolean {
        val screen = instrumentation.uiAutomation.takeScreenshot()
        return Color.luminance(screen.getPixel(4, screen.height / 2)) < 0.5f
    }

    private fun choose(current: Int, next: Int) {
        find(current).click()
        find(next).click()
        find(R.string.setting_theme)
    }

    @Test
    fun changesTheThemeAndGoesBackToTheSystemOne() {
        runBlocking { settings.setTheme(Theme.SYSTEM) }
        find(R.string.settings).click()
        find(R.string.theme_system)
        val system = isDark()

        choose(R.string.theme_system, R.string.theme_dark)
        waitUntil { isDark() }
        assertEquals(Theme.DARK, saved())
        choose(R.string.theme_dark, R.string.theme_light)
        waitUntil { !isDark() }
        assertEquals(Theme.LIGHT, saved())
        choose(R.string.theme_light, R.string.theme_system)
        waitUntil { isDark() == system }
        assertEquals(Theme.SYSTEM, saved())

        device.pressBack()
        find(R.string.home_extract)
    }
}
