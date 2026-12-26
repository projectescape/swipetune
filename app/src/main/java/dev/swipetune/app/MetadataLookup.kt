package dev.swipetune.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

internal data class CoverSource(val id: String, val title: String, val group: Boolean = false, val compilation: Boolean = false)
internal data class MusicRecording(
    val id: String, val title: String, val artist: String, val duration: Long, val note: String,
    val isrcs: List<String> = emptyList(), val albums: List<CoverSource> = emptyList(),
) {
    fun exampleAlbum(album: String): CoverSource? {
        val key = musicKey(album)
        return albums.firstOrNull { musicKey(it.title) == key } ?: albums.firstOrNull { !it.compilation } ?: albums.firstOrNull()
    }
}
internal data class AudioMatches(val scores: Map<String, Double>, val recordings: List<MusicRecording>)
internal data class Edition(val id: String, val title: String, val detail: String, val track: Int = 0, val disc: Int = 0)
internal data class LinkCode(val code: String, val expiry: Long)
internal class LookupFailure(message: String) : IOException(message)

internal fun JSONArray?.objects() = (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it) }

internal object LibraryMetadata {
    private fun codes(row: JSONObject): List<String> {
        val codes = row.optJSONArray("isrcs") ?: return emptyList()
        return (0 until codes.length()).mapNotNull { isrc(codes.optString(it)) }.distinct()
    }

    private fun album(row: JSONObject, group: Boolean): CoverSource? {
        val id = mbid(row.optString("id")) ?: return null
        val title = row.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val types = row.optJSONArray("secondarytypes") ?: row.optJSONArray("secondary-types")
        return CoverSource(id, title, group, types?.toString()?.contains("Compilation") == true)
    }

    fun recordings(array: JSONArray?): List<MusicRecording> = array.objects().mapNotNull { row ->
        val id = mbid(row.optString("id")) ?: return@mapNotNull null
        val title = row.optString("title").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val credits = row.optJSONArray("artist-credit").objects().joinToString("") {
            it.optString("name", it.optJSONObject("artist")?.optString("name").orEmpty()) + it.optString("joinphrase")
        }
        val albums = row.optJSONArray("releases").objects().mapNotNull { release ->
            release.optJSONObject("release-group")?.let { album(it, true) } ?: album(release, false)
        }.distinctBy { it.id }
        MusicRecording(id, title, credits, row.optLong("length"), row.optString("disambiguation"),
            codes(row), albums)
    }.distinctBy { it.id }

    fun editions(response: JSONObject) = response.optJSONArray("releases").objects().mapNotNull { row ->
        val id = mbid(row.optString("id")) ?: return@mapNotNull null
        val formats = row.optJSONArray("media").objects().map { it.optString("format") }.distinct().joinToString(" + ")
        val catalog = row.optJSONArray("label-info").objects().firstOrNull()?.optString("catalog-number").orEmpty()
        val info = listOf(row.optString("date"), row.optString("country"), formats, row.optString("disambiguation"),
            catalog.ifBlank { row.optString("barcode") })
            .filter { it.isNotBlank() && it != "null" }.joinToString(" · ")
        Edition(id, row.optString("title"), info)
    }.distinctBy { it.id }

    fun positions(response: JSONObject, recording: String, choice: Edition): List<Edition> =
        response.optJSONArray("media").objects().flatMap { medium ->
            medium.optJSONArray("tracks").objects().filter {
                it.optJSONObject("recording")?.optString("id") == recording
            }.map { choice.copy(track = it.optInt("position"), disc = medium.optInt("position")) }
        }

    // A single fingerprint hit can point at multiple recordings, including unrelated credits.
    // Preserve the best score per ID and the provider's order for the bounded MusicBrainz lookup.
    fun acoustScores(response: JSONObject): Map<String, Double> = buildMap {
        for (hit in response.optJSONArray("results").objects().sortedByDescending { it.optDouble("score", 0.0) }) {
            for (row in hit.optJSONArray("recordings").objects()) {
                val id = mbid(row.optString("id")) ?: continue
                if (id !in this) put(id, hit.optDouble("score", 0.0))
            }
        }
    }

    // The lookup already contains enough data to display choices while MusicBrainz resolves versions.
    fun audioMatches(response: JSONObject): AudioMatches {
        val scores = acoustScores(response)
        val rows = response.optJSONArray("results").objects().flatMap { it.optJSONArray("recordings").objects() }
            .associateBy { mbid(it.optString("id")) }
        val recordings = scores.keys.mapNotNull { id ->
            val row = rows[id] ?: return@mapNotNull null
            val title = row.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
            val artist = row.optJSONArray("artists").objects().joinToString(", ") { it.optString("name") }
            val albums = row.optJSONArray("releasegroups").objects().mapNotNull { album(it, true) }
            MusicRecording(id, title, artist, (row.optDouble("duration", 0.0) * 1000).toLong(),
                "", codes(row), albums.distinctBy { it.id })
        }
        return AudioMatches(scores, recordings)
    }

    private val guestCredit = Regex(" (?:feat|ft|featuring) ")
    private fun mainCredit(value: String) = musicKey(value).split(guestCredit, limit = 2).first()

    fun rankRecordings(matches: List<MusicRecording>, scores: Map<String, Double>, local: RecordingIdentity): List<MusicRecording> {
        val artist = mainCredit(local.artist).takeUnless { it.isBlank() || it == "unknown artist" }
        val title = mainCredit(local.title).takeIf { it.isNotBlank() }
        return matches.sortedWith(compareByDescending<MusicRecording> { scores[it.id] ?: 0.0 }
            .thenByDescending { it.id in local.recordings }
            .thenByDescending { mainCredit(it.artist) == artist || mainCredit(it.artist.substringBefore(", ")) == artist }
            .thenByDescending { mainCredit(it.title) == title }
            .thenBy {
                if (local.durationMs > 0 && it.duration > 0) kotlin.math.abs(local.durationMs - it.duration)
                else Long.MAX_VALUE
            })
    }

    fun rankEditions(choices: List<Edition>, album: String): List<Edition> {
        val name = musicKey(album)
        if (name.isBlank() || name == "unknown album") return choices
        return choices.sortedByDescending { musicKey(it.title) == name }
    }
}

private fun encoded(text: String) = URLEncoder.encode(text, "UTF-8")
private const val USER_AGENT = "SwipeTune/0.7 ( https://github.com/projectescape/swipetune )"

private class Throttle(private val interval: Long) {
    private val mutex = Mutex()
    private var next = 0L
    suspend fun fetch(retries: Int = 0, request: () -> JSONObject): JSONObject = mutex.withLock {
        for (attempt in 0..retries) {
            val remaining = next - SystemClock.elapsedRealtime()
            if (remaining > 15_000) throw LookupFailure("Service busy. Try again in ${remaining / 1000} seconds.")
            delay(remaining.coerceAtLeast(0))
            currentCoroutineContext().ensureActive()
            next = SystemClock.elapsedRealtime() + interval
            try { return@withLock request() }
            catch (e: Throttled) {
                val seconds = maxOf(e.seconds, 1L shl (attempt + 1))
                next = SystemClock.elapsedRealtime() + seconds * 1000L
                if (attempt == retries || seconds > 10) throw LookupFailure("Service busy. Try again in $seconds seconds.")
            }
        }
        throw LookupFailure("Service busy. Try again later.")
    }
}
private class Throttled(val seconds: Long) : IOException()
private val musicRequests = Throttle(1100L)
private val acoustRequests = Throttle(400L)

private fun request(url: String, client: String? = null, user: String? = null, post: String? = null): JSONObject {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 8000
        conn.readTimeout = 12000
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Accept", "application/json")
        if (client != null) conn.setRequestProperty("Acoustid-App-Key", client)
        if (user != null) conn.setRequestProperty("Acoustid-User-Key", user)
        if (post != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.outputStream.use { it.write(post.toByteArray()) }
        }
        when (conn.responseCode) {
            404 -> return JSONObject()
            429, 503 -> throw Throttled(conn.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(2, 86400) ?: 5L)
            401, 403 -> throw LookupFailure("Access declined. Check the connection to this service.")
            !in 200..299 -> throw LookupFailure("Couldn’t complete this lookup. Try again later.")
        }
        return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
    } finally { conn.disconnect() }
}

internal class MusicBrainz {
    private val cache = android.util.LruCache<String, JSONObject>(20)
    private suspend fun get(path: String): JSONObject {
        cache.get(path)?.let { return it }
        val response = musicRequests.fetch(retries = 2) { request("https://musicbrainz.org/ws/2/$path&fmt=json") }
        if (response.length() > 0) cache.put(path, response)
        return response
    }

    suspend fun search(title: String, artist: String): List<MusicRecording> {
        fun phrase(text: String) = text.replace('"', ' ').replace('\\', ' ').trim().take(180)
        val query = buildString {
            append("recording:\"${phrase(title)}\"")
            if (artist.isNotBlank() && artist != "Unknown artist") append(" AND artist:\"${phrase(artist)}\"")
        }
        return LibraryMetadata.recordings(get("recording/?limit=15&query=${encoded(query)}").optJSONArray("recordings"))
    }

    suspend fun recording(id: String): MusicRecording? {
        val response = get("recording/${requireNotNull(mbid(id))}?inc=artist-credits+isrcs+releases+release-groups")
        return LibraryMetadata.recordings(JSONArray().put(response)).firstOrNull()
    }

    suspend fun lookup(ids: List<String>, codes: List<String> = emptyList()): List<MusicRecording> {
        val results = ids.mapNotNull(::mbid).distinct().take(4).flatMap { id ->
            listOfNotNull(recording(id))
        }
        if (results.isNotEmpty()) return results
        return codes.mapNotNull(::isrc).distinct().take(3).flatMap {
            LibraryMetadata.recordings(get("isrc/$it?inc=artist-credits").optJSONArray("recordings"))
        }.distinctBy { it.id }
    }

    suspend fun editions(id: String) = LibraryMetadata.editions(
        get("release?recording=${requireNotNull(mbid(id))}&inc=media+labels&limit=100"))
    suspend fun positions(edition: Edition, id: String) = LibraryMetadata.positions(
        get("release/${requireNotNull(mbid(edition.id))}?inc=recordings"), id, edition)

    fun cover(release: String, group: Boolean = false, thumbnail: Boolean = false): Bitmap {
        val kind = if (group) "release-group" else "release"
        val size = if (thumbnail) 250 else 500
        var url = URL("https://coverartarchive.org/$kind/${requireNotNull(mbid(release))}/front-$size")
        repeat(6) {
            require(url.protocol == "https" && (url.host == "coverartarchive.org" ||
                url.host == "archive.org" || url.host.endsWith(".archive.org")))
            val conn = url.openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 8000
                conn.readTimeout = 10000
                conn.setRequestProperty("User-Agent", USER_AGENT)
                when (conn.responseCode) {
                    in 300..399 -> url = URL(url, conn.getHeaderField("Location"))
                    200 -> {
                        val bytes = conn.inputStream.use { stream ->
                            val out = ByteArrayOutputStream()
                            val buffer = ByteArray(16384)
                            while (true) {
                                val n = stream.read(buffer)
                                if (n < 0) break
                                require(out.size() + n <= 5_000_000)
                                out.write(buffer, 0, n)
                            }
                            out.toByteArray()
                        }
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        require(bounds.outWidth in 1..2048 && bounds.outHeight in 1..2048)
                        val decode = BitmapFactory.Options().apply {
                            while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize.coerceAtLeast(1) > size * 2)
                                inSampleSize = inSampleSize.coerceAtLeast(1) * 2
                        }
                        return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decode))
                    }
                    else -> throw LookupFailure("No cover found for this edition. You can still save its details.")
                }
            } finally { conn.disconnect() }
        }
        throw LookupFailure("Couldn’t load that cover.")
    }
}

internal class AcoustId(context: Context, private val client: String = BuildConfig.ACOUSTID_CLIENT) {
    private val credentials = ServiceCredentials(context, "acoustid")
    private suspend fun call(method: String, user: String? = null, body: String? = null): JSONObject {
        check(client.isNotBlank())
        val response = acoustRequests.fetch { request("https://api.acoustid.org/v2/$method", client, user, body) }
        if (response.optString("status") != "ok") throw LookupFailure("AcoustID couldn’t identify this track. Check your link or try a text search.")
        return response
    }

    fun connected() = credentials.read().optBoolean("approved")
    fun disconnect() = credentials.clear()

    suspend fun link(): LinkCode {
        val user = call("user/request_link?device=SwipeTune").getJSONObject("user")
        val link = user.getJSONObject("link")
        val code = LinkCode(link.getString("code"), Instant.parse(link.getString("expires")).toEpochMilli())
        credentials.write(JSONObject().put("key", user.getString("apikey")))
        return code
    }

    suspend fun awaitApproval(link: LinkCode) {
        val saved = credentials.read()
        while (System.currentTimeMillis() < link.expiry) {
            delay(4000)
            if (System.currentTimeMillis() >= link.expiry) break
            val status = call("user/link_status", saved.getString("key")).getJSONObject("key").getString("state")
            currentCoroutineContext().ensureActive()
            when (status) {
                "pending" -> continue
                "approved" -> { credentials.write(saved.put("approved", true)); return }
                else -> break
            }
        }
        disconnect()
        throw LookupFailure("The link expired or was declined. Connect again to identify songs.")
    }

    suspend fun identify(tags: AudioEvidence): AudioMatches {
        check(connected())
        val data = checkNotNull(AudioPrint.pack(checkNotNull(tags.words())))
        val fp = Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        return LibraryMetadata.audioMatches(call("lookup", credentials.read().getString("key"),
            "duration=${tags.durationMs / 1000}&meta=recordings+releasegroups+isrcs&fingerprint=${encoded(fp)}"))
    }
}
