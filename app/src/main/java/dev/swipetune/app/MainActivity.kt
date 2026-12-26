package dev.swipetune.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel by viewModels<MusicViewModel>()

    private var foregroundJob: Job? = null

    companion object { const val EDIT_ACCEPTED = "dev.swipetune.EDIT_ACCEPTED" }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        editAccepted(intent)
    }

    private fun editAccepted(intent: Intent) {
        val uri = intent.getStringExtra(EDIT_ACCEPTED) ?: return
        intent.removeExtra(EDIT_ACCEPTED)
        lifecycleScope.launch {
            viewModel.awaitLibrary()
            if (viewModel.improvements.state.value.uri == uri) return@launch
            viewModel.state.value.acceptedSongs.firstOrNull { it.uri == uri }?.let { viewModel.improvements.details(it) }
        }
    }

    private val audioPermission: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        editAccepted(intent)
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            ExpressiveSwipeTuneTheme(state.themeMode, state.dynamicColor) {
                val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    if (granted) {
                        viewModel.startObservingDeviceLibrary()
                        viewModel.scanDeviceLibrary()
                    } else viewModel.onAudioPermissionDenied()
                }
                val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                    uri ?: return@rememberLauncherForActivityResult
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                    }
                    viewModel.loadFolder(uri)
                }
                val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
                    viewModel.completeDeleteRequest(result.resultCode == Activity.RESULT_OK)
                }
                LaunchedEffect(Unit) {
                    viewModel.awaitLibrary()
                    if (ContextCompat.checkSelfPermission(this@MainActivity, audioPermission) != PackageManager.PERMISSION_GRANTED) {
                        permissionLauncher.launch(audioPermission)
                    }
                }
                LaunchedEffect(viewModel) {
                    viewModel.deleteRequests.collect { intentSender ->
                        deleteLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                    }
                }
                ExpressiveSwipeTuneApp(viewModel, onChooseFolder = { folderPicker.launch(null) })
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.setVisible(true)
        foregroundJob = lifecycleScope.launch {
            viewModel.awaitLibrary()
            if (ContextCompat.checkSelfPermission(this@MainActivity, audioPermission) == PackageManager.PERMISSION_GRANTED) {
                viewModel.onAppForeground()
            }
        }
    }

    override fun onStop() {
        foregroundJob?.cancel()
        viewModel.setVisible(false)
        viewModel.stopObservingDeviceLibrary()
        super.onStop()
    }
}

