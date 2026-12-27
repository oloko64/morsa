package io.github.oloko64.morsa.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import io.github.oloko64.morsa.settings.Colors
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** [hue] and [accent] are angles on the color wheel. [chroma] is how colorful the main color is. */
private class Palette(val hue: Double, val chroma: Double, val accent: Double) {
    fun main(tone: Int) = color(tone, chroma, hue)
    fun soft(tone: Int) = color(tone, chroma * 0.35, hue)
    fun accent(tone: Int) = color(tone, 64.0, accent)
    fun neutral(tone: Int) = color(tone, 5.0, hue)
    fun muted(tone: Int) = color(tone, 8.0, hue)
}

private val Colors.palette
    get() = when (this) {
        Colors.WALLPAPER -> error("The system has these colors")
        Colors.MORSA -> Palette(76.0, 60.0, 265.0)
        Colors.BLUE -> Palette(275.0, 56.0, 350.0)
        Colors.GREEN -> Palette(140.0, 48.0, 300.0)
        Colors.TEAL -> Palette(200.0, 36.0, 55.0)
        Colors.PINK -> Palette(355.0, 52.0, 235.0)
        Colors.PURPLE -> Palette(308.0, 52.0, 88.0)
        Colors.BLUE_YELLOW -> Palette(283.0, 22.0, 79.0)
    }

/** The roles have the tones that Material gives them, except for the accent, which must stand out on the progress map. */
internal fun Colors.scheme(dark: Boolean): ColorScheme = with(palette) { if (dark) darkScheme() else lightScheme() }

private fun Palette.lightScheme() = lightColorScheme(
    primary = main(40),
    onPrimary = main(100),
    primaryContainer = main(90),
    onPrimaryContainer = main(28),
    inversePrimary = main(80),
    secondary = soft(40),
    onSecondary = soft(100),
    secondaryContainer = soft(90),
    onSecondaryContainer = soft(28),
    tertiary = accent(68),
    onTertiary = accent(12),
    tertiaryContainer = accent(90),
    onTertiaryContainer = accent(28),
    background = neutral(98),
    onBackground = neutral(10),
    surface = neutral(98),
    onSurface = neutral(10),
    surfaceVariant = muted(90),
    onSurfaceVariant = muted(34),
    surfaceTint = main(40),
    inverseSurface = neutral(20),
    inverseOnSurface = neutral(95),
    outline = muted(50),
    outlineVariant = muted(80),
    surfaceBright = neutral(99),
    surfaceDim = neutral(87),
    surfaceContainerLowest = neutral(100),
    surfaceContainerLow = neutral(96),
    surfaceContainer = neutral(94),
    surfaceContainerHigh = neutral(92),
    surfaceContainerHighest = neutral(90),
).withFixed(this)

private fun Palette.darkScheme() = darkColorScheme(
    primary = main(80),
    onPrimary = main(20),
    primaryContainer = main(30),
    onPrimaryContainer = main(90),
    inversePrimary = main(40),
    secondary = soft(80),
    onSecondary = soft(20),
    secondaryContainer = soft(26),
    onSecondaryContainer = soft(90),
    tertiary = accent(77),
    onTertiary = accent(20),
    tertiaryContainer = accent(30),
    onTertiaryContainer = accent(90),
    background = neutral(6),
    onBackground = neutral(91),
    surface = neutral(6),
    onSurface = neutral(91),
    surfaceVariant = muted(30),
    onSurfaceVariant = muted(78),
    surfaceTint = main(80),
    inverseSurface = neutral(90),
    inverseOnSurface = neutral(20),
    outline = muted(60),
    outlineVariant = muted(30),
    surfaceBright = neutral(17),
    surfaceDim = neutral(6),
    surfaceContainerLowest = neutral(4),
    surfaceContainerLow = neutral(8),
    surfaceContainer = neutral(10),
    surfaceContainerHigh = neutral(14),
    surfaceContainerHighest = neutral(20),
).withFixed(this)

/** These are the same in light and dark. */
private fun ColorScheme.withFixed(palette: Palette) = copy(
    primaryFixed = palette.main(90),
    primaryFixedDim = palette.main(80),
    onPrimaryFixed = palette.main(10),
    onPrimaryFixedVariant = palette.main(30),
    secondaryFixed = palette.soft(90),
    secondaryFixedDim = palette.soft(80),
    onSecondaryFixed = palette.soft(10),
    onSecondaryFixedVariant = palette.soft(30),
    tertiaryFixed = palette.accent(90),
    tertiaryFixedDim = palette.accent(80),
    onTertiaryFixed = palette.accent(10),
    onTertiaryFixedVariant = palette.accent(30),
)

/** Converts CIE LCh to sRGB. Screens cannot show every color, so it becomes less colorful until they can. */
private fun color(tone: Int, chroma: Double, hue: Double): Color {
    val angle = Math.toRadians(hue)
    var left = chroma
    while (true) {
        val rgb = linearRgb(tone.toDouble(), left * cos(angle), left * sin(angle))
        if (left <= 0 || rgb.all { it in -0.0005..1.0005 }) {
            val (red, green, blue) = rgb.map { encode(it.coerceIn(0.0, 1.0)).toFloat() }
            return Color(red, green, blue)
        }
        left = maxOf(0.0, left - 0.5)
    }
}

private fun linearRgb(l: Double, a: Double, b: Double): List<Double> {
    fun expand(t: Double) = if (t > 6.0 / 29) t.pow(3) else 3 * (6.0 / 29).pow(2) * (t - 4.0 / 29)
    val middle = (l + 16) / 116
    val x = 0.95047 * expand(middle + a / 500)
    val y = expand(middle)
    val z = 1.08883 * expand(middle - b / 200)
    return listOf(
        3.2406 * x - 1.5372 * y - 0.4986 * z,
        -0.9689 * x + 1.8758 * y + 0.0415 * z,
        0.0557 * x - 0.2040 * y + 1.0570 * z,
    )
}

private fun encode(linear: Double) = if (linear <= 0.0031308) 12.92 * linear else 1.055 * linear.pow(1 / 2.4) - 0.055
