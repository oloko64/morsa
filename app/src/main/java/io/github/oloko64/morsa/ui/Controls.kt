package io.github.oloko64.morsa.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.oloko64.morsa.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

internal val rowColor @Composable get() = MaterialTheme.colorScheme.surfaceBright

private val buttonHeight = ButtonDefaults.MediumContainerHeight
private val buttonPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

/** Material has this shape too, but turning it into a Compose shape is still experimental. */
internal val scalloped = GenericShape { size, _ ->
    val radius = min(size.width, size.height) / 2
    repeat(SCALLOP_POINTS) { i ->
        val angle = 2 * PI * i / SCALLOP_POINTS
        val distance = radius * (1 + SCALLOP_DEPTH * cos(SCALLOPS * angle)) / (1 + SCALLOP_DEPTH)
        val x = size.width / 2 + (distance * sin(angle)).toFloat()
        val y = size.height / 2 - (distance * cos(angle)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}
private const val SCALLOPS = 9
private const val SCALLOP_DEPTH = 0.07
private const val SCALLOP_POINTS = 180

@Composable
internal fun ScreenColumn(centered: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (centered) Arrangement.Center else Arrangement.Top,
        ) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content,
            )
        }
    }
}

@Composable
internal fun Title(text: String, align: TextAlign = TextAlign.Start) = Text(
    text,
    Modifier.fillMaxWidth().semantics { heading() },
    fontWeight = FontWeight.Bold,
    textAlign = align,
    style = MaterialTheme.typography.headlineLargeEmphasized,
)

@Composable
internal fun SectionTitle(text: String) = Text(
    text,
    Modifier.padding(horizontal = 4.dp).semantics { heading() },
    color = MaterialTheme.colorScheme.primary,
    style = MaterialTheme.typography.titleSmallEmphasized,
)

@Composable
internal fun Supporting(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun Symbol(@DrawableRes icon: Int, description: String? = null, tint: Color = LocalContentColor.current) =
    Icon(painterResource(icon), description, Modifier.size(24.dp), tint)

@Composable
internal fun Progress(fraction: Float?) {
    if (fraction == null) {
        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
    } else {
        LinearWavyProgressIndicator({ fraction }, Modifier.fillMaxWidth())
    }
}

@Composable
internal fun Warning(text: String) = Card(
    Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer),
) { Text(text, Modifier.padding(16.dp)) }

/** The main action comes last and is wider than the others. */
@Composable
internal fun Actions(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    content = content,
)

@Composable
private fun RowScope.ButtonLabel(text: String, @DrawableRes icon: Int?) {
    if (icon != null) {
        Icon(painterResource(icon), null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    }
    Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMediumEmphasized)
}

@Composable
internal fun MainButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) = Button(onClick, ButtonDefaults.shapes(), modifier.heightIn(min = buttonHeight), enabled, contentPadding = buttonPadding) {
    ButtonLabel(text, icon)
}

@Composable
internal fun SideButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) = TonalButton(text, onClick, ButtonDefaults.shapes(), modifier, enabled, icon)

@Composable
private fun TonalButton(
    text: String,
    onClick: () -> Unit,
    shapes: ButtonShapes,
    modifier: Modifier,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) = FilledTonalButton(onClick, shapes, modifier.heightIn(min = buttonHeight), enabled, contentPadding = buttonPadding) {
    ButtonLabel(text, icon)
}

@Composable
internal fun WideButton(text: String, onClick: () -> Unit, @DrawableRes icon: Int? = null) = OutlinedButton(
    onClick, ButtonDefaults.shapes(), Modifier.fillMaxWidth().heightIn(min = buttonHeight), contentPadding = buttonPadding,
) { ButtonLabel(text, icon) }

@Composable
internal fun PlainButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
) = TextButton(
    onClick, ButtonDefaults.shapes(), modifier.heightIn(min = 48.dp), enabled, ButtonDefaults.textButtonColors(contentColor = color),
) { Text(text) }

/** One button divided in the middle, for two ways to do the same thing. */
@Composable
internal fun DividedButton(first: String, onFirst: () -> Unit, second: String, onSecond: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
) {
    TonalButton(
        first,
        onFirst,
        ButtonDefaults.shapes(ButtonGroupDefaults.connectedLeadingButtonShape, ButtonGroupDefaults.connectedLeadingButtonPressShape),
        Modifier.weight(1f).fillMaxHeight(),
    )
    TonalButton(
        second,
        onSecond,
        ButtonDefaults.shapes(ButtonGroupDefaults.connectedTrailingButtonShape, ButtonGroupDefaults.connectedTrailingButtonPressShape),
        Modifier.weight(1f).fillMaxHeight(),
    )
}

/** Shows its rows as one block. The outer corners are cut here, so a row does not need to know its position. */
@Composable
internal fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(MaterialTheme.shapes.largeIncreased),
    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    content = content,
)

@Composable
internal fun GroupRow(
    text: String,
    modifier: Modifier = Modifier,
    above: String? = null,
    below: String? = null,
    maxLines: Int = Int.MAX_VALUE,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) = SegmentedListItem(
    shapes = ListItemDefaults.shapes(shape = MaterialTheme.shapes.extraSmall),
    modifier = modifier.fillMaxWidth(),
    leadingContent = leading,
    trailingContent = trailing,
    overlineContent = above?.let { { Text(it) } },
    supportingContent = below?.let { { Text(it) } },
    verticalAlignment = Alignment.CenterVertically,
    colors = ListItemDefaults.segmentedColors(containerColor = rowColor),
) { Text(text, maxLines = maxLines, overflow = TextOverflow.MiddleEllipsis) }

@Composable
internal fun SwitchRow(label: String, checked: Boolean, supporting: String? = null, onChange: (Boolean) -> Unit) = GroupRow(
    text = label,
    modifier = Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange),
    below = supporting,
    trailing = {
        Switch(
            checked,
            onCheckedChange = null,
            thumbContent = if (checked) ({ Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp)) }) else null,
        )
    },
)

@Composable
internal fun FolderRow(folder: String, label: Int, onChange: () -> Unit) = GroupRow(
    text = folder,
    above = stringResource(label),
    leading = { Symbol(R.drawable.ic_folder) },
    trailing = { PlainButton(stringResource(R.string.change_folder), onChange) },
)

@Composable
internal fun rowFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = rowColor,
    unfocusedContainerColor = rowColor,
    errorContainerColor = rowColor,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> Choice(
    label: String,
    value: T,
    choices: List<T>,
    text: @Composable (T) -> String,
    enabled: (T) -> Boolean = { true },
    onChoose: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        TextField(
            value = text(value),
            onValueChange = {},
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            readOnly = true,
            singleLine = true,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            shape = MaterialTheme.shapes.extraSmall,
            colors = rowFieldColors(),
        )
        ExposedDropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(text(choice)) },
                    onClick = {
                        open = false
                        onChoose(choice)
                    },
                    enabled = enabled(choice),
                )
            }
        }
    }
}
