package io.github.oloko64.morsa.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import io.github.oloko64.morsa.compress.PieceMap
import kotlin.math.sqrt

private const val COLUMNS = 14
private const val COLUMNS_IN_LOW_WINDOW = 26
private val MAX_WIDTH = 560.dp

/** The rest of the screen down to the Cancel button, which must be visible without scrolling. */
private val SPACE_AROUND = 460.dp
private const val FILL = 0.86f
private const val CORNER = 0.28f
private const val SMALLEST = 0.22f
private const val PULSE = 0.82f

/** How many squares after the finished ones are still changing their size. */
private const val SHRINKING = 3f

/**
 * One square for each share of the work, smaller the more space it saved. [checked] is the part that was compared with
 * the originals, from 0 to 1, or null before that. The numbers around the map say the same in words.
 */
@Composable
internal fun PieceMapView(pieces: PieceMap, checked: Float?) {
    val density = LocalDensity.current
    val window = with(density) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }
    val tallest = minOf(window.width, MAX_WIDTH) * (PieceMap.COUNT / COLUMNS) / COLUMNS
    val columns = if (window.height < tallest + SPACE_AROUND * density.fontScale) COLUMNS_IN_LOW_WINDOW else COLUMNS
    val rows = PieceMap.COUNT / columns
    val waiting = MaterialTheme.colorScheme.secondaryContainer
    val finished = MaterialTheme.colorScheme.primary
    val current = MaterialTheme.colorScheme.tertiary

    val isComplete = pieces.done >= PieceMap.COUNT
    val done by animateFloatAsState(pieces.done + if (isComplete) SHRINKING else 0f, tween(300, easing = LinearEasing))
    val seen by animateFloatAsState((checked ?: 0f) * PieceMap.COUNT, tween(300, easing = LinearEasing))
    val pulse by rememberInfiniteTransition().animateFloat(PULSE, 1f, infiniteRepeatable(tween(500), RepeatMode.Reverse))
    val isChecking = checked != null
    val moving by remember(isChecking) {
        derivedStateOf { if (isChecking) seen.toInt()..seen.toInt() else (done - SHRINKING).toInt().coerceAtLeast(0)..done.toInt() }
    }

    fun DrawScope.square(index: Int, color: Color, scale: Float) {
        val cell = size.width / columns
        val side = cell * FILL * scale
        val center = Offset((index % columns + 0.5f) * cell, (index / columns + 0.5f) * cell)
        drawRoundRect(color, center - Offset(side / 2, side / 2), Size(side, side), CornerRadius(side * CORNER))
    }

    fun sideOf(index: Int) = sqrt(pieces.keptOf(index)).coerceAtLeast(SMALLEST)

    Box(Modifier.fillMaxWidth().aspectRatio(columns / rows.toFloat())) {
        // Apart from the others, because drawing every square for each frame takes time away from the compression.
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            for (i in 0 until PieceMap.COUNT) {
                when {
                    i in moving -> Unit
                    isChecking -> square(i, if (i < moving.first) current else finished, sideOf(i))
                    i < moving.first -> square(i, finished, sideOf(i))
                    else -> square(i, waiting, 1f)
                }
            }
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            for (i in moving) {
                if (i >= PieceMap.COUNT) break
                val shrunk = if (isChecking) 1f else ((done - i - 1) / SHRINKING).coerceIn(0f, 1f)
                when {
                    !isChecking && done <= i -> square(i, waiting, 1f)
                    !isChecking && shrunk == 1f -> square(i, finished, sideOf(i))
                    else -> square(i, current, lerp(1f, sideOf(i), shrunk) * pulse)
                }
            }
        }
    }
}
