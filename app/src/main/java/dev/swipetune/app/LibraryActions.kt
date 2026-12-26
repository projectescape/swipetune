package dev.swipetune.app

internal enum class LibraryView(val label: String) {
    SONGS("Songs"), PLAYLISTS("Playlists"), ALBUMS("Albums"), ARTISTS("Artists"),
    FAVORITES("Favorites"), FOLDERS("Folders"), GENRES("Genres"), HISTORY("History")
}

internal enum class LibrarySort(val label: String) { TITLE("Title"), ARTIST("Artist"), ALBUM("Album") }

internal fun songCount(size: Int) = if (size == 1) "1 song" else "$size songs"

internal fun SongRef.matches(query: String) = query.isBlank() ||
    title.contains(query, true) || artist.contains(query, true) || album.contains(query, true) ||
    genre.contains(query, true) || folderName.contains(query, true)

internal fun tagNumber(value: String?): Int =
    value?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: 0

// Older MediaStore providers pack the disc and track into one integer, e.g. 2003.
internal fun albumPosition(packed: Int, trackTag: String?, discTag: String?): Pair<Int, Int> {
    val legacy = packed.coerceAtLeast(0)
    val track = tagNumber(trackTag).takeIf { it > 0 } ?: (legacy % 1000)
    val disc = tagNumber(discTag).takeIf { it > 0 } ?: (legacy / 1000)
    return track to disc
}

private val byTitle = compareBy<SongRef, String>(String.CASE_INSENSITIVE_ORDER, SongRef::title)
    .thenBy(SongRef::uri)
private val byArtist = compareBy<SongRef, String>(String.CASE_INSENSITIVE_ORDER, SongRef::artist)
    .then(byTitle)

private fun albumOrder(sort: AlbumSort): Comparator<SongRef> = when (sort) {
    AlbumSort.TITLE -> byTitle
    AlbumSort.ARTIST -> byArtist
    AlbumSort.TRACK, AlbumSort.TRACK_DESC -> {
        val numbered = compareBy<SongRef>({ it.discNumber.coerceAtLeast(1) }, SongRef::trackNumber)
        val direction = if (sort == AlbumSort.TRACK_DESC) numbered.reversed() else numbered
        Comparator<SongRef> { a, b ->
            when {
                a.trackNumber <= 0 && b.trackNumber <= 0 -> 0
                a.trackNumber <= 0 -> 1
                b.trackNumber <= 0 -> -1
                else -> direction.compare(a, b)
            }
        }.then(byTitle)
    }
}

internal fun librarySongsForView(
    visibleSongs: List<SongRef>,
    favorites: Set<String>,
    recentHistory: List<HistorySummary>,
    query: String,
    sort: LibrarySort,
    view: LibraryView,
    albumSort: AlbumSort = AlbumSort.TRACK,
): List<SongRef> {
    val source = when (view) {
        LibraryView.FAVORITES -> visibleSongs.filter { it.uri in favorites }
        LibraryView.HISTORY -> {
            val byUri = visibleSongs.associateBy(SongRef::uri)
            recentHistory.mapNotNull { byUri[it.trackUri] }
        }
        LibraryView.PLAYLISTS -> return emptyList()
        else -> visibleSongs
    }
    val term = query.trim()
    val songs = if (term.isEmpty()) source else source.filter { it.matches(term) }
    if (view == LibraryView.HISTORY) return songs
    return when (if (view == LibraryView.ALBUMS) LibrarySort.ALBUM else sort) {
        LibrarySort.TITLE -> songs.sortedWith(byTitle)
        LibrarySort.ARTIST -> songs.sortedWith(byArtist)
        LibrarySort.ALBUM -> songs.sortedWith(compareBy<SongRef, String>(String.CASE_INSENSITIVE_ORDER, SongRef::album)
            .then(albumOrder(if (view == LibraryView.ALBUMS) albumSort else AlbumSort.TRACK)))
    }
}

internal fun List<UserPlaylist>.addSongs(ids: Set<String>, uris: List<String>): List<UserPlaylist> =
    map { playlist ->
        if (playlist.id !in ids) playlist else {
            val existing = playlist.songUris.toHashSet()
            playlist.copy(songUris = playlist.songUris + uris.filter(existing::add))
        }
    }

// One ordering per sort option. The pager can render an incoming page and its
// settled version in different composition slots during a single gesture.
internal class LibraryOrder(
    private val visible: List<SongRef>, private val sort: LibrarySort, private val albumSort: AlbumSort,
) {
    private val standard by lazy {
        librarySongsForView(visible, emptySet(), emptyList(), "", sort, LibraryView.SONGS)
    }
    private val albums by lazy {
        librarySongsForView(visible, emptySet(), emptyList(), "", sort, LibraryView.ALBUMS, albumSort)
    }
    private val byUri by lazy { visible.associateBy(SongRef::uri) }

    fun songs(view: LibraryView, favorites: Set<String>, history: List<HistorySummary>) = when (view) {
        LibraryView.PLAYLISTS -> emptyList()
        LibraryView.ALBUMS -> albums
        LibraryView.FAVORITES -> standard.filter { it.uri in favorites }
        LibraryView.HISTORY -> history.mapNotNull { byUri[it.trackUri] }
        else -> standard
    }
}
