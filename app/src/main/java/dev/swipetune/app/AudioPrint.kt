package dev.swipetune.app

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.net.toUri
import android.os.SystemClock
import kotlinx.coroutines.ensureActive
import java.nio.ByteOrder
import kotlin.coroutines.CoroutineContext

internal object AudioPrint {
    init { System.loadLibrary("swipetune_audio") }
    private external fun begin(rate: Int, channels: Int): Int
    private external fun feed(data: ShortArray, size: Int): Int
    private external fun end(flush: Int): IntArray?
    external fun pack(words: IntArray): ByteArray?
    external fun overlap(a: IntArray, b: IntArray): Int

    // Keep decoding and JNI on the same worker. No suspension inside the stream.
    fun decode(context: Context, song: SongRef, job: CoroutineContext): IntArray {
        val uri = song.uri.toUri()
        require(uri.scheme == "content" || uri.scheme == "file")
        val input = MediaExtractor()
        try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")!!.use { input.setDataSource(it) }
            val index = (0 until input.trackCount).first {
                input.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            input.selectTrack(index)
            val format = input.getTrackFormat(index)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                decoder.configure(format, null, null, 0)
                decoder.start()
                return stream(input, decoder, job)
            } finally {
                end(0)
                decoder.release()
            }
        } finally { input.release() }
    }

    private fun stream(input: MediaExtractor, decoder: MediaCodec, job: CoroutineContext): IntArray {
        val info = MediaCodec.BufferInfo()
        val eos = MediaCodec.BUFFER_FLAG_END_OF_STREAM
        var inputDone = false
        var rate = 0
        var channels = 0
        var pcm = ShortArray(8192)
        var sampleCount = 0L
        var lastActivity = SystemClock.elapsedRealtime()
        while (true) {
            job.ensureActive()
            check(SystemClock.elapsedRealtime() - lastActivity < 10_000)
            if (!inputDone) {
                val i = decoder.dequeueInputBuffer(2000)
                if (i >= 0) {
                    val size = input.readSampleData(decoder.getInputBuffer(i)!!, 0)
                    inputDone = size < 0
                    decoder.queueInputBuffer(i, 0, size.coerceAtLeast(0), input.sampleTime.coerceAtLeast(0), if (inputDone) eos else 0)
                    if (!inputDone) input.advance()
                }
            }
            val i = decoder.dequeueOutputBuffer(info, if (inputDone) 5000 else 1000)
            if (i < 0) continue
            lastActivity = SystemClock.elapsedRealtime()
            try {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val format = decoder.getOutputFormat(i)
                    val hz = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    val count = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (rate == 0) {
                        require(hz in 8000..192000 && count in 1..8)
                        check(begin(hz, count) == 1)
                        rate = hz
                        channels = count
                    }
                    require(hz == rate && count == channels)
                    val data = decoder.getOutputBuffer(i)!!.order(ByteOrder.nativeOrder())
                    val encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    require(encoding == AudioFormat.ENCODING_PCM_16BIT || encoding == AudioFormat.ENCODING_PCM_FLOAT)
                    val samples = info.size / if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                    require(samples % channels == 0)
                    if (pcm.size < samples) pcm = ShortArray(samples)
                    if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                        val floats = data.asFloatBuffer()
                        repeat(samples) { pcm[it] = (floats.get().coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
                    } else data.asShortBuffer().get(pcm, 0, samples)
                    check(feed(pcm, samples) == 1)
                    sampleCount += samples
                    // Do not classify a long recording using a truncated intro.
                    require(sampleCount <= rate.toLong() * channels * 1800)
                }
            } finally { decoder.releaseOutputBuffer(i, false) }
            if (info.flags and eos != 0) break
        }
        val ms = sampleCount * 1000 / (rate * channels).coerceAtLeast(1)
        require(ms > 5000)
        return checkNotNull(end(1)).also { require(it.size > 20 && it.take(200).distinct().size >= 8) }
    }
}
