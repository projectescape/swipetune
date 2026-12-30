package dev.swipetune.app

/**
 * Applies a fresh scan to the saved library.
 *
 * A scan only tells us what is reachable right now. Permission can be revoked,
 * an SD card can be unmounted and MediaStore can be mid-rebuild, so a song that
 * is absent from one scan is not proof that it was deleted. Favorites, review
 * decisions and playlist entries for absent songs are kept: the UI resolves
 * them through the current library, so they stay hidden until the song returns.
 * Their song details are kept too, in [PersistedState.missingSongs], so the file
 * can be checked when it returns or after a restore. Songs deleted from inside
 * SwipeTune are pruned explicitly by the deletion flow.
 */
internal fun reconcileLibrary(
    saved: PersistedState,
    songs: List<SongRef>,
    folderUri: String?,
    mediaStoreVersion: String? = saved.mediaStoreVersion,
): PersistedState {
    val old = if (idsTrusted(saved, mediaStoreVersion)) dropChangedReturns(saved, songs) else remapToScan(saved, songs)
    val validUris = songs.mapTo(hashSetOf(), SongRef::uri)
    val scopedSongs = songs.filter { it.inReviewScope(old.reviewFolderName) }
    val scopedUris = scopedSongs.mapTo(hashSetOf(), SongRef::uri)
    val reviewedPrefix = old.swipeOrder.take(old.swipeCursor).filter(validUris::contains)
    val remaining = old.swipeOrder.drop(old.swipeCursor)
        .filter { it in validUris && it !in old.decisions && it in scopedUris }
    val additions = ReviewQueue.create(scopedSongs, old.decisions).filterNot(remaining.toHashSet()::contains)
    val referenced = old.referencedUris()
    return old.copy(
        folderUri = folderUri,
        songs = songs,
        missingSongs = (old.songs + old.missingSongs).distinctBy(SongRef::uri)
            .filter { it.uri !in validUris && it.uri in referenced },
        swipeOrder = reviewedPrefix + remaining + additions,
        swipeCursor = reviewedPrefix.size,
        history = old.history.filter { it.uri in validUris },
        mediaStoreVersion = mediaStoreVersion,
    )
}

/** Saved IDs belong to this exact MediaStore database. Anything else is checked file by file. */
internal fun idsTrusted(saved: PersistedState, mediaStoreVersion: String?) =
    saved.mediaStoreVersion != null && saved.mediaStoreVersion == mediaStoreVersion

/**
 * Where saved data belongs in a scan of a MediaStore database the saved IDs may not belong to.
 *
 * Rejections can get a file deleted, so only [verified] places may carry one. A [weak] place matched
 * on the file name with nothing independent to back it up; its rejection is dropped so the song
 * goes back to review, but lower-risk data may follow it. Lower-risk data
 * (favorites, playlist entries, Kept marks, the review queue, listening history) may also keep a
 * reference we have no details to check, but only while the IDs demonstrably still describe the
 * same files.
 */
internal class UriRemap(
    /** Saved URI to the scanned URI holding the same file, or to itself for an absent song whose details are kept. */
    val verified: Map<String, String>,
    /** Saved URI to the scanned URI that only the file name (and default title) ties it to. */
    private val weak: Map<String, String>,
    /** Saved URIs whose song details are known. These are placed by checking the file, never by ID alone. */
    private val known: Set<String>,
    /** The saved version is unknown and the comparable IDs still describe the same files. */
    private val trustIds: Boolean,
) {
    private val targets = verified.values.toHashSet() + weak.values

    fun rejection(uri: String): String? = verified[uri]

    fun other(uri: String): String? = verified[uri] ?: weak[uri] ?: uri.takeIf { trustIds && it !in known && it !in targets }
}

/**
 * Matches saved songs to the files in [scanned]. Used after a restore onto another phone,
 * Android Auto Backup, a MediaStore rebuild, or the first launch after upgrading: there,
 * `content://media/.../123` may now be a different file.
 *
 * A saved song (from [PersistedState.songs] or [PersistedState.missingSongs]) is placed on:
 * - its own URI, when that is still the same file: same file name and no conflicting tags or length;
 * - otherwise the one scanned song with the same file name or the same original title and known
 *   artist, after dropping candidates whose tags or length conflict. Two or more candidates, or two
 *   saved songs claiming one file: nothing is placed.
 *
 * A file name such as `01.mp3` is often shared by unrelated files, and an untagged file's title
 * is its file name. So a place is only [UriRemap.verified] when something independent of the file
 * name agrees as well: a known artist, a known album, or a length both sides know. Otherwise it is
 * weak and never carries a rejection. The exception is a song still on its own ID when the saved
 * version is unknown and the IDs demonstrably still describe the same files.
 *
 * Absent saved songs keep their place and details only when the saved version is unknown and at
 * least 90% of comparable IDs still hold the same file. When the saved version is known and
 * differs, MediaStore reassigned its IDs and nothing is kept by ID.
 */
internal fun remapMapping(old: PersistedState, scanned: List<SongRef>): UriRemap {
    val byUri = scanned.associateBy(SongRef::uri)
    val byFile = scanned.groupBy { it.fileName.lowercase() }
    val byTags = scanned.filter(::hasTagIdentity).groupBy(::tagKey)
    val saved = (old.songs + old.missingSongs).distinctBy(SongRef::uri)
    val savedByUri = saved.associateBy(SongRef::uri)
    val present = saved.filter { it.uri in byUri }
    val consistent = present.count { sameFile(it, byUri.getValue(it.uri)) }
    // Older versions dropped data for absent songs, so with no saved version (the upgrade case) there
    // is little to keep. A tiny sample can pass this test, so it never admits an unchecked rejection.
    val trustIds = old.mediaStoreVersion == null && present.isNotEmpty() && consistent * 10 >= present.size * 9

    val candidates = mutableMapOf<String, String>()
    for (song in saved) {
        val direct = byUri[song.uri]
        val target = if (direct != null && sameFile(song, direct)) direct else {
            val named = byFile[song.fileName.lowercase()].orEmpty()
            val tagged = if (hasTagIdentity(song)) byTags[tagKey(song)].orEmpty() else emptyList()
            (named + tagged).distinctBy(SongRef::uri).filterNot { conflicts(song, it) }.singleOrNull()
        }
        if (target != null) candidates[song.uri] = target.uri
    }
    // Two saved songs claiming one file is ambiguous. Drop both rather than guess.
    val claimed = candidates.values.groupingBy { it }.eachCount()
    val unique = candidates.filterValues { claimed.getValue(it) == 1 }
    // With no saved version, a library where the IDs still hold vouches for a song left on its own ID.
    val (strong, weak) = unique.entries.partition { (from, to) ->
        (trustIds && from == to) || corroborated(savedByUri.getValue(from), byUri.getValue(to))
    }
    val verified = strong.associateTo(mutableMapOf()) { it.key to it.value }
    if (trustIds) {
        // Temporarily absent songs keep their data and details; the file is checked when it returns.
        saved.filter { it.uri !in byUri && it.uri !in unique }.forEach { verified[it.uri] = it.uri }
    }
    return UriRemap(verified, weak.associate { it.key to it.value }, saved.mapTo(hashSetOf(), SongRef::uri), trustIds)
}

internal fun remapToScan(old: PersistedState, scanned: List<SongRef>, remap: UriRemap = remapMapping(old, scanned)): PersistedState {
    val scannedUris = scanned.mapTo(hashSetOf(), SongRef::uri)
    return old.mapUris(remap::rejection, remap::other).copy(
        songs = scanned,
        missingSongs = (old.songs + old.missingSongs).distinctBy(SongRef::uri)
            .filter { it.uri !in scannedUris && remap.verified[it.uri] == it.uri },
    )
}

/** Listening history follows its song. Events whose song can't be placed are dropped, not credited to another file. */
internal fun remapPlayEvents(events: List<PlayEventEntity>, remap: UriRemap): List<PlayEventEntity> =
    events.mapNotNull { event -> remap.other(event.trackUri)?.let { if (it == event.trackUri) event else event.copy(trackUri = it) } }

/**
 * In-app edits are tied to one file version, so a remapped song would lose them. Move each
 * edit to the song it now matches ([moved] holds only verified matches to another URI),
 * re-stamped with that file's version ([stampOf]).
 */
internal fun carryEdits(
    saved: List<SongRef>, scanned: List<SongRef>, moved: Map<String, String>, stampOf: (String) -> String?,
): List<SongRef> {
    val editedByTarget = saved.filter { it.edit != null && moved[it.uri].let { to -> to != null && to != it.uri } }
        .associateBy { moved.getValue(it.uri) }
    if (editedByTarget.isEmpty()) return scanned
    return scanned.map { song ->
        val prior = editedByTarget[song.uri]?.takeIf { song.edit == null } ?: return@map song
        val stamp = stampOf(song.uri) ?: return@map song
        song.copy(title = prior.title, artist = prior.artist, album = prior.album,
            trackNumber = prior.trackNumber, discNumber = prior.discNumber, edit = prior.edit!!.copy(stamp = stamp))
    }
}

/** Same database: an absent song that returns as a different file loses the data it left behind. */
private fun dropChangedReturns(saved: PersistedState, scanned: List<SongRef>): PersistedState {
    val byUri = scanned.associateBy(SongRef::uri)
    val changed = saved.missingSongs.filter { song -> byUri[song.uri]?.let { !sameFile(song, it) } == true }
        .mapTo(hashSetOf(), SongRef::uri)
    if (changed.isEmpty()) return saved
    val keep = { uri: String -> uri.takeUnless(changed::contains) }
    return saved.mapUris(keep, keep).copy(missingSongs = saved.missingSongs.filterNot { it.uri in changed })
}

private fun PersistedState.mapUris(rejection: (String) -> String?, other: (String) -> String?): PersistedState {
    fun place(uri: String, decision: ReviewDecision) = if (decision == ReviewDecision.REJECTED) rejection(uri) else other(uri)
    return copy(
        decisions = buildMap { decisions.forEach { (uri, decision) -> place(uri, decision)?.let { put(it, decision) } } },
        favorites = favorites.mapNotNullTo(linkedSetOf(), other),
        playlists = playlists.map { playlist -> playlist.copy(songUris = playlist.songUris.mapNotNull(other)) },
        swipeOrder = swipeOrder.take(swipeCursor).mapNotNull(other) + swipeOrder.drop(swipeCursor).mapNotNull(other),
        swipeCursor = swipeOrder.take(swipeCursor).count { other(it) != null },
        history = history.mapNotNull { entry -> other(entry.uri)?.let { entry.copy(uri = it) } },
    )
}

private fun PersistedState.referencedUris(): Set<String> =
    decisions.keys + favorites + playlists.flatMap(UserPlaylist::songUris)

private fun closeLength(a: SongRef, b: SongRef) =
    a.durationMs <= 0 || b.durationMs <= 0 || kotlin.math.abs(a.durationMs - b.durationMs) <= 2_000

private fun sameFile(a: SongRef, b: SongRef) = a.fileName.equals(b.fileName, ignoreCase = true) && !conflicts(a, b)

/** Identity evidence both songs carry disagrees: length, original title, or a known original artist. */
private fun conflicts(a: SongRef, b: SongRef): Boolean {
    val x = a.original()
    val y = b.original()
    return !closeLength(a, b) ||
        !x.title.trim().equals(y.title.trim(), ignoreCase = true) ||
        (knownArtist(x) && knownArtist(y) && !x.artist.trim().equals(y.artist.trim(), ignoreCase = true))
}

/** Evidence that two songs are one file, independent of the file name and the title (often the file name). */
private fun corroborated(a: SongRef, b: SongRef): Boolean {
    val x = a.original()
    val y = b.original()
    return (knownArtist(x) && knownArtist(y) && x.artist.trim().equals(y.artist.trim(), ignoreCase = true)) ||
        (knownAlbum(x) && knownAlbum(y) && x.album.trim().equals(y.album.trim(), ignoreCase = true)) ||
        (a.durationMs > 0 && b.durationMs > 0 && closeLength(a, b))
}

private fun knownAlbum(song: SongRef) = song.album.isNotBlank() && !song.album.trim().equals("Unknown album", ignoreCase = true)

private fun knownArtist(song: SongRef) = song.artist.isNotBlank() && !song.artist.trim().equals("Unknown artist", ignoreCase = true)

// A title alone (often just the file name) is too weak to identify a renamed file.
private fun hasTagIdentity(song: SongRef) = song.original().let { it.title.isNotBlank() && knownArtist(it) }

// In-app edits change the displayed tags. Compare the tags the file itself carries.
private fun tagKey(song: SongRef) = song.original().let { "${it.title.trim().lowercase()}|${it.artist.trim().lowercase()}" }

/** An empty scan of a non-empty library means "unavailable", never "everything was deleted". */
internal fun scanLooksUnavailable(previous: List<SongRef>, scanned: List<SongRef>) =
    scanned.isEmpty() && previous.isNotEmpty()

internal class LibraryUnavailable : IllegalStateException(
    "Music isn’t available right now. Check SwipeTune’s audio permission or storage. Your library, favorites and playlists were kept.",
)

internal data class DecisionChanges(val removed: List<String>, val upserted: Map<String, ReviewDecision>)

internal fun decisionChanges(before: Map<String, ReviewDecision>, after: Map<String, ReviewDecision>) = DecisionChanges(
    removed = before.keys.filterNot(after::containsKey),
    upserted = after.filter { (uri, decision) -> before[uri] != decision },
)
