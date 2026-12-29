package dev.swipetune.app

import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Backup export/restore and lyrics import.
 * [MusicViewModel] owns [state]; this class only reads and updates it.
 */
internal class BackupActions(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppUiState>,
    private val writer: PersistenceWriter,
    private val scanner: LibraryScanner,
    private val backupManager: AppBackupManager,
    private val playbackPreferencesStore: PlaybackPreferencesStore,
    private val lyricsRepository: LyricsRepository,
) {
    fun exportBackup(uri: Uri) {
        scope.launch {
            state.update { it.copy(statusMessage = "Creating backup…", errorMessage = null) }
            runCatching {
                // The backup is produced from Room, so it must include the latest change.
                check(writer.flushSaves()) { "Couldn’t save your latest changes, so no backup was created." }
                withContext(Dispatchers.IO) { backupManager.export(uri) }
            }
                .onSuccess { state.update { it.copy(statusMessage = "Backup saved") } }
                .onFailure { error -> state.update { it.copy(statusMessage = null, errorMessage = error.message ?: "Could not create backup") } }
        }
    }

    fun importBackup(uri: Uri) {
        scope.launch {
            state.update { it.copy(statusMessage = "Checking backup…", errorMessage = null) }
            // The library state and its play history are replaced in one transaction, so the
            // play-history marker always describes the state that is stored with it.
            runCatching { writer.replaceStored { save -> backupManager.restore(uri, save) } }
                .onSuccess { restored ->
                    writer.saveAndShow(restored)
                    state.update {
                        it.copy(
                            playbackPreferences = playbackPreferencesStore.load(),
                            statusMessage = "Backup restored",
                        )
                    }
                    // Match the restored songs to this device's files right away.
                    scanner.scanDeviceLibrary(announce = false)
                }
                .onFailure { error -> state.update { it.copy(statusMessage = null, errorMessage = error.message ?: "Could not restore backup") } }
        }
    }

    fun importLyrics(uri: Uri) {
        val trackUri = state.value.nowPlayingUri ?: return
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { lyricsRepository.import(trackUri, uri) } }
                // The track can change while the file is read; only show lyrics on the song they belong to.
                .onSuccess { lines ->
                    state.update { if (it.nowPlayingUri == trackUri) it.copy(lyrics = lines, statusMessage = "Lyrics imported") else it.copy(statusMessage = "Lyrics imported") }
                }
                .onFailure { error -> state.update { it.copy(errorMessage = error.message ?: "Could not import lyrics") } }
        }
    }
}
