package io.github.oloko64.morsa.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.oloko64.morsa.R

@Composable
internal fun HomeScreen(onExtract: () -> Unit, onCompressFiles: () -> Unit, onCompressFolder: () -> Unit, onSettings: () -> Unit) {
    ScreenColumn(centered = true) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.align(Alignment.CenterHorizontally).size(176.dp).clip(scalloped)
                .background(colorResource(R.color.ic_launcher_background)),
        )
        Text(
            stringResource(R.string.app_name),
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.displayMediumEmphasized,
        )
        Text(
            stringResource(R.string.home_intro),
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MainButton(stringResource(R.string.home_extract), onExtract, Modifier.fillMaxWidth())
        DividedButton(
            stringResource(R.string.home_compress_files), onCompressFiles, stringResource(R.string.home_compress_folder), onCompressFolder,
        )
        PlainButton(stringResource(R.string.settings), onSettings, Modifier.fillMaxWidth())
    }
}

/** Asks which app chooses the files. */
@Composable
internal fun PickerDialog(onSystem: () -> Unit, onOtherApp: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.picker_title)) },
    text = {
        Column {
            PlainButton(stringResource(R.string.picker_system), onSystem, Modifier.fillMaxWidth())
            PlainButton(stringResource(R.string.picker_other), onOtherApp, Modifier.fillMaxWidth())
        }
    },
    confirmButton = { PlainButton(stringResource(R.string.cancel), onDismiss) },
)
