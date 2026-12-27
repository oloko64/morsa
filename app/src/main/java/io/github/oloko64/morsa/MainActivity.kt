package io.github.oloko64.morsa

import android.Manifest
import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import io.github.oloko64.morsa.compress.CompressState
import io.github.oloko64.morsa.extract.ExtractState
import io.github.oloko64.morsa.extract.destinationFor
import io.github.oloko64.morsa.settings.Picker
import io.github.oloko64.morsa.settings.Settings
import io.github.oloko64.morsa.settings.Theme
import io.github.oloko64.morsa.ui.AboutScreen
import io.github.oloko64.morsa.ui.CollectingScreen
import io.github.oloko64.morsa.ui.CompressActions
import io.github.oloko64.morsa.ui.CompressFailedScreen
import io.github.oloko64.morsa.ui.CompressFinishedScreen
import io.github.oloko64.morsa.ui.CompressRunningScreen
import io.github.oloko64.morsa.ui.CompressScreen
import io.github.oloko64.morsa.ui.FailedScreen
import io.github.oloko64.morsa.ui.FinishedScreen
import io.github.oloko64.morsa.ui.HomeScreen
import io.github.oloko64.morsa.ui.MorsaTheme
import io.github.oloko64.morsa.ui.OpeningScreen
import io.github.oloko64.morsa.ui.PartsScreen
import io.github.oloko64.morsa.ui.PasswordScreen
import io.github.oloko64.morsa.ui.PickerDialog
import io.github.oloko64.morsa.ui.ReadyScreen
import io.github.oloko64.morsa.ui.RunningScreen
import io.github.oloko64.morsa.ui.SettingsActions
import io.github.oloko64.morsa.ui.SettingsScreen
import io.github.oloko64.morsa.ui.ViewerScreen
import io.github.oloko64.morsa.ui.isDark
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as MorsaApplication
    private val extractor get() = app.extractor
    private val compressor get() = app.compressor

    private val pickArchive = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { open(it) }
    private val pickArchiveElsewhere = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        open(it.data?.chosen().orEmpty())
    }
    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { compress(it) }
    private val pickFilesElsewhere = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        compress(it.data?.chosen().orEmpty())
    }
    private val pickSourceFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) compress(emptyList(), it)
    }
    private val pickExtractFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let(extractor::chooseFolder)
    }
    private val pickCompressFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let(compressor::chooseFolder)
    }
    private val pickDefaultFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) lifecycleScope.launch { app.settings.setFolder(it) }
    }

    // The job starts whatever the answer is: without notifications it only loses the progress notification.
    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startJob()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent {
            val settings by app.settings.settings.collectAsState(null)
            // Nothing is drawn until the theme is known, so the screen does not flash in the wrong one.
            settings?.let { now ->
                val dark = now.theme.isDark()
                LaunchedEffect(now.theme) { applyToSystem(now.theme) }
                LaunchedEffect(dark) {
                    val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(bars, bars)
                }
                MorsaTheme(now.colors, dark) { Content(now) }
            }
        }
    }

    /** Android remembers this and also uses it for the launch screen. */
    private fun applyToSystem(theme: Theme) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (theme) {
                Theme.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                Theme.LIGHT -> UiModeManager.MODE_NIGHT_NO
                Theme.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        isVisible = true
    }

    override fun onStop() {
        super.onStop()
        isVisible = false
    }

    private fun handle(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val uris = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterNotNull()
            else -> return
        }
        when {
            uris.isEmpty() -> toast(R.string.nothing_shared)
            intent.component?.className == COMPRESS_ALIAS -> compress(uris)
            else -> open(uris)
        }
    }

    private fun isBusy() = app.jobs.any { it.isBusy }.also { if (it) toast(R.string.busy) }

    /** Several files are the parts of one split archive. */
    private fun open(uris: List<Uri>) {
        if (uris.isEmpty() || isBusy()) return
        compressor.close()
        if (extractor.state.value is ExtractState.PartsNeeded) extractor.addParts(uris) else extractor.open(uris)
    }

    private fun compress(files: List<Uri>, folder: Uri? = null) {
        if (files.isEmpty() && folder == null || isBusy()) return
        extractor.close()
        compressor.add(files, folder)
    }

    private fun Intent.chosen(): List<Uri> {
        val several = clipData?.let { clip -> List(clip.itemCount) { clip.getItemAt(it).uri } }.orEmpty().filterNotNull()
        return several.ifEmpty { listOfNotNull(data) }
    }

    private fun pick(target: Target, otherApp: Boolean) = launch {
        if (!otherApp) {
            val launcher = if (target == Target.ARCHIVE) pickArchive else pickFiles
            launcher.launch(arrayOf("*/*"))
        } else {
            val request = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            val launcher = if (target == Target.ARCHIVE) pickArchiveElsewhere else pickFilesElsewhere
            launcher.launch(Intent.createChooser(request, null))
        }
    }

    private fun startWithPermissions() {
        val wanted = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Manifest.permission.POST_NOTIFICATIONS
            Build.VERSION.SDK_INT == Build.VERSION_CODES.Q -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            else -> null
        }
        if (wanted == null || checkSelfPermission(wanted) == PackageManager.PERMISSION_GRANTED) {
            startJob()
        } else {
            requestPermissions.launch(arrayOf(wanted))
        }
    }

    private fun copyPassword(password: String) {
        copySecret(getString(R.string.password_label), password)
        compressor.edit { if (it.password == password) it.copy(isPasswordCopied = true) else it }
        // Later versions confirm every copy themselves.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) toast(R.string.password_on_clipboard)
    }

    private fun startJob() {
        if (compressor.state.value is CompressState.Editing) compressor.start() else extractor.start(selection = extractor.selectedEntries())
    }

    private fun toast(@StringRes message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun launch(@StringRes missingApp: Int = R.string.no_file_app, block: () -> Unit) {
        try {
            block()
        } catch (_: ActivityNotFoundException) {
            toast(missingApp)
        }
    }

    private fun openFolder(intent: Intent) = launch(R.string.no_folder_app) { startActivity(intent) }

    private enum class Target { ARCHIVE, FILES }

    @Composable
    private fun Content(settings: Settings) {
        val extracting by extractor.state.collectAsState()
        val compressing by compressor.state.collectAsState()
        var inSettings by rememberSaveable { mutableStateOf(false) }
        var asking by rememberSaveable { mutableStateOf<Target?>(null) }

        fun choose(target: Target) {
            when (settings.picker) {
                Picker.ASK -> asking = target
                Picker.OTHER_APP -> pick(target, otherApp = true)
                Picker.SYSTEM -> pick(target, otherApp = false)
            }
        }

        val compression = compressing
        val extraction = extracting
        when {
            compression != CompressState.Idle -> Compression(compression) { choose(Target.FILES) }
            extraction != ExtractState.Idle -> Extraction(extraction) { choose(Target.ARCHIVE) }
            inSettings -> SettingsContent(settings) { inSettings = false }
            else -> HomeScreen(
                onExtract = { choose(Target.ARCHIVE) },
                onCompressFiles = { choose(Target.FILES) },
                onCompressFolder = { launch { pickSourceFolder.launch(null) } },
                onSettings = { inSettings = true },
            )
        }
        asking?.let { target ->
            fun answer(otherApp: Boolean) {
                asking = null
                pick(target, otherApp)
            }
            PickerDialog({ answer(false) }, { answer(true) }, { asking = null })
        }
    }

    @Composable
    private fun Extraction(state: ExtractState, chooseParts: () -> Unit) {
        BackHandler(enabled = state !is ExtractState.Running) {
            when (state) {
                is ExtractState.Opening -> extractor.cancel()
                is ExtractState.Browsing -> extractor.goUp()
                else -> extractor.close()
            }
        }
        when (state) {
            ExtractState.Idle -> Unit
            is ExtractState.Opening -> OpeningScreen(state, extractor::cancel)
            is ExtractState.PasswordNeeded -> PasswordScreen(state, extractor::submitPassword, extractor::close)
            is ExtractState.PartsNeeded -> PartsScreen(state, chooseParts, extractor::close)
            is ExtractState.Ready -> ReadyScreen(
                state = state,
                onExtract = ::startWithPermissions,
                onView = extractor::browse,
                onChangeFolder = { launch { pickExtractFolder.launch(null) } },
                onClose = extractor::close,
            )
            is ExtractState.Browsing -> ViewerScreen(
                state = state,
                onEnter = extractor::enter,
                onUp = extractor::goUp,
                onToggle = extractor::toggle,
                onClear = extractor::clearSelection,
                onExtract = ::startWithPermissions,
            )
            is ExtractState.Running -> RunningScreen(state, extractor::cancel)
            is ExtractState.Finished -> FinishedScreen(
                state = state,
                onOpenFolder = { state.viewIntent?.let(::openFolder) },
                onClose = extractor::close,
            )
            is ExtractState.Failed -> FailedScreen(state, { extractor.start(allowLarge = true) }, extractor::close)
        }
    }

    @Composable
    private fun Compression(state: CompressState, addFiles: () -> Unit) {
        BackHandler(enabled = state !is CompressState.Running) {
            when (state) {
                is CompressState.Collecting -> compressor.cancel()
                is CompressState.Failed -> compressor.backToOptions()
                else -> compressor.close()
            }
        }
        when (state) {
            CompressState.Idle -> Unit
            is CompressState.Collecting -> CollectingScreen(state, compressor::cancel)
            is CompressState.Editing -> CompressScreen(
                state.draft,
                CompressActions(
                    edit = compressor::edit,
                    addFiles = addFiles,
                    addFolder = { launch { pickSourceFolder.launch(null) } },
                    remove = compressor::remove,
                    chooseFolder = { launch { pickCompressFolder.launch(null) } },
                    resetOptions = compressor::resetOptions,
                    copyPassword = ::copyPassword,
                    start = {
                        // The screen can be a frame behind, and the archive uses the latest password.
                        (compressor.state.value as? CompressState.Editing)?.draft?.passwordToCopy?.let(::copyPassword)
                        startWithPermissions()
                    },
                    close = compressor::close,
                ),
            )
            is CompressState.Running -> CompressRunningScreen(state, compressor::cancel)
            is CompressState.Finished -> CompressFinishedScreen(
                state = state,
                onCopyPassword = ::copyPassword,
                onOpenFolder = { openFolder(state.viewIntent) },
                onClose = compressor::close,
            )
            is CompressState.Failed -> CompressFailedScreen(state, compressor::backToOptions, compressor::close)
        }
    }

    @Composable
    private fun SettingsContent(settings: Settings, onClose: () -> Unit) {
        var inAbout by rememberSaveable { mutableStateOf(false) }
        if (inAbout) {
            val version = remember { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() }
            AboutScreen(version) { inAbout = false }
            return
        }
        BackHandler(onBack = onClose)
        fun save(change: suspend () -> Unit) {
            lifecycleScope.launch { change() }
        }
        val label = remember(settings.folder) { destinationFor(this, settings.folder).label }
        val repository = app.settings
        SettingsScreen(
            settings,
            label,
            SettingsActions(
                setTheme = { save { repository.setTheme(it) } },
                setColors = { save { repository.setColors(it) } },
                setPicker = { save { repository.setPicker(it) } },
                setVerify = { save { repository.setVerify(it) } },
                chooseFolder = { launch { pickDefaultFolder.launch(null) } },
                resetFolder = { save { repository.setFolder(null) } },
                forget = { save { repository.forget(it) } },
                openAbout = { inAbout = true },
                close = onClose,
            ),
        )
    }

    companion object {
        private const val COMPRESS_ALIAS = "io.github.oloko64.morsa.CompressActivity"

        /** Whether the user can see the result without a notification. */
        @Volatile
        var isVisible = false
            private set
    }
}
