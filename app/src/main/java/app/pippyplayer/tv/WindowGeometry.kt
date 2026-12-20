package app.pippyplayer.tv

import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.min
import kotlin.math.roundToInt

object WindowGeometry {
    fun percentPixels(percent: Int, length: Int): Int = (length * (percent / 100.0)).roundToInt()

    fun dimensions(screenWidth: Int, screenHeight: Int, size: Int, aspect: Float): Pair<Int, Int> {
        val scale = size / 100f
        val width = min(screenWidth * scale, screenHeight * scale * aspect)
        return width.roundToInt() to (width / aspect).roundToInt()
    }

    data class Bounds(val width: Int, val height: Int, val crop: Rect)

    /** Project the full frame and the visible rectangle into the same rotated coordinates. */
    fun rotated(width: Int, height: Int, crop: Rect, degrees: Int): Bounds {
        val angle = degrees % 360
        if (angle == 0) return Bounds(width, height, crop)
        val radians = Math.toRadians(angle.toDouble())
        val c = if (angle % 180 == 0) -1.0 else if (angle % 90 == 0) 0.0 else cos(radians)
        val s = if (angle % 180 == 0) 0.0 else sin(radians)
        fun extent(w: Int, h: Int) = ceil(abs(c) * w + abs(s) * h).toInt()
        val fullW = extent(width, height)
        val fullH = extent(height, width)
        val w = extent(crop.width(), crop.height())
        val h = extent(crop.height(), crop.width())
        val dx = crop.exactCenterX() - width / 2.0
        val dy = crop.exactCenterY() - height / 2.0
        val left = ((fullW - w) / 2.0 + c * dx - s * dy).roundToInt()
        val top = ((fullH - h) / 2.0 + s * dx + c * dy).roundToInt()
        return Bounds(fullW, fullH, Rect(left, top, left + w, top + h))
    }

    fun crop(width: Int, height: Int, top: Int, right: Int, bottom: Int, left: Int): Rect {
        val x = -percentPixels(left, width)
        val y = -percentPixels(top, height)
        // Opposite edges can meet at -50%; retain one pixel for a nonempty window.
        return Rect(
            x, y,
            maxOf(width + percentPixels(right, width), x + minOf(1, width)),
            maxOf(height + percentPixels(bottom, height), y + minOf(1, height)),
        )
    }
}
