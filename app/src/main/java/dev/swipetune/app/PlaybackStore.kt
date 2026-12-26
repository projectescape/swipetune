package dev.swipetune.app

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import org.json.JSONArray
import org.json.JSONObject

internal data class PlaybackSnapshot(
    val items: List<MediaItem> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
)

internal class PlaybackStore(context: Context) {
    private val preferences = context.getSharedPreferences("playback", Context.MODE_PRIVATE)

    // SharedPreferences rewrites the entire XML on edit. Keep the frequently
    // changing playhead separate and tie it to exactly one saved queue.
    private val resume = context.getSharedPreferences("playback_position", Context.MODE_PRIVATE)
    private var queueId = ""

    fun checkpoint(player: Player) {
        resume.edit()
            .putString("queue", queueId)
            .putInt("index", player.currentMediaItemIndex.coerceAtLeast(0))
            .putLong("position", player.currentPosition.coerceAtLeast(0))
            .putBoolean("shuffle", player.shuffleModeEnabled)
            .putInt("repeat", player.repeatMode)
            .apply()
    }

    fun capture(player: Player): PlaybackSnapshot = PlaybackSnapshot(
        items = List(player.mediaItemCount, player::getMediaItemAt),
        currentIndex = player.currentMediaItemIndex.coerceAtLeast(0),
        positionMs = player.currentPosition.coerceAtLeast(0),
        shuffleEnabled = player.shuffleModeEnabled,
        repeatMode = player.repeatMode,
    )

    data class EncodedQueue(val id: String, val json: String)

    fun encode(playback: PlaybackSnapshot): EncodedQueue {
        val id = java.util.UUID.randomUUID().toString()
        val items = JSONArray().apply {
            playback.items.forEach { item ->
                val metadata = item.mediaMetadata
                put(
                    JSONObject()
                        .put("id", item.mediaId)
                        .put("title", metadata.title?.toString().orEmpty())
                        .put("artist", metadata.artist?.toString().orEmpty())
                        .put("album", metadata.albumTitle?.toString().orEmpty())
                        .put("disc", metadata.discNumber ?: 0)
                        .put("track", metadata.trackNumber ?: 0),
                )
            }
        }
        val snapshot = JSONObject()
            .put("queue", id)
            .put("items", items)
            .put("index", playback.currentIndex)
            .put("position", playback.positionMs)
            .put("shuffle", playback.shuffleEnabled)
            .put("repeat", playback.repeatMode)
        return EncodedQueue(id, snapshot.toString())
    }

    fun publish(queue: EncodedQueue) {
        preferences.edit().putString("snapshot", queue.json).apply()
        queueId = queue.id
    }

    fun load(): PlaybackSnapshot = runCatching {
        val root = JSONObject(preferences.getString("snapshot", null) ?: return PlaybackSnapshot())
        val itemJson = root.optJSONArray("items") ?: JSONArray()
        val items = buildList {
            repeat(itemJson.length()) { index ->
                val item = itemJson.optJSONObject(index) ?: return@repeat
                val id = item.optString("id").takeIf(String::isNotBlank) ?: return@repeat
                add(
                    MediaItem.Builder()
                        .setMediaId(id)
                        .setUri(id)
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(item.optString("title"))
                                .setArtist(item.optString("artist"))
                                .setAlbumTitle(item.optString("album"))
                                .setDiscNumber(item.optInt("disc").takeIf { it > 0 })
                                .setTrackNumber(item.optInt("track").takeIf { it > 0 })
                                .build(),
                        )
                        .build(),
                )
            }
        }
        queueId = root.optString("queue", "")
        val valid = resume.getString("queue", null) == queueId
        val index = if (valid) resume.getInt("index", 0) else root.optInt("index", 0)
        val position = if (valid) resume.getLong("position", 0) else root.optLong("position", 0)
        PlaybackSnapshot(
            items = items,
            currentIndex = index.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
            positionMs = position.coerceAtLeast(0),
            shuffleEnabled = if (valid) resume.getBoolean("shuffle", false) else root.optBoolean("shuffle", false),
            repeatMode = if (valid) resume.getInt("repeat", Player.REPEAT_MODE_OFF) else root.optInt("repeat", Player.REPEAT_MODE_OFF),
        )
    }.getOrElse { PlaybackSnapshot() }
}
