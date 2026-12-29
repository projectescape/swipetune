package dev.swipetune.app

import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Favorites and user playlists, including M3U import/export.
 * [MusicViewModel] owns [state]; this class only reads and updates it.
 */
internal class PlaylistActions(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppUiState>,
    private val writer: PersistenceWriter,
    private val m3uManager: M3uPlaylistManager,
) {
    fun saveQueueAsPlaylist(name: String) {
        val cleanName = name.trim()
        val uris = state.value.playbackQueue.distinct()
        if (cleanName.isBlank() || uris.isEmpty()) return
        val current = state.value.toPersisted()
        if (current.playlists.any { it.name.equals(cleanName, true) }) {
            state.update { it.copy(errorMessage = "You already have a playlist with this name.") }
            return
        }
        writer.saveAndShow(current.copy(playlists = current.playlists + UserPlaylist(UUID.randomUUID().toString(), cleanName, uris)))
        state.update { it.copy(statusMessage = "Saved $cleanName in Playlists") }
    }

    fun addFavorites(selected: Set<String>) {
        val current = state.value.toPersisted()
        writer.saveAndShow(current.copy(favorites = current.favorites + selected))
    }

    fun toggleFavorite(song: SongRef) {
        val current = state.value.toPersisted()
        val favorites = if (song.uri in current.favorites) current.favorites - song.uri else current.favorites + song.uri
        writer.saveAndShow(current.copy(favorites = favorites))
    }

    fun createPlaylist(name: String): String? {
        val cleanName = name.trim()
        val current = state.value.toPersisted()
        if (cleanName.isBlank() || current.playlists.any { it.name.equals(cleanName, true) }) return null
        val playlist = UserPlaylist(UUID.randomUUID().toString(), cleanName)
        writer.saveAndShow(current.copy(playlists = current.playlists + playlist))
        return playlist.id
    }

    fun deletePlaylist(id: String) {
        if (id == ACCEPTED_PLAYLIST_ID || id == REJECTED_PLAYLIST_ID) return
        val current = state.value.toPersisted()
        writer.saveAndShow(current.copy(playlists = current.playlists.filterNot { it.id == id }))
    }

    fun addToPlaylists(ids: Set<String>, uris: List<String>, newName: String) {
        val current = state.value.toPersisted()
        val playable = state.value.visibleSongs.mapTo(hashSetOf(), SongRef::uri)
        val songs = uris.filter(playable::contains).distinct()
        if (songs.isEmpty()) return
        val updated = current.playlists.addSongs(ids, songs)
        val name = newName.trim()
        val result = if (name.isEmpty()) updated else updated + UserPlaylist(UUID.randomUUID().toString(), name, songs)
        val destinations = result.filter { it.id in ids || it.id == result.last().id && name.isNotEmpty() }
        if (result != current.playlists) writer.saveAndShow(current.copy(playlists = result))
        val label = destinations.singleOrNull()?.name ?: "${destinations.size} playlists"
        state.update { it.copy(statusMessage = if (result == current.playlists) "Already added" else "Added to $label") }
    }

    fun removeFromPlaylist(playlistId: String, song: SongRef) {
        val current = state.value.toPersisted()
        writer.saveAndShow(
            current.copy(
                playlists = current.playlists.map { playlist ->
                    if (playlist.id == playlistId) playlist.copy(songUris = playlist.songUris - song.uri) else playlist
                },
            ),
        )
    }

    fun movePlaylistSong(playlistId: String, fromIndex: Int, toIndex: Int) {
        val current = state.value.toPersisted()
        writer.saveAndShow(current.copy(playlists = current.playlists.map { playlist ->
            if (playlist.id != playlistId || fromIndex !in playlist.songUris.indices || toIndex !in playlist.songUris.indices) playlist
            else playlist.copy(songUris = playlist.songUris.toMutableList().apply { add(toIndex, removeAt(fromIndex)) })
        }))
    }

    fun duplicatePlaylist(playlistId: String) {
        val current = state.value.toPersisted()
        val source = current.playlists.firstOrNull { it.id == playlistId } ?: return
        writer.saveAndShow(
            current.copy(
                playlists = current.playlists + source.copy(
                    id = UUID.randomUUID().toString(),
                    name = "${source.name} copy",
                ),
            ),
        )
    }

    fun quickFillPlaylist(playlistId: String) {
        val current = state.value.toPersisted()
        val source = current.playlists.firstOrNull { it.id == playlistId } ?: return
        val existing = source.songUris.toSet()
        val visible = state.value.visibleSongs
        val existingSongs = visible.filter { it.uri in existing }
        val artists = existingSongs.map { it.artist }.toSet()
        val albums = existingSongs.map { it.album }.toSet()
        val additions = visible.asSequence()
            .filter { it.uri !in existing && (it.artist in artists || it.album in albums) }
            .map(SongRef::uri)
            .take(25)
            .toList()
        if (additions.isEmpty()) state.update { it.copy(statusMessage = "No more songs by these artists or from these albums") }
        else addToPlaylists(setOf(playlistId), additions, newName = "")
    }

    fun setPlaylistCover(playlistId: String, uri: Uri) {
        val current = state.value.toPersisted()
        writer.saveAndShow(current.copy(playlists = current.playlists.map {
            if (it.id == playlistId) it.copy(coverUri = uri.toString()) else it
        }))
    }

    fun exportPlaylist(playlistId: String, destination: Uri) {
        val snapshot = state.value
        val playlist = snapshot.playlists.firstOrNull { it.id == playlistId } ?: return
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { m3uManager.export(destination, playlist, snapshot.songs) } }
                .onSuccess { state.update { it.copy(statusMessage = "Playlist exported") } }
                .onFailure { error -> state.update { it.copy(errorMessage = error.message ?: "Could not export playlist") } }
        }
    }

    fun importPlaylist(source: Uri) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { m3uManager.import(source, state.value.songs) } }
                .onSuccess { (name, uris) ->
                    val current = state.value.toPersisted()
                    // Same uniqueness rule as createPlaylist, but suffix instead of refusing the import.
                    val unique = M3uPaths.uniqueName(name.trim(), current.playlists.map(UserPlaylist::name))
                    writer.saveAndShow(current.copy(playlists = current.playlists + UserPlaylist(UUID.randomUUID().toString(), unique, uris)))
                    state.update { it.copy(statusMessage = "Imported ${uris.size} songs") }
                }
                .onFailure { error -> state.update { it.copy(errorMessage = error.message ?: "Could not import playlist") } }
        }
    }
}
