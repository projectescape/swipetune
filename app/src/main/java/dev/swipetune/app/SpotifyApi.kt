package dev.swipetune.app

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

internal class SpotifyFailure(message: String) : Exception(message)
internal data class SpotifyProfile(val account: String, val user: String, val name: String)

internal class SpotifyResponse(val status: Int, val body: String = "", val retryAfter: String? = null)

/** The network seam. Tests run the real client against an in-memory Spotify. */
internal fun interface SpotifyHttp {
    fun send(url: String, method: String, body: String?, token: String?, contentType: String): SpotifyResponse

    companion object {
        val Default = SpotifyHttp { url, method, body, token, contentType ->
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = 15_000; connection.readTimeout = 20_000
                connection.instanceFollowRedirects = false
                token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", contentType)
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val status = connection.responseCode
                SpotifyResponse(status,
                    if (status in 200..299) connection.inputStream.bufferedReader().use { it.readText() } else "",
                    connection.getHeaderField("Retry-After"))
            } finally { connection.disconnect() }
        }
    }
}

internal class SpotifyApi(
    private val credentials: CredentialStore,
    private val http: SpotifyHttp = SpotifyHttp.Default,
) : SpotifyGateway, RecordingCatalog<SpotifyTrack> {
    // Reads and writes run on Dispatchers.IO and may overlap. Entries only come from a full read
    // bracketed by matching snapshots. A write drops its entry instead of patching it: the
    // snapshot it returns does not prove the server applied the write to our cached base.
    private val playlistCache = ConcurrentHashMap<String, SpotifyPlaylistContents>()
    private val scopes = "user-library-read user-library-modify playlist-read-private playlist-read-collaborative playlist-modify-private playlist-modify-public user-modify-playback-state"

    fun connected() = credentials.read().optString("refresh_token").isNotBlank()

    fun authorize(): Uri {
        val verifier = SpotifyOAuth.nonce()
        val state = SpotifyOAuth.nonce()
        val root = credentials.read().put("verifier", verifier).put("state", state).put("auth_started", System.currentTimeMillis())
        credentials.write(root)
        val challenge = SpotifyOAuth.challenge(verifier)
        return Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", BuildConfig.SPOTIFY_CLIENT_ID)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", SPOTIFY_REDIRECT)
            .appendQueryParameter("scope", scopes)
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge).build()
    }

    suspend fun finishAuthorization(uri: Uri) = withContext(Dispatchers.IO) {
        val root = credentials.read()
        val state = root.optString("state")
        if (!SpotifyOAuth.validCallback(uri.toString(), state, uri.getQueryParameter("state"), root.optLong("auth_started"), System.currentTimeMillis())) {
            throw SpotifyFailure("This Spotify login expired or could not be verified. Connect again.")
        }
        val verifier = root.getString("verifier")
        root.remove("state"); root.remove("verifier"); root.remove("auth_started")
        credentials.write(root)
        if (uri.getQueryParameter("error") != null) throw SpotifyFailure("Spotify access was declined. Connect again when you’re ready.")
        val code = uri.getQueryParameter("code") ?: throw SpotifyFailure("Spotify did not return a login code. Connect again.")
        saveToken(tokenRequest(mapOf("grant_type" to "authorization_code", "code" to code,
            "redirect_uri" to SPOTIFY_REDIRECT, "code_verifier" to verifier)), root)
    }

    private fun tokenRequest(fields: Map<String, String>): JSONObject {
        val body = (fields + ("client_id" to BuildConfig.SPOTIFY_CLIENT_ID)).entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
        return requestRaw("https://accounts.spotify.com/api/token", "POST", body, null, "application/x-www-form-urlencoded")
    }

    private fun saveToken(token: JSONObject, previous: JSONObject): String {
        val access = token.getString("access_token")
        credentials.write(JSONObject().put("access_token", access)
            .put("refresh_token", token.optString("refresh_token").ifBlank { previous.optString("refresh_token") })
            .put("expires_at", System.currentTimeMillis() + token.getLong("expires_in") * 1000))
        return access
    }

    @Synchronized private fun accessToken(force: Boolean = false): String {
        val root = credentials.read()
        if (!force && root.optLong("expires_at") > System.currentTimeMillis() + 60_000) return root.getString("access_token")
        val refresh = root.optString("refresh_token")
        if (refresh.isBlank()) throw SpotifyFailure("Connect Spotify to continue.")
        return saveToken(tokenRequest(mapOf("grant_type" to "refresh_token", "refresh_token" to refresh)), root)
    }

    suspend fun api(path: String, method: String = "GET", body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val url = if (path.startsWith("https://")) path else "https://api.spotify.com/v1/$path"
        require(URI(url).host == "api.spotify.com") { "Unexpected Spotify pagination URL" }
        try { requestRaw(url, method, body?.toString(), accessToken()) }
        catch (error: ExpiredToken) {
            try { requestRaw(url, method, body?.toString(), accessToken(force = true)) }
            catch (_: ExpiredToken) { throw SpotifyFailure("Spotify didn’t accept this login. Disconnect and connect again.") }
        }
    }

    private class ExpiredToken : Exception()

    private fun requestRaw(url: String, method: String, body: String?, token: String?, contentType: String = "application/json"): JSONObject {
        val response = http.send(url, method, body, token, contentType)
        val status = response.status
        if (status == 401 && token != null) throw ExpiredToken()
        if (status == 429) {
            val seconds = response.retryAfter
            throw SpotifyFailure("Spotify’s request limit was reached. ${seconds?.let { "Try again in $it seconds." } ?: "Try again later."}")
        }
        if (status == 400 && url.endsWith("/api/token")) throw SpotifyFailure("Spotify couldn’t renew this login. Connect again to continue.")
        if (status == 403 && url.contains("/player/")) throw SpotifyFailure("Playback needs Spotify Premium and an active player. You can still open this song in Spotify.")
        if (status == 403) throw SpotifyFailure("Spotify denied access. Check playlist permissions and whether this account has access to SwipeTune.")
        if (status == 404 && url.contains("/player/")) throw SpotifyFailure("Open Spotify and start playback on a device, then try again.")
        if (status !in 200..299) throw SpotifyFailure("Spotify could not complete this request (HTTP $status). Try again; your session is saved.")
        val text = response.body
        return when {
            text.isBlank() -> JSONObject()
            text.trimStart().startsWith("[") -> JSONObject().put("results", JSONArray(text))
            else -> JSONObject(text)
        }
    }

    suspend fun profile(): SpotifyProfile = api("me").let {
        val user = it.getString("id")
        SpotifyProfile(it.optString("account_id").takeUnless { id -> id.isBlank() || id == "null" } ?: user,
            user, it.optString("display_name").takeUnless { name -> name.isBlank() || name == "null" } ?: user)
    }

    fun clearCache() = playlistCache.clear()

    // Convert each page before requesting the next one. A large Liked Songs
    // collection otherwise retains every nested album and artist response.
    private suspend fun <T : Any> pages(path: String, onPage: (Int, Int) -> Unit = { _, _ -> }, map: (JSONObject?) -> T?): List<T> = withContext(Dispatchers.IO) {
        val result = mutableListOf<T>()
        val visited = mutableSetOf<String>()
        var next: String? = path
        while (next != null) {
            check(visited.add(next)) { "Spotify repeated a page. Refresh to try again." }
            val page = api(next)
            val items = page.optJSONArray("items") ?: throw SpotifyFailure("Spotify didn’t return playlist contents. Check access and retry.")
            for (index in 0 until items.length()) map(items.optJSONObject(index))?.let(result::add)
            onPage(page.optInt("offset") + items.length(), page.optInt("total"))
            next = page.optString("next").takeIf { it.isNotBlank() && it != "null" }
        }
        result
    }

    suspend fun playlists(userId: String): List<SpotifyPlaylist> = pages("me/playlists?limit=50") { row ->
        if (row == null) return@pages null
        val owned = row.optJSONObject("owner")?.optString("id") == userId
        if (!owned && !row.optBoolean("collaborative")) return@pages null
        SpotifyPlaylist(row.getString("id"), row.getString("name"), owned)
    }.distinctBy { it.id }

    suspend fun createPlaylist(name: String): SpotifyPlaylist {
        val created = api("me/playlists", "POST", JSONObject().put("name", name).put("public", false))
        return SpotifyPlaylist(created.getString("id"), created.optString("name", name))
    }

    suspend fun tracks(sourceId: String, onPage: (Int, Int) -> Unit): List<SpotifyTrack> =
        pages(if (sourceId == SPOTIFY_LIKED) "me/tracks?limit=50" else "playlists/$sourceId/items?limit=100", onPage) { row ->
            (row?.optJSONObject("item") ?: row?.optJSONObject("track"))?.let(::track)
        }
            .distinctBy { it.uri }

    private fun track(json: JSONObject): SpotifyTrack? {
        val uri = json.optString("uri")
        if (!uri.startsWith("spotify:track:") || json.optBoolean("is_local")) return null
        val artists = json.optJSONArray("artists") ?: JSONArray()
        return SpotifyTrack(uri, json.optString("name"), (0 until artists.length()).mapNotNull { artists.optJSONObject(it)?.optString("name") }.joinToString(", "),
            json.optJSONObject("album")?.optString("name").orEmpty(),
            json.optJSONObject("album")?.optJSONArray("images")?.optJSONObject(0)?.optString("url").orEmpty(), json.optLong("duration_ms"))
    }

    override suspend fun playlist(id: String, fresh: Boolean): SpotifyPlaylistContents {
        val before = api("playlists/$id?fields=snapshot_id").getString("snapshot_id")
        if (!fresh) playlistCache[id]?.takeIf { it.snapshot == before }?.let { return it }
        val uris = pages("playlists/$id/items?limit=100&fields=next,items(item(uri),track(uri))") { row ->
            // Preserve unavailable-item positions so restoring a source entry uses
            // its actual Spotify index rather than a compacted index.
            val entry = row?.optJSONObject("item") ?: row?.optJSONObject("track")
            if (row != null && !row.has("item") && !row.has("track"))
                throw SpotifyFailure("Couldn’t check the playlist for duplicates. Try again.")
            entry?.getString("uri").orEmpty()
        }
        val after = api("playlists/$id?fields=snapshot_id").getString("snapshot_id")
        if (before != after) throw SpotifyFailure("This playlist changed during loading. Try again.")
        return SpotifyPlaylistContents(after, uris).also { playlistCache[id] = it }
    }

    // Another client may edit the playlist between our read and a write, so the next read reloads
    // it. The entry is dropped even when the request fails, since it may still have been applied.
    override suspend fun add(id: String, uri: String, position: Int?): String = try {
        api("playlists/$id/items", "POST",
            JSONObject().put("uris", JSONArray(listOf(uri))).apply { position?.let { put("position", it) } }).getString("snapshot_id")
    } finally { playlistCache.remove(id) }

    override suspend fun remove(id: String, uri: String, snapshot: String): String = try {
        api("playlists/$id/items", "DELETE",
            JSONObject().put("items", JSONArray().put(JSONObject().put("uri", uri))).put("snapshot_id", snapshot)).getString("snapshot_id")
    } finally { playlistCache.remove(id) }

    override suspend fun byIsrc(code: String) = search("isrc:$code")

    override suspend fun search(query: String): List<SpotifyTrack> = api("search?type=track&limit=10&q=${encode(query)}")
        .optJSONObject("tracks")?.optJSONArray("items")?.let { items ->
            (0 until items.length()).mapNotNull { items.optJSONObject(it)?.let(::track) }
        }.orEmpty().distinctBy { it.uri }

    suspend fun liked(tracks: List<SpotifyTrack>): Set<String> {
        if (tracks.isEmpty()) return emptySet()
        val uris = tracks.joinToString(",") { encode(it.uri) }
        val flags = api("me/library/contains?uris=$uris").getJSONArray("results")
        check(flags.length() == tracks.size) { "Couldn’t verify Liked Songs. Try again." }
        return tracks.filterIndexed { i, _ -> flags.getBoolean(i) }.map { it.uri }.toSet()
    }

    suspend fun like(uri: String) { api("me/library?uris=${encode(uri)}", "PUT") }
    suspend fun play(uri: String) { api("me/player/play", "PUT", JSONObject().put("uris", JSONArray(listOf(uri)))) }
    suspend fun pause() { api("me/player/pause", "PUT") }
    companion object { private fun encode(value: String) = URLEncoder.encode(value, "UTF-8") }
}
