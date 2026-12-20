package app.pippyplayer.tv

import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Translation is a fraction of the unscaled video, before flips and window rotation. */
internal data class Framing(val zoom: Float, val x: Float, val y: Float) {
    operator fun plus(b: Framing) = Framing(zoom + b.zoom, x + b.x, y + b.y)
    operator fun minus(b: Framing) = Framing(zoom - b.zoom, x - b.x, y - b.y)
    operator fun times(scale: Float) = Framing(zoom * scale, x * scale, y * scale)
}

internal data class VideoViewport(
    val crop: RectF, val aspect: Float, val rotation: Int, val flipX: Boolean, val flipY: Boolean,
    val zoom: Float, val panX: Int, val panY: Int,
) {
    private val angle = Math.toRadians(rotation.toDouble())
    private val c = cos(angle).toFloat()
    private val s = sin(angle).toFloat()
    private val signX = if (flipX) -1 else 1
    private val signY = if (flipY) -1 else 1

    // Preserve intentional padding from expanded crop edges. Never add blank area by moving.
    private fun low(end: Float, z: Float) = minOf(0f, end - (1f + z) / 2)
    private fun high(start: Float, z: Float) = maxOf(0f, start + (z - 1f) / 2)

    fun limit(frame: Framing): Framing {
        val z = frame.zoom.coerceIn(zoom, 3f)
        return Framing(z, frame.x.coerceIn(low(crop.right, z), high(crop.left, z)),
            frame.y.coerceIn(low(crop.bottom, z), high(crop.top, z)))
    }

    private fun offset(amount: Float, start: Float, end: Float): Float =
        abs(amount) * (if (amount < 0) low(end, zoom) else high(start, zoom)) / 100

    val manual = limit(Framing(zoom,
        offset((panX * c + panY * s) * signX, crop.left, crop.right),
        offset((panY * c - panX * s) * signY, crop.top, crop.bottom)))

    fun center(box: RectF): Framing {
        val z = minOf(.88f * crop.width() / box.width(), .88f * crop.height() / box.height())
            .coerceIn(zoom, 3f)
        val x = crop.centerX() - .5f - (box.centerX() - .5f) * z
        val y = crop.centerY() - .5f - (box.centerY() - .5f) * z
        // Project the centering movement onto screen horizontal, then move only as
        // far vertically as necessary to keep the subject inside the crop.
        val horizontal = (x - manual.x) * aspect * signX * c - (y - manual.y) * signY * s
        val roomX = maxOf(0f, (.88f * crop.width() - box.width() * z) / 2)
        val roomY = maxOf(0f, (.88f * crop.height() - box.height() * z) / 2)
        return limit(Framing(z,
            (manual.x + horizontal * c * signX / aspect).coerceIn(x - roomX, x + roomX),
            (manual.y - horizontal * s * signY).coerceIn(y - roomY, y + roomY)))
    }
}

/** Cubic Hermite motion. Retarget from the position and velocity at the sample time. */
internal class FramingMotion(val viewport: VideoViewport) {
    private val zero = Framing(0f, 0f, 0f)
    private var start = viewport.manual
    private var velocity = zero
    private var target = start
    private var started = 0L
    private var duration = 0L
    fun moving(time: Long) = time - started < duration

    fun at(time: Long): Framing {
        if (!moving(time)) return target
        val t = (time - started).toFloat() / duration
        return viewport.limit(start + (target - start) * (t*t*(3-2*t)) +
            velocity * (duration*t*(1-t)*(1-t)))
    }

    fun steer(next: Framing, time: Long, millis: Long): Boolean {
        val delta = next - target
        if (next == target && !moving(time)) return false
        if (duration == millis && abs(delta.zoom) < .035f && abs(delta.x) < .012f && abs(delta.y) < .012f) return false
        val position = at(time)
        velocity = if (moving(time)) {
            val t = (time - started).toFloat() / duration
            (target - start) * (6*t*(1-t)/duration) + velocity * ((1-t)*(1-3*t))
        } else zero
        start = position
        target = next
        started = time
        duration = millis
        return true
    }
}
