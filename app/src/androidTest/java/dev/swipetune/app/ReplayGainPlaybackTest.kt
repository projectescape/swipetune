package dev.swipetune.app

import android.app.Application
import android.content.ComponentName
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/** Plays generated M4A files through PlaybackService. Never touches the user's music. */
class ReplayGainPlaybackTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val folder = File(app.cacheDir, "replaygain-" + System.nanoTime()).also { check(it.mkdir()) }
    private val preferences = PlaybackPreferencesStore(app)
    private val saved = preferences.load()

    @After fun cleanUp() {
        preferences.save(saved)
        folder.deleteRecursively()
    }

    @Test fun taggedM4aIsAttenuatedAndTheNextUntaggedTrackReturnsToUnity() {
        preferences.save(saved.copy(replayGainEnabled = true))
        val untagged = silentM4a(folder.resolve("untagged.m4a"))
        val tagged = folder.resolve("tagged.m4a").also { it.writeBytes(withFreeformTag(untagged.readBytes(), "replaygain_track_gain", "-6.00 dB")) }

        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val controller = MediaController.Builder(app, token).buildAsync().get(10, TimeUnit.SECONDS)
        fun <T> onMain(block: () -> T): T {
            var result: Result<T>? = null
            instrumentation.runOnMainSync { result = runCatching(block) }
            return result!!.getOrThrow()
        }
        fun awaitVolume(expected: Float) {
            val deadline = System.currentTimeMillis() + 10_000
            while (System.currentTimeMillis() < deadline && kotlin.math.abs(onMain { controller.volume } - expected) > 0.01f) Thread.sleep(50)
            assertEquals(expected, onMain { controller.volume }, 0.01f)
        }
        try {
            onMain {
                controller.setMediaItems(listOf(tagged, untagged).map { MediaItem.fromUri(Uri.fromFile(it)) })
                controller.prepare()
            }
            awaitVolume(0.501f)
            onMain { controller.seekToNextMediaItem() }
            awaitVolume(1f)
        } finally {
            onMain {
                controller.clearMediaItems()
                controller.release()
            }
        }
    }

    /** One second of AAC silence muxed into an MP4 container. */
    private fun silentM4a(file: File): File {
        val rate = 44_100
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var pcmBytes = rate * 2
        var inputDone = false
        val info = MediaCodec.BufferInfo()
        while (true) {
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(10_000)
                if (index >= 0) {
                    val buffer = codec.getInputBuffer(index)!!
                    val size = minOf(buffer.capacity(), pcmBytes)
                    buffer.clear(); buffer.put(ByteArray(size))
                    pcmBytes -= size
                    val presentationUs = (rate * 2 - pcmBytes - size) * 1_000_000L / (rate * 2)
                    inputDone = pcmBytes == 0
                    codec.queueInputBuffer(index, 0, size, presentationUs, if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                }
            }
            val out = codec.dequeueOutputBuffer(info, 10_000)
            when {
                out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(codec.outputFormat); muxer.start() }
                out >= 0 -> {
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                        muxer.writeSampleData(track, codec.getOutputBuffer(out)!!, info)
                    }
                    codec.releaseOutputBuffer(out, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        }
        codec.stop(); codec.release()
        muxer.stop(); muxer.release()
        return file
    }

    /**
     * Adds moov/udta/meta/ilst/---- (an iTunes freeform atom, which is how taggers store
     * ReplayGain in M4A). Chunk offsets move when moov precedes the sample data.
     */
    private fun withFreeformTag(mp4: ByteArray, name: String, value: String): ByteArray {
        fun box(type: String, vararg parts: ByteArray): ByteArray {
            val body = parts.fold(ByteArray(0), ByteArray::plus)
            return ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray()).put(body).array()
        }
        val zero4 = ByteArray(4)
        val freeform = box("----",
            box("mean", zero4, "com.apple.iTunes".toByteArray()),
            box("name", zero4, name.toByteArray()),
            box("data", byteArrayOf(0, 0, 0, 1), zero4, value.toByteArray()),
        )
        val handler = box("hdlr", zero4, zero4, "mdir".toByteArray(), "appl".toByteArray(), ByteArray(9))
        val udta = box("udta", box("meta", zero4, handler, box("ilst", freeform)))

        val data = ByteBuffer.wrap(mp4)
        fun type(at: Int) = String(mp4, at + 4, 4)
        fun topLevel(type: String): Int {
            var at = 0
            while (at < mp4.size) { if (type(at) == type) return at; at += data.getInt(at) }
            error("No $type box")
        }
        val moov = topLevel("moov")
        val moovSize = data.getInt(moov)
        val shift = if (moov < topLevel("mdat")) udta.size else 0
        val patched = mp4.copyOf()
        val patchedData = ByteBuffer.wrap(patched)
        fun visit(start: Int, end: Int) {
            var at = start
            while (at < end) {
                val size = data.getInt(at)
                when (type(at)) {
                    "udta" -> error("Muxer already wrote udta")
                    "trak", "mdia", "minf", "stbl" -> visit(at + 8, at + size)
                    "stco" -> repeat(data.getInt(at + 12)) { i ->
                        val offset = at + 16 + 4 * i
                        patchedData.putInt(offset, data.getInt(offset) + shift)
                    }
                    "co64" -> repeat(data.getInt(at + 12)) { i ->
                        val offset = at + 16 + 8 * i
                        patchedData.putLong(offset, data.getLong(offset) + shift)
                    }
                }
                at += size
            }
        }
        visit(moov + 8, moov + moovSize)
        patchedData.putInt(moov, moovSize + udta.size)
        return ByteArrayOutputStream().apply {
            write(patched, 0, moov + moovSize)
            write(udta)
            write(patched, moov + moovSize, patched.size - moov - moovSize)
        }.toByteArray()
    }
}
