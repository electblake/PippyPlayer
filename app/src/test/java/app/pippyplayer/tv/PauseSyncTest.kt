package app.pippyplayer.tv

import android.app.Application
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.ComponentName
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.children
import org.robolectric.Robolectric
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Looper
import android.view.KeyEvent
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PauseSyncTest {
    private val context = RuntimeEnvironment.getApplication()
    private val session = MediaSession(context, "private media title")
    private val controller = session.controller
    private val main = shadowOf(controller)
    private val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
    private val listener = ComponentName(context, PauseSessionAccess::class.java)
    private var calls = 0

    private fun state(value: Int) = PlaybackState.Builder().setState(value, 0, 1f).build()

    @Before fun connect() {
        PauseSync.pauseAll = { calls++ }
        PauseSync.sessionsConnected = true
        notifications.setNotificationListenerAccessGranted(listener, true)
        main.setPlaybackState(state(PlaybackState.STATE_PLAYING))
    }

    @After fun close() {
        PauseSync.enable(context, false)
        PauseSync.sessionsConnected = false
        PauseSync.pauseAll = null
        session.release()
    }

    @Test fun onlyAnEnabledPausePressIsRecorded() {
        val pause = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE)
        val initial = PauseSync.report()
        PauseSync.press(context, pause)
        assertEquals(initial, PauseSync.report())
        PauseSync.enable(context, true)
        PauseSync.press(context, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        PauseSync.press(context, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
        assertEquals(initial, PauseSync.report())
        PauseSync.sessionsConnected = false
        PauseSync.test()
        PauseSync.press(context, pause)
        assertTrue(PauseSync.report().contains("No session access"))
        assertFalse(PauseSync.report().contains("Waiting"))
        assertEquals(0, calls)
    }

    @Test fun toggleNeedsAConfirmedPauseAndNeverResumes() {
        PauseSync.enable(context, true)
        PauseSync.observe(context, controller, true)
        assertEquals(0, calls)
        main.executeOnPlaybackStateChanged(state(PlaybackState.STATE_PAUSED))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, calls)
        assertTrue(main.callbacks.isEmpty())
        main.setPlaybackState(state(PlaybackState.STATE_PAUSED))
        PauseSync.observe(context, controller, true)
        assertEquals(1, calls)
        PauseSync.observe(context, controller, false)
        assertEquals(2, calls)
        assertFalse(PauseSync.report().contains("private media title"))
    }

    @Test fun diagnosticsReflectRevocationAndExcludeMediaDetails() {
        PauseSync.enable(context, true)
        PauseSync.sessionsConnected = false
        PauseSync.press(context, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
        val screen = Robolectric.buildActivity(PauseSyncActivity::class.java).setup()
        val activity = screen.get()
        val container = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
        val content = (container.getChildAt(0) as ScrollView).getChildAt(0) as LinearLayout
        val copy = content.children.filterIsInstance<Button>().single { it.text == "Copy diagnostics" }
        fun report(): String {
            copy.performClick()
            return activity.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
        }
        val first = report()
        assertTrue(first.contains("Media sessions: Enabled, disconnected"))
        assertTrue(first.contains("Last press: Pause"))
        assertTrue(first.contains("Pause all: Not applied"))
        assertFalse(first.contains("private media title"))
        screen.pause()
        notifications.setNotificationListenerAccessGranted(listener, false)
        screen.resume()
        assertFalse(report().contains("Enabled, disconnected"))
        screen.pause().stop().destroy()
    }

    @Test fun lateAndRevokedEventsDoNotPause() {
        PauseSync.enable(context, true)
        PauseSync.observe(context, controller, false)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertTrue(main.callbacks.isEmpty())
        PauseSync.observe(context, controller, true)
        notifications.setNotificationListenerAccessGranted(listener, false)
        main.executeOnPlaybackStateChanged(state(PlaybackState.STATE_PAUSED))
        shadowOf(Looper.getMainLooper()).idle()
        PauseSync.disconnect()
        assertTrue(main.callbacks.isEmpty())
        assertEquals(0, calls)
    }
}
