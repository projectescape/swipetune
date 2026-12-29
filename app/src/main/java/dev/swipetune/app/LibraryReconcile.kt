package dev.swipetune.app

/**
 * Applies a fresh scan to the saved library.
 *
 * A scan only tells us what is reachable right now. Permission can be revoked,
 * an SD card can be unmounted and MediaStore can be mid-rebuild, so a song that
 * is absent from one scan is not proof that it was deleted. Favorites, review
 * decisions and playlist entries for absent songs are kept: the UI resolves
 * them through the current library, so they stay hidden until the song returns.
 * Songs deleted from inside SwipeTune are pruned explicitly by the deletion flow.
 */
internal fun reconcileLibrary(
    saved: PersistedState,
    songs: List<SongRef>,
    folderUri: String?,
    mediaStoreVersion: String? = saved.mediaStoreVersion,
): PersistedState {
    val old = if (idsTrusted(saved, mediaStoreVersion)) saved else remapToScan(saved, songs)
    val validUris = songs.mapTo(hashSetOf(), SongRef::uri)
    val scopedSongs = songs.filter { it.inReviewScope(old.reviewFolderName) }
    val scopedUris = scopedSongs.mapTo(hashSetOf(), SongRef::uri)
    val reviewedPrefix = old.swipeOrder.take(old.swipeCursor).filter(validUris::contains)
    val remaining = old.swipeOrder.drop(old.swipeCursor)
        .filter { it in validUris && it !in old.decisions && it in scopedUris }
    val additions = ReviewQueue.create(scopedSongs, old.decisions).filterNot(remaining.toHashSet()::contains)
    return old.copy(
        folderUri = folderUri,
        songs = songs,
        swipeOrder = reviewedPrefix + remaining + additions,
        swipeCursor = reviewedPrefix.size,
        history = old.history.filter { it.uri in validUris },
        mediaStoreVersion = mediaStoreVersion,
    )
}

/**
 * Saved state whose MediaStore database is unknown or different: a restore onto another
 * phone, Android Auto Backup, a MediaStore rebuild, or the first launch after upgrading.
 * `content://media/.../123` may now be a different file, so every saved URI is checked
 * against the file it described. A Rejected mark that lands on the wrong song could
 * otherwise get that song deleted.
 *
 * - Same URI and same file: kept.
 * - Otherwise: moved to the single scanned song with the same file name (or the same
 *   original title and artist) and a similar length.
 * - No unique match: dropped, unless the saved IDs demonstrably still describe the same
 *   files (same device, same database), in which case absent songs keep their data.
 */
internal fun remapToScan(old: PersistedState, scanned: List<SongRef>): PersistedState {
    val mapping = remapMapping(old, scanned)
    fun map(uri: String) = mapping[uri]
    return old.copy(
        decisions = buildMap { old.decisions.forEach { (uri, decision) -> map(uri)?.let { put(it, decision) } } },
        favorites = old.favorites.mapNotNullTo(linkedSetOf(), ::map),
        playlists = old.playlists.map { playlist -> playlist.copy(songUris = playlist.songUris.mapNotNull(::map).distinct()) },
        swipeOrder = old.swipeOrder.take(old.swipeCursor).mapNotNull(::map) +
            old.swipeOrder.drop(old.swipeCursor).mapNotNull(::map),
        swipeCursor = old.swipeOrder.take(old.swipeCursor).count { map(it) != null },
        history = old.history.mapNotNull { entry -> map(entry.uri)?.let { entry.copy(uri = it) } },
    )
}

/** Saved IDs can be used as-is only when they come from this exact MediaStore database. */
internal fun idsTrusted(saved: PersistedState, mediaStoreVersion: String?) =
    saved.mediaStoreVersion != null && saved.mediaStoreVersion == mediaStoreVersion

/** Saved URI -> URI it now refers to, per the rules on [remapToScan]. Unlisted URIs are dropped. */
internal fun remapMapping(old: PersistedState, scanned: List<SongRef>): Map<String, String> {
    val byUri = scanned.associateBy(SongRef::uri)
    val byFile = scanned.groupBy { it.fileName.lowercase() }
    val byTags = scanned.groupBy(::tagKey)
    val present = old.songs.filter { it.uri in byUri }
    val consistent = present.count { sameFile(it, byUri.getValue(it.uri)) }
    val sameDatabase = present.isNotEmpty() && consistent * 10 >= present.size * 9

    val candidates = mutableMapOf<String, String>()
    for (song in old.songs) {
        val direct = byUri[song.uri]
        val target = when {
            direct != null && sameFile(song, direct) -> direct
            else -> byFile[song.fileName.lowercase()].orEmpty().filter { closeLength(song, it) }.singleOrNull()
                ?: byTags[tagKey(song)].orEmpty().filter { closeLength(song, it) }.singleOrNull()
        }
        if (target != null) candidates[song.uri] = target.uri
    }
    // Two saved songs claiming one file is ambiguous. Drop both rather than guess.
    val claimed = candidates.values.groupingBy { it }.eachCount()
    val mapping = candidates.filterValues { claimed.getValue(it) == 1 }.toMutableMap()
    if (sameDatabase) {
        // IDs are trustworthy here. Keep data for songs that are only temporarily absent, and for
        // references we can't check, but never for a saved song now proven to be a different file.
        val savedUris = old.songs.mapTo(hashSetOf(), SongRef::uri)
        val targets = mapping.values.toHashSet()
        val referenced = old.decisions.keys + old.favorites + old.playlists.flatMap { it.songUris } +
            old.swipeOrder + old.history.map { it.uri }
        referenced.filter { it !in mapping && it !in targets && (it !in savedUris || it !in byUri) }
            .forEach { mapping[it] = it }
    }
    return mapping
}

/**
 * In-app edits are tied to one file version, so a remapped song would lose them. Move each
 * edit to the song it now matches, re-stamped with that file's version ([stampOf]).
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

private fun closeLength(a: SongRef, b: SongRef) =
    a.durationMs <= 0 || b.durationMs <= 0 || kotlin.math.abs(a.durationMs - b.durationMs) <= 2_000

private fun sameFile(a: SongRef, b: SongRef) = a.fileName.equals(b.fileName, ignoreCase = true) && closeLength(a, b)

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
