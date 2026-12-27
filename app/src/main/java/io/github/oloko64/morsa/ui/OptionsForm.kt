package io.github.oloko64.morsa.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.oloko64.morsa.R
import io.github.oloko64.morsa.compress.Choices
import io.github.oloko64.morsa.compress.level
import io.github.oloko64.morsa.compress.stream
import io.github.oloko64.morsa.compress.withLevel
import io.github.oloko64.morsa.compress.withMethod
import io.github.oloko64.morsa.compress.withStream
import io.github.oloko64.morsa.engine.CreateOptions
import io.github.oloko64.morsa.engine.KIB
import io.github.oloko64.morsa.engine.Lz4BlockSize
import io.github.oloko64.morsa.engine.MIB
import io.github.oloko64.morsa.engine.SevenZipMethod
import io.github.oloko64.morsa.engine.SevenZipOptions
import io.github.oloko64.morsa.engine.SingleFileOptions
import io.github.oloko64.morsa.engine.SolidMode
import io.github.oloko64.morsa.engine.StreamCompression
import io.github.oloko64.morsa.engine.TarOptions
import io.github.oloko64.morsa.engine.ZipMethod
import io.github.oloko64.morsa.engine.ZipOptions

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
        OutlinedTextField(
            value = text(value),
            onValueChange = {},
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            readOnly = true,
            singleLine = true,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
        )
        ExposedDropdownMenu(open, { open = false }) {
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

@Composable
internal fun SwitchRow(label: String, checked: Boolean, supporting: String? = null, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(label)
        if (supporting != null) {
            Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Switch(checked, onCheckedChange = null)
}

@Composable
internal fun LevelChoice(options: CreateOptions, onChange: (CreateOptions) -> Unit) {
    val levels = Choices.levels(options) ?: return
    Choice(
        label = stringResource(R.string.option_level),
        value = options.level ?: levels.first,
        choices = levels.toList(),
        text = { level ->
            val position = (level - levels.first).toFloat() / (levels.last - levels.first)
            val name = when {
                position == 0f -> R.string.level_fastest
                position < 0.4f -> R.string.level_fast
                position < 0.65f -> R.string.level_normal
                position < 1f -> R.string.level_strong
                else -> R.string.level_strongest
            }
            stringResource(R.string.level_value, level, stringResource(name))
        },
        onChoose = { onChange(options.withLevel(it)) },
    )
}

/** Options that most people never need. Only those that apply to the chosen method are shown. */
@Composable
internal fun AdvancedOptions(options: CreateOptions, processors: Int, onChange: (CreateOptions) -> Unit) {
    when (options) {
        is SevenZipOptions -> SevenZipForm(options, processors, onChange)
        is ZipOptions -> ZipForm(options, processors, onChange)
        is TarOptions, is SingleFileOptions -> StreamForm(options.stream ?: return, processors) { onChange(options.withStream(it)) }
    }
}

internal fun hasAdvancedOptions(options: CreateOptions) = when (options.stream) {
    is StreamCompression.Xz, is StreamCompression.Zstd, is StreamCompression.Lz4 -> true
    null -> true
    else -> false
}

@Composable
private fun SevenZipForm(options: SevenZipOptions, processors: Int, onChange: (CreateOptions) -> Unit) {
    fun change(method: SevenZipMethod) = onChange(options.copy(method = method))
    Choice(
        label = stringResource(R.string.option_method),
        value = Choices.sevenZipMethods.first { it::class == options.method::class },
        choices = Choices.sevenZipMethods,
        text = {
            when (it) {
                is SevenZipMethod.Lzma2 -> "LZMA2"
                is SevenZipMethod.Lzma -> "LZMA"
                is SevenZipMethod.Ppmd -> "PPMd"
                is SevenZipMethod.Deflate -> "Deflate"
                SevenZipMethod.Bzip2 -> "BZip2"
                SevenZipMethod.Store -> stringResource(R.string.method_store)
            }
        },
        onChoose = { onChange(options.withMethod(it)) },
    )
    when (val method = options.method) {
        is SevenZipMethod.Lzma2 -> {
            Size(R.string.option_dictionary, method.dictionaryBytes, Choices.dictionaries) { change(method.copy(dictionaryBytes = it)) }
            Word(method.wordSize, Choices.lzmaWords) { change(method.copy(wordSize = it)) }
        }
        is SevenZipMethod.Lzma -> {
            Size(R.string.option_dictionary, method.dictionaryBytes, Choices.dictionaries) { change(method.copy(dictionaryBytes = it)) }
            Word(method.wordSize, Choices.lzmaWords) { change(method.copy(wordSize = it)) }
        }
        is SevenZipMethod.Ppmd -> {
            Size(R.string.option_memory, method.memoryBytes, Choices.ppmdMemory) { change(method.copy(memoryBytes = it)) }
            Order(method.order, Choices.sevenZipOrders) { change(method.copy(order = it)) }
        }
        is SevenZipMethod.Deflate -> Word(method.wordSize, Choices.deflateWords) { change(method.copy(wordSize = it)) }
        SevenZipMethod.Bzip2, SevenZipMethod.Store -> Unit
    }
    Choice(
        label = stringResource(R.string.option_solid),
        value = options.solid,
        choices = Choices.solids,
        text = {
            when (it) {
                SolidMode.On -> stringResource(R.string.solid_on)
                SolidMode.Off -> stringResource(R.string.solid_off)
                is SolidMode.Blocks -> stringResource(R.string.solid_blocks, binarySize(it.bytes))
            }
        },
        onChoose = { onChange(options.copy(solid = it)) },
    )
    if (options.method is SevenZipMethod.Lzma2 || options.method is SevenZipMethod.Lzma || options.method == SevenZipMethod.Bzip2) {
        AutomaticThreads(options.threads, processors) { onChange(options.copy(threads = it)) }
    }
}

@Composable
private fun ZipForm(options: ZipOptions, processors: Int, onChange: (CreateOptions) -> Unit) {
    fun change(method: ZipMethod) = onChange(options.copy(method = method))
    Choice(
        label = stringResource(R.string.option_method),
        value = Choices.zipMethods.first { it::class == options.method::class },
        choices = Choices.zipMethods,
        text = {
            when (it) {
                is ZipMethod.Deflate -> "Deflate"
                is ZipMethod.Deflate64 -> "Deflate64"
                is ZipMethod.Lzma -> "LZMA"
                is ZipMethod.Ppmd -> "PPMd"
                ZipMethod.Bzip2 -> "BZip2"
                ZipMethod.Store -> stringResource(R.string.method_store)
            }
        },
        onChoose = { onChange(options.withMethod(it)) },
    )
    if (options.method !is ZipMethod.Deflate && options.method != ZipMethod.Store) {
        Warning(stringResource(R.string.zip_method_warning))
    }
    when (val method = options.method) {
        is ZipMethod.Deflate -> Word(method.wordSize, Choices.deflateWords) { change(method.copy(wordSize = it)) }
        is ZipMethod.Deflate64 -> Word(method.wordSize, Choices.deflate64Words) { change(method.copy(wordSize = it)) }
        is ZipMethod.Lzma -> {
            Size(R.string.option_dictionary, method.dictionaryBytes, Choices.dictionaries) { change(method.copy(dictionaryBytes = it)) }
            Word(method.wordSize, Choices.lzmaWords) { change(method.copy(wordSize = it)) }
        }
        is ZipMethod.Ppmd -> {
            Size(R.string.option_memory, method.memoryBytes, Choices.ppmdMemory) { change(method.copy(memoryBytes = it)) }
            Order(method.order, Choices.zipOrders) { change(method.copy(order = it)) }
        }
        ZipMethod.Bzip2, ZipMethod.Store -> Unit
    }
    if (options.method != ZipMethod.Store) {
        AutomaticThreads(options.threads, processors) { onChange(options.copy(threads = it)) }
    }
}

@Composable
private fun StreamForm(stream: StreamCompression, processors: Int, onChange: (StreamCompression) -> Unit) {
    when (stream) {
        is StreamCompression.Xz -> Threads(stream.threads, processors) { onChange(stream.copy(threads = it)) }
        is StreamCompression.Zstd -> {
            SwitchRow(
                stringResource(R.string.option_long),
                stream.longDistanceWindowLog != null,
                stringResource(R.string.option_long_help),
            ) { onChange(stream.copy(longDistanceWindowLog = if (it) Choices.LONG_WINDOW_LOG else null)) }
            Threads(stream.threads, processors) { onChange(stream.copy(threads = it)) }
        }
        is StreamCompression.Lz4 -> {
            Choice(
                label = stringResource(R.string.option_block),
                value = stream.blockSize,
                choices = Lz4BlockSize.entries,
                text = {
                    when (it) {
                        Lz4BlockSize.KIB_64 -> "64 KB"
                        Lz4BlockSize.KIB_256 -> "256 KB"
                        Lz4BlockSize.MIB_1 -> "1 MB"
                        Lz4BlockSize.MIB_4 -> "4 MB"
                    }
                },
                onChoose = { onChange(stream.copy(blockSize = it)) },
            )
            SwitchRow(stringResource(R.string.option_checksum), stream.streamChecksum) { onChange(stream.copy(streamChecksum = it)) }
            SwitchRow(stringResource(R.string.option_block_checksum), stream.blockChecksum) { onChange(stream.copy(blockChecksum = it)) }
        }
        is StreamCompression.Gzip, is StreamCompression.Bzip2, StreamCompression.None -> Unit
    }
}

@Composable
private fun Size(label: Int, value: Long, choices: List<Long>, onChoose: (Long) -> Unit) =
    Choice(stringResource(label), value, choices, { binarySize(it) }, onChoose = onChoose)

@Composable
private fun Word(value: Int?, choices: List<Int?>, onChoose: (Int?) -> Unit) = Choice(
    stringResource(R.string.option_word), value, choices, { it?.toString() ?: stringResource(R.string.automatic) }, onChoose = onChoose,
)

@Composable
private fun Order(value: Int, choices: List<Int>, onChoose: (Int) -> Unit) =
    Choice(stringResource(R.string.option_order), value, choices, { it.toString() }, onChoose = onChoose)

@Composable
private fun Threads(value: Int, processors: Int, onChoose: (Int) -> Unit) = Choice(
    stringResource(R.string.option_threads), value, Choices.threads.filter { it <= processors || it == value }, { it.toString() },
    onChoose = onChoose,
)

@Composable
private fun AutomaticThreads(value: Int?, processors: Int, onChoose: (Int?) -> Unit) = Choice(
    stringResource(R.string.option_threads),
    value,
    listOf(null) + Choices.threads.filter { it <= processors || it == value },
    { it?.toString() ?: stringResource(R.string.automatic) },
    onChoose = onChoose,
)

/** Compression tools count in powers of two, unlike the file sizes that Android shows. */
internal fun binarySize(bytes: Long): String = when {
    bytes >= 1024 * MIB && bytes % (1024 * MIB) == 0L -> "${bytes / (1024 * MIB)} GB"
    bytes >= MIB -> "${bytes / MIB} MB"
    else -> "${bytes / KIB} KB"
}
