package app.pippyplayer.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Shader
import android.widget.FrameLayout
import androidx.core.graphics.createBitmap
import java.nio.ByteBuffer
import kotlin.math.*

/** Mask the cropped window, independent of the video scale and position inside it. */
internal class PlayerWindow(context: Context) : FrameLayout(context) {
    private val mask = Paint().apply { blendMode = BlendMode.DST_IN }
    var softness = 0
        private set
    var cornerRadius = 0
        private set
    var falloff = 50
        private set

    fun setShape(edge: Int, radius: Int, curve: Int) {
        if (softness == edge && cornerRadius == radius && falloff == curve) return
        softness = edge
        cornerRadius = radius
        falloff = curve
        updateMask()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateMask()
    }

    private fun updateMask() {
        if (width == 0 || height == 0 || (softness == 0 && cornerRadius == 0)) {
            mask.shader = null
            return
        }
        val limit = min(width, height) / 2f
        val fade = limit * softness / 100f
        val radius = limit * cornerRadius / 100f
        val exponent = 2f.pow((falloff - 50) / 25f)
        fun alpha(t: Float) = (255 * t.pow(exponent)).roundToInt()

        // Preserve the original product of the two edge ramps for square windows.
        if (radius == 0f) {
            val steps = if (falloff == 50) 1 else 64
            val colors = IntArray(2 * (steps + 1)) { i ->
                Color.argb(alpha(min(i, 2 * steps + 1 - i) / steps.toFloat()), 255, 255, 255)
            }
            fun ramp(x: Float, y: Float): Shader {
                val fraction = fade / (x + y)
                val stops = FloatArray(colors.size) { i ->
                    if (i <= steps) fraction * i / steps else 1f - fraction * (colors.lastIndex - i) / steps
                }
                return LinearGradient(0f, 0f, x, y, colors, stops, Shader.TileMode.CLAMP)
            }
            mask.shader = ComposeShader(ramp(width.toFloat(), 0f), ramp(0f, height.toFloat()), PorterDuff.Mode.DST_IN)
            return
        }

        // Mirror one quadrant. Only shape or size changes compute distances, never video frames.
        val w = (width + 1) / 2
        val h = (height + 1) / 2
        val bitmap = createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val pixels = ByteArray(bitmap.byteCount)
        val curve = ByteArray(1025) { alpha(it / 1024f).toByte() }
        for (y in 0 until h) {
            val dy = radius - y - 0.5f
            val row = y * bitmap.rowBytes
            for (x in 0 until w) {
                val dx = radius - x - 0.5f
                val distance = radius - if (dx > 0 && dy > 0) sqrt(dx * dx + dy * dy) else max(dx, dy)
                pixels[row + x] = when {
                    fade == 0f -> ((distance + 0.5f).coerceIn(0f, 1f) * 255).roundToInt().toByte()
                    distance <= 0f -> 0
                    distance >= fade -> -1
                    else -> curve[(distance * 1024 / fade).roundToInt()]
                }
            }
        }
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(pixels))
        mask.shader = BitmapShader(bitmap, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply {
            setLocalMatrix(Matrix().apply { setScale(width / (2f * w), height / (2f * h)) })
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (mask.shader != null) canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
    }
}
