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
        assertEquals(1f/3 - .2f, small.y, .001f)
        assertEquals(1.5f, view.copy(zoom = 1.5f).center(RectF(0f,0f,1f,1f)).zoom)
    }

    @Test fun minimumZoomTracksEdgesAndReturnsToManual() {
        val top = 1f/3
        for (i in 0..25) {
            val x = .25f + i/100f
            for (cx in listOf(x, 1-x)) {
                val frame = view.center(RectF(cx-.05f, top, cx+.05f, top+.15f))
                assertEquals(.5f/x, frame.zoom, .001f)
                assertEquals(0f, (cx-.5f)*frame.zoom + frame.x, .001f)
                assertEquals(top, .5f + (top-.5f)*frame.zoom + frame.y, .001f)
                assertEquals(frame, view.limit(frame))
            }
        }
        for (y in listOf(1f/6, 2f/3)) {
            val frame = view.center(RectF(.45f,y,.55f,y+.1f))
            assertEquals(2f, frame.zoom, .001f)
            assertEquals(top, .5f + (y-.5f)*frame.zoom + frame.y, .001f)
        }
        val touching = view.center(RectF(.4f,0f,.6f,.2f))
        assertEquals(1f, touching.zoom, .001f)
        val tall = view.center(RectF(.35f,.05f,.65f,.95f))
        assertTrue(tall.zoom <= 1.011f)
        assertEquals(.96f, .5f + .45f * tall.zoom + tall.y, .001f)
        assertTrue(.5f - .45f * tall.zoom + tall.y >= .04f)
        assertEquals(view.manual, view.center(RectF(.3f,0f,.7f,1f)))
    }

    @Test fun rotatedPortraitUsesScreenTopAndCroppedCenter() {
        val portrait = view.copy(aspect = 9f/16, rotation = 90, flipX = true, flipY = true,
            crop = RectF(.1f,.2f,1f,.9f), zoom = 1.5f)
        val f = portrait.center(RectF(.4f,.45f,.6f,.65f))
        assertEquals(1.5f, f.zoom, .001f)
        assertEquals(.55f, .5f + (.55f-.5f)*f.zoom + f.y, .001f)
        assertEquals(.7f, .5f + (.6f-.5f)*f.zoom + f.x, .001f)
    }

    @Test fun easingChangesProgressButNotDeadlineOrRetargetPosition() {
        val target = Framing(2f, .4f, -.2f)
        for ((curve, progress) in CenteringEasing.entries.zip(listOf(.15625f, .25f, .0625f, .4375f))) {
            val motion = FramingMotion(view)
            motion.steer(target, 0, 1000, curve)
            assertEquals(view.manual + (target - view.manual) * progress, motion.at(250))
            assertEquals(target, motion.at(1000))
            motion.steer(view.manual, 1000, 1000, curve)
            val mid = motion.at(1400)
            motion.steer(target, 1400, 1000, curve)
            assertEquals(mid, motion.at(1400))
            motion.steer(view.manual, 1500, 0, curve)
            assertEquals(view.manual, motion.at(1500))
        }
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
