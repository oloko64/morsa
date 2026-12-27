package io.github.oloko64.morsa

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.oloko64.morsa.extract.ExtractState
import io.github.oloko64.morsa.ui.FailedScreen
import io.github.oloko64.morsa.ui.FinishedScreen
import io.github.oloko64.morsa.ui.HomeScreen
import io.github.oloko64.morsa.ui.MorsaTheme
import io.github.oloko64.morsa.ui.OpeningScreen
import io.github.oloko64.morsa.ui.PasswordScreen
import io.github.oloko64.morsa.ui.ReadyScreen
import io.github.oloko64.morsa.ui.RunningScreen

class MainActivity : ComponentActivity() {
    private val extractor by lazy { (application as MorsaApplication).extractor }

    private val pickArchive = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::open) }
    private val pickWithOtherApp = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        it.data?.data?.let(::open)
    }
    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let(extractor::chooseFolder)
    }

    // Extraction starts whatever the answer is: without notifications it only loses the progress notification.
    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        extractor.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { MorsaTheme { Content() } }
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
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            else -> null
        }
        uri?.let(::open)
    }

    private fun open(uri: Uri) {
        if (!extractor.open(uri)) Toast.makeText(this, R.string.busy, Toast.LENGTH_LONG).show()
    }

    private fun chooseWithOtherApp() {
        val request = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
        launch { pickWithOtherApp.launch(Intent.createChooser(request, null)) }
    }

    private fun extract() {
        val wanted = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Manifest.permission.POST_NOTIFICATIONS
            Build.VERSION.SDK_INT == Build.VERSION_CODES.Q -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            else -> null
        }
        if (wanted == null || checkSelfPermission(wanted) == PackageManager.PERMISSION_GRANTED) {
            extractor.start()
        } else {
            requestPermissions.launch(arrayOf(wanted))
        }
    }

    private fun launch(@StringRes missingApp: Int = R.string.no_file_app, block: () -> Unit) {
        try {
            block()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, missingApp, Toast.LENGTH_LONG).show()
        }
    }

    @Composable
    private fun Content() {
        val state by extractor.state.collectAsState()
        BackHandler(enabled = state !is ExtractState.Idle && state !is ExtractState.Running) {
            if (state is ExtractState.Opening) extractor.cancel() else extractor.close()
        }
        when (val now = state) {
            ExtractState.Idle -> HomeScreen(
                onChoose = { launch { pickArchive.launch(arrayOf("*/*")) } },
                onChooseWithOtherApp = ::chooseWithOtherApp,
            )
            is ExtractState.Opening -> OpeningScreen(now, extractor::cancel)
            is ExtractState.PasswordNeeded -> PasswordScreen(now, extractor::submitPassword, extractor::close)
            is ExtractState.Ready -> ReadyScreen(
                state = now,
                onExtract = ::extract,
                onChangeFolder = { launch { pickFolder.launch(null) } },
                onClose = extractor::close,
            )
            is ExtractState.Running -> RunningScreen(now, extractor::cancel)
            is ExtractState.Finished -> FinishedScreen(
                state = now,
                onOpenFolder = { launch(R.string.no_folder_app) { startActivity(now.viewIntent) } },
                onClose = extractor::close,
            )
            is ExtractState.Failed -> FailedScreen(now, { extractor.start(allowLarge = true) }, extractor::close)
        }
    }

    companion object {
        /** Whether the user can see the result without a notification. */
        @Volatile
        var isVisible = false
            private set
    }
}
