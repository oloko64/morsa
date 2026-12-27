package io.github.oloko64.morsa.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.oloko64.morsa.R
import io.github.oloko64.morsa.engine.FailureReason
import io.github.oloko64.morsa.extract.ExtractState
import io.github.oloko64.morsa.extract.Problem
import io.github.oloko64.morsa.extract.Skipped

private const val SKIPPED_SHOWN = 20

private const val MISSING_SHOWN = 10

@Composable
internal fun ScreenColumn(centered: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
                .padding(24.dp),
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
internal fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineSmall)

@Composable
internal fun Supporting(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun Actions(content: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    verticalAlignment = Alignment.CenterVertically,
) { content() }

@Composable
internal fun Progress(fraction: Float?) {
    if (fraction == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator({ fraction }, Modifier.fillMaxWidth())
    }
}

@Composable
internal fun formatSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
internal fun OpeningScreen(state: ExtractState.Opening, onCancel: () -> Unit) = ScreenColumn {
    Title(stringResource(R.string.opening))
    Progress(state.fraction)
    Actions { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } }
}

@Composable
internal fun PasswordScreen(state: ExtractState.PasswordNeeded, onSubmit: (String) -> Unit, onClose: () -> Unit) =
    ScreenColumn {
        val password = rememberTextFieldState()
        var visible by remember { mutableStateOf(false) }
        val focus = remember { FocusRequester() }
        val submit = { if (password.text.isNotEmpty()) onSubmit(password.text.toString()) }
        LaunchedEffect(Unit) { focus.requestFocus() }

        Title(stringResource(R.string.password_title))
        Supporting(stringResource(R.string.password_message, state.name))
        OutlinedSecureTextField(
            state = password,
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            label = { Text(stringResource(R.string.password_label)) },
            isError = state.wasWrong,
            supportingText = if (state.wasWrong) ({ Text(stringResource(R.string.password_wrong)) }) else null,
            textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            onKeyboardAction = { submit() },
            trailingIcon = {
                TextButton({ visible = !visible }) {
                    Text(stringResource(if (visible) R.string.password_hide else R.string.password_show))
                }
            },
        )
        Actions {
            TextButton(onClose) { Text(stringResource(R.string.cancel)) }
            Button(submit, enabled = password.text.isNotEmpty()) { Text(stringResource(R.string.password_continue)) }
        }
    }

@Composable
internal fun PartsScreen(state: ExtractState.PartsNeeded, onChoose: () -> Unit, onClose: () -> Unit) = ScreenColumn {
    Title(stringResource(R.string.parts_title))
    Supporting(state.name)
    Text(stringResource(R.string.parts_message))
    if (state.missing.isNotEmpty()) {
        Text(stringResource(R.string.parts_missing))
        state.missing.take(MISSING_SHOWN).forEach { Supporting(it) }
        val more = state.missing.size - MISSING_SHOWN
        if (more > 0) Supporting(stringResource(R.string.skipped_more, more))
    }
    Actions {
        TextButton(onClose) { Text(stringResource(R.string.cancel)) }
        Button(onChoose) { Text(stringResource(R.string.parts_choose)) }
    }
}

@Composable
internal fun ReadyScreen(
    state: ExtractState.Ready,
    onExtract: () -> Unit,
    onView: () -> Unit,
    onChangeFolder: () -> Unit,
    onClose: () -> Unit,
) = ScreenColumn {
    val size = state.contentBytes?.let { formatSize(it) }
    val details = listOfNotNull(
        state.format,
        pluralStringResource(R.plurals.file_count, state.files, state.files),
        size ?: stringResource(R.string.size_unknown),
        if (state.isEncrypted) stringResource(R.string.encrypted) else null,
    )
    Title(state.name)
    Supporting(details.joinToString(stringResource(R.string.separator)))
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.extract_to), style = MaterialTheme.typography.labelMedium)
                Text(state.destination)
            }
            TextButton(onChangeFolder) { Text(stringResource(R.string.change_folder)) }
        }
    }
    OutlinedButton(onView, Modifier.fillMaxWidth()) { Text(stringResource(R.string.viewer_open)) }
    if (!state.hasSpace) {
        Warning(stringResource(R.string.warning_space, size.orEmpty()))
    } else if (state.isSuspicious) {
        Warning(stringResource(R.string.warning_large, size.orEmpty()))
    }
    Actions {
        TextButton(onClose) { Text(stringResource(R.string.close)) }
        Button(onExtract, enabled = state.hasSpace) {
            Text(stringResource(if (state.hasSelection) R.string.viewer_extract_all else R.string.extract))
        }
    }
}

@Composable
internal fun Warning(text: String) = Card(
    Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer),
) { Text(text, Modifier.padding(16.dp)) }

@Composable
internal fun RunningScreen(state: ExtractState.Running, onCancel: () -> Unit) = ScreenColumn {
    Title(stringResource(R.string.extracting))
    Supporting(state.name)
    Progress(state.fraction)
    Text(
        state.currentFile.orEmpty(),
        style = MaterialTheme.typography.bodySmall,
        maxLines = 1,
        overflow = TextOverflow.StartEllipsis,
    )
    Actions {
        TextButton(onCancel, enabled = !state.isCancelling) {
            Text(stringResource(if (state.isCancelling) R.string.cancelling else R.string.cancel))
        }
    }
}

@Composable
internal fun FinishedScreen(state: ExtractState.Finished, onOpenFolder: () -> Unit, onClose: () -> Unit) = ScreenColumn {
    if (state.location == null) {
        Title(stringResource(R.string.finished_nothing))
        Supporting(state.name)
    } else {
        val files = pluralStringResource(R.plurals.file_count, state.files, state.files)
        val isComplete = !state.isDamaged && state.skipped.isEmpty()
        Title(stringResource(if (isComplete) R.string.finished_title else R.string.finished_partly))
        Text(stringResource(R.string.finished_message, files, state.location))
    }
    if (state.isDamaged) Warning(stringResource(R.string.warning_damaged))
    if (state.skipped.isNotEmpty()) SkippedList(state.skipped)
    Actions {
        TextButton(onClose) { Text(stringResource(R.string.done)) }
        if (state.viewIntent != null) Button(onOpenFolder) { Text(stringResource(R.string.open_folder)) }
    }
}

@Composable
private fun SkippedList(skipped: List<Skipped>) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            pluralStringResource(R.plurals.skipped_count, skipped.size, skipped.size),
            style = MaterialTheme.typography.titleSmall,
        )
        skipped.take(SKIPPED_SHOWN).forEach {
            val reason = when (it.reason) {
                FailureReason.UNSAFE_PATH -> R.string.skipped_unsafe
                FailureReason.LINK -> R.string.skipped_link
                FailureReason.UNSUPPORTED_METHOD -> R.string.skipped_method
                FailureReason.CORRUPT -> R.string.skipped_corrupt
                FailureReason.WRONG_PASSWORD -> R.string.skipped_password
            }
            Column {
                Text(it.path, style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(reason),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (skipped.size > SKIPPED_SHOWN) Text(stringResource(R.string.skipped_more, skipped.size - SKIPPED_SHOWN))
    }
}

@Composable
internal fun FailedScreen(state: ExtractState.Failed, onExtractAnyway: () -> Unit, onClose: () -> Unit) = ScreenColumn {
    val message = when (state.problem) {
        Problem.NOT_AN_ARCHIVE -> R.string.problem_not_archive
        Problem.MIXED_ARCHIVES -> R.string.problem_mixed_archives
                Problem.DAMAGED -> R.string.problem_damaged
        Problem.CANNOT_READ -> R.string.problem_cannot_read
        Problem.CANNOT_WRITE -> R.string.problem_cannot_write
        Problem.NO_SPACE -> R.string.problem_no_space
        Problem.NO_MEMORY -> R.string.problem_no_memory
        Problem.TOO_LARGE -> R.string.problem_too_large
        Problem.MISLEADING_SIZE -> R.string.problem_misleading
    }
    Title(stringResource(R.string.failed_title))
    state.name?.let { Supporting(it) }
    Text(stringResource(message))
    Actions {
        if (state.problem == Problem.TOO_LARGE) {
            TextButton(onExtractAnyway) { Text(stringResource(R.string.extract_anyway)) }
        }
        Button(onClose) { Text(stringResource(R.string.close)) }
    }
}
