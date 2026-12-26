package dev.swipetune.app

import java.text.Normalizer
import org.json.JSONObject

private val mbidPattern = Regex("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")
internal fun mbid(id: String?) = id?.takeIf(mbidPattern::matches)?.lowercase()
internal fun isrc(value: String?) = value?.replace("-", "")?.trim()?.uppercase()
    ?.takeIf { it.matches(Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")) }

internal fun musicKey(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ").trim()

// Provider identifiers and access tokens stay in their respective services.
internal data class RecordingIdentity(
    val title: String, val artist: String, val album: String, val durationMs: Long,
    val isrcs: List<String> = emptyList(), val recordings: List<String> = emptyList(),
) {
    fun using(recording: MusicRecording) = copy(
        title = recording.title, artist = recording.artist.ifBlank { artist },
        isrcs = recording.isrcs.mapNotNull(::isrc).distinct(), recordings = listOf(recording.id)
    )

    val query get() = listOf(title, artist.takeUnless { it.equals("Unknown artist", true) }.orEmpty())
        .joinToString(" ").trim()
}

internal fun SongRef.identity(tags: AudioEvidence? = null): RecordingIdentity {
    val selected = mbid(edit?.recording)
    val embedded = tags?.recordings?.split(',')?.mapNotNull(::mbid).orEmpty()
    val fileCodes = tags?.isrcs?.split(',')?.mapNotNull(::isrc).orEmpty()
    // A deliberate correction overrides conflicting file tags, including a different recording's code.
    val codes = when {
        selected == null -> fileCodes
        !edit?.isrcs.isNullOrEmpty() -> edit.isrcs
        selected in embedded -> fileCodes
        else -> emptyList()
    }
    return RecordingIdentity(title.trim(), artist.trim(), album.trim(), durationMs, codes.distinct(),
        if (selected == null) embedded else listOf(selected))
}

// The original display values travel with the edited song for one-tap restore,
// including across process death, library scans and portable backups.
data class SongEdit(
    val stamp: String, val title: String, val artist: String, val album: String,
    val track: Int, val disc: Int, val recording: String?, val cover: String?,
    val isrcs: List<String> = emptyList(),
) {
    fun json() = JSONObject().put("stamp", stamp).put("title", title).put("artist", artist)
        .put("album", album).put("track", track).put("disc", disc)
        .put("recording", recording).put("cover", cover).put("isrcs", isrcs.joinToString(","))

    companion object {
        fun read(o: JSONObject) = SongEdit(o.optString("stamp"), o.optString("title"), o.optString("artist"),
            o.optString("album"), o.optInt("track"), o.optInt("disc"), mbid(o.optString("recording")),
            mbid(o.optString("cover")), o.optString("isrcs").split(',').mapNotNull(::isrc).distinct())
    }
}

internal fun SongRef.original() = edit?.let {
    copy(title = it.title, artist = it.artist, album = it.album, trackNumber = it.track, discNumber = it.disc, edit = null)
} ?: this

internal fun SongRef.withEditsFrom(previous: SongRef?, stamp: String?): SongRef {
    val old = previous?.edit ?: return this
    if (previous.uri != uri || stamp.isNullOrBlank() || stamp != old.stamp) return this
    return copy(title = previous.title, artist = previous.artist, album = previous.album,
        trackNumber = previous.trackNumber, discNumber = previous.discNumber, edit = old)
}
