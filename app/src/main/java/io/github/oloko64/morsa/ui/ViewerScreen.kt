package io.github.oloko64.morsa.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.oloko64.morsa.R
import io.github.oloko64.morsa.engine.FailureReason
import io.github.oloko64.morsa.extract.ArchiveTree
import io.github.oloko64.morsa.extract.ExtractState
import io.github.oloko64.morsa.extract.Selected

private val controlCharacters = Regex("\\p{Cntrl}")

@Composable
internal fun ViewerScreen(
    state: ExtractState.Browsing,
    onEnter: (ArchiveTree.Node) -> Unit,
    onUp: () -> Unit,
    onToggle: (ArchiveTree.Node) -> Unit,
    onClear: () -> Unit,
    onExtract: () -> Unit,
) = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
    val folder = state.folder
    val scrollPositions = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onUp) {
                Symbol(
                    R.drawable.ic_arrow_back,
                    stringResource(if (folder.parent == null) R.string.viewer_back else R.string.viewer_up),
                )
            }
            Breadcrumbs(state.ready.name, folder, onEnter, Modifier.weight(1f))
            IconButton(
                onClick = { onToggle(folder) },
                enabled = folder.isSelectable && state.selection.stateOf(folder) != Selected.ALL,
            ) { Symbol(R.drawable.ic_select_all, stringResource(R.string.viewer_select_all)) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (folder.children.isEmpty()) {
                Text(
                    stringResource(R.string.viewer_empty),
                    Modifier.padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            scrollPositions.SaveableStateProvider(folder.id) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    itemsIndexed(folder.children, key = { _, node -> node.id }, contentType = { _, node -> node.isFolder }) { i, node ->
                        val selected = state.selection.stateOf(node)
                        val shape = rowShape(isFirst = i == 0, isLast = i == folder.children.lastIndex)
                        when {
                            node.isFolder -> FolderRow(node, selected, shape, { onEnter(node) }, { onToggle(node) })
                            node.blocked != null -> BlockedRow(node, node.blocked, shape)
                            else -> FileRow(node, selected == Selected.ALL, shape) { onToggle(node) }
                        }
                    }
                }
            }
        }
        SelectionBar(state, onClear, onExtract)
    }
}

@Composable
private fun Breadcrumbs(
    archive: String,
    folder: ArchiveTree.Node,
    onEnter: (ArchiveTree.Node) -> Unit,
    modifier: Modifier,
) {
    val path = remember(folder) { generateSequence(folder) { it.parent }.toList().asReversed() }
    val scroll = rememberLazyListState()
    LaunchedEffect(path) { scroll.scrollToItem(path.lastIndex) }
    LazyRow(modifier, scroll, verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(path, key = { _, node -> node.id }) { i, node ->
            val name = if (node.parent == null) archive else node.name
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (i > 0) Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (node == folder) {
                    Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp), Alignment.CenterStart) {
                        Name(name, Modifier.widthIn(max = 200.dp).semantics { heading() })
                    }
                } else {
                    TextButton({ onEnter(node) }) { Name(name, Modifier.widthIn(max = 120.dp)) }
                }
            }
        }
    }
}

@Composable
private fun Name(name: String, modifier: Modifier = Modifier) {
    val visible = remember(name) { name.replace(controlCharacters, "\uFFFD") }
    Text(visible, modifier, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
}

@Composable
private fun FolderRow(node: ArchiveTree.Node, selected: Selected, shape: Shape, onEnter: () -> Unit, onToggle: () -> Unit) {
    val items = pluralStringResource(R.plurals.viewer_items, node.children.size, node.children.size)
    val description = stringResource(R.string.viewer_select, node.name)
    NodeRow(
        node = node,
        details = items + stringResource(R.string.separator) + sizeOf(node),
        icon = R.drawable.ic_folder,
        shape = shape,
        isSelected = selected == Selected.ALL,
        modifier = Modifier.clickable(onClickLabel = stringResource(R.string.open_folder), onClick = onEnter),
    ) {
        TriStateCheckbox(
            state = when (selected) {
                Selected.NONE -> ToggleableState.Off
                Selected.SOME -> ToggleableState.Indeterminate
                Selected.ALL -> ToggleableState.On
            },
            onClick = onToggle,
            modifier = Modifier.semantics { contentDescription = description },
            enabled = node.isSelectable,
        )
    }
}

@Composable
private fun FileRow(node: ArchiveTree.Node, isSelected: Boolean, shape: Shape, onToggle: () -> Unit) = NodeRow(
    node = node,
    details = sizeOf(node),
    icon = R.drawable.ic_file,
    shape = shape,
    isSelected = isSelected,
    modifier = Modifier.toggleable(isSelected, role = Role.Checkbox) { onToggle() },
) { Checkbox(isSelected, onCheckedChange = null) }

@Composable
private fun BlockedRow(node: ArchiveTree.Node, reason: FailureReason, shape: Shape) = NodeRow(
    node = node,
    details = stringResource(
        if (reason == FailureReason.LINK) R.string.viewer_blocked_link else R.string.viewer_blocked_path,
    ),
    icon = R.drawable.ic_file,
    shape = shape,
    isSelected = false,
    modifier = Modifier.semantics(mergeDescendants = true) { disabled() },
) { Symbol(R.drawable.ic_block, null, MaterialTheme.colorScheme.error) }

@Composable
private fun rowShape(isFirst: Boolean, isLast: Boolean): Shape {
    val inner = MaterialTheme.shapes.extraSmall
    val outer = MaterialTheme.shapes.largeIncreased
    return RoundedCornerShape(
        topStart = if (isFirst) outer.topStart else inner.topStart,
        topEnd = if (isFirst) outer.topEnd else inner.topEnd,
        bottomEnd = if (isLast) outer.bottomEnd else inner.bottomEnd,
        bottomStart = if (isLast) outer.bottomStart else inner.bottomStart,
    )
}

@Composable
private fun NodeRow(
    node: ArchiveTree.Node,
    details: String,
    @DrawableRes icon: Int,
    shape: Shape,
    isSelected: Boolean,
    modifier: Modifier,
    mark: @Composable () -> Unit,
) = Row(
    Modifier.clip(shape).background(if (isSelected) MaterialTheme.colorScheme.secondaryContainer else rowColor).then(modifier)
        .fillMaxWidth().heightIn(min = 64.dp).padding(start = 4.dp, end = 16.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(48.dp), Alignment.Center) { mark() }
    Symbol(icon, null, if (node.isFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
        Name(node.name)
        Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (node.isEncrypted) {
        Symbol(R.drawable.ic_lock, stringResource(R.string.encrypted), MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun sizeOf(node: ArchiveTree.Node) =
    node.size?.let { formatSize(it) } ?: stringResource(R.string.viewer_size_unknown)

@Composable
private fun SelectionBar(state: ExtractState.Browsing, onClear: () -> Unit, onExtract: () -> Unit) =
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        val hasSelection = !state.selection.isEmpty
        val hasSpace = state.selection.size.let { it == null || it <= state.usableBytes }
        val extract = @Composable { modifier: Modifier ->
            MainButton(stringResource(R.string.viewer_extract), onExtract, modifier, enabled = hasSelection && hasSpace)
        }
        val isNarrow = maxWidth < 480.dp
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SelectionSummary(state, hasSpace, Modifier.weight(1f))
                PlainButton(stringResource(R.string.viewer_clear), onClear, enabled = hasSelection)
                if (!isNarrow) extract(Modifier)
            }
            if (isNarrow) extract(Modifier.fillMaxWidth())
        }
    }

@Composable
private fun SelectionSummary(state: ExtractState.Browsing, hasSpace: Boolean, modifier: Modifier) = Column(modifier) {
    val selection = state.selection
    val size = selection.size?.let { formatSize(it) } ?: stringResource(R.string.viewer_size_unknown)
    val separator = stringResource(R.string.separator)
    Text(
        when {
            selection.isEmpty -> stringResource(R.string.viewer_nothing_selected)
            selection.files > 0 ->
                pluralStringResource(R.plurals.viewer_files_selected, selection.files, selection.files) + separator + size
            else -> pluralStringResource(R.plurals.viewer_folders_selected, selection.emptyFolders, selection.emptyFolders)
        },
        style = MaterialTheme.typography.bodyMedium,
    )
    if (hasSpace) {
        Text(
            stringResource(R.string.viewer_destination, state.ready.destination),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
    } else {
        Text(
            stringResource(R.string.warning_space, size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}
