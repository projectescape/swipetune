package dev.swipetune.app

import org.json.JSONArray
import org.json.JSONObject

internal const val SPOTIFY_LIKED = "liked"
internal const val SPOTIFY_MATCHED = "local:confirmed"
internal const val MATCHED_TITLE = "Matched songs"

// Earlier builds saved only local URIs. Keep their completion marks without guessing a recording.
internal data class SpotifyMatches(val recordings: Map<String, SpotifyTrack?> = emptyMap()) {
    fun withMatch(localUri: String, track: SpotifyTrack) = SpotifyMatches(recordings + (localUri to track))

    fun tracksFor(accepted: List<SongRef>) = accepted.mapNotNull { recordings[it.uri] }.distinctBy { it.uri }
}

internal data class SpotifyTrack(val uri: String, val title: String, val artist: String, val album: String = "", val artwork: String = "", val durationMs: Long = 0)

// Spotify returns the same recording on multiple releases. Do not promote an arbitrary text hit.
internal fun CatalogMatches<SpotifyTrack>.forAlbum(album: String): List<SpotifyTrack> {
    val key = musicKey(album)
    if (code == null || key.isBlank() || key == "unknown album") return choices
    return choices.sortedByDescending { musicKey(it.album) == key }
}
internal data class SpotifyPlaylist(val id: String, val name: String, val owned: Boolean = true)
internal data class SpotifyPlaylistContents(val snapshot: String, val uris: List<String>)

internal interface SpotifyGateway {
    /** [fresh] bypasses any cached contents and reads the playlist from Spotify. */
    suspend fun playlist(id: String, fresh: Boolean = false): SpotifyPlaylistContents
    suspend fun add(id: String, uri: String, position: Int? = null): String
    suspend fun remove(id: String, uri: String, snapshot: String): String
}

/** A write-ahead journal: a network timeout never results in a blind repeat POST. */
internal data class SpotifyMutation(
    val playlistId: String,
    val add: Boolean,
    val position: Int? = null,
    val expected: String? = null,
    val started: Boolean = false,
    val before: String = "",
    val after: String = "",
    val complete: Boolean = false,
    val changed: Boolean = false,
    val originalPosition: Int = -1,
)
internal data class SpotifyDraft(val track: SpotifyTrack, val candidates: List<String>, val sourceName: String)
internal data class SpotifyDecision(
    val uri: String, val destinations: List<String>, val deferred: Boolean, val mutations: List<SpotifyMutation>,
    val fromLater: Boolean = false, val previous: SpotifyDraft? = null, val previousIndex: Int = -1,
    val skipped: Boolean = false,
)
internal data class SpotifyPending(val decision: SpotifyDecision, val undo: Boolean = false)
internal data class SpotifyBookmark(
    val deck: String, val sourceId: String, val sourceName: String, val destinations: List<SpotifyPlaylist>,
    val cursor: Int, val total: Int, val remove: Boolean,
)
internal data class SpotifySession(
    val accountId: String,
    val sourceId: String,
    val sourceName: String,
    val destinations: List<SpotifyPlaylist>,
    val tracks: List<SpotifyTrack>,
    val removeFromSource: Boolean = false,
    val cursor: Int = 0,
    val last: SpotifyDecision? = null,
    val pending: SpotifyPending? = null,
    val note: String? = null,
    val later: List<SpotifyDraft> = emptyList(),
    val deck: String = java.util.UUID.randomUUID().toString(),
    val paused: List<SpotifyBookmark> = emptyList(),
) {
    val current get() = tracks.getOrNull(cursor)
    fun bookmark() = SpotifyBookmark(deck, sourceId, sourceName, destinations, cursor, tracks.size, removeFromSource)

    // A local rejection or replacement may happen while the Spotify screen is closed.
    // An interrupted remote edit must be resolved against its original card first.
    fun syncAccepted(confirmed: SpotifyMatches, accepted: List<SongRef>): SpotifySession {
        if (sourceId != SPOTIFY_MATCHED || pending != null) return this
        val next = refreshed(confirmed.tracksFor(accepted))
        return if (next.tracks == tracks) this else next
    }

    fun switchTo(next: SpotifySession): SpotifySession {
        check(pending == null && accountId == next.accountId)
        val keep = if (current != null && sourceId != next.sourceId) listOf(bookmark()) else emptyList()
        return next.copy(later = later, paused = keep + paused.filterNot { it.sourceId == next.sourceId })
    }

    /** Keep history for progress and undo. Preserve the next card if it is still in the source. */
    fun refreshed(incoming: List<SpotifyTrack>): SpotifySession {
        check(pending == null)
        val available = incoming.associateByTo(linkedMapOf()) { it.uri }
        val history = tracks.take(cursor)
        history.forEach { available.remove(it.uri) }
        val remaining = tracks.drop(cursor).mapNotNull { available.remove(it.uri) }
        val removed = tracks.size - cursor - remaining.size
        return copy(
            deck = java.util.UUID.randomUUID().toString(),
            tracks = history + remaining + available.values,
            note = if (removed == 0 && available.isEmpty()) "Already up to date."
                else "Queue updated · ${available.size} new · $removed no longer in the source",
        )
    }
}

/**
 * Each step of a decision produces a new immutable session. Every one passed to [save] is a
 * journal entry that is never changed afterwards, and every function returns the latest one.
 * If a step throws, the last saved session is the durable state to resume from.
 */
internal class SpotifySorter(private val gateway: SpotifyGateway, private val save: suspend (SpotifySession) -> Unit) {
    private suspend fun commit(session: SpotifySession) = session.also { save(it) }

    suspend fun decide(
        session: SpotifySession, targets: Set<String>, defer: Boolean,
        laterUri: String? = null, skip: Boolean = false,
        available: List<SpotifyPlaylist> = session.destinations,
    ): SpotifySession {
        check(session.pending == null) { "Resolve the pending change first." }
        val uri = laterUri ?: session.current?.uri ?: return session
        val index = session.later.indexOfFirst { it.track.uri == uri }
        val previous = session.later.getOrNull(index)
        require(laterUri == null || previous != null)
        val allowed = available.filter { it.owned && (laterUri != null || it.id != session.sourceId) }.map { it.id }.toSet()
        require(targets.all { it in allowed }) { "Choose a destination from this session." }
        require(!skip || (!defer && targets.isEmpty()))
        require(skip || defer || targets.isNotEmpty()) { "Choose at least one playlist." }
        val chosen = targets.toList()
        val mutations = if (defer || skip) emptyList() else chosen.map { SpotifyMutation(it, add = true) } +
            if (laterUri == null && session.removeFromSource && session.sourceId != SPOTIFY_LIKED && session.sourceId != SPOTIFY_MATCHED)
                listOf(SpotifyMutation(session.sourceId, add = false)) else emptyList()
        val next = session.copy(note = null,
            pending = SpotifyPending(SpotifyDecision(uri, chosen, defer, mutations, laterUri != null, previous, index, skip)))
        if (mutations.isNotEmpty()) save(next)
        return resume(next)
    }

    suspend fun resume(session: SpotifySession): SpotifySession {
        val pending = session.pending ?: return session
        var s = session
        for (index in pending.decision.mutations.indices.filterNot { pending.decision.mutations[it].complete }) {
            s = apply(s, index)
        }
        // Keep the completed mutations: Undo relies on their `changed` marks.
        val d = checkNotNull(s.pending).decision
        val remaining = s.later.filterNot { it.track.uri == d.uri }
        val next = if (pending.undo) s.copy(
            cursor = if (d.fromLater) s.cursor else (s.cursor - 1).coerceAtLeast(0),
            later = if (d.previous == null) remaining else remaining.toMutableList().apply {
                add(d.previousIndex.coerceIn(0, size), d.previous)
            },
            last = null,
        ) else s.copy(
            later = when {
                d.deferred -> remaining + SpotifyDraft(d.previous?.track ?: checkNotNull(s.current),
                    d.destinations, d.previous?.sourceName ?: s.sourceName)
                d.skipped && !d.fromLater -> s.later
                else -> remaining
            },
            cursor = if (d.fromLater) s.cursor else s.cursor + 1,
            last = d,
        )
        return commit(next.copy(pending = null))
    }

    private fun SpotifySession.withMutation(index: Int, op: SpotifyMutation): SpotifySession {
        val p = checkNotNull(pending)
        val mutations = p.decision.mutations.toMutableList().also { it[index] = op }
        return copy(pending = p.copy(decision = p.decision.copy(mutations = mutations)))
    }

    private suspend fun apply(session: SpotifySession, index: Int): SpotifySession {
        val pending = checkNotNull(session.pending)
        val uri = pending.decision.uri
        val op = pending.decision.mutations[index]
        // A retry can arrive days after the first addition. Do not remove the
        // original if a destination has since lost the song. Only the destination's
        // current contents on Spotify, never a cached copy, may authorize the removal.
        if (!op.add && !pending.undo && op.playlistId == session.sourceId) {
            for (id in pending.decision.destinations) {
                check(uri in gateway.playlist(id, fresh = true).uris) { "A destination no longer contains this song. Keep it in the source or restore that entry first." }
            }
        }
        val contents = gateway.playlist(op.playlistId)
        val count = contents.uris.count { it == uri }
        val achieved = if (op.add) count > 0 else count == 0
        if (op.started && contents.snapshot != op.before) {
            if (!achieved) error("This playlist changed while a request was interrupted. Review it in Spotify before retrying.")
            // The API has no idempotency key. Never claim an ambiguous remote write as
            // ours: preserving someone else's edit is safer than removing it on Undo.
            return commit(session.withMutation(index, op.copy(complete = true, changed = false, after = contents.snapshot)).copy(
                note = "An interrupted change is already reflected in Spotify. Undo will preserve that playlist entry because its author could not be verified."))
        }
        var journaled = session
        var started = op
        if (!op.started) {
            if (op.expected != null && contents.snapshot != op.expected) error("A playlist changed since your swipe. Undo was paused to preserve those edits.")
            if (achieved) return commit(session.withMutation(index, op.copy(complete = true, after = contents.snapshot)))
            if (!op.add && count > 1) error("The source contains this song more than once. Remove its duplicates in Spotify or keep the source unchanged.")
            // Persist the intent before the write so an interrupted request is re-checked, never repeated blindly.
            started = op.copy(before = contents.snapshot, originalPosition = contents.uris.indexOf(uri), started = true)
            journaled = commit(session.withMutation(index, started))
        }
        val after = if (op.add) gateway.add(op.playlistId, uri, op.position)
            else gateway.remove(op.playlistId, uri, contents.snapshot)
        return commit(journaled.withMutation(index, started.copy(after = after, changed = true, complete = true)))
    }

    suspend fun undo(session: SpotifySession): SpotifySession {
        check(session.pending == null) { "Retry the pending change before undoing." }
        val last = session.last ?: return session
        val reverse = last.mutations.filter { it.changed }.asReversed().map {
            SpotifyMutation(it.playlistId, add = !it.add,
                position = if (!it.add) it.originalPosition else null, expected = it.after)
        }
        return resume(commit(session.copy(pending = SpotifyPending(last.copy(mutations = reverse), undo = true))))
    }

    suspend fun keepSource(session: SpotifySession): SpotifySession {
        val pending = session.pending ?: return session
        check(!pending.undo && session.removeFromSource)
        val op = pending.decision.mutations.last()
        check(!op.add && op.playlistId == session.sourceId && !op.complete)
        check(pending.decision.mutations.dropLast(1).all { it.complete })
        val source = gateway.playlist(session.sourceId)
        check(pending.decision.uri in source.uris) { "The song is no longer in the source. Retry to reconcile the pending change." }
        val kept = op.copy(complete = true, changed = false, after = source.snapshot)
        return resume(commit(session.withMutation(pending.decision.mutations.lastIndex, kept)))
    }

    suspend fun keepCurrentStateAfterUndoConflict(session: SpotifySession): SpotifySession {
        check(session.pending?.undo == true)
        return commit(session.copy(pending = null, last = null,
            note = "Undo was stopped. The current Spotify playlist contents were kept."))
    }

    suspend fun stopAdding(session: SpotifySession): SpotifySession {
        val pending = checkNotNull(session.pending)
        check(!pending.undo && pending.decision.mutations.none { !it.add && it.started })
        return commit(session.copy(pending = null, last = null,
            note = "Stopped adding. Existing Spotify changes remain. Choose playlists again or skip this song."))
    }
}

internal object SpotifySessionJson {
    private fun strings(array: JSONArray?): List<String> = array?.let { (0 until it.length()).map(it::getString) }.orEmpty()
    private fun objects(array: JSONArray?): List<JSONObject> = array?.let { (0 until it.length()).map(it::getJSONObject) }.orEmpty()

    private fun track(t: SpotifyTrack) = JSONObject().put("uri", t.uri).put("title", t.title)
        .put("artist", t.artist).put("album", t.album).put("artwork", t.artwork).put("duration", t.durationMs)
    private fun track(j: JSONObject) = SpotifyTrack(j.getString("uri"), j.getString("title"), j.getString("artist"),
        j.optString("album"), j.optString("artwork"), j.optLong("duration"))
    private fun draft(d: SpotifyDraft) = JSONObject().put("track", track(d.track))
        .put("candidates", JSONArray(d.candidates)).put("source", d.sourceName)
    private fun draft(j: JSONObject) = SpotifyDraft(track(j.getJSONObject("track")), strings(j.optJSONArray("candidates")), j.getString("source"))
    private fun playlists(list: List<SpotifyPlaylist>) = JSONArray(list.map {
        JSONObject().put("id", it.id).put("name", it.name).put("owned", it.owned)
    })
    private fun playlists(j: JSONObject) = objects(j.getJSONArray("destinations")).map {
        SpotifyPlaylist(it.getString("id"), it.getString("name"), it.optBoolean("owned", true))
    }
    fun encodeMatches(matches: SpotifyMatches): String = JSONArray().apply {
        matches.recordings.forEach { (local, recording) ->
            if (recording == null) put(local)
            else put(JSONObject().put("local", local).put("track", track(recording)))
        }
    }.toString()

    fun decodeMatches(text: String): SpotifyMatches {
        val entries = JSONArray(text)
        return SpotifyMatches(buildMap {
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i)
                if (entry == null) put(entries.getString(i), null)
                else put(entry.getString("local"), track(entry.getJSONObject("track")))
            }
        })
    }

    fun encodeTracks(tracks: List<SpotifyTrack>) = JSONArray(tracks.map(::track)).toString()
    fun decodeTracks(text: String) = objects(JSONArray(text)).map(::track)

    fun encode(s: SpotifySession, includeTracks: Boolean = true): String = JSONObject().apply {
        put("accountId", s.accountId); put("sourceId", s.sourceId); put("sourceName", s.sourceName)
        put("removeFromSource", s.removeFromSource); put("cursor", s.cursor); put("note", s.note)
        put("destinations", playlists(s.destinations))
        put("deck", s.deck)
        if (includeTracks) put("tracks", JSONArray(s.tracks.map(::track)))
        put("later", JSONArray(s.later.map(::draft)))
        put("paused", JSONArray(s.paused.map { p ->
            JSONObject().put("deck", p.deck).put("sourceId", p.sourceId).put("sourceName", p.sourceName)
                .put("destinations", playlists(p.destinations)).put("cursor", p.cursor).put("total", p.total).put("remove", p.remove)
        }))
        s.last?.let { put("last", decision(it)) }
        s.pending?.let { put("pending", JSONObject().put("undo", it.undo).put("decision", decision(it.decision))) }
    }.toString()

    private fun decision(d: SpotifyDecision): JSONObject = JSONObject().put("uri", d.uri)
        .put("destinations", JSONArray(d.destinations)).put("deferred", d.deferred)
        .put("fromLater", d.fromLater).put("skipped", d.skipped).put("previousIndex", d.previousIndex)
        .put("previous", d.previous?.let(::draft))
        .put("mutations", JSONArray(d.mutations.map { op ->
            JSONObject().put("id", op.playlistId).put("add", op.add).put("position", op.position)
                .put("expected", op.expected).put("started", op.started).put("before", op.before)
                .put("after", op.after).put("complete", op.complete).put("changed", op.changed)
                .put("originalPosition", op.originalPosition)
        }))

    private fun decision(j: JSONObject): SpotifyDecision = SpotifyDecision(j.getString("uri"), strings(j.optJSONArray("destinations")), j.getBoolean("deferred"),
        objects(j.optJSONArray("mutations")).map { o -> SpotifyMutation(o.getString("id"), o.getBoolean("add"),
            if (o.has("position")) o.getInt("position") else null,
            if (o.has("expected")) o.getString("expected") else null,
            o.optBoolean("started"), o.optString("before"), o.optString("after"), o.optBoolean("complete"), o.optBoolean("changed"), o.optInt("originalPosition", -1)) },
        j.optBoolean("fromLater"), j.optJSONObject("previous")?.let(::draft), j.optInt("previousIndex", -1), j.optBoolean("skipped"))

    fun decode(text: String, readDeck: (String) -> List<SpotifyTrack> = { error("Missing source songs") }): SpotifySession = JSONObject(text).let { j ->
        val deck = j.optString("deck").ifBlank { java.util.UUID.randomUUID().toString() }
        val tracks = j.optJSONArray("tracks")?.let { objects(it).map(::track) } ?: readDeck(deck)
        SpotifySession(j.getString("accountId"), j.getString("sourceId"), j.getString("sourceName"),
            playlists(j),
            tracks, j.optBoolean("removeFromSource"), j.getInt("cursor").also { require(it in 0..tracks.size) },
            j.optJSONObject("last")?.let(::decision),
            j.optJSONObject("pending")?.let { SpotifyPending(decision(it.getJSONObject("decision")), it.getBoolean("undo")) },
            j.optString("note").takeIf { it.isNotBlank() && it != "null" },
            objects(j.optJSONArray("later")).map(::draft), deck,
            objects(j.optJSONArray("paused")).map { p ->
                SpotifyBookmark(p.getString("deck"), p.getString("sourceId"), p.getString("sourceName"), playlists(p),
                    p.getInt("cursor"), p.getInt("total"), p.getBoolean("remove"))
            })
    }
}
