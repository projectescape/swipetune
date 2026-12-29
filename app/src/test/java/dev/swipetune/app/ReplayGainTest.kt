package dev.swipetune.app

import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplayGainTest {
    @Test fun readsTrackGainFromEveryTagFormat() {
        assertEquals(-6f, replayGainTrackDb(Metadata(TextInformationFrame("TXXX", "replaygain_track_gain", listOf("-6.00 dB")))))
        assertEquals(-3.5f, replayGainTrackDb(Metadata(VorbisComment("REPLAYGAIN_TRACK_GAIN", "-3.50 dB"))))
        assertEquals(-6f, replayGainTrackDb(Metadata(InternalFrame("com.apple.iTunes", "replaygain_track_gain", "-6.00 dB"))))
    }

    @Test fun ignoresOtherTagsAndAlbumGain() {
        assertNull(replayGainTrackDb(null))
        assertNull(replayGainTrackDb(Metadata(
            InternalFrame("com.apple.iTunes", "replaygain_album_gain", "-9.00 dB"),
            VorbisComment("ARTIST", "-1"),
        )))
    }

    // Tracks.Group needs Android's TextUtils, so the selected-format lookup itself is covered by
    // ReplayGainPlaybackTest on a device. This is the per-track decision the listener makes.
    @Test fun taggedM4aThenUntaggedTrackReturnsToUnityGain() {
        val tagged = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setMetadata(Metadata(InternalFrame("com.apple.iTunes", "replaygain_track_gain", "-6.00 dB"))).build()
        val untagged = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build()
        assertEquals(0.501f, replayGainFactor(replayGainTrackDb(tagged.metadata)), 0.001f)
        assertEquals(1f, replayGainFactor(replayGainTrackDb(untagged.metadata)))
        assertNull(Tracks.EMPTY.selectedAudioMetadata())
    }

    @Test fun neverAmplifies() {
        assertEquals(1f, replayGainFactor(4f))
    }
}
