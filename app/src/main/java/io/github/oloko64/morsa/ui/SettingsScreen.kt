package io.github.oloko64.morsa.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.oloko64.morsa.R
import io.github.oloko64.morsa.compress.Preset
import io.github.oloko64.morsa.compress.Profile
import io.github.oloko64.morsa.compress.level
import io.github.oloko64.morsa.settings.Picker
import io.github.oloko64.morsa.settings.Settings
import io.github.oloko64.morsa.settings.Theme

internal class SettingsActions(
    val setTheme: (Theme) -> Unit,
    val setPicker: (Picker) -> Unit,
    val setVerify: (Boolean) -> Unit,
    val chooseFolder: () -> Unit,
    val resetFolder: () -> Unit,
    val forget: (Profile) -> Unit,
    val openAbout: () -> Unit,
    val close: () -> Unit,
)

@Composable
internal fun SettingsScreen(settings: Settings, folderLabel: String, actions: SettingsActions) = ScreenColumn {
    Title(stringResource(R.string.settings))
    Choice(
        label = stringResource(R.string.setting_theme),
        value = settings.theme,
        choices = Theme.entries,
        text = {
            stringResource(
                when (it) {
                    Theme.SYSTEM -> R.string.theme_system
                    Theme.LIGHT -> R.string.theme_light
                    Theme.DARK -> R.string.theme_dark
                },
            )
        },
        onChoose = actions.setTheme,
    )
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
    FolderCard(folderLabel, R.string.setting_folder, actions.chooseFolder)
    if (settings.folder != null) {
        TextButton(actions.resetFolder) { Text(stringResource(R.string.setting_folder_reset)) }
    }
    SwitchRow(stringResource(R.string.verify), settings.verify, stringResource(R.string.verify_help), actions.setVerify)
    HorizontalDivider()
    Text(stringResource(R.string.last_used), style = MaterialTheme.typography.titleMedium)
    Supporting(stringResource(R.string.last_used_help))
    LastUsed(R.string.profile_single_file, settings.lastUsed.getValue(Profile.SINGLE_FILE)) { actions.forget(Profile.SINGLE_FILE) }
    LastUsed(R.string.profile_group, settings.lastUsed.getValue(Profile.GROUP)) { actions.forget(Profile.GROUP) }
    HorizontalDivider()
    TextButton(actions.openAbout) { Text(stringResource(R.string.about)) }
    Actions { Button(actions.close) { Text(stringResource(R.string.done)) } }
}

@Composable
private fun LastUsed(title: Int, preset: Preset, onReset: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(stringResource(title))
        Supporting(
            if (preset == Preset()) {
                stringResource(R.string.last_used_none)
            } else {
                val level = (preset.options[preset.format] ?: preset.format.initial).level
                if (level == null) preset.format.extension else stringResource(R.string.last_used_level, preset.format.extension, level)
            },
        )
    }
    TextButton(onReset, enabled = preset != Preset()) { Text(stringResource(R.string.reset)) }
}
