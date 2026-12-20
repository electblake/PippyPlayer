package app.pippyplayer.tv

import android.app.Application
import android.graphics.RectF
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FramingTest {
    private val view = VideoViewport(RectF(0f, 0f, 1f, 1f), 16f/9, 0, false, false, 1f, 0, 0)

    @Test fun panRespectsAsymmetricCropAndFlips() {
        val cropped = view.copy(crop = RectF(.2f, 0f, .95f, .9f), zoom = 2f, panX = 100, panY = -100)
        assertEquals(.7f, cropped.manual.x, .001f)
        assertEquals(-.6f, cropped.manual.y, .001f)
        assertEquals(-.55f, cropped.copy(flipX = true).manual.x, .001f)
        assertEquals(0f, view.copy(panX = 100).manual.x, .001f)
        assertEquals(-.5f, view.copy(rotation = 90, zoom = 2f, panX = 100).manual.y, .001f)
    }

    @Test fun smallSubjectsZoomButLargeSubjectsNeverShrinkBelowManual() {
        val small = view.center(RectF(.8f,.4f,.9f,.6f))
        assertEquals(3f, small.zoom, .001f)
        assertEquals(-1f, small.x, .001f)
        assertEquals(0f, small.y, .001f)
        assertEquals(1.5f, view.copy(zoom = 1.5f).center(RectF(0f,0f,1f,1f)).zoom)
    }

    @Test fun repeatedSamplesSettleOnTimeAndRetargetingKeepsVelocity() {
        val motion = FramingMotion(view)
        val target = Framing(2f, .4f, 0f)
        for (t in 0L..800L step 200) motion.steer(target, t, 1000)
        assertEquals(1.5f, motion.at(500).zoom, .001f)
        assertEquals(target, motion.at(1000))
        motion.steer(view.manual, 1000, 1000)
        val before = motion.at(1499)
        val mid = motion.at(1500)
        motion.steer(Framing(3f, -.9f, 1f), 1500, 500)
        assertEquals(mid, motion.at(1500))
        assertEquals(mid.x - before.x, motion.at(1501).x - mid.x, .0001f)
        for (t in 1500L..2000L) assertEquals(motion.at(t), view.limit(motion.at(t)))
        assertFalse(motion.moving(2000))
        motion.steer(view.manual, 2000, 0)
        assertEquals(view.manual, motion.at(2000))
    }
}
