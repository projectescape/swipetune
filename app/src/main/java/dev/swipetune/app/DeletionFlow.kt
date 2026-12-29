package dev.swipetune.app

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Deletes song files: directly where SwipeTune may, otherwise through Android's confirmation
 * dialog ([deleteRequests]). Blocked until the library has been matched to this device's MediaStore.
 * [MusicViewModel] owns [state]; this class only reads and updates it.
 */
internal class DeletionFlow(
    private val application: Application,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppUiState>,
    private val repository: MusicRepository,
    private val writer: PersistenceWriter,
    private val playback: PlaybackController,
    private val scanner: LibraryScanner,
) {
    private val _deleteRequests = Channel<IntentSender>(Channel.BUFFERED)
    val deleteRequests = _deleteRequests.receiveAsFlow()
    private var pendingDeletion: PendingDeletion? = null

    fun requestDeleteSongs(songs: List<SongRef>) {
        if (state.value.isDeleting || songs.isEmpty()) return
        scope.launch {
            // MediaStore.getVersion is a call into another process; keep it off the main thread.
            if (state.value.mediaStoreVersion != withContext(Dispatchers.IO) { repository.mediaStoreVersion() }) {
                // Restored or rebuilt state hasn't been matched to this device's files yet.
                state.update { it.copy(errorMessage = "SwipeTune is still matching your library to the files on this device. Try again after the scan.") }
                scanner.scanDeviceLibrary(announce = true)
                return@launch
            }
            val distinct = songs.distinctBy(SongRef::uri)
            state.update { it.copy(isDeleting = true, statusMessage = "Preparing deletion…", errorMessage = null) }
            val direct = withContext(Dispatchers.IO) {
                distinct.filter(repository::canDeleteDirectly).filter(repository::deleteDocument)
            }
            val directlyDeletedUris = direct.mapTo(hashSetOf(), SongRef::uri)
            val remaining = distinct.filterNot { it.uri in directlyDeletedUris }
            if (remaining.isEmpty()) {
                finishDeletion(direct, distinct.size)
                return@launch
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val intentSender = runCatching {
                    MediaStore.createDeleteRequest(
                        application.contentResolver,
                        remaining.map { Uri.parse(it.uri) },
                    ).intentSender
                }.getOrNull()
                if (intentSender != null) {
                    pendingDeletion = PendingDeletion(remaining, direct, distinct.size)
                    state.update { it.copy(statusMessage = "Confirm deletion with Android") }
                    _deleteRequests.send(intentSender)
                    return@launch
                }
            }

            val legacyDeleted = withContext(Dispatchers.IO) { remaining.filter(repository::deleteMediaStore) }
            finishDeletion(direct + legacyDeleted, distinct.size)
        }
    }

    fun completeDeleteRequest(approved: Boolean) {
        val pending = pendingDeletion ?: return
        pendingDeletion = null
        if (approved) {
            finishDeletion(pending.directlyDeleted + pending.awaitingApproval, pending.requestedCount)
        } else {
            finishDeletion(pending.directlyDeleted, pending.requestedCount, canceled = true)
        }
    }

    private fun finishDeletion(deleted: List<SongRef>, requestedCount: Int, canceled: Boolean = false) {
        val deletedUris = deleted.mapTo(hashSetOf(), SongRef::uri)
        val deletedCurrentTrack = state.value.nowPlayingUri in deletedUris
        val current = state.value.toPersisted()
        writer.saveAndShow(
            current.copy(
                swipeCursor = current.swipeOrder.take(current.swipeCursor).count { it !in deletedUris },
                songs = current.songs.filterNot { it.uri in deletedUris },
                decisions = current.decisions.filterKeys { it !in deletedUris },
                swipeOrder = current.swipeOrder.filterNot { it in deletedUris },
                history = current.history.filterNot { it.uri in deletedUris },
                favorites = current.favorites.filterNot { it in deletedUris }.toSet(),
                playlists = current.playlists.map { playlist ->
                    playlist.copy(songUris = playlist.songUris.filterNot { it in deletedUris })
                },
            ),
        )
        if (deletedCurrentTrack) {
            playback.player?.stop()
            playback.player?.clearMediaItems()
            playback.clearNowPlaying()
        }
        state.update {
            it.copy(
                isDeleting = false,
                statusMessage = when {
                    canceled && deleted.isEmpty() -> "Deletion canceled"
                    canceled -> "Deleted ${deleted.size} files; remaining deletion canceled"
                    deleted.size == requestedCount -> "Deleted ${deleted.size} ${if (deleted.size == 1) "file" else "files"}"
                    else -> "Deleted ${deleted.size} of $requestedCount files"
                },
            )
        }
    }
}

private data class PendingDeletion(
    val awaitingApproval: List<SongRef>,
    val directlyDeleted: List<SongRef>,
    val requestedCount: Int,
)
