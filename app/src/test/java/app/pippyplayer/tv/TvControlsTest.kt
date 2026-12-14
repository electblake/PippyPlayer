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

    private fun hold(exclusive: Boolean = false) {
        val key = KEYCODE_DPAD_CENTER
        assertEquals(exclusive, controls.handle(KeyEvent(ACTION_DOWN, key)) { exclusive })
        shadowOf(Looper.getMainLooper()).idleFor(999, TimeUnit.MILLISECONDS)
        assertFalse(a.selected)
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.MILLISECONDS)
        assertTrue(a.selected)
        assertEquals(exclusive, controls.handle(KeyEvent(0, 1001, ACTION_DOWN, key, 2)) { exclusive })
        assertEquals(exclusive, controls.handle(KeyEvent(ACTION_UP, key)) { exclusive })
        settle()
        assertTrue(a.executed.isEmpty())
    }

    @Test fun holdWorksWithoutReplayAndReleaseNeverPressesStop() {
        press(consumed = false)
        controls.updatePlayers(listOf(a))
        repeat(3) {
            for (type in listOf(ACTION_DOWN, ACTION_UP))
                assertFalse(controls.handle(KeyEvent(type, KEYCODE_DPAD_CENTER)) { false })
        }
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        assertFalse(a.selected)
        hold()
        assertEquals(TvAction.STOP, a.icon)
        triple()
        settle()
        assertFalse(a.selected)
        assertTrue(a.executed.isEmpty())
        assertEquals(0, replayed)
        press(KEYCODE_BACK, false)
    }

    @Test fun exclusiveShortClickReplaysOnReleaseAndHoldDoesNotReplay() {
        controls.updatePlayers(listOf(a))
        press()
        assertEquals(1, replayed)
        hold(exclusive = true)
        assertEquals(1, replayed)
    }

    @Test fun disappearingPlayerCancelsHold() {
        controls.updatePlayers(listOf(a))
        assertFalse(controls.handle(KeyEvent(ACTION_DOWN, KEYCODE_ENTER)) { false })
        controls.updatePlayers(emptyList())
        controls.updatePlayers(listOf(b))
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        assertFalse(b.selected)
        assertFalse(controls.handle(KeyEvent(ACTION_UP, KEYCODE_ENTER)) { false })
    }

    @Test fun spatialPickerBackAndExitDoNotChangePlayback() {
        controls.updatePlayers(listOf(a, b, c))
        hold()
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
        hold()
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
        hold()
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
        hold()
        press()
        press(KEYCODE_BACK)
        settle()
        assertFalse(a.selected)
        assertTrue(a.executed.isEmpty())
        assertEquals(0, replayed)
    }

    @Test fun hidingLastPlayerDoesNotDuplicateForegroundClick() {
        controls.updatePlayers(listOf(a))
        press()
        controls.updatePlayers(emptyList())
        settle()
        assertEquals(1, replayed)
    }

    @Test fun removalCancelsPendingStopAndReleasesOtherPlayers() {
        controls.updatePlayers(listOf(a))
        hold()
        press()
        controls.updatePlayers(listOf(b))
        settle()
        assertTrue(a.executed.isEmpty())
        assertFalse(b.dimmed)
        press(KEYCODE_DPAD_DOWN, false)
    }
}
