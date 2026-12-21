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

// All callbacks, including the player service's pause action, run on the main thread.
internal object PauseSync {
    var pauseAll: (() -> Unit)? = null
    var keys: PauseKeyService? = null
    var sessionsConnected = false
    private var cancelObservation: (() -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())

    fun enabled(context: Context) = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        .getBoolean("pauseSync", false)

    fun enable(context: Context, value: Boolean) {
        context.getSharedPreferences("playback", Context.MODE_PRIVATE).edit { putBoolean("pauseSync", value) }
        keys?.filterKeys(value)
        if (!value) disconnect()
    }

    fun granted(context: Context) = context.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(context, PauseSessionAccess::class.java))

    fun disconnect() {
        cancelObservation?.invoke()
        cancelObservation = null
    }

    private fun confirmed(context: Context) {
        if (!enabled(context)) return
        pauseAll?.invoke()
        disconnect()
    }

    fun press(context: Context, event: KeyEvent) {
        val toggle = event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        if ((!toggle && event.keyCode != KeyEvent.KEYCODE_MEDIA_PAUSE) ||
            event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0 || !enabled(context)) return

        disconnect()
        if (!sessionsConnected || !granted(context)) return
        val sessions = context.getSystemService(MediaSessionManager::class.java)
        val target = if (Build.VERSION.SDK_INT >= 33) {
            sessions.mediaKeyEventSession?.let { MediaController(context, it) }
        } else {
            sessions.getActiveSessions(ComponentName(context, PauseSessionAccess::class.java)).firstOrNull()
        }
        observe(context, target, toggle)
    }

    internal fun observe(context: Context, target: MediaController?, toggle: Boolean) {
        val before = target?.playbackState?.state ?: return disconnect()
        if (toggle && before != PlaybackState.STATE_PLAYING && before != PlaybackState.STATE_BUFFERING) {
            return disconnect()
        }
        if (before == PlaybackState.STATE_PAUSED) return confirmed(context)

        // Only observe the session targeted by this press, for the duration of the command.
        val timeout = Runnable { disconnect() }
        val callback = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                if (state?.state == PlaybackState.STATE_PAUSED && sessionsConnected && granted(context)) confirmed(context)
            }
            override fun onSessionDestroyed() = disconnect()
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
