package app.pippyplayer.tv

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.KeyEvent.*
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import kotlin.math.abs

@androidx.annotation.RequiresApi(33)
class TvRemoteService : AccessibilityService() {
    private val controls = TvControls { performGlobalAction(GLOBAL_ACTION_DPAD_CENTER) }

    override fun onServiceConnected() {
        DiagnosticLog.write(this, "TV remote connected, exclusive Select=" + canReplay())
        TvControlsView.controller = controls
        controls.updatePlayers(TvControlsView.visiblePlayers)
    }

    private fun canReplay() = systemActions.any { it.id == GLOBAL_ACTION_DPAD_CENTER }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        // SystemUI synthesizes a virtual keyboard pair for each replayed Select.
        if (event.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD && event.keyCode == KEYCODE_DPAD_CENTER &&
            event.flags and FLAG_FROM_SYSTEM != 0 && canReplay()) return false
        return controls.handle(event, ::canReplay)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit
    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent): Boolean {
        TvControlsView.controller = null
        controls.updatePlayers(emptyList())
        return super.onUnbind(intent)
    }
}

internal enum class TvAction { PREVIOUS, STOP, NEXT, EXIT }

internal interface TvPlayer {
    val centerX: Int
    val centerY: Int
    fun show(dim: Boolean, focused: Boolean, action: TvAction?)
    fun execute(action: TvAction)
}

internal class TvControls(private val replaySelect: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val captured = mutableSetOf<Int>()
    private var players = listOf<TvPlayer>()
    private var focused: TvPlayer? = null
    private var action: TvAction? = null
    private var taps = 0
    private val commit = Runnable { commitTaps() }
    private var entryKey: Int? = null
    private var entryConsumed = false
    private var entryPending = false
    private val enter = Runnable {
        entryPending = false
        focused = players.first()
        action = if (players.size == 1) TvAction.STOP else null
        render()
    }

    private fun cancelEntry() {
        handler.removeCallbacks(enter)
        entryPending = false
    }

    fun updatePlayers(visible: Collection<TvPlayer>) {
        val remaining = visible.toList()
        if (remaining.isEmpty()) cancelEntry()
        (players - remaining.toSet()).forEach { it.show(false, false, null) }
        players = remaining
        if (players.isEmpty() || (focused != null && focused !in players)) exit() else render()
    }

    private fun render() {
        for (player in players) {
            val selected = player == focused
            player.show(focused != null && !selected, selected, if (selected) action else null)
        }
    }

    private fun exit() {
        handler.removeCallbacks(commit)
        taps = 0
        focused = null
        action = null
        render()
    }

    @androidx.annotation.RequiresApi(33)
    fun handle(event: KeyEvent, canReplay: () -> Boolean): Boolean {
        val key = event.keyCode
        val select = key == KEYCODE_DPAD_CENTER || key == KEYCODE_ENTER || key == KEYCODE_NUMPAD_ENTER ||
            key == KEYCODE_BUTTON_A || key == KEYCODE_BUTTON_SELECT
        // Keep the initiating key pair together, even after the hold opens the menu.
        if (key == entryKey) {
            if (event.action == ACTION_UP) {
                val click = entryPending && entryConsumed && !event.isCanceled
                cancelEntry()
                entryKey = null
                if (click) replaySelect()
            }
            return entryConsumed
        }
        if (event.action == ACTION_UP) {
            if (!captured.remove(key)) return false
            if (select && event.isCanceled) taps = 0
            if (select && !event.isCanceled && focused != null) {
                if (++taps == 3) exit()
                else handler.postDelayed(commit, ViewConfiguration.getMultiPressTimeout().toLong())
            }
            return true
        }
        if (event.action != ACTION_DOWN) return false
        if (event.repeatCount > 0) return key in captured
        if (players.isEmpty()) return false
        if (select) {
            if (focused == null) {
                if (entryKey != null) return false
                entryKey = key
                // Only reserve the press when Android can deliver a short click on release.
                entryConsumed = canReplay()
                entryPending = true
                handler.postDelayed(enter, 1000L)
                return entryConsumed
            }
            handler.removeCallbacks(commit)
        } else {
            // Back must dismiss the controls even while a highlighted Stop is pending.
            if (key == KEYCODE_BACK && focused != null) {
                handler.removeCallbacks(commit)
                taps = 0
            } else if (taps > 0) commitTaps()
            if (focused == null) return false
            when (key) {
                KEYCODE_BACK -> if (action != null && players.size > 1) action = null else exit()
                KEYCODE_DPAD_LEFT -> move(-1, 0)
                KEYCODE_DPAD_RIGHT -> move(1, 0)
                KEYCODE_DPAD_UP -> move(0, -1)
                KEYCODE_DPAD_DOWN -> move(0, 1)
                else -> return false
            }
            render()
        }
        captured.add(key)
        return true
    }

    private fun commitTaps() {
        handler.removeCallbacks(commit)
        taps = 0
        val player = focused!!
        // A double tap in control mode must never select a player and stop it in one gesture.
        when (val choice = action) {
            null -> action = TvAction.STOP
            TvAction.EXIT -> exit()
            TvAction.STOP -> {
                exit()
                player.execute(choice)
            }
            else -> player.execute(choice)
        }
        render()
    }

    private fun move(dx: Int, dy: Int) {
        val current = focused!!
        val choice = action
        if (choice == null) {
            fun forward(p: TvPlayer) = dx * (p.centerX - current.centerX) + dy * (p.centerY - current.centerY)
            fun sideways(p: TvPlayer) = abs(dy * (p.centerX - current.centerX) + dx * (p.centerY - current.centerY))
            players.filter { forward(it) > 0 }.minByOrNull { forward(it) + 2 * sideways(it) }
                ?.let { focused = it }
        } else if (dy > 0) action = TvAction.EXIT
        else if (dy < 0 && choice == TvAction.EXIT) action = TvAction.STOP
        else if (choice != TvAction.EXIT) action = TvAction.entries[(choice.ordinal + dx).coerceIn(0, 2)]
    }
}
