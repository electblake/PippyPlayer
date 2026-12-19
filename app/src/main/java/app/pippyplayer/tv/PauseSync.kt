package app.pippyplayer.tv

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.edit
import java.time.Instant

// All callbacks, including the player service's pause action, run on the main thread.
internal object PauseSync {
    var pauseAll: (() -> Unit)? = null
    var changed: (() -> Unit)? = null
    var keys: PauseKeyService? = null
    var sessionsConnected = false
    private var cancelObservation: (() -> Unit)? = null
    private var lastPress = "None"
    private var main = "Unchecked"
    private var outcome = "Pending"
    private val handler = Handler(Looper.getMainLooper())
    private var testStatus = ""
    private val endTest = Runnable {
        testStatus = "No press detected"
        changed?.invoke()
    }

    private fun clearTest() {
        handler.removeCallbacks(endTest)
        testStatus = ""
    }

    fun enabled(context: Context) = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        .getBoolean("pauseSync", false)

    fun enable(context: Context, value: Boolean) {
        context.getSharedPreferences("playback", Context.MODE_PRIVATE).edit { putBoolean("pauseSync", value) }
        keys?.filterKeys(value)
        if (value) changed?.invoke() else disconnect()
    }

    fun granted(context: Context) = context.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(context, PauseSessionAccess::class.java))

    fun disconnect() {
        if (cancelObservation != null) finish("Disconnected", "Not applied")
        clearTest()
        changed?.invoke()
    }

    fun test() {
        clearTest()
        testStatus = "Waiting for Pause or Play/Pause"
        handler.postDelayed(endTest, 30000)
        changed?.invoke()
    }

    fun report() = buildString {
        appendLine("Last press: $lastPress")
        if (testStatus.isNotEmpty()) appendLine("Test: $testStatus")
        if (lastPress != "None") {
            appendLine("Main player: $main")
            append("Pause all: $outcome")
        }
    }.trimEnd()

    private fun finish(state: String, result: String) {
        cancelObservation?.invoke()
        cancelObservation = null
        main = state
        outcome = result
        changed?.invoke()
    }

    private fun confirmed(context: Context) {
        if (!enabled(context)) return
        val pause = pauseAll
        pause?.invoke()
        finish("Paused", if (pause == null) "Controller stopped" else "Applied")
    }

    fun press(context: Context, event: KeyEvent) {
        val toggle = event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        if ((!toggle && event.keyCode != KeyEvent.KEYCODE_MEDIA_PAUSE) ||
            event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0 || !enabled(context)) return

        clearTest()
        lastPress = (if (toggle) "Play/Pause" else "Pause") + "  " + Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        finish("Checking", "Pending")
        if (!sessionsConnected || !granted(context)) return finish("No session access", "Not applied")
        val sessions = context.getSystemService(MediaSessionManager::class.java)
        val target = if (Build.VERSION.SDK_INT >= 33) {
            sessions.mediaKeyEventSession?.let { MediaController(context, it) }
        } else {
            sessions.getActiveSessions(ComponentName(context, PauseSessionAccess::class.java)).firstOrNull()
        }
        observe(context, target, toggle)
    }

    internal fun observe(context: Context, target: MediaController?, toggle: Boolean) {
        val before = target?.playbackState?.state ?: return finish("No playback state", "Not applied")
        if (toggle && before != PlaybackState.STATE_PLAYING && before != PlaybackState.STATE_BUFFERING) {
            return finish("Not playing", "Not applied")
        }
        if (before == PlaybackState.STATE_PAUSED) return confirmed(context)

        // Only observe the session targeted by this press, for the duration of the command.
        val timeout = Runnable { finish("Pause unconfirmed", "Not applied") }
        val callback = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                if (state?.state == PlaybackState.STATE_PAUSED && sessionsConnected && granted(context)) confirmed(context)
            }
            override fun onSessionDestroyed() = finish("Session ended", "Not applied")
        }
        cancelObservation = {
            target.unregisterCallback(callback)
            handler.removeCallbacks(timeout)
        }
        target.registerCallback(callback, handler)
        handler.postDelayed(timeout, 2000)
    }
}

class PauseSessionAccess : NotificationListenerService() {
    override fun onListenerConnected() {
        PauseSync.sessionsConnected = true
        PauseSync.changed?.invoke()
    }
    override fun onListenerDisconnected() {
        PauseSync.sessionsConnected = false
        PauseSync.disconnect()
    }
    override fun onDestroy() {
        onListenerDisconnected()
        super.onDestroy()
    }
}

class PauseKeyService : AccessibilityService() {
    override fun onServiceConnected() {
        PauseSync.keys = this
        filterKeys(PauseSync.enabled(this))
        PauseSync.changed?.invoke()
    }

    internal fun filterKeys(enabled: Boolean) {
        serviceInfo = serviceInfo.apply {
            flags = if (enabled) AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS else 0
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        PauseSync.press(this, event)
        return false
    }

    override fun onUnbind(intent: Intent): Boolean {
        PauseSync.keys = null
        PauseSync.disconnect()
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit
    override fun onInterrupt() = Unit
}
