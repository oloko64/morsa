package io.github.oloko64.morsa.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
internal fun formatSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
internal fun OpeningScreen(state: ExtractState.Opening, onCancel: () -> Unit) = ScreenColumn {
    Title(stringResource(R.string.opening))
    Progress(state.fraction)
    Actions { SideButton(stringResource(R.string.cancel), onCancel, Modifier.weight(1f)) }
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
        Group {
            SecureTextField(
                state = password,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                label = { Text(stringResource(R.string.password_label)) },
                isError = state.wasWrong,
                supportingText = if (state.wasWrong) ({ Text(stringResource(R.string.password_wrong)) }) else null,
                textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                onKeyboardAction = { submit() },
                trailingIcon = {
                    PlainButton(stringResource(if (visible) R.string.password_hide else R.string.password_show), { visible = !visible })
                },
                shape = MaterialTheme.shapes.extraSmall,
                colors = rowFieldColors(),
            )
        }
        Actions {
            SideButton(stringResource(R.string.cancel), onClose, Modifier.weight(1f))
            MainButton(stringResource(R.string.password_continue), submit, Modifier.weight(2f), enabled = password.text.isNotEmpty())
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
        SideButton(stringResource(R.string.cancel), onClose, Modifier.weight(1f))
        MainButton(stringResource(R.string.parts_choose), onChoose, Modifier.weight(2f))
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
    Group { FolderRow(state.destination, R.string.extract_to, onChangeFolder) }
    WideButton(stringResource(R.string.viewer_open), onView)
    if (!state.hasSpace) {
        Warning(stringResource(R.string.warning_space, size.orEmpty()))
    } else if (state.isSuspicious) {
        Warning(stringResource(R.string.warning_large, size.orEmpty()))
    }
    Actions {
        SideButton(stringResource(R.string.close), onClose, Modifier.weight(1f))
        MainButton(
            stringResource(if (state.hasSelection) R.string.viewer_extract_all else R.string.extract),
            onExtract,
            Modifier.weight(2f),
            enabled = state.hasSpace,
        )
    }
}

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
        SideButton(
            stringResource(if (state.isCancelling) R.string.cancelling else R.string.cancel),
            onCancel,
            Modifier.weight(1f),
            enabled = !state.isCancelling,
        )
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
        SideButton(stringResource(R.string.done), onClose, Modifier.weight(1f))
        if (state.viewIntent != null) MainButton(stringResource(R.string.open_folder), onOpenFolder, Modifier.weight(2f))
    }
}

@Composable
private fun SkippedList(skipped: List<Skipped>) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    SectionTitle(pluralStringResource(R.plurals.skipped_count, skipped.size, skipped.size))
    Group {
        skipped.take(SKIPPED_SHOWN).forEach {
            val reason = when (it.reason) {
                FailureReason.UNSAFE_PATH -> R.string.skipped_unsafe
                FailureReason.LINK -> R.string.skipped_link
                FailureReason.UNSUPPORTED_METHOD -> R.string.skipped_method
                FailureReason.CORRUPT -> R.string.skipped_corrupt
                FailureReason.WRONG_PASSWORD -> R.string.skipped_password
            }
            GroupRow(it.path, below = stringResource(reason))
        }
    }
    if (skipped.size > SKIPPED_SHOWN) Supporting(stringResource(R.string.skipped_more, skipped.size - SKIPPED_SHOWN))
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
            SideButton(stringResource(R.string.extract_anyway), onExtractAnyway, Modifier.weight(1f))
        }
        MainButton(stringResource(R.string.close), onClose, Modifier.weight(1f))
    }
}
