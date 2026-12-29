package dev.swipetune.app

import android.graphics.Bitmap

data class SongRef(
    val uri: String,
    val fileName: String,
    val title: String = fileName.substringBeforeLast('.'),
    val artist: String = "Unknown artist",
    val album: String = "Unknown album",
    val folderName: String = "Music",
    val genre: String = "Uncategorized",
    val durationMs: Long = 0,
    val trackNumber: Int = 0,
    val discNumber: Int = 0,
    val edit: SongEdit? = null,
    /** The album's credited artist (ALBUMARTIST tag). Blank when the file doesn't carry one. */
    val albumArtist: String = "",
)

/**
 * Identifies an album. Two albums with the same title by different album artists stay apart;
 * a compilation stays together because its tracks share one album artist. Without an
 * album-artist tag, albums are grouped by title alone.
 */
internal fun albumKey(album: String, albumArtist: String) = "${album.trim().lowercase()}|${albumArtist.trim().lowercase()}"

internal val SongRef.albumGroupKey get() = albumKey(album, albumArtist)

data class TrackMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val artwork: Bitmap? = null,
)

enum class ReviewDecision { KEPT, REJECTED }

enum class AlbumSort { TRACK, TRACK_DESC, TITLE, ARTIST }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class RepeatMode { OFF, ALL, ONE }

data class ReviewEntry(
    val uri: String,
    val decision: ReviewDecision,
)

data class UserPlaylist(
    val id: String,
    val name: String,
    val songUris: List<String> = emptyList(),
    val coverUri: String? = null,
)

const val ACCEPTED_PLAYLIST_ID = "swipetune:review:accepted"
const val REJECTED_PLAYLIST_ID = "swipetune:review:rejected"

data class PersistedState(
    val folderUri: String? = null,
    val songs: List<SongRef> = emptyList(),
    val decisions: Map<String, ReviewDecision> = emptyMap(),
    val swipeOrder: List<String> = emptyList(),
    val swipeCursor: Int = 0,
    val history: List<ReviewEntry> = emptyList(),
    val reviewFolderName: String? = null,
    val favorites: Set<String> = emptySet(),
    val playlists: List<UserPlaylist> = emptyList(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val artworkAtmosphere: Boolean = true,
    val expressiveMotion: Boolean = true,
    val compactLibraryRows: Boolean = false,
    val albumSort: AlbumSort = AlbumSort.TRACK,
    /** MediaStore database the saved content:// IDs belong to. IDs from another database mean other files. */
    val mediaStoreVersion: String? = null,
    /** Details of absent songs that still carry user data, so the file can be checked before that data is applied again. */
    val missingSongs: List<SongRef> = emptyList(),
)

data class AppUiState(
    val folderUri: String? = null,
    val songs: List<SongRef> = emptyList(),
    val decisions: Map<String, ReviewDecision> = emptyMap(),
    val swipeOrder: List<String> = emptyList(),
    val swipeCursor: Int = 0,
    val history: List<ReviewEntry> = emptyList(),
    val reviewFolderName: String? = null,
    val isScanning: Boolean = false,
    val isDeleting: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    /** Kept apart from transient messages so scans can't clear it before the user has read it. */
    val recoveryNotice: String? = null,
    val nowPlayingUri: String? = null,
    val metadata: TrackMetadata? = null,
    val isPlaying: Boolean = false,
    val queueIndex: Int = -1,
    val canUndoQueue: Boolean = false,
    val durationMs: Long = 0,
    val favorites: Set<String> = emptySet(),
    val playlists: List<UserPlaylist> = emptyList(),
    val playbackQueue: List<String> = emptyList(),
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val artworkAtmosphere: Boolean = true,
    val expressiveMotion: Boolean = true,
    val compactLibraryRows: Boolean = false,
    val albumSort: AlbumSort = AlbumSort.TRACK,
    val mediaStoreVersion: String? = null,
    val missingSongs: List<SongRef> = emptyList(),
    val playbackPreferences: PlaybackPreferences = PlaybackPreferences(),
    val recentHistory: List<HistorySummary> = emptyList(),
    val lyrics: List<LyricLine> = emptyList(),
    val selectedSongUris: Set<String> = emptySet(),
) {
    val visibleSongs: List<SongRef> by lazy(LazyThreadSafetyMode.PUBLICATION) { songs.filter { decisions[it.uri] != ReviewDecision.REJECTED } }

    val rejectedSongs: List<SongRef> by lazy(LazyThreadSafetyMode.PUBLICATION) { songs.filter { decisions[it.uri] == ReviewDecision.REJECTED } }

    val acceptedSongs: List<SongRef> by lazy(LazyThreadSafetyMode.PUBLICATION) { songs.filter { decisions[it.uri] == ReviewDecision.KEPT } }

    val currentSwipeSong: SongRef? by lazy(LazyThreadSafetyMode.PUBLICATION) { swipeOrder.getOrNull(swipeCursor)?.let { uri -> songs.firstOrNull { it.uri == uri } } }

    val reviewedCount: Int get() = decisions.size

    val nowPlayingSong: SongRef? by lazy(LazyThreadSafetyMode.PUBLICATION) { songs.firstOrNull { it.uri == nowPlayingUri } }

    fun isFavorite(song: SongRef): Boolean = song.uri in favorites
}
