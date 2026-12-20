package app.pippyplayer.tv

import android.animation.ValueAnimator
import android.content.Context
import android.os.SystemClock
import android.view.animation.LinearInterpolator
import androidx.core.content.edit
import org.json.JSONObject

internal data class FaceReference(val encoder: Recognition, val vector: Embedding)

internal class PlayerFace(private val player: PlayerRuntime) {
    private val prefs = player.getSharedPreferences("player_${player.id}", Context.MODE_PRIVATE)
    var reference = prefs.getString("faceVector", null)?.let {
        FaceReference(Recognition.valueOf(prefs.getString("faceEncoder", null)!!), Embedding.deserialize(it))
    }
        private set
    val automatic get() = prefs.getBoolean("faceAutomatic", false)
    var enabled = false
        private set
    var opacity = 1f
        private set
    var capturing = false
    var message = ""
    var present: Boolean? = null
        private set
    private var revealed = false
    private var lostAt: Long? = null
    private var animation: ValueAnimator? = null
    private var session: FaceRun? = null
    private val hide = Runnable {
        lostAt = null
        transition(false)
    }

    fun save(value: FaceReference?) {
        if (value == null) {
            disable()
            prefs.edit { remove("faceAutomatic") }
        }
        reference = value
        if (enabled) resetMatch()
        prefs.edit {
            putString("faceVector", value?.vector?.serialize())
            putString("faceEncoder", value?.encoder?.name)
        }
        message = ""
    }

    fun snapshot(visible: Boolean) = JSONObject()
        .put("saved", reference != null).put("enabled", automatic).put("visible", visible)
        .put("capturing", capturing).put("message", message)
        .put("present", present ?: JSONObject.NULL)
        .put("delay", prefs.getFloat("faceDelay", 3f).toString().toDouble())
        .put("fadeIn", prefs.getBoolean("fadeIn", false))
        .put("fadeOut", prefs.getBoolean("fadeOut", false))
        .put("fadeInTime", prefs.getFloat("fadeInTime", 1f).toString().toDouble())
        .put("fadeOutTime", prefs.getFloat("fadeOutTime", 1f).toString().toDouble())

    fun configure(field: String, value: String) {
        prefs.edit {
            when (field) {
                "enabled" -> putBoolean("faceAutomatic", value.toBooleanStrict())
                "delay" -> putFloat("faceDelay", value.toFloat())
                "fadeIn", "fadeOut" -> putBoolean(field, value.toBooleanStrict())
                "fadeInTime", "fadeOutTime" -> putFloat(field, value.toFloat())
            }
        }
        if (field == "delay" && lostAt != null) scheduleHide()
    }

    fun enable(run: FaceRun) {
        session = run
        enabled = true
        message = ""
        resetMatch()
        log("enabled hidden")
    }

    private fun resetMatch() {
        cancelHide()
        animation?.cancel()
        animation = null
        present = null
        revealed = false
        setOpacity(0f)
    }

    fun disable() {
        if (!enabled) return
        enabled = false
        cancelHide()
        animation?.cancel()
        animation = null
        present = null
        setOpacity(1f)
        log("manual visibility")
        session = null
    }

    private fun log(text: String) = session?.log("player=${player.id} $text")

    fun observe(match: Boolean) {
        if (!enabled || present == match) return
        present = match
        log("match=$match")
        if (match) {
            cancelHide()
            if (!revealed) transition(true)
        } else if (revealed && lostAt == null) {
            lostAt = SystemClock.elapsedRealtime()
            scheduleHide()
        }
    }

    fun unavailable() {
        if (present == null) return
        present = null
        if (revealed && lostAt == null) {
            lostAt = SystemClock.elapsedRealtime()
            scheduleHide()
        }
    }

    private fun cancelHide() {
        if (lostAt != null) log("hide cancelled")
        player.main.removeCallbacks(hide)
        lostAt = null
    }

    private fun scheduleHide() {
        player.main.removeCallbacks(hide)
        val delay = (1000 * prefs.getFloat("faceDelay", 3f)).toLong()
        val remaining = lostAt!! + delay - SystemClock.elapsedRealtime()
        log("hide delay=${delay}ms")
        if (remaining <= 0) hide.run() else player.main.postDelayed(hide, remaining)
    }

    private fun setOpacity(value: Float) {
        opacity = value
        player.applyFaceOpacity()
    }

    private fun transition(show: Boolean) {
        revealed = show
        animation?.cancel()
        animation = null
        val field = if (show) "fadeIn" else "fadeOut"
        val durationMs = if (prefs.getBoolean(field, false))
            (1000 * prefs.getFloat(field + "Time", 1f)).toLong() else 0L
        val target = if (show) 1f else 0f
        log("$field duration=${durationMs}ms")
        if (durationMs == 0L) {
            setOpacity(target)
        } else {
            animation = ValueAnimator.ofFloat(opacity, target).apply {
                duration = durationMs
                interpolator = LinearInterpolator()
                addUpdateListener {
                    setOpacity(it.animatedValue as Float)
                    if (it.animatedFraction == 1f) log("$field complete")
                }
                start()
            }
        }
    }
}
