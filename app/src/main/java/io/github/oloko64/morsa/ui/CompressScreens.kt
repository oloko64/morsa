package io.github.oloko64.morsa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.oloko64.morsa.R
import io.github.oloko64.morsa.compress.ArchiveFormat
import io.github.oloko64.morsa.compress.Characters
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
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val SOURCES_SHOWN = 5

internal class CompressActions(
    val edit: ((Draft) -> Draft) -> Unit,
    val addFiles: () -> Unit,
    val addFolder: () -> Unit,
    val remove: (Source) -> Unit,
    val chooseFolder: () -> Unit,
    val resetOptions: () -> Unit,
    val copyPassword: (String) -> Unit,
    val start: () -> Unit,
    val close: () -> Unit,
)

@Composable
internal fun CollectingScreen(state: CompressState.Collecting, onCancel: () -> Unit) = ScreenColumn {
    Title(stringResource(R.string.collecting))
    Supporting(pluralStringResource(R.plurals.file_count, state.files, state.files))
    Progress(null)
    Actions { SideButton(stringResource(R.string.cancel), onCancel, Modifier.weight(1f)) }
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
    Group {
        TextField(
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
            shape = MaterialTheme.shapes.extraSmall,
            colors = rowFieldColors(),
        )
        FormatChoice(draft.format, draft::isAvailable) { format -> actions.edit { it.copy(format = format) } }
        LevelChoice(options) { changed -> actions.edit { it.withOptions(changed) } }
    }
    if (draft.format == ArchiveFormat.TAR) Supporting(stringResource(R.string.tar_note))
    PasswordFields(draft, passwordProblem, actions)
    Group { FolderRow(draft.folderLabel, R.string.save_to, actions.chooseFolder) }
    Advanced(draft, processors, actions)
    if (draft.hasTooManyParts) Warning(stringResource(R.string.split_too_many))
    MemoryNote(draft, processors, verdict)
    Actions {
        SideButton(stringResource(R.string.cancel), actions.close, Modifier.weight(1f))
        MainButton(
            stringResource(R.string.compress),
            actions.start,
            Modifier.weight(2f),
            enabled = name.isNotBlank() && passwordProblem == null && !draft.hasTooManyParts && verdict != MemoryVerdict.TOO_MUCH,
        )
    }
}

private fun Draft.withOptions(options: CreateOptions) = copy(options = this.options + (format to options))

@Composable
private fun SourceList(draft: Draft, actions: CompressActions) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    var all by rememberSaveable { mutableStateOf(false) }
    val files = pluralStringResource(R.plurals.file_count, draft.files, draft.files)
    SectionTitle(files + stringResource(R.string.separator) + formatSize(draft.bytes))
    Group {
        (if (all) draft.sources else draft.sources.take(SOURCES_SHOWN)).forEach { source ->
            GroupRow(
                text = if (source.isFolder) "${source.name}/" else source.name,
                maxLines = 1,
                leading = { Symbol(if (source.isFolder) R.drawable.ic_folder else R.drawable.ic_file) },
                trailing = {
                    IconButton({ actions.remove(source) }) {
                        Symbol(R.drawable.ic_close, stringResource(R.string.remove_source, source.name))
                    }
                },
            )
        }
    }
    if (!all && draft.sources.size > SOURCES_SHOWN) {
        PlainButton(stringResource(R.string.show_all, draft.sources.size), { all = true })
    }
    DividedButton(stringResource(R.string.add_files), actions.addFiles, stringResource(R.string.add_folder), actions.addFolder)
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
    val isWrong = !problem.isNullOrEmpty()
    val hasPassword = draft.password.isNotEmpty() || draft.repeatedPassword.isNotEmpty()
    if (draft.generatedFrom != null) {
        GeneratedPassword(draft, draft.generatedFrom, actions)
    } else {
        // A field that is about to disappear must not replace the password that was just generated.
        fun type(change: (Draft) -> Draft) = actions.edit { if (it.generatedFrom == null) change(it) else it }
        Group {
            PasswordField(R.string.password_optional, draft.password, visible, isWrong, { visible = !visible }) { text ->
                type { it.copy(password = text) }
            }
            if (hasPassword) {
                PasswordField(R.string.password_repeat, draft.repeatedPassword, visible, isWrong, null, problem) { text ->
                    type { it.copy(repeatedPassword = text) }
                }
            }
        }
    }
    if (!hasPassword) {
        SideButton(
            stringResource(R.string.password_generate),
            { actions.edit { it.withGeneratedPassword() } },
            Modifier.fillMaxWidth(),
            icon = R.drawable.ic_key,
        )
        return
    }
    when (val options = draft.currentOptions) {
        is SevenZipOptions -> Group {
            SwitchRow(
                stringResource(R.string.encrypt_names), options.encryptHeaders, stringResource(R.string.encrypt_names_help),
            ) { checked -> actions.edit { it.withOptions(options.copy(encryptHeaders = checked)) } }
        }
        is ZipOptions -> {
            Group {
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
            }
            if (options.encryption == ZipEncryption.ZIP_CRYPTO) Warning(stringResource(R.string.zipcrypto_warning))
            Supporting(stringResource(R.string.zip_names_visible))
        }
        else -> Unit
    }
    Supporting(stringResource(R.string.password_lost))
}

@Composable
private fun PasswordCard(content: @Composable ColumnScope.() -> Unit) = Card(
    Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.extraLarge,
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer),
) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content) }

@Composable
private fun PasswordText(password: String) =
    Text(password, fontFamily = FontFamily.Monospace, fontSize = 20.sp, lineHeight = 28.sp)

@Composable
private fun GeneratedPassword(draft: Draft, from: Set<Characters>, actions: CompressActions) = PasswordCard {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.password_generated),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMediumEmphasized,
        )
        PlainButton(
            stringResource(R.string.password_remove),
            { actions.edit(Draft::withoutPassword) },
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
    PasswordText(draft.password)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Characters.entries.forEach { kind ->
            val isChosen = kind in from
            // Without any characters there would be no password.
            val isEnabled = from != setOf(kind)
            Row(
                Modifier.heightIn(min = 48.dp).toggleable(isChosen, isEnabled, Role.Checkbox) { chosen ->
                    actions.edit { it.withGeneratedPassword(if (chosen) from + kind else from - kind) }
                },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(isChosen, onCheckedChange = null, enabled = isEnabled)
                Text(
                    stringResource(
                        when (kind) {
                            Characters.LETTERS -> R.string.characters_letters
                            Characters.NUMBERS -> R.string.characters_numbers
                            Characters.SYMBOLS -> R.string.characters_symbols
                        },
                    ),
                )
            }
        }
    }
    if (Characters.LETTERS !in from) Text(stringResource(R.string.password_weaker), style = MaterialTheme.typography.bodyMedium)
    Actions {
        MainButton(
            stringResource(if (draft.isPasswordCopied) R.string.password_copied else R.string.password_copy),
            { actions.copyPassword(draft.password) },
            Modifier.weight(1f).fillMaxHeight(),
            icon = if (draft.isPasswordCopied) R.drawable.ic_check else null,
        )
        SideButton(
            stringResource(R.string.password_new),
            { actions.edit { it.withGeneratedPassword(from) } },
            Modifier.weight(1f).fillMaxHeight(),
        )
    }
    Text(
        stringResource(if (draft.isPasswordCopied) R.string.password_keep_safe else R.string.password_will_copy),
        style = MaterialTheme.typography.bodyMedium,
    )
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
    SecureTextField(
        state = state,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        isError = isError,
        supportingText = if (message.isNullOrEmpty()) null else ({ Text(message) }),
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = if (onToggle == null) null else ({
            PlainButton(stringResource(if (visible) R.string.password_hide else R.string.password_show), onToggle)
        }),
        shape = MaterialTheme.shapes.extraSmall,
        colors = rowFieldColors(),
    )
}

@Composable
private fun Advanced(draft: Draft, processors: Int, actions: CompressActions) {
    var open by rememberSaveable { mutableStateOf(false) }
    WideButton(
        stringResource(if (open) R.string.advanced_hide else R.string.advanced_show),
        { open = !open },
        if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more,
    )
    if (!open) return
    Group {
        if (hasAdvancedOptions(draft.currentOptions)) {
            AdvancedOptions(draft.currentOptions, processors) { changed -> actions.edit { it.withOptions(changed) } }
        }
        SplitChoice(draft.splitBytes) { bytes -> actions.edit { it.copy(splitBytes = bytes) } }
        SwitchRow(stringResource(R.string.verify), draft.verify, stringResource(R.string.verify_help)) { checked ->
            actions.edit { it.copy(verify = checked) }
        }
    }
    PlainButton(stringResource(R.string.reset), actions.resetOptions)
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
    TextField(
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
        shape = MaterialTheme.shapes.extraSmall,
        colors = rowFieldColors(),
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
    val isChecking = state.phase == Phase.VERIFYING
    val fraction = state.fraction ?: 0f
    val packed = state.pieces.packedBytes
    Title(stringResource(if (isChecking) R.string.verifying else R.string.compressing))
    Supporting(state.name)
    PieceMapView(state.pieces, if (isChecking) fraction else null)
    if (packed != null) {
        Text(
            stringResource(R.string.map_help),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        NumberCard(
            formatSize((state.originalBytes * fraction.toDouble()).toLong()),
            stringResource(if (isChecking) R.string.checked_of else R.string.read_of, formatSize(state.originalBytes)),
        )
        if (packed != null) NumberCard(formatSize(packed), stringResource(R.string.in_the_archive))
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.percent, (fraction * 100).toInt()), fontWeight = FontWeight.Bold)
        Text(
            timeLeft(state),
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
    }
    Progress(state.fraction)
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
private fun RowScope.NumberCard(number: String, label: String) = Card(
    Modifier.weight(1f).fillMaxHeight(),
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceBright),
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(number, style = MaterialTheme.typography.titleLargeEmphasized)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun timeLeft(state: CompressState.Running): String {
    // Some formats read everything before they finish writing.
    if (state.fraction == 1f) return stringResource(R.string.finishing)
    val minutes = ceil((state.millisLeft ?: return stringResource(R.string.time_estimating)) / 60_000.0).toInt()
    val hours = (minutes / 60.0).roundToInt()
    return when {
        minutes <= 1 -> stringResource(R.string.time_under_a_minute)
        minutes < 90 -> pluralStringResource(R.plurals.minutes_left, minutes, minutes)
        else -> pluralStringResource(R.plurals.hours_left, hours, hours)
    }
}

@Composable
internal fun CompressFinishedScreen(
    state: CompressState.Finished,
    onCopyPassword: (String) -> Unit,
    onOpenFolder: () -> Unit,
    onClose: () -> Unit,
) = ScreenColumn {
    Box(
        Modifier.align(Alignment.CenterHorizontally).size(128.dp).clip(scalloped).background(MaterialTheme.colorScheme.primary),
        Alignment.Center,
    ) { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(64.dp), MaterialTheme.colorScheme.onPrimary) }
    Title(stringResource(R.string.compressed_title), TextAlign.Center)
    val files = pluralStringResource(R.plurals.file_count, state.files, state.files)
    Group {
        GroupRow(
            state.location,
            below = if (state.parts > 1) pluralStringResource(R.plurals.split_result, state.parts, state.parts) else null,
        )
        GroupRow(stringResource(R.string.compressed_size, formatSize(state.originalBytes), formatSize(state.archiveBytes)), below = files)
        GroupRow(stringResource(if (state.isVerified) R.string.verified else R.string.not_verified))
    }
    state.generatedPassword?.let { password ->
        PasswordCard {
            Text(
                stringResource(R.string.password_save_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
            PasswordText(password)
            Text(stringResource(R.string.password_save_message), style = MaterialTheme.typography.bodyMedium)
            MainButton(stringResource(R.string.password_copy_again), { onCopyPassword(password) }, Modifier.fillMaxWidth())
        }
    }
    Actions {
        SideButton(stringResource(R.string.done), onClose, Modifier.weight(1f))
        MainButton(stringResource(R.string.open_folder), onOpenFolder, Modifier.weight(2f))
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
        SideButton(stringResource(R.string.close), onClose, Modifier.weight(1f))
        if (state.draft != null) MainButton(stringResource(R.string.back_to_options), onBack, Modifier.weight(2f))
    }
}
