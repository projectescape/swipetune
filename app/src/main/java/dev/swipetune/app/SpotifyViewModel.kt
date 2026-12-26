package dev.swipetune.app

import android.app.Application
import android.net.Uri
import android.util.AtomicFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import java.security.MessageDigest

internal data class SpotifyUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val motion: Boolean = true,
    val connected: Boolean = false,
    val accountId: String = "",
    val accountName: String = "",
    val playlists: List<SpotifyPlaylist> = emptyList(),
    val session: SpotifySession? = null,
    val accepted: List<SongRef> = emptyList(),
    val confirmed: SpotifyMatches = SpotifyMatches(),
    val matches: List<SpotifyTrack> = emptyList(),
    val liked: Set<String> = emptySet(),
    val matchSong: SongRef? = null,
    val matchQuery: String = "",
    val matchedIsrc: String? = null,
    val busy: Boolean = false,
    val status: String = "",
    val error: String? = null,
    val loadingSource: Boolean = false,
    val progress: Float? = null,
) {
    val exported get() = confirmed.recordings.keys
}

internal class SpotifyViewModel(application: Application) : AndroidViewModel(application) {
    private val credentials = ServiceCredentials(application, "spotify")
    private val api = SpotifyApi(credentials)
    private val inspector = AudioInspector(application)
    private val mutex = Mutex()
    private val mutable = MutableStateFlow(SpotifyUiState())
    val state = mutable.asStateFlow()
    private val sorter = SpotifySorter(api, ::persist)
    private var sourceJob: Job? = null
    private var accountAliases = emptySet<String>()

    init { refresh() }

    private fun sessionFile(account: String) = AtomicFile(getApplication<Application>().noBackupFilesDir.resolve("spotify-session-${key(account)}.json"))
    private fun exportFile(account: String) = AtomicFile(getApplication<Application>().noBackupFilesDir.resolve("spotify-export-${key(account)}.json"))
    private fun deckFile(account: String, deck: String) = AtomicFile(getApplication<Application>().noBackupFilesDir.resolve("spotify-deck-${key(account)}-${key(deck)}.json"))
    private fun readDeck(account: String, deck: String) = SpotifySessionJson.decodeTracks(String(deckFile(account, deck).readFully()))
    private fun readSession(account: String): SpotifySession? {
        val file = sessionFile(account)
        if (!file.baseFile.exists()) return null
        return SpotifySessionJson.decode(String(file.readFully())) { readDeck(account, it) }
            .also { check(it.accountId == account) }
    }

    private suspend fun persist(s: SpotifySession) = withContext(Dispatchers.IO) {
        val deck = deckFile(s.accountId, s.deck)
        if (!deck.baseFile.exists()) write(deck, SpotifySessionJson.encodeTracks(s.tracks))
        write(sessionFile(s.accountId), SpotifySessionJson.encode(s, includeTracks = false))
    }

    private suspend fun synced(session: SpotifySession?, confirmed: SpotifyMatches): SpotifySession? {
        if (session == null || session.sourceId != SPOTIFY_MATCHED) return session
        val accepted = mutable.value.accepted
        return withContext(Dispatchers.IO) {
            val next = session.syncAccepted(confirmed, accepted)
            if (next !== session) {
                persist(next)
                deckFile(session.accountId, session.deck).delete()
            }
            next
        }
    }

    private suspend fun activate(next: SpotifySession) {
        val old = mutable.value.session
        val active = old?.switchTo(next) ?: next
        persist(active)
        mutable.update { it.copy(session = active) }
        if (old != null) withContext(Dispatchers.IO) {
            val keep = active.paused.map { it.deck } + active.deck
            (old.paused.map { it.deck } + old.deck).filterNot { it in keep }.forEach { deckFile(old.accountId, it).delete() }
        }
    }
    private fun key(account: String) = MessageDigest.getInstance("SHA-256").digest(account.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun write(file: AtomicFile, text: String) {
        val output = file.startWrite()
        try { output.write(text.toByteArray()); file.finishWrite(output) }
        catch (error: Exception) { file.failWrite(output); throw error }
    }

    private fun action(label: String, block: suspend () -> Unit) {
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, status = label, error = null) }
        viewModelScope.launch {
            mutex.withLock {
                try { block() }
                catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) {
                    val message = if (error is java.io.IOException) "Couldn’t reach Spotify. Check your connection and retry; your session is saved."
                        else error.message ?: "Spotify is unavailable. Check your connection and try again."
                    mutable.update { it.copy(error = message) }
                }
                finally {
                    sourceJob = null
                    mutable.update { it.copy(busy = false, status = "", progress = null, loadingSource = false) }
                }
            }
        }
    }

    fun refresh() = action("Loading Spotify…") { load() }

    private suspend fun load() {
        val local = withContext(Dispatchers.IO) { SessionStore(getApplication()).load() }
        mutable.update { it.copy(themeMode = local.themeMode, dynamicColor = local.dynamicColor, motion = local.expressiveMotion,
            accepted = local.songs.filter { s -> local.decisions[s.uri] == ReviewDecision.KEPT }) }
        if (!withContext(Dispatchers.IO) { api.connected() }) return
        val (id, user, name) = api.profile()
        accountAliases = setOf(id, user)
        api.clearCache()
        // Bind session data to the authenticated account before any playlist mutation.
        val saved = withContext(Dispatchers.IO) {
            readSession(id) ?: if (id != user) readSession(user)?.copy(accountId = id) else null
        }
        // Upgrade sessions saved by the original preview before switching sources.
        if (saved != null && !deckFile(id, saved.deck).baseFile.exists()) persist(saved)
        val confirmed = withContext(Dispatchers.IO) {
            val file = exportFile(id).takeIf { it.baseFile.exists() } ?: exportFile(user)
            if (file.baseFile.exists()) SpotifySessionJson.decodeMatches(String(file.readFully())) else SpotifyMatches()
        }
        val active = synced(saved, confirmed)
        mutable.update { it.copy(connected = true, accountId = id, accountName = name, session = active, confirmed = confirmed,
            playlists = if (id == it.accountId) it.playlists else emptyList()) }
        val lists = api.playlists(user)
        mutable.update { it.copy(playlists = lists) }
    }

    suspend fun authorizationUri(): Uri = withContext(Dispatchers.IO) { api.authorize() }

    fun callback(uri: Uri) {
        viewModelScope.launch {
            state.first { !it.busy }
            action("Connecting Spotify…") {
                api.finishAuthorization(uri)
                load()
            }
        }
    }

    fun disconnect() = action("Disconnecting…") {
        withContext(Dispatchers.IO) {
            val dir = getApplication<Application>().noBackupFilesDir
            val files = checkNotNull(dir.listFiles())
            val keys = accountAliases.map(::key)
            val names = listOf("spotify-session-", "spotify-export-", "spotify-deck-")
            files.filter { file -> names.any { prefix ->
                if (keys.isEmpty()) file.name.startsWith(prefix)
                else keys.any { file.name.startsWith(prefix + it) }
            } }.forEach {
                check(it.delete() || !it.exists()) { "Couldn’t remove Spotify data. Try disconnecting again." }
            }
            credentials.clear()
        }
        accountAliases = emptySet()
        api.clearCache()
        mutable.value = SpotifyUiState(themeMode = mutable.value.themeMode, dynamicColor = mutable.value.dynamicColor,
            motion = mutable.value.motion, accepted = mutable.value.accepted, busy = true)
    }

    fun cancelSourceLoad() {
        sourceJob?.cancel()
    }

    fun start(sourceId: String, sourceName: String, destinations: List<SpotifyPlaylist>, remove: Boolean, onStarted: () -> Unit) = action("Loading source songs…") {
        check(mutable.value.connected)
        require(destinations.isNotEmpty()) { "Choose at least one destination playlist." }
        require(destinations.none { it.id == sourceId }) { "The source can’t also be a destination." }
        require(!remove || mutable.value.playlists.any { it.id == sourceId && it.owned }) { "Only your own playlists can be used for moving songs." }
        check(mutable.value.session?.pending == null) { "Resolve the pending change before starting another session." }
        val songs = loadSource(sourceId)
        require(songs.isNotEmpty()) { "This source has no Spotify catalog songs to sort." }
        activate(SpotifySession(mutable.value.accountId, sourceId, sourceName, destinations, songs, remove))
        onStarted()
    }

    fun refreshSource() = action("Checking for new songs…") {
        val current = mutable.value.session ?: return@action
        check(mutable.value.connected && current.pending == null)
        val songs = loadSource(current.sourceId)
        activate(current.refreshed(songs))
    }

    fun continueMatches(onStarted: () -> Unit) {
        val session = mutable.value.session ?: return
        val saved = session.paused.firstOrNull { it.sourceId == SPOTIFY_MATCHED }
        if (saved != null) return resumeSource(saved, onStarted)
        if (session.sourceId == SPOTIFY_MATCHED) action("Updating matches…") {
            check(mutable.value.connected && session.pending == null)
            activate(session.refreshed(loadSource(SPOTIFY_MATCHED)))
            onStarted()
        }
    }

    private suspend fun loadSource(sourceId: String): List<SpotifyTrack> {
        if (sourceId == SPOTIFY_MATCHED) {
            val state = mutable.value
            return state.confirmed.tracksFor(state.accepted)
        }
        sourceJob = currentCoroutineContext().job
        mutable.update { it.copy(loadingSource = true) }
        val songs = withContext(Dispatchers.IO) {
            api.tracks(sourceId) { count, total ->
                mutable.update { it.copy(
                    status = if (total > 0) "Loading $count of $total entries" else "Loaded $count entries…",
                    progress = if (total > 0) (count.toFloat() / total).coerceIn(0f, 1f) else null,
                ) }
            }.shuffled()
        }
        sourceJob = null
        mutable.update { it.copy(loadingSource = false, status = "Saving song order…") }
        return songs
    }

    fun resumeSource(bookmark: SpotifyBookmark, onStarted: () -> Unit) = action("Opening saved songs…") {
        val state = mutable.value
        check(state.connected && state.session?.paused?.contains(bookmark) == true)
        val tracks = withContext(Dispatchers.IO) { readDeck(state.accountId, bookmark.deck) }
        check(tracks.size == bookmark.total)
        val restored = SpotifySession(state.accountId, bookmark.sourceId, bookmark.sourceName, bookmark.destinations, tracks,
            bookmark.remove, bookmark.cursor, deck = bookmark.deck)
        activate(if (bookmark.sourceId == SPOTIFY_MATCHED) restored.refreshed(loadSource(SPOTIFY_MATCHED)) else restored)
        onStarted()
    }

    private fun sessionAction(label: String, block: suspend (SpotifySession) -> Unit) = action(label) {
        val session = mutable.value.session ?: return@action
        check(mutable.value.connected && session.accountId == mutable.value.accountId) { "Reconnect the account that owns this session." }
        // Never mutate the object currently rendered by Compose.
        val copy = session.copy(pending = session.pending?.let { p ->
            p.copy(decision = p.decision.copy(mutations = p.decision.mutations.map { it.copy() }))
        })
        try {
            block(copy)
            val active = if (session.pending != null) synced(copy, mutable.value.confirmed) else copy
            mutable.update { it.copy(session = active) }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            val durable = withContext(Dispatchers.IO) { readSession(session.accountId) }
            mutable.update { it.copy(session = durable) }
            throw error
        }
    }

    fun decide(destinations: Set<String>, defer: Boolean, laterUri: String? = null, skip: Boolean = false, onDone: () -> Unit = {}) =
        sessionAction(if (skip || defer) "Saving progress…" else "Adding to playlists…") {
            sorter.decide(it, destinations, defer, laterUri, skip, mutable.value.playlists)
            onDone()
        }
    fun stopAdding() = sessionAction("Saving progress…") { sorter.stopAdding(it) }
    fun retry() = sessionAction("Checking pending changes…") { sorter.resume(it) }
    fun undo() = sessionAction("Undoing the last swipe…") { sorter.undo(it) }
    fun keepSource() = sessionAction("Keeping song in source…") { sorter.keepSource(it) }
    fun keepCurrentState() = sessionAction("Keeping current playlist state…") { sorter.keepCurrentStateAfterUndoConflict(it) }

    fun createPlaylist(name: String, onCreated: (String) -> Unit) = action("Creating playlist…") {
        require(name.isNotBlank()) { "Give the playlist a name." }
        val playlist = api.createPlaylist(name.trim())
        mutable.update { it.copy(playlists = listOf(playlist) + it.playlists.filterNot { p -> p.id == playlist.id }) }
        onCreated(playlist.id)
    }

    fun search(song: SongRef, query: String? = null, choice: MusicRecording? = null) = action("Finding a Spotify match…") {
        findMatch(song, query, choice)
    }

    private suspend fun findMatch(song: SongRef, query: String? = null, choice: MusicRecording? = null) {
        val selected = choice?.let { song.identity().using(it) }
        mutable.update { it.copy(matchSong = song, matchQuery = query ?: (selected ?: song.identity()).query, matchedIsrc = null,
            matches = emptyList(), liked = emptySet()) }
        val evidence = if (query == null && selected == null) withContext(Dispatchers.IO) {
            try { inspector.read(song) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        } else null
        val results = api.matches(selected ?: song.identity(evidence), query) { mutable.value.matchSong == song }
        if (mutable.value.matchSong != song) return
        val liked = api.liked(results.choices)
        mutable.update { if (it.matchSong == song) it.copy(matches = results.forAlbum(song.album), matchedIsrc = results.code, liked = liked) else it }
    }

    fun saveMatch(track: SpotifyTrack, next: SongRef? = null) = action("Saving to Spotify Liked Songs…") {
        val before = mutable.value
        val song = before.matchSong ?: return@action
        check(before.connected && track in before.matches)
        if (track.uri !in before.liked) api.like(track.uri)
        val confirmed = before.confirmed.withMatch(song.uri, track)
        withContext(Dispatchers.IO) { write(exportFile(before.accountId), SpotifySessionJson.encodeMatches(confirmed)) }
        // Back can dismiss the results while the write is in flight. Respect that navigation.
        val advance = next != null && next.uri !in confirmed.recordings && mutable.value.matchSong == song
        val active = synced(before.session, confirmed)
        mutable.update { it.copy(confirmed = confirmed, session = active, matches = emptyList(), liked = emptySet(), matchSong = null) }
        if (advance) {
            mutable.update { it.copy(status = "Finding the next match…") }
            findMatch(next)
        }
    }

    fun clearMatches() { mutable.update { it.copy(matchSong = null, matches = emptyList(), error = null) } }
    fun error(message: String) { mutable.update { it.copy(error = message) } }
    fun clearError() { mutable.update { it.copy(error = null) } }
    fun play(track: SpotifyTrack) = action("Starting Spotify playback…") { api.play(track.uri) }
    fun pause() = action("Pausing Spotify…") { api.pause() }
}
