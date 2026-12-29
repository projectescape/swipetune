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
internal fun reconcileLibrary(old: PersistedState, songs: List<SongRef>, folderUri: String?): PersistedState {
    val validUris = songs.mapTo(hashSetOf(), SongRef::uri)
    val scopedSongs = songs.filter { old.reviewFolderName == null || it.folderName == old.reviewFolderName }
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
    )
}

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
