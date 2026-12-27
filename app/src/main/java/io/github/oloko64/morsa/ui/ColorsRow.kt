package io.github.oloko64.morsa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.oloko64.morsa.R
import io.github.oloko64.morsa.settings.Colors

private const val MOST_COLUMNS = 4
private const val ACCENT_STARTS = 0.68f

@Composable
private fun Colors.label() = stringResource(
    when (this) {
        Colors.WALLPAPER -> R.string.colors_wallpaper
        Colors.MORSA -> R.string.colors_morsa
        Colors.BLUE -> R.string.colors_blue
        Colors.GREEN -> R.string.colors_green
        Colors.TEAL -> R.string.colors_teal
        Colors.PINK -> R.string.colors_pink
        Colors.PURPLE -> R.string.colors_purple
        Colors.BLUE_YELLOW -> R.string.colors_blue_yellow
    },
)

/** Two rows of a `Group`: the chosen colors, and all of them after a tap. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColorsRow(value: Colors, dark: Boolean, onChoose: (Colors) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    GroupRow(
        text = value.label(),
        modifier = Modifier.clickable(role = Role.DropdownList) { open = !open },
        above = stringResource(R.string.setting_colors),
        trailing = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
    )
    if (!open) return
    BoxWithConstraints(
        Modifier.clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceBright)
            .fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
    ) {
        val columns = (maxWidth / (66.dp * LocalDensity.current.fontScale)).toInt().coerceIn(2, MOST_COLUMNS)
        Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
            Colors.offered().chunked(columns).forEach { row ->
                Row {
                    row.forEach { Option(it, it == value, dark, Modifier.weight(1f)) { onChoose(it) } }
                    if (row.size < columns) Spacer(Modifier.weight((columns - row.size).toFloat()))
                }
            }
        }
    }
}

@Composable
private fun Option(colors: Colors, selected: Boolean, dark: Boolean, modifier: Modifier, onChoose: () -> Unit) {
    val scheme = colors.current(dark)
    val fill = if (colors == Colors.BLUE_YELLOW) {
        Brush.linearGradient(ACCENT_STARTS to scheme.primary, ACCENT_STARTS to scheme.tertiary)
    } else {
        SolidColor(scheme.primary)
    }
    Column(
        modifier.clip(MaterialTheme.shapes.large).selectable(selected, role = Role.RadioButton, onClick = onChoose).padding(4.dp),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp).border(3.dp, if (selected) scheme.primary else Color.Transparent, CircleShape).padding(6.dp)) {
            Box(Modifier.fillMaxSize().background(fill, CircleShape), Alignment.Center) {
                when {
                    selected -> Symbol(R.drawable.ic_check, tint = scheme.onPrimary)
                    colors == Colors.WALLPAPER -> Symbol(R.drawable.ic_wallpaper, tint = scheme.onPrimary)
                }
            }
        }
        Text(
            colors.label(),
            fontWeight = if (selected) FontWeight.Bold else null,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
