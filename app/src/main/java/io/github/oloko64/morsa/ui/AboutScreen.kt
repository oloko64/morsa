package io.github.oloko64.morsa.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import io.github.oloko64.morsa.R
import io.github.oloko64.morsa.about.Component
import io.github.oloko64.morsa.about.MORSA_SOURCE
import io.github.oloko64.morsa.about.morsaLicense
import io.github.oloko64.morsa.about.paragraphs
import io.github.oloko64.morsa.about.sevenZip
import io.github.oloko64.morsa.about.thirdParty

@Composable
internal fun AboutScreen(version: String, onClose: () -> Unit) {
    var openName by rememberSaveable { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val open = (thirdParty + morsaLicense).find { it.name == openName }
    if (open == null) {
        BackHandler(onBack = onClose)
        ComponentList(version, list, { openName = it.name }, onClose)
    } else {
        BackHandler { openName = null }
        LicenseScreen(open) { openName = null }
    }
}

@Composable
private fun ComponentList(version: String, list: LazyListState, onOpen: (Component) -> Unit, onClose: () -> Unit) =
    ScreenList(list) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Title(stringResource(R.string.app_name))
                Supporting(stringResource(R.string.about_version, version))
                Text(stringResource(R.string.about_description))
                Source(MORSA_SOURCE)
            }
        }
        item { ComponentRow(morsaLicense, onOpen) }
        item {
            Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.about_third_party), style = MaterialTheme.typography.titleMedium)
                Supporting(stringResource(R.string.about_third_party_help))
            }
        }
        items(thirdParty, key = { it.name }) { ComponentRow(it, onOpen) }
        item { Actions { Button(onClose) { Text(stringResource(R.string.done)) } } }
    }

@Composable
private fun ComponentRow(component: Component, onOpen: (Component) -> Unit) = Column {
    Column(Modifier.fillMaxWidth().clickable { onOpen(component) }.padding(vertical = 12.dp)) {
        Text(component.name)
        Text(
            component.license,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HorizontalDivider()
}

@Composable
private fun LicenseScreen(component: Component, onClose: () -> Unit) {
    val assets = LocalContext.current.assets
    val text = remember(component) {
        component.texts.map { name -> paragraphs(assets.open("licenses/$name").bufferedReader().use { it.readText() }) }
    }
    SelectionContainer {
        ScreenList(rememberLazyListState()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Title(component.name)
                    Supporting(component.license)
                    if (component === sevenZip) Text(stringResource(R.string.about_seven_zip))
                    Source(component.source)
                    component.copyright?.let { Text(it) }
                }
            }
            text.forEach { paragraphs ->
                item { HorizontalDivider() }
                items(paragraphs) { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            item { Actions { Button(onClose) { Text(stringResource(R.string.done)) } } }
        }
    }
}

@Composable
private fun Source(url: String) {
    val label = stringResource(R.string.about_source)
    val style = SpanStyle(MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
    Text(
        buildAnnotatedString {
            append("$label ")
            withLink(LinkAnnotation.Url(url, TextLinkStyles(style))) { append(url) }
        },
    )
}

@Composable
private fun ScreenList(state: LazyListState, content: LazyListScope.() -> Unit) = Surface(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        LazyColumn(
            Modifier.widthIn(max = 608.dp).fillMaxSize(),
            state,
            contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}
