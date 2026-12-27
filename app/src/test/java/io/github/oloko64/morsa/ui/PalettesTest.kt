package io.github.oloko64.morsa.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import io.github.oloko64.morsa.settings.Colors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class PalettesTest {
    private fun forEach(check: (String, Boolean, ColorScheme) -> Unit) {
        for (colors in Colors.entries - Colors.WALLPAPER) {
            for (dark in listOf(false, true)) check("$colors, dark: $dark", dark, colors.scheme(dark))
        }
    }

    private fun roles(scheme: ColorScheme) = ColorScheme::class.java.methods
        .filter { it.name.startsWith("get") && it.returnType == Long::class.java && it.parameterCount == 0 }
        .associate { it.name.removePrefix("get").substringBefore('-') to it.invoke(scheme) as Long }

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun distance(a: Color, b: Color): Float {
        val (first, second) = listOf(a, b).map { it.convert(ColorSpaces.CieLab) }
        val parts = listOf(first.red - second.red, first.green - second.green, first.blue - second.blue)
        return sqrt(parts.sumOf { (it * it).toDouble() }).toFloat()
    }

    @Test
    fun setsEveryRole() = forEach { name, dark, scheme ->
        val initial = roles(if (dark) darkColorScheme() else lightColorScheme())
        assertTrue("${initial.keys}", initial.size > 40)
        val same = roles(scheme).filter { (role, color) -> initial[role] == color }.keys
        val shared = setOf("Error", "OnError", "ErrorContainer", "OnErrorContainer", "Scrim")
        val white = setOf("OnPrimary", "OnSecondary", "SurfaceContainerLowest")
        assertEquals(name, emptySet<String>(), same - shared - if (dark) emptySet() else white)
    }

    @Test
    fun keepsTextReadable() = forEach { name, _, it ->
        val pairs = listOf(
            it.onPrimary to it.primary,
            it.onPrimaryContainer to it.primaryContainer,
            it.onSecondary to it.secondary,
            it.onSecondaryContainer to it.secondaryContainer,
            it.onTertiary to it.tertiary,
            it.onTertiaryContainer to it.tertiaryContainer,
            it.onErrorContainer to it.errorContainer,
            it.inverseOnSurface to it.inverseSurface,
            it.inversePrimary to it.inverseSurface,
        ) + listOf(it.onSurface, it.onSurfaceVariant, it.primary, it.error).flatMap { text ->
            listOf(it.surfaceContainer, it.surfaceBright, it.surfaceContainerHigh).map { text to it }
        }
        pairs.forEachIndexed { i, (text, background) ->
            assertTrue("$name, pair $i: ${contrast(text, background)}", contrast(text, background) >= 4.5f)
        }
    }

    @Test
    fun keepsTheSquaresOfTheProgressMapApart() = forEach { name, _, it ->
        val squares = listOf(it.secondaryContainer, it.primary, it.tertiary)
        for (a in squares) for (b in squares) {
            if (a != b) assertTrue("$name: ${distance(a, b)}", distance(a, b) >= 40)
        }
    }
}
