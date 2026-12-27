package io.github.oloko64.morsa.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.oloko64.morsa.R

@Composable
internal fun HomeScreen(onChoose: () -> Unit, onChooseWithOtherApp: () -> Unit) {
    ScreenColumn(centered = true) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.align(Alignment.CenterHorizontally).size(144.dp).clip(CircleShape)
                .background(colorResource(R.color.ic_launcher_background)),
        )
        Text(
            stringResource(R.string.app_name),
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.headlineLarge,
        )
        Text(
            stringResource(R.string.home_intro),
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onChoose, Modifier.fillMaxWidth()) { Text(stringResource(R.string.choose_archive)) }
        TextButton(onChooseWithOtherApp, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.choose_with_other_app))
        }
    }
}
