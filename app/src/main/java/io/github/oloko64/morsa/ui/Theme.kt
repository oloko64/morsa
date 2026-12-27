package io.github.oloko64.morsa.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.oloko64.morsa.settings.Colors
import io.github.oloko64.morsa.settings.Theme

@Composable
internal fun Theme.isDark() = when (this) {
    Theme.SYSTEM -> isSystemInDarkTheme()
    Theme.LIGHT -> false
    Theme.DARK -> true
}

/** The colors as they look now, also those of the system. */
@Composable
internal fun Colors.current(dark: Boolean): ColorScheme {
    if (this != Colors.WALLPAPER || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return remember(this, dark) { scheme(dark) }
    val context = LocalContext.current
    return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
}

@Composable
internal fun MorsaTheme(colors: Colors, dark: Boolean, content: @Composable () -> Unit) =
    MaterialExpressiveTheme(colorScheme = colors.current(dark), motionScheme = MotionScheme.expressive(), content = content)
