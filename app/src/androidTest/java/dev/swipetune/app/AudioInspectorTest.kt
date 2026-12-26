package dev.swipetune.app

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin
import kotlin.random.Random

/** Synthetic changing frequencies. Never touches MediaStore or a user's music. */
class AudioInspectorTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private fun generate(file: File, seed: Int, delay: Int = 0): SongRef {
        val rate = 22050
        val length = rate * (18 + delay)
        val pcm = ByteBuffer.allocate(44 + 2 * length).order(ByteOrder.LITTLE_ENDIAN)
        pcm.put("RIFF".toByteArray()).putInt(pcm.capacity() - 8).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(length * 2)
        pcm.position(44 + 2 * rate * delay)
        val random = Random(seed)
        repeat(18 * 5) {
            val a = random.nextDouble(.03, .7)
            val b = random.nextDouble(.03, .7)
            repeat(rate / 5) { n ->
                pcm.putShort((12000 * sin(a * n) + 8000 * sin(b * n)).toInt().toShort())
            }
        }
        file.writeBytes(pcm.array())
        return SongRef(Uri.fromFile(file).toString(), file.name, durationMs = (18 + delay) * 1000L)
    }

    @Test fun decoderAndMatcherHandleOffsetChangedTagsAndUnrelatedAudio() = runBlocking {
        val folder = File(app.cacheDir, "probe-" + System.nanoTime()).also { check(it.mkdir()) }
        try {
            val inspector = AudioInspector(app)
            val original = generate(folder.resolve("first.wav"), 8)
            val offset = generate(folder.resolve("offset.wav"), 8, 1)
            val copy = generate(folder.resolve("copy.wav"), 8)
            val other = generate(folder.resolve("other.wav"), 42)
            val stamp = inspector.read(original).stamp
            assertTrue(inspector.sameBytes(original, copy))
            assertFalse(inspector.sameBytes(original, other))
            val result = DuplicateFinder.scan(listOf(original, offset, copy, other), inspector) {}
            assertEquals(0, result.skipped)
            assertEquals(1, result.results.count { it.kind == MatchKind.EXACT })
            assertEquals(result.results.map { it.kind to it.overlap }.toString(), 2, result.results.count { it.kind == MatchKind.AUDIO })
            assertTrue(result.results.none { it.left.uri == other.uri || it.right.uri == other.uri })
            val cached = inspector.read(original)
            assertNotNull(cached.fingerprint)
            assertTrue(AudioPrint.pack(cached.words()!!)!!.size > 40)
            generate(folder.resolve("first.wav"), 42, 1)
            val changed = inspector.read(original)
            assertNotEquals(stamp, changed.stamp)
            assertNull(changed.fingerprint)
        } finally { folder.deleteRecursively() }
    }
}
