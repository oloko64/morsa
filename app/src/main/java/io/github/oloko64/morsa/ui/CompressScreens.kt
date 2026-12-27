package io.github.oloko64.morsa.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.oloko64.morsa.R
import io.github.oloko64.morsa.compress.ArchiveFormat
import io.github.oloko64.morsa.compress.CompressProblem
import io.github.oloko64.morsa.compress.CompressState
import io.github.oloko64.morsa.compress.Draft
import io.github.oloko64.morsa.compress.MemoryEstimate
import io.github.oloko64.morsa.compress.MemoryVerdict
import io.github.oloko64.morsa.compress.Phase
import io.github.oloko64.morsa.compress.Source
import io.github.oloko64.morsa.engine.Archives
import io.github.oloko64.morsa.engine.CreateOptions
import io.github.oloko64.morsa.engine.MIB
import io.github.oloko64.morsa.engine.SevenZipOptions
import io.github.oloko64.morsa.engine.ZipEncryption
import io.github.oloko64.morsa.engine.ZipOptions

private const val SOURCES_SHOWN = 5

internal class CompressActions(
    val edit: ((Draft) -> Draft) -> Unit,
    val addFiles: () -> Unit,
    val addFolder: () -> Unit,
    val remove: (Source) -> Unit,
    val chooseFolder: () -> Unit,
    val saveAsDefault: () -> Unit,
    val resetOptions: () -> Unit,
    val start: () -> Unit,
    val close: () -> Unit,
)

@Composable
internal fun CollectingScreen(state: CompressState.Collecting, onCancel: () -> Unit) = ScreenColumn {
    Title(stringResource(R.string.collecting))
    Supporting(pluralStringResource(R.plurals.file_count, state.files, state.files))
    Progress(null)
    Actions { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } }
}

@Composable
internal fun CompressScreen(draft: Draft, actions: CompressActions) = ScreenColumn {
    val processors = remember { Runtime.getRuntime().availableProcessors() }
    val options = draft.currentOptions
    val verdict = MemoryEstimate.verdict(options, draft.memoryBudget, processors)
    val name = draft.name(stringResource(R.string.default_archive_name))
    val passwordProblem = passwordProblem(draft)
    // The draft comes back a frame later, which is too late for fast typing.
    var typedName by remember { mutableStateOf(draft.customName) }

    Title(stringResource(R.string.compress_title))
    SourceList(draft, actions)
    OutlinedTextField(
        value = typedName ?: name,
        onValueChange = { text ->
            typedName = text
            actions.edit { it.copy(customName = text) }
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.archive_name)) },
        suffix = { Text(".${draft.format.extension}") },
        singleLine = true,
        isError = name.isBlank(),
    )
    FormatChoice(draft.format, draft::isAvailable) { format -> actions.edit { it.copy(format = format) } }
    if (draft.format == ArchiveFormat.TAR) Supporting(stringResource(R.string.tar_note))
    LevelChoice(options) { changed -> actions.edit { it.withOptions(changed) } }
    PasswordFields(draft, passwordProblem, actions)
    FolderCard(draft.folderLabel, R.string.save_to, actions.chooseFolder)
    Advanced(draft, processors, actions)
    if (draft.hasTooManyParts) Warning(stringResource(R.string.split_too_many))
    MemoryNote(draft, processors, verdict)
    Actions {
        TextButton(actions.close) { Text(stringResource(R.string.cancel)) }
        Button(actions.start, enabled = name.isNotBlank() && passwordProblem == null && !draft.hasTooManyParts && verdict != MemoryVerdict.TOO_MUCH) {
            Text(stringResource(R.string.compress))
        }
    }
}

private fun Draft.withOptions(options: CreateOptions) = copy(options = this.options + (format to options))

@Composable
private fun SourceList(draft: Draft, actions: CompressActions) = Card(Modifier.fillMaxWidth()) {
    var all by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
        val files = pluralStringResource(R.plurals.file_count, draft.files, draft.files)
        Text(
            files + stringResource(R.string.separator) + formatSize(draft.bytes),
            style = MaterialTheme.typography.titleSmall,
        )
        (if (all) draft.sources else draft.sources.take(SOURCES_SHOWN)).forEach { source ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (source.isFolder) "${source.name}/" else source.name,
                    Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                TextButton({ actions.remove(source) }) { Text(stringResource(R.string.remove)) }
            }
        }
        FlowRow {
            if (!all && draft.sources.size > SOURCES_SHOWN) {
                TextButton({ all = true }) { Text(stringResource(R.string.show_all, draft.sources.size)) }
            }
            TextButton(actions.addFiles) { Text(stringResource(R.string.add_files)) }
            TextButton(actions.addFolder) { Text(stringResource(R.string.add_folder)) }
        }
    }
}

@Composable
internal fun FormatChoice(format: ArchiveFormat, enabled: (ArchiveFormat) -> Boolean, onChoose: (ArchiveFormat) -> Unit) = Choice(
    label = stringResource(R.string.format),
    value = format,
    choices = ArchiveFormat.entries,
    text = { if (it.isSingleFile) stringResource(R.string.format_single, it.extension) else it.extension },
    enabled = enabled,
    onChoose = onChoose,
)

@Composable
internal fun FolderCard(folder: String, label: Int, onChange: () -> Unit) = Card(Modifier.fillMaxWidth()) {
    Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
            Text(folder)
        }
        TextButton(onChange) { Text(stringResource(R.string.change_folder)) }
    }
}

/** Returns why the password cannot be used, or null when it can. An empty message means that it is still incomplete. */
@Composable
private fun passwordProblem(draft: Draft): String? = when {
    !draft.format.hasEncryption || draft.password.isEmpty() && draft.repeatedPassword.isEmpty() -> null
    draft.password.isNotEmpty() && !Archives.isPasswordSupported(draft.currentOptions, draft.password) ->
        stringResource(R.string.password_zip_unsupported)
    draft.password != draft.repeatedPassword ->
        if (draft.repeatedPassword.isEmpty()) "" else stringResource(R.string.password_mismatch)
    else -> null
}

@Composable
private fun PasswordFields(draft: Draft, problem: String?, actions: CompressActions) {
    if (!draft.format.hasEncryption) {
        val message = stringResource(R.string.password_unavailable, draft.format.extension)
        if (draft.password.isEmpty()) Supporting(message) else Warning(message)
        return
    }
    var visible by rememberSaveable { mutableStateOf(false) }
    PasswordField(R.string.password_optional, draft.password, visible, problem != null && problem.isNotEmpty(), { visible = !visible }) { text ->
        actions.edit { it.copy(password = text) }
    }
    if (draft.password.isEmpty() && draft.repeatedPassword.isEmpty()) return
    PasswordField(R.string.password_repeat, draft.repeatedPassword, visible, problem != null && problem.isNotEmpty(), null, problem) { text ->
        actions.edit { it.copy(repeatedPassword = text) }
    }
    when (val options = draft.currentOptions) {
        is SevenZipOptions -> SwitchRow(
            stringResource(R.string.encrypt_names), options.encryptHeaders, stringResource(R.string.encrypt_names_help),
        ) { checked -> actions.edit { it.withOptions(options.copy(encryptHeaders = checked)) } }
        is ZipOptions -> {
            Choice(
                label = stringResource(R.string.encryption),
                value = options.encryption,
                choices = ZipEncryption.entries,
                text = {
                    when (it) {
                        ZipEncryption.AES_256 -> "AES-256"
                        ZipEncryption.AES_192 -> "AES-192"
                        ZipEncryption.AES_128 -> "AES-128"
                        ZipEncryption.ZIP_CRYPTO -> stringResource(R.string.encryption_zipcrypto)
                    }
                },
                onChoose = { chosen -> actions.edit { it.withOptions(options.copy(encryption = chosen)) } },
            )
            if (options.encryption == ZipEncryption.ZIP_CRYPTO) Warning(stringResource(R.string.zipcrypto_warning))
            Supporting(stringResource(R.string.zip_names_visible))
        }
        else -> Unit
    }
    Supporting(stringResource(R.string.password_lost))
}

@Composable
private fun PasswordField(
    label: Int,
    value: String,
    visible: Boolean,
    isError: Boolean,
    onToggle: (() -> Unit)?,
    message: String? = null,
    onChange: (String) -> Unit,
) {
    val state = remember { TextFieldState(value) }
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect(onChange) }
    OutlinedSecureTextField(
        state = state,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        isError = isError,
        supportingText = if (message.isNullOrEmpty()) null else ({ Text(message) }),
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = if (onToggle == null) null else ({
            TextButton(onToggle) { Text(stringResource(if (visible) R.string.password_hide else R.string.password_show)) }
        }),
    )
}

@Composable
private fun Advanced(draft: Draft, processors: Int, actions: CompressActions) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open = !open }) {
        Text(stringResource(if (open) R.string.advanced_hide else R.string.advanced_show))
    }
    if (!open) return
    if (hasAdvancedOptions(draft.currentOptions)) {
        AdvancedOptions(draft.currentOptions, processors) { changed -> actions.edit { it.withOptions(changed) } }
    }
    SplitChoice(draft.splitBytes) { bytes -> actions.edit { it.copy(splitBytes = bytes) } }
    SwitchRow(stringResource(R.string.verify), draft.verify, stringResource(R.string.verify_help)) { checked ->
        actions.edit { it.copy(verify = checked) }
    }
    var saved by remember(draft.format, draft.currentOptions) { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            {
                actions.saveAsDefault()
                saved = true
            },
            enabled = !saved,
        ) { Text(stringResource(if (saved) R.string.saved_as_default else R.string.save_as_default)) }
        TextButton(actions.resetOptions) { Text(stringResource(R.string.reset)) }
    }
}

/** The largest size fits on memory cards and drives with the FAT32 file system. */
private val splitSizes = listOf(null) + listOf(10, 25, 100, 500, 1024, 2048, 4095).map { it * MIB }
private const val OTHER_SIZE = -1L
private const val MAX_SPLIT_MIB = 1024 * 1024L

@Composable
private fun SplitChoice(bytes: Long?, onChange: (Long?) -> Unit) {
    var isOther by rememberSaveable { mutableStateOf(bytes !in splitSizes) }
    Choice(
        label = stringResource(R.string.split),
        value = if (isOther) OTHER_SIZE else bytes,
        choices = splitSizes + OTHER_SIZE,
        text = {
            when (it) {
                null -> stringResource(R.string.split_off)
                OTHER_SIZE -> stringResource(R.string.split_other)
                else -> stringResource(R.string.split_parts, binarySize(it))
            }
        },
        onChoose = {
            isOther = it == OTHER_SIZE
            onChange(if (isOther) bytes ?: (100 * MIB) else it)
        },
    )
    if (!isOther) return
    var typed by rememberSaveable { mutableStateOf(((bytes ?: (100 * MIB)) / MIB).toString()) }
    val size = typed.toLongOrNull()?.takeIf { it in 1..MAX_SPLIT_MIB }
    OutlinedTextField(
        value = typed,
        onValueChange = { text ->
            typed = text.filter(Char::isDigit)
            typed.toLongOrNull()?.takeIf { it in 1..MAX_SPLIT_MIB }?.let { onChange(it * MIB) }
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.split_size)) },
        suffix = { Text("MB") },
        isError = size == null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

@Composable
private fun MemoryNote(draft: Draft, processors: Int, verdict: MemoryVerdict) {
    val options = MemoryEstimate.withThreads(draft.currentOptions, draft.memoryBudget, processors)
    val create = formatSize(MemoryEstimate.toCreate(options))
    when (verdict) {
        MemoryVerdict.FINE -> Supporting(stringResource(R.string.memory, create, formatSize(MemoryEstimate.toExtract(options))))
        MemoryVerdict.TIGHT -> Warning(stringResource(R.string.memory_tight, create))
        MemoryVerdict.TOO_MUCH -> Warning(stringResource(R.string.memory_too_much, create))
    }
}

@Composable
internal fun CompressRunningScreen(state: CompressState.Running, onCancel: () -> Unit) = ScreenColumn {
    Title(stringResource(if (state.phase == Phase.COMPRESSING) R.string.compressing else R.string.verifying))
    Supporting(state.name)
    Progress(state.fraction)
    Actions {
        TextButton(onCancel, enabled = !state.isCancelling) {
            Text(stringResource(if (state.isCancelling) R.string.cancelling else R.string.cancel))
        }
    }
}

@Composable
internal fun CompressFinishedScreen(state: CompressState.Finished, onOpenFolder: () -> Unit, onClose: () -> Unit) = ScreenColumn {
    Title(stringResource(R.string.compressed_title))
    Text(state.location)
    val files = pluralStringResource(R.plurals.file_count, state.files, state.files)
    val separator = stringResource(R.string.separator)
    if (state.parts > 1) Text(pluralStringResource(R.plurals.split_result, state.parts, state.parts))
    Supporting(files + separator + stringResource(R.string.compressed_size, formatSize(state.originalBytes), formatSize(state.archiveBytes)))
    Supporting(stringResource(if (state.isVerified) R.string.verified else R.string.not_verified))
    Actions {
        TextButton(onClose) { Text(stringResource(R.string.done)) }
        Button(onOpenFolder) { Text(stringResource(R.string.open_folder)) }
    }
}

@Composable
internal fun CompressFailedScreen(state: CompressState.Failed, onBack: () -> Unit, onClose: () -> Unit) = ScreenColumn {
    Title(stringResource(R.string.compress_failed_title))
    state.path?.let { Supporting(it) }
    Text(
        stringResource(
            when (state.problem) {
                CompressProblem.CANNOT_READ -> R.string.compress_cannot_read
                CompressProblem.SOURCE_CHANGED -> R.string.compress_source_changed
                CompressProblem.CANNOT_WRITE -> R.string.compress_cannot_write
                CompressProblem.NO_SPACE -> R.string.compress_no_space
                CompressProblem.NO_MEMORY -> R.string.compress_no_memory
                CompressProblem.INVALID_OPTIONS -> R.string.compress_invalid_options
                CompressProblem.VERIFICATION_FAILED -> R.string.compress_verification_failed
            },
        ),
    )
    Actions {
        TextButton(onClose) { Text(stringResource(R.string.close)) }
        if (state.draft != null) Button(onBack) { Text(stringResource(R.string.back_to_options)) }
    }
}
