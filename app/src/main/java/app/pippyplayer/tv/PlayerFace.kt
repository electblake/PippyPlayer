package app.pippyplayer.tv

import android.animation.ValueAnimator
import android.content.Context
import android.os.SystemClock
import android.view.animation.LinearInterpolator
import androidx.core.content.edit
import org.json.JSONObject

internal data class FaceReference(val encoder: Recognition, val vector: Embedding, val preview: String? = null)


internal class PlayerFace(private val player: PlayerRuntime) {
    private val prefs = player.getSharedPreferences("player_${player.id}", Context.MODE_PRIVATE)
    var reference = prefs.getString("faceVector", null)?.let {
        FaceReference(Recognition.valueOf(prefs.getString("faceEncoder", null)!!), Embedding.deserialize(it),
            prefs.getString("facePreview", null))
    }
        private set
    val automatic get() = prefs.getBoolean("faceAutomatic", false)
    fun preview(version: String) = if (version == prefs.getString("facePreviewId", null)) reference?.preview else null
    private val hideDelay get() = prefs.getFloat("faceDelay", 10f)
    private val fadeIn get() = prefs.getFloat("fadeInTime", 0f)
    private val fadeOut get() = prefs.getFloat("fadeOutTime", 1f)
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
        }
        reference = value
        if (enabled) resetMatch()
        prefs.edit {
            if (value == null) remove("faceAutomatic")
            putString("facePreview", value?.preview)
            putString("facePreviewId", value?.preview?.let { java.util.UUID.randomUUID().toString() })
            putString("faceVector", value?.vector?.serialize())
            putString("faceEncoder", value?.encoder?.name)
        }
        PlayerState.facePreviews.value++
        message = ""
    }

    fun snapshot(visible: Boolean) = JSONObject()
        .put("saved", reference != null).put("enabled", automatic).put("visible", visible)
        .put("preview", prefs.getString("facePreviewId", null))
        .put("monitoring", enabled)
        .put("capturing", capturing).put("message", message)
        .put("present", present ?: JSONObject.NULL)
        .put("delay", hideDelay.toString().toDouble())
        .put("fadeInTime", fadeIn.toString().toDouble())
        .put("fadeOutTime", fadeOut.toString().toDouble())

    fun configure(field: String, value: String) {
        prefs.edit {
            when (field) {
                "enabled" -> putBoolean("faceAutomatic", value.toBooleanStrict())
                "delay" -> putFloat("faceDelay", value.toFloat())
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
        val delay = (1000 * hideDelay).toLong()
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
        val durationMs = (1000 * (if (show) fadeIn else fadeOut)).toLong()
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
