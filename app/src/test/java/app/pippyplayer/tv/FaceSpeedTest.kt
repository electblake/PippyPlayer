package app.pippyplayer.tv

import org.junit.Assert.*
import org.junit.Test

class FaceSpeedTest {
    private val state = FaceSpeed()

    @Test fun absenceNeedsFreshConfirmationAndReturnNeedsTwoFaces() {
        state.sample(false, 0, 1000)
        state.sample(true, 900, 1000)
        state.sample(false, 1000, 1000)
        state.sample(false, 1999, 1000)
        assertFalse(state.active)
        state.sample(false, 2000, 1000)
        assertTrue(state.active)
        repeat(10) {
            state.sample(it % 2 == 0, 2100L + it, 1000)
            assertTrue(state.active)
        }
        state.sample(true, 2200, 1000)
        state.sample(null, 2300, 1000)
        state.sample(true, 2400, 1000)
        assertTrue(state.active)
        state.sample(true, 2500, 1000)
        assertFalse(state.active)
    }

    @Test fun halfSecondsUseExactBoundariesFromEachDecision() {
        state.sample(false, 0, 500, 1500)
        state.sample(false, 499, 500, 1500)
        assertEquals(FaceSpeed.Stage.MANUAL, state.stage)
        state.sample(false, 500, 500, 1500, detectedAt = 540)
        state.sample(false, 2039, 500, 1500)
        assertEquals(FaceSpeed.Stage.FIRST, state.stage)
        state.sample(false, 2040, 500, 1500)
        assertEquals(FaceSpeed.Stage.SECOND, state.stage)
    }

    @Test fun additionalDelayStartsOnFirstChangeAndBothStagesRestore() {
        fun sample(time: Long, face: Boolean? = false) = state.sample(face, time, 1000, 5000)
        sample(0)
        state.sample(false, 1100, 1000, 5000, detectedAt = 1200)
        sample(6199)
        assertEquals(FaceSpeed.Stage.FIRST, state.stage)
        sample(6200)
        assertEquals(FaceSpeed.Stage.SECOND, state.stage)
        sample(6300, true)
        assertEquals(FaceSpeed.Stage.SECOND, state.stage)
        sample(6400, true)
        assertEquals(FaceSpeed.Stage.MANUAL, state.stage)
    }

    @Test fun secondStageRequiresContinuousAbsenceAndCanBeSwitchedOff() {
        state.sample(false, 0, 1000)
        state.sample(false, 1000, 1000)
        state.sample(false, 8000, 1000)
        assertEquals(FaceSpeed.Stage.FIRST, state.stage)
        state.resetSecond()
        state.sample(false, 9000, 1000, 2000)
        state.sample(true, 10900, 1000, 2000)
        state.sample(false, 11000, 1000, 2000)
        assertEquals(FaceSpeed.Stage.FIRST, state.stage)
        state.sample(false, 13000, 1000, 2000)
        assertEquals(FaceSpeed.Stage.SECOND, state.stage)
        state.resetSecond()
        assertEquals(FaceSpeed.Stage.FIRST, state.stage)
    }

    @Test fun unavailableFrameAndResetBreakEvidence() {
        state.sample(false, 0, 3000)
        state.sample(null, 2900, 3000)
        state.sample(false, 3000, 3000)
        assertFalse(state.active)
        state.sample(false, 6000, 3000)
        assertTrue(state.active)
        state.reset()
        state.sample(false, 7000, 0)
        assertFalse(state.active)
        state.sample(false, 7100, 0)
        assertTrue(state.active)
    }
}
