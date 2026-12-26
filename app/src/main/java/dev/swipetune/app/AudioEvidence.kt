package dev.swipetune.app

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.net.toUri
import android.system.Os
import android.system.OsConstants
import androidx.room.*
import com.kyant.taglib.TagLib
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.ByteBuffer
import java.nio.ByteOrder

@Entity(tableName = "analysis")
data class AudioEvidence(
    @PrimaryKey val uri: String,
    val stamp: String,
    val bytes: Long,
    val codec: String,
    val bitrate: Int,
    val sampleRate: Int,
    val channels: Int,
    val isrcs: String,
    val recordings: String,
    val durationMs: Long,
    val fingerprint: ByteArray? = null,
) {
    fun words(): IntArray? = fingerprint?.let {
        val buffer = ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        IntArray(buffer.remaining()).also { output -> buffer.get(output) }
    }
}

@Dao
interface EvidenceDao {
    @Query("SELECT * FROM analysis WHERE uri = :uri AND stamp = :stamp")
    suspend fun read(uri: String, stamp: String): AudioEvidence?
    @Upsert suspend fun save(row: AudioEvidence)
    @Query("DELETE FROM analysis") suspend fun clear()
}

// Disposable, device-local data. Outside the library DB and its backup rules.
@Database(entities = [AudioEvidence::class], version = 1, exportSchema = false)
abstract class EvidenceDatabase : RoomDatabase() {
    abstract fun evidence(): EvidenceDao
    companion object {
        @Volatile private var instance: EvidenceDatabase? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, EvidenceDatabase::class.java,
                "audio-analysis.db").build().also { instance = it }
        }
    }
}

internal data class FileVersion(val stamp: String, val size: Long)
internal fun Context.fileVersion(path: String): FileVersion? = runCatching {
    val uri = path.toUri()
    if (uri.scheme !in listOf("content", "file")) return null
    contentResolver.openFileDescriptor(uri, "r")?.use {
        val stat = Os.fstat(it.fileDescriptor)
        if (!OsConstants.S_ISREG(stat.st_mode) || stat.st_size <= 0) return null
        FileVersion(listOf("cp2", stat.st_dev, stat.st_ino, stat.st_size,
            stat.st_mtim.tv_sec, stat.st_mtim.tv_nsec).joinToString("/"), stat.st_size)
    }
}.getOrNull()

internal class AudioInspector(private val context: Context) {
    private val dao = EvidenceDatabase.get(context).evidence()
    private val lock = Mutex()

    suspend fun read(song: SongRef, audio: Boolean = false): AudioEvidence = lock.withLock {
        val version = checkNotNull(context.fileVersion(song.uri)) { "This file is unavailable or cannot be read locally." }
        val cached = dao.read(song.uri, version.stamp)
        val tags = cached ?: tags(song, version).also { dao.save(it) }
        if (!audio || tags.fingerprint != null) return@withLock tags
        val words = AudioPrint.decode(context, song, currentCoroutineContext())
        val lengthMs = words.size * 1000L * 1365 / 11025 + 2660
        check(tags.durationMs <= 0 || kotlin.math.abs(tags.durationMs - lengthMs) < 4000) {
            "Only part of this song could be decoded."
        }
        currentCoroutineContext().ensureActive()
        check(context.fileVersion(song.uri) == version) { "The file changed. Scan it again." }
        val buffer = ByteBuffer.allocate(words.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        buffer.asIntBuffer().put(words)
        tags.copy(fingerprint = buffer.array()).also { dao.save(it) }
    }

    private fun tags(song: SongRef, version: FileVersion): AudioEvidence {
        val uri = song.uri.toUri()
        // TagLib's FileStream takes ownership of each descriptor.
        fun fd() = checkNotNull(context.contentResolver.openFileDescriptor(uri, "r")).detachFd()
        val props = runCatching { TagLib.getAudioProperties(fd()) }.getOrNull()
        val map = runCatching { TagLib.getMetadata(fd(), false)?.propertyMap }.getOrNull()
        fun values(key: String) = map?.get(key)?.toList().orEmpty()
        val mime = runCatching {
            val extractor = MediaExtractor()
            try {
                context.contentResolver.openAssetFileDescriptor(uri, "r")!!.use { extractor.setDataSource(it) }
                (0 until extractor.trackCount).mapNotNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
                    .first { it.startsWith("audio/") }
            } finally { extractor.release() }
        }.getOrNull()
        // Some Android extractors expose the decoded raw stream for FLAC.
        val codec = if (mime == "audio/raw" || mime == null) {
            val magic = runCatching { context.contentResolver.openInputStream(uri)?.use {
                val signature = ByteArray(4)
                java.io.DataInputStream(it).readFully(signature)
                String(signature, Charsets.US_ASCII)
            } }.getOrNull()
            if (magic == "fLaC") "audio/flac" else mime
        } else mime
        return AudioEvidence(song.uri, version.stamp, version.size, codec.orEmpty(), props?.bitrate ?: 0,
            props?.sampleRate ?: 0, props?.channels ?: 0, values("ISRC").mapNotNull(::isrc).distinct().joinToString(","),
            values("MUSICBRAINZ_TRACKID").mapNotNull(::mbid).distinct().joinToString(","),
            props?.length?.takeIf { it > 0 }?.toLong() ?: song.durationMs)
    }

    suspend fun sameBytes(left: SongRef, right: SongRef): Boolean {
        val resolver = context.contentResolver
        val job = currentCoroutineContext()
        val a = ByteArray(65536)
        val b = ByteArray(65536)
        resolver.openInputStream(left.uri.toUri())!!.buffered().use { first ->
            resolver.openInputStream(right.uri.toUri())!!.buffered().use { second ->
                var total = 0L
                while (true) {
                    job.ensureActive()
                    val n = first.read(a)
                    if (n < 0) return total > 0 && second.read() < 0
                    var read = 0
                    while (read < n) {
                        val count = second.read(b, read, n - read)
                        if (count <= 0) return false
                        read += count
                    }
                    if (!a.contentEquals(b)) return false
                    total += n
                }
            }
        }
    }
}
