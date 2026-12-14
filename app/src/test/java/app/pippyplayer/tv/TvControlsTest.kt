package app.pippyplayer.tv

import android.app.Application
import android.os.Looper
import android.view.KeyEvent
import android.view.KeyEvent.*
import android.view.ViewConfiguration
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TvControlsTest {
    private class Window(override val centerX: Int, override val centerY: Int) : TvPlayer {
        var selected = false
        var dimmed = false
        var icon: TvAction? = null
        val executed = mutableListOf<TvAction>()
        override fun show(dim: Boolean, focused: Boolean, action: TvAction?) {
            selected = focused
            dimmed = dim
            icon = action
        }
        override fun execute(action: TvAction) { executed.add(action) }
    }

    private val a = Window(10, 10)
    private val b = Window(100, 10)
    private val c = Window(10, 100)
    private var replayed = 0
    private val controls = TvControls { replayed++ }
    private fun press(key: Int = KEYCODE_DPAD_CENTER, consumed: Boolean = true) {
        for (type in listOf(ACTION_DOWN, ACTION_UP))
            assertEquals(consumed, controls.handle(KeyEvent(type, key)) { true })
    }
    private fun triple() = repeat(3) { press() }
    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(
        ViewConfiguration.getMultiPressTimeout().toLong(), TimeUnit.MILLISECONDS)

    @Test fun onlyConsumesSelectWhenVisibleAndReplayAvailable() {
        press(consumed = false)
        controls.updatePlayers(listOf(a))
        assertFalse(controls.handle(KeyEvent(ACTION_DOWN, KEYCODE_ENTER)) { false })
        press(KEYCODE_DPAD_UP, false)
        press()
        assertEquals(0, replayed)
        settle()
        assertEquals(1, replayed)
        press()
        press()
        settle()
        assertEquals(3, replayed)
        triple()
        assertEquals(TvAction.STOP, a.icon)
        triple()
        settle()
        assertFalse(a.selected)
        assertTrue(a.executed.isEmpty())
        assertEquals(3, replayed)
        press(KEYCODE_BACK, false)
    }

    @Test fun spatialPickerBackAndExitDoNotChangePlayback() {
        controls.updatePlayers(listOf(a, b, c))
        triple()
        assertTrue(a.selected && b.dimmed && c.dimmed)
        assertNull(a.icon)
        press(KEYCODE_DPAD_DOWN)
        assertTrue(c.selected)
        press(KEYCODE_DPAD_UP)
        press(KEYCODE_DPAD_RIGHT)
        assertTrue(b.selected)
        press()
        settle()
        assertEquals(TvAction.STOP, b.icon)
        press(KEYCODE_BACK)
        assertTrue(b.selected)
        assertNull(b.icon)
        triple()
        assertFalse(a.dimmed || b.selected || c.dimmed)
        triple()
        press()
        settle()
        press(KEYCODE_DPAD_DOWN)
        assertEquals(TvAction.EXIT, a.icon)
        press()
        settle()
        assertFalse(a.selected)
        assertTrue(a.executed.isEmpty() && b.executed.isEmpty())
    }

    @Test fun actionsTargetSelectedPlayerAndStopReleasesInput() {
        controls.updatePlayers(listOf(a, b))
        triple()
        press(KEYCODE_DPAD_RIGHT)
        press()
        settle()
        press(KEYCODE_DPAD_LEFT)
        press()
        settle()
        repeat(2) { press(KEYCODE_DPAD_RIGHT) }
        press()
        settle()
        press(KEYCODE_DPAD_LEFT)
        press()
        settle()
        assertEquals(listOf(TvAction.PREVIOUS, TvAction.NEXT, TvAction.STOP), b.executed)
        assertTrue(a.executed.isEmpty())
        press(KEYCODE_DPAD_LEFT, false)
    }

    @Test fun backCancelsPendingStopWithoutNavigatingTheForegroundApp() {
        controls.updatePlayers(listOf(a))
        triple()
        press()
        press(KEYCODE_BACK)
        settle()
        assertFalse(a.selected)
        assertTrue(a.executed.isEmpty())
        assertEquals(0, replayed)
    }

    @Test fun hidingLastPlayerPreservesPendingForegroundClick() {
        controls.updatePlayers(listOf(a))
        press()
        controls.updatePlayers(emptyList())
        settle()
        assertEquals(1, replayed)
    }

    @Test fun removalCancelsPendingStopAndReleasesOtherPlayers() {
        controls.updatePlayers(listOf(a))
        triple()
        press()
        controls.updatePlayers(listOf(b))
        settle()
        assertTrue(a.executed.isEmpty())
        assertFalse(b.dimmed)
        press(KEYCODE_DPAD_DOWN, false)
    }
}
