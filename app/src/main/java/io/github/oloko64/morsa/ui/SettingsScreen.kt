package io.github.oloko64.morsa.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.oloko64.morsa.R
import io.github.oloko64.morsa.compress.ArchiveFormat
import io.github.oloko64.morsa.settings.Picker
import io.github.oloko64.morsa.settings.Settings

internal class SettingsActions(
    val setPicker: (Picker) -> Unit,
    val setFormat: (ArchiveFormat) -> Unit,
    val setVerify: (Boolean) -> Unit,
    val chooseFolder: () -> Unit,
    val resetFolder: () -> Unit,
    /** Null resets every format. */
    val resetOptions: (ArchiveFormat?) -> Unit,
    val openAbout: () -> Unit,
    val close: () -> Unit,
)

@Composable
internal fun SettingsScreen(settings: Settings, folderLabel: String, actions: SettingsActions) = ScreenColumn {
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    Title(stringResource(R.string.settings))
    Choice(
        label = stringResource(R.string.setting_picker),
        value = settings.picker,
        choices = Picker.entries,
        text = {
            stringResource(
                when (it) {
                    Picker.SYSTEM -> R.string.picker_system
                    Picker.OTHER_APP -> R.string.picker_other
                    Picker.ASK -> R.string.picker_ask
                },
            )
        },
        onChoose = actions.setPicker,
    )
    Supporting(stringResource(R.string.setting_picker_help))
    FormatChoice(settings.format, { !it.isSingleFile }, actions.setFormat)
    FolderCard(folderLabel, R.string.setting_folder, actions.chooseFolder)
    if (settings.folder != null) {
        TextButton(actions.resetFolder) { Text(stringResource(R.string.setting_folder_reset)) }
    }
    SwitchRow(stringResource(R.string.verify), settings.verify, stringResource(R.string.verify_help), actions.setVerify)
    HorizontalDivider()
    Text(stringResource(R.string.setting_defaults), style = MaterialTheme.typography.titleMedium)
    if (settings.options.isEmpty()) {
        Supporting(stringResource(R.string.setting_defaults_none))
    } else {
        settings.options.keys.sorted().forEach { format ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(format.extension, Modifier.weight(1f))
                TextButton({ actions.resetOptions(format) }) { Text(stringResource(R.string.reset)) }
            }
        }
        TextButton({ confirmReset = true }) { Text(stringResource(R.string.reset_all)) }
    }
    HorizontalDivider()
    TextButton(actions.openAbout) { Text(stringResource(R.string.about)) }
    Actions { Button(actions.close) { Text(stringResource(R.string.done)) } }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            text = { Text(stringResource(R.string.reset_all_question)) },
            confirmButton = {
                TextButton(
                    {
                        confirmReset = false
                        actions.resetOptions(null)
                    },
                ) { Text(stringResource(R.string.reset_all)) }
            },
            dismissButton = { TextButton({ confirmReset = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
