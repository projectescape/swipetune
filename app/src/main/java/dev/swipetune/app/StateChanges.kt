package dev.swipetune.app

/**
 * Turns two snapshots of [PersistedState] into the smallest set of Room writes.
 *
 * Every user action still produces a whole new snapshot (the reconcile, remap and review
 * functions stay pure), but only what changed reaches the database: a swipe is one decision,
 * one history row and the cursor. Unchanged parts are skipped by identity, so the check is
 * O(1) for lists an action didn't touch.
 */
internal data class StateChanges(
    /** Every song in the library, when its membership changed. Other present rows become missing. */
    val library: List<SongRef>?,
    /** Songs that are new or whose tags or edits changed. */
    val songs: List<SongRef>,
    /** Absent songs whose details are no longer kept ([PersistedState.missingSongs]). */
    val missingSongsRemoved: List<String>,
    /** Absent songs whose details are newly kept, or changed. */
    val missingSongs: List<SongRef>,
    val decisions: DecisionChanges,
    val favoritesRemoved: List<String>,
    val favoritesAdded: List<String>,
    val playlistsRemoved: List<String>,
    val playlists: List<PlaylistChange>,
    val queue: ListEdit<String>?,
    val history: ListEdit<ReviewEntry>?,
    val session: LibrarySession?,
    val appearance: AppearanceSettings?,
) {
    val isEmpty: Boolean
        get() = library == null && songs.isEmpty() && missingSongsRemoved.isEmpty() && missingSongs.isEmpty() && decisions.removed.isEmpty() && decisions.upserted.isEmpty() &&
            favoritesRemoved.isEmpty() && favoritesAdded.isEmpty() && playlistsRemoved.isEmpty() &&
            playlists.isEmpty() && queue == null && history == null && session == null && appearance == null
}

/** Rows at positions from [keep] onward are replaced by [tail]. Appending or popping one entry touches one row. */
internal data class ListEdit<T>(val keep: Int, val tail: List<T>)

internal data class PlaylistChange(val playlist: UserPlaylist, val position: Int, val items: ListEdit<String>?)

internal data class LibrarySession(
    val folderUri: String?,
    val mediaStoreVersion: String?,
    val reviewFolderName: String?,
    val swipeCursor: Int,
)

internal data class AppearanceSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val artworkAtmosphere: Boolean = true,
    val expressiveMotion: Boolean = true,
    val compactLibraryRows: Boolean = false,
    val albumSort: AlbumSort = AlbumSort.TRACK,
)

internal val PersistedState.session get() = LibrarySession(folderUri, mediaStoreVersion, reviewFolderName, swipeCursor)

internal val PersistedState.appearance
    get() = AppearanceSettings(themeMode, dynamicColor, artworkAtmosphere, expressiveMotion, compactLibraryRows, albumSort)

internal fun PersistedState.with(appearance: AppearanceSettings) = copy(
    themeMode = appearance.themeMode,
    dynamicColor = appearance.dynamicColor,
    artworkAtmosphere = appearance.artworkAtmosphere,
    expressiveMotion = appearance.expressiveMotion,
    compactLibraryRows = appearance.compactLibraryRows,
    albumSort = appearance.albumSort,
)

internal fun <T> listEdit(before: List<T>, after: List<T>): ListEdit<T>? {
    if (before === after) return null
    val shared = minOf(before.size, after.size)
    var keep = 0
    while (keep < shared && before[keep] == after[keep]) keep++
    if (keep == before.size && keep == after.size) return null
    return ListEdit(keep, after.subList(keep, after.size).toList())
}

internal fun stateChanges(before: PersistedState, after: PersistedState): StateChanges {
    var library: List<SongRef>? = null
    var songs = emptyList<SongRef>()
    if (before.songs !== after.songs) {
        val old = before.songs.associateBy(SongRef::uri)
        songs = after.songs.filter { old[it.uri] != it }
        if (after.songs.mapTo(hashSetOf(), SongRef::uri) != old.keys) library = after.songs
    }
    var missingRemoved = emptyList<String>()
    var missing = emptyList<SongRef>()
    if (before.missingSongs !== after.missingSongs || before.songs !== after.songs) {
        val old = before.missingSongs.associateBy(SongRef::uri)
        // A song is either in the library or absent. A file listing it as both keeps it in the library.
        val present = after.songs.mapTo(hashSetOf(), SongRef::uri)
        val absent = after.missingSongs.filterNot { it.uri in present }
        val kept = absent.mapTo(hashSetOf(), SongRef::uri)
        missingRemoved = old.keys.filterNot(kept::contains)
        missing = absent.filter { old[it.uri] != it }
    }
    val decisions = if (before.decisions === after.decisions) DecisionChanges(emptyList(), emptyMap())
        else decisionChanges(before.decisions, after.decisions)
    val sameFavorites = before.favorites === after.favorites
    val playlists = if (before.playlists === after.playlists) emptyList() else playlistChanges(before.playlists, after.playlists)
    val afterIds = after.playlists.mapTo(hashSetOf(), UserPlaylist::id)
    return StateChanges(
        library = library,
        songs = songs,
        missingSongsRemoved = missingRemoved,
        missingSongs = missing,
        decisions = decisions,
        favoritesRemoved = if (sameFavorites) emptyList() else before.favorites.filterNot(after.favorites::contains),
        favoritesAdded = if (sameFavorites) emptyList() else after.favorites.filterNot(before.favorites::contains),
        playlistsRemoved = if (before.playlists === after.playlists) emptyList()
            else before.playlists.map(UserPlaylist::id).filterNot(afterIds::contains).distinct(),
        playlists = playlists,
        queue = listEdit(before.swipeOrder, after.swipeOrder),
        history = listEdit(before.history, after.history),
        session = after.session.takeIf { it != before.session },
        appearance = after.appearance.takeIf { it != before.appearance },
    )
}

private fun playlistChanges(before: List<UserPlaylist>, after: List<UserPlaylist>): List<PlaylistChange> {
    val old = before.withIndex().associateBy { it.value.id }
    return after.mapIndexedNotNull { position, playlist ->
        val previous = old[playlist.id]
        when {
            previous == null -> PlaylistChange(playlist, position, ListEdit(0, playlist.songUris))
            previous.value == playlist && previous.index == position -> null
            else -> PlaylistChange(playlist, position, listEdit(previous.value.songUris, playlist.songUris))
        }
    }
}
