package app.pippyplayer.tv

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import org.junit.Assert.*
import org.junit.Test

@UnstableApi
class PlaybackRenderersTest {
    @Test fun onlyIndependentDisposableSamplesAreEligible() {
        val sample = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)
        assertFalse(canSkipSample(sample, 4f))
        sample.setFlags(C.BUFFER_FLAG_NOT_DEPENDED_ON)
        for (speed in listOf(1f, 2f, 2.5f)) assertFalse(canSkipSample(sample, speed))
        assertTrue(canSkipSample(sample, 3f))
        assertTrue(canSkipSample(sample, 4f))
        assertTrue(canSkipSample(sample, 6f))
        for (flag in listOf(C.BUFFER_FLAG_KEY_FRAME, C.BUFFER_FLAG_ENCRYPTED, C.BUFFER_FLAG_LAST_SAMPLE,
            C.BUFFER_FLAG_FIRST_SAMPLE, C.BUFFER_FLAG_END_OF_STREAM, C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA)) {
            sample.setFlags(C.BUFFER_FLAG_NOT_DEPENDED_ON or flag)
            assertFalse(canSkipSample(sample, 4f))
        }
    }

    @Test fun cadenceUsesPresentationTimeEvenWhenDecodedOutOfOrder() {
        val frames = listOf(0, 4, 1, 2, 3, 8, 5, 6, 7)
        fun kept(speed: Float) = frames.filterNot { skipFastFrame(it * 1_000_000L / 30, 30f, speed) }
        assertEquals(frames, kept(1f))
        assertEquals(frames, kept(2f))
        assertEquals(listOf(0, 4, 2, 8, 6), kept(3f))
        assertEquals(listOf(0, 4, 2, 8, 6), kept(4f))
        assertEquals(listOf(0, 4, 8), kept(6f))
        assertFalse(skipFastFrame(33_333, -1f, 6f))
        assertFalse(skipFastFrame(-33_333, 30f, 6f))
    }
}
