package app.pippyplayer.tv

import android.app.Application
import android.app.NotificationManager
import android.provider.Settings
import android.widget.Switch
import android.view.View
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

    @Test fun disablingCancelsPendingPause() {
        assertFalse(PauseSync.enabled(context))
        PauseSync.enable(context, true)
        PauseSync.observe(context, controller, true)
        PauseSync.enable(context, false)
        assertTrue(main.callbacks.isEmpty())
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
    }

    @Test fun setupAdvancesOnlyAfterGrantAndReflectsRevocation() {
        val keys = ComponentName(context, PauseKeyService::class.java).flattenToString()
        fun access(value: String) = Settings.Secure.putString(context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, value)
        access("")
        notifications.setNotificationListenerAccessGranted(listener, false)
        val screen = Robolectric.buildActivity(PauseSyncActivity::class.java).setup()
        val activity = screen.get()
        val container = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
        val content = (container.getChildAt(0) as ScrollView).getChildAt(0) as LinearLayout
        val toggle = content.children.filterIsInstance<Switch>().single()
        val grant = content.children.filterIsInstance<Button>().single { it !== toggle }
        assertEquals(3, content.childCount)
        assertFalse(toggle.isChecked)
        toggle.performClick()
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(activity).nextStartedActivity.action)
        assertFalse(toggle.isChecked)
        screen.pause().resume()
        assertNull(shadowOf(activity).nextStartedActivity)
        grant.performClick()
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(activity).nextStartedActivity.action)
        screen.pause()
        access(keys)
        screen.resume()
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, shadowOf(activity).nextStartedActivity.action)
        screen.pause().resume()
        assertNull(shadowOf(activity).nextStartedActivity)
        assertFalse(PauseSync.enabled(context))
        grant.performClick()
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, shadowOf(activity).nextStartedActivity.action)
        screen.pause()
        notifications.setNotificationListenerAccessGranted(listener, true)
        screen.resume()
        assertTrue(toggle.isChecked)
        assertTrue(PauseSync.enabled(context))
        assertEquals(View.GONE, grant.visibility)
        toggle.performClick()
        assertFalse(PauseSync.enabled(context))
        toggle.performClick()
        assertTrue(PauseSync.enabled(context))
        assertNull(shadowOf(activity).nextStartedActivity)
        screen.pause()
        access("")
        screen.resume()
        assertFalse(toggle.isChecked)
        assertFalse(PauseSync.enabled(context))
        assertEquals(View.VISIBLE, grant.visibility)
        assertNull(shadowOf(activity).nextStartedActivity)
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
