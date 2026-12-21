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
        // Project the crop and the person onto screen vertical, then map the
        // desired center displacement back into the video's two pan axes.
        val verticalX = s * signX * aspect
        val verticalY = c * signY
        val height = abs(verticalX) * crop.width() + abs(verticalY) * crop.height()
        val personHeight = abs(verticalX) * box.width() + abs(verticalY) * box.height()

        // Each translation must keep the crop covered and the person inside it.
        // Compute in Double so a flat optimum does not drift to a higher zoom.
        // Allow four percent on each side where the full body fits.
        class Axis(val start: Double, val end: Double, val middle: Double, val size: Double, val direction: Double) {
            fun target(z: Double) = (start + end - 1) / 2 - (middle - .5) * z +
                direction * (personHeight * z / 2 - height / 6)
            fun pan(z: Double): Double {
                val center = (start + end - 1) / 2 - (middle - .5) * z
                val room = maxOf(0.0, (end - start) * .46 - size * z / 2)
                return target(z).coerceIn(center - room, center + room)
                    .coerceIn(minOf(0.0, end - (1 + z) / 2), maxOf(0.0, start + (z - 1) / 2))
            }
        }
        val x = Axis(crop.left.toDouble(), crop.right.toDouble(), box.centerX().toDouble(),
            box.width().toDouble(), (s * signX / aspect).toDouble())
        val y = Axis(crop.top.toDouble(), crop.bottom.toDouble(), box.centerY().toDouble(),
            box.height().toDouble(), (c * signY).toDouble())

        fun solve(z: Double) = limit(Framing(z.toFloat(), x.pan(z).toFloat(), y.pan(z).toFloat()))
        fun error(z: Double): Double {
            val dx = (x.pan(z) - x.target(z)) * aspect
            val dy = y.pan(z) - y.target(z)
            return dx * dx + dy * dy
        }

        // Distance to the feasible pan interval is convex. Prefer the left
        // edge of a flat minimum, including when a boundary cannot be moved.
        var lo = zoom.toDouble()
        var hi = minOf(3f, crop.width() / box.width(), crop.height() / box.height()).toDouble()
        if (hi <= lo || error(lo) < 1e-12) return solve(lo)
        repeat(26) {
            val step = (hi - lo) / 3
            if (error(lo + step) <= error(hi - step) + 1e-12) hi -= step else lo += step
        }
        return solve(lo)
    }
}

internal enum class CenteringEasing { SMOOTH, LINEAR, EASE_IN, EASE_OUT }

/** All curves retarget from the current position. Smooth also carries the current velocity. */
internal class FramingMotion(val viewport: VideoViewport) {
    private val zero = Framing(0f, 0f, 0f)
    private var start = viewport.manual
    private var velocity = zero
    private var target = start
    private var easing = CenteringEasing.SMOOTH
    private var started = 0L
    private var duration = 0L
    fun moving(time: Long) = time - started < duration

    fun at(time: Long): Framing {
        if (!moving(time)) return target
        val t = (time - started).toFloat() / duration
        val progress = when (easing) {
            CenteringEasing.SMOOTH -> t*t*(3-2*t)
            CenteringEasing.LINEAR -> t
            CenteringEasing.EASE_IN -> t*t
            CenteringEasing.EASE_OUT -> t*(2-t)
        }
        return viewport.limit(start + (target - start) * progress + velocity * (duration*t*(1-t)*(1-t)))
    }

    fun steer(next: Framing, time: Long, millis: Long, curve: CenteringEasing = CenteringEasing.SMOOTH): Boolean {
        val delta = next - target
        if (next == target && (!moving(time) || (duration == millis && curve == easing))) return false
        val jitter = abs(delta.zoom) < .035f && abs(delta.x) < .012f && abs(delta.y) < .012f
        if (curve == easing && duration == millis && next != viewport.manual && jitter) return false
        val position = at(time)
        velocity = if (moving(time) && easing == CenteringEasing.SMOOTH && curve == easing) {
            val t = (time - started).toFloat() / duration
            (target - start) * (6*t*(1-t)/duration) + velocity * ((1-t)*(1-3*t))
        } else zero
        easing = curve
        start = position
        target = next
        started = time
        duration = millis
        return true
    }
}
