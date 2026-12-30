package dev.swipetune.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Review mode: building the swipe queue, recording accept/reject decisions and undoing them.
 * [MusicViewModel] owns [state]; this class only reads and updates it.
 */
internal class ReviewActions(
    private val state: MutableStateFlow<AppUiState>,
    private val writer: PersistenceWriter,
    private val playback: PlaybackController,
) {
    fun prepareReview(folderName: String?) {
        val current = state.value.toPersisted()
        val candidates = current.songs.filter { it.inReviewScope(folderName) }
        val sameScope = current.reviewFolderName == folderName
        if (sameScope) {
            val valid = candidates.mapTo(hashSetOf(), SongRef::uri)
            val reviewed = current.swipeOrder.take(current.swipeCursor).filter { it in valid && it in current.decisions }
            val pending = current.swipeOrder.drop(current.swipeCursor).filter { it in valid && it !in current.decisions }.distinct()
            val additions = ReviewQueue.create(candidates, current.decisions).filterNot(pending.toSet()::contains)
            writer.saveAndShow(current.copy(swipeOrder = reviewed + pending + additions, swipeCursor = reviewed.size))
        } else {
            writer.saveAndShow(
                current.copy(
                    reviewFolderName = folderName,
                    swipeOrder = ReviewQueue.create(candidates, current.decisions),
                    swipeCursor = 0,
                    history = emptyList(),
                ),
            )
        }
    }

    fun clearReviewDecision(song: SongRef) {
        val current = state.value.toPersisted()
        val nextDecisions = current.decisions - song.uri
        val belongsToScope = song.inReviewScope(current.reviewFolderName)
        val reviewed = current.swipeOrder.take(current.swipeCursor).filterNot { it == song.uri }
        val pending = current.swipeOrder.drop(current.swipeCursor).filterNot { it == song.uri }
        writer.saveAndShow(
            current.copy(
                decisions = nextDecisions,
                swipeOrder = reviewed + pending + if (belongsToScope) listOf(song.uri) else emptyList(),
                swipeCursor = reviewed.size,
                history = current.history.filterNot { it.uri == song.uri },
            ),
        )
    }

    fun setReviewDecision(song: SongRef, decision: ReviewDecision?) {
        if (decision == null) {
            clearReviewDecision(song)
            state.update { it.copy(statusMessage = "Review decision cleared") }
            return
        }
        val current = state.value.toPersisted()
        val reviewed = current.swipeOrder.take(current.swipeCursor).filterNot { it == song.uri }
        val pending = current.swipeOrder.drop(current.swipeCursor).filterNot { it == song.uri }
        writer.saveAndShow(
            current.copy(
                decisions = current.decisions + (song.uri to decision),
                swipeOrder = reviewed + pending,
                swipeCursor = reviewed.size,
                history = current.history.filterNot { it.uri == song.uri },
            ),
        )
        state.update {
            it.copy(statusMessage = if (decision == ReviewDecision.KEPT) "Marked accepted" else "Marked rejected")
        }
    }

    fun reject(selected: Set<String>) {
        val current = state.value.toPersisted()
        writer.saveAndShow(
            current.copy(
                decisions = current.decisions + selected.associateWith { ReviewDecision.REJECTED },
                history = current.history.filterNot { it.uri in selected },
                swipeOrder = current.swipeOrder.filterNot { it in selected },
                swipeCursor = current.swipeOrder.take(current.swipeCursor).count { it !in selected },
            ),
        )
    }

    fun decide(decision: ReviewDecision) {
        val current = state.value.toPersisted()
        if (current.swipeOrder.getOrNull(current.swipeCursor) == null) return
        val next = ReviewQueue.applyDecision(current, decision)
        writer.saveAndShow(next)
        state.value.currentSwipeSong?.let(playback::playReviewSong) ?: run {
            playback.player?.pause()
            playback.player?.clearMediaItems()
            playback.clearNowPlaying()
        }
    }

    fun undo() {
        val current = state.value.toPersisted()
        if (current.history.isEmpty()) return
        val next = ReviewQueue.undo(current)
        writer.saveAndShow(next)
        state.value.currentSwipeSong?.let(playback::playReviewSong)
    }

    fun restore(song: SongRef) {
        clearReviewDecision(song)
        state.update { it.copy(statusMessage = "Restored to library") }
    }

    fun restartReview() {
        val current = state.value.toPersisted()
        val order = ReviewQueue.create(current.songs, current.decisions)
        writer.saveAndShow(current.copy(swipeOrder = order, swipeCursor = 0, history = emptyList()))
    }
}
