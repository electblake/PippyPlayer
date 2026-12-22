package app.pippyplayer.tv

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class AudioDetectionTest {
    private val rules = AudioRules(detectMusic = true, detectTalking = true, talkingVolume = 72)

    @Test fun musicTakesPrecedenceEvenWhenOnlyTalkingIsEnabled() {
        val both = AudioScores(0.3f, 0.9f)
        assertEquals(0, rules.volume(both, 35))
        assertEquals(35, rules.copy(detectMusic = false).volume(both, 35))
        val speech = AudioScores(0.29f, 0.5f)
        assertEquals(72, rules.volume(speech, 35))
        assertEquals(35, rules.copy(detectTalking = false).volume(speech, 35))
        assertEquals(35, rules.volume(null, 35))
        assertEquals(35, rules.volume(AudioScores(0f, 0f), 35))
        assertEquals(35, AudioRules().volume(both, 35))
    }

    @Test fun fractionalStereoInputStopsAtOneWindow() {
        val sample = AudioSample()
        val pcm = ByteBuffer.allocate(441 * 4).order(ByteOrder.nativeOrder())
        repeat(441) { pcm.putShort(16384).putShort(0) }
        repeat(97) {
            pcm.rewind()
            assertFalse(sample.append(pcm, 44100, 2, false))
        }
        pcm.rewind()
        assertTrue(sample.append(pcm, 44100, 2, false))
        assertEquals(221 * 4, pcm.position())
        assertTrue(sample.waveform.all { it == 0.25f })
    }

    @Test fun monoFloatAtEightKhzIsUpsampled() {
        val pcm = ByteBuffer.allocate(7800 * 4).order(ByteOrder.nativeOrder())
        repeat(7800) { pcm.putFloat(-0.75f) }
        pcm.rewind()
        val sample = AudioSample()
        assertTrue(sample.append(pcm, 8000, 1, true))
        assertTrue(sample.waveform.all { it == -0.75f })
    }
}
