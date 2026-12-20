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
