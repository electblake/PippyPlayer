package app.pippyplayer.tv

import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

@UnstableApi
class PlaybackRenderersTest {
    private fun sample(vararg bytes: Int): ByteBuffer =
        ByteBuffer.allocateDirect(64).apply { bytes.forEach { put(it.toByte()) } }

    @Test fun recognizesDisposableAvcAfterAnAccessUnitDelimiterWithoutMovingCodecInput() {
        val input = sample(0, 0, 0, 1, 9, 0xf0, 0, 0, 1, 1, 0x88)
        val before = input.position()
        assertTrue(disposableAvc(input))
        assertEquals(before, input.position())
        assertTrue(disposableAvc(sample(0, 0, 0, 1, 1, 0x88)))
    }

    @Test fun keepsReferencesKeyframesParametersAndMetadata() {
        for (header in listOf(0x21, 0x41, 0x61, 0x65, 0x67, 0x68, 6, 9)) {
            assertFalse(disposableAvc(sample(0, 0, 1, header, 0x88)))
        }
        assertFalse(disposableAvc(sample(0, 0, 0, 1)))
        assertFalse(disposableAvc(sample(0, 0, 1, 6, 0x88, 0, 0, 1, 1, 0x88)))
    }

    @Test fun onlyDisposablePicturesCompetingWithAReferenceAreSkipped() {
        val tv = ReferenceFrames(60f)
        val highRefresh = ReferenceFrames(120f)
        for (screen in listOf(tv, highRefresh)) {
            assertFalse(screen.skip(133_333, 3f, false))
            assertFalse(screen.skip(66_667, 3f, false))
        }
        assertTrue(tv.skip(33_333, 3f, true))
        assertFalse(highRefresh.skip(33_333, 3f, true))
        assertTrue(highRefresh.skip(100_000, 6f, true))
        assertTrue(tv.skip(166_667, 4f, true))
        assertFalse(tv.skip(166_667, 4f, false))
        tv.reset()
        assertFalse(tv.skip(166_667, 4f, true))
    }
}
