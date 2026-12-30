package dev.swipetune.app

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class AppBackupManager(
    private val context: Context,
    private val database: SwipeTuneDatabase = SwipeTuneDatabase.get(context),
) {
    /** Same state.json shape as 0.7 and earlier, so older backups and versions stay compatible. */
    suspend fun export(destination: Uri) {
        val state = encodePersistedState(SessionStore(context, database).load())
        val preferences = PlaybackPreferencesStore(context).load()
        val events = database.libraryDao().playEventsOnce()
        val manifest = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("createdAtMs", System.currentTimeMillis())
            .put("appVersion", BuildConfig.VERSION_NAME)
            .put("playback", preferences.toJson())
            .put("events", JSONArray().apply { events.forEach { put(it.toJson()) } })
        context.contentResolver.openOutputStream(destination, "wt")?.use { output ->
            ZipOutputStream(BufferedOutputStream(output)).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifest.toString().toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("state.json"))
                zip.write(state.toByteArray())
                zip.closeEntry()
                // Imported lyrics live only in app storage; without this they were lost on restore.
                LyricsRepository(context).exportAll().forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry("lyrics/$name"))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        } ?: error("Could not open the backup destination")
    }

    /**
     * Validates a backup in full, then restores its library state (through [saveState], called
     * inside the same transaction), play history and playback settings. The restored state is not
     * trusted yet: the caller rescans, and the scan remaps its URIs to this device's files (see
     * remapToScan) before anything can be deleted.
     */
    suspend fun restore(source: Uri, saveState: suspend (PersistedState) -> Unit): PersistedState {
        var manifestText: String? = null
        var stateText: String? = null
        val lyrics = mutableMapOf<String, ByteArray>()
        context.contentResolver.openInputStream(source)?.use { input ->
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    when (entry.name) {
                        "manifest.json" -> manifestText = zip.readBytes().toString(Charsets.UTF_8)
                        "state.json" -> stateText = zip.readBytes().toString(Charsets.UTF_8)
                        else -> if (entry.name.startsWith("lyrics/")) lyrics[entry.name.removePrefix("lyrics/")] = zip.readBytes()
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: error("Could not open this backup")
        val manifest = JSONObject(manifestText ?: error("Backup manifest is missing"))
        require(manifest.optString("format") == FORMAT) { "This is not a SwipeTune backup" }
        require(manifest.optInt("version") <= VERSION) { "This backup was created by a newer SwipeTune version" }
        val stateJson = stateText ?: error("Backup state is missing")
        // Validate fully before replacing anything: an unrelated or truncated file must not wipe the library.
        val restored = parsePersistedState(stateJson, strict = true)
        val eventsJson = manifest.optJSONArray("events") ?: JSONArray()
        val events = buildList {
            repeat(eventsJson.length()) { index -> eventsJson.optJSONObject(index)?.toPlayEvent()?.let(::add) }
        }
        val preferencesStore = PlaybackPreferencesStore(context)
        val preferences = manifest.optJSONObject("playback")?.toPlaybackPreferences()
        val localPreferences = preferencesStore.load()
        // Written aside under the backup's keys. The post-restore scan moves only these to the
        // matched songs (see LyricsRepository.followMatches); this device's own files are kept.
        val stagedLyrics = LyricsRepository(context).stageRestore(lyrics)
        var published = false
        try {
            database.withTransaction {
                saveState(restored)
                database.libraryDao().clearPlayEvents()
                if (events.isNotEmpty()) database.libraryDao().addPlayEvents(events.map { it.copy(id = 0) })
                // Restored events use the backup's IDs, like the restored state. The next scan matches both.
                restored.mediaStoreVersion?.let { database.libraryDao().putMarker(AppMarkerEntity(PLAY_EVENTS_MEDIA_STORE_MARKER, it)) }
                    ?: database.libraryDao().deleteMarker(PLAY_EVENTS_MEDIA_STORE_MARKER)
                database.libraryDao().putMarker(AppMarkerEntity("last_explicit_restore", System.currentTimeMillis().toString()))
                // Files and settings last, once the library is replaced: a failure here rolls Room back too.
                published = true
                stagedLyrics.publish()
                preferences?.let(preferencesStore::save)
            }
        } catch (error: Throwable) {
            // Room rolled back (or never committed); put the files and settings back to match it.
            if (published) {
                runCatching { stagedLyrics.rollback() }
                runCatching { preferencesStore.save(localPreferences) }
            }
            throw error
        } finally {
            stagedLyrics.finish()
        }
        return restored
    }

    private fun PlaybackPreferences.toJson() = JSONObject()
        .put("equalizerEnabled", equalizerEnabled)
        .put("equalizerPreset", equalizerPreset.toInt())
        .put("bassBoost", bassBoost.toInt())
        .put("virtualizer", virtualizer.toInt())
        .put("loudnessGainMb", loudnessGainMb)
        .put("replayGainEnabled", replayGainEnabled)
        .put("crossfadeSeconds", crossfadeSeconds)
        .put("gaplessEnabled", gaplessEnabled)
        .put("offloadEnabled", offloadEnabled)

    private fun JSONObject.toPlaybackPreferences() = PlaybackPreferences(
        equalizerEnabled = optBoolean("equalizerEnabled"),
        equalizerPreset = optInt("equalizerPreset").toShort(),
        bassBoost = optInt("bassBoost").toShort(),
        virtualizer = optInt("virtualizer").toShort(),
        loudnessGainMb = optInt("loudnessGainMb"),
        replayGainEnabled = optBoolean("replayGainEnabled"),
        crossfadeSeconds = optInt("crossfadeSeconds"),
        gaplessEnabled = optBoolean("gaplessEnabled", true),
        offloadEnabled = optBoolean("offloadEnabled", true),
    )

    private fun PlayEventEntity.toJson() = JSONObject()
        .put("trackUri", trackUri)
        .put("startedAtMs", startedAtMs)
        .put("listenedMs", listenedMs)
        .put("completed", completed)
        .put("skipped", skipped)
        .put("source", source)

    private fun JSONObject.toPlayEvent(): PlayEventEntity? {
        val uri = optString("trackUri").takeIf(String::isNotBlank) ?: return null
        return PlayEventEntity(
            trackUri = uri,
            startedAtMs = optLong("startedAtMs"),
            listenedMs = optLong("listenedMs"),
            completed = optBoolean("completed"),
            skipped = optBoolean("skipped"),
            source = optString("source", "local"),
        )
    }

    internal companion object {
        const val FORMAT = "dev.swipetune.backup"
        const val VERSION = 1
    }
}
