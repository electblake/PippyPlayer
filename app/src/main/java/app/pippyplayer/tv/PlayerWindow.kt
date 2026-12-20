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
    var softness = Edges(0)
        private set
    var cornerRadius = 0
        private set
    var falloff = Edges(50)
        private set

    fun setShape(edge: Edges, radius: Int, curve: Edges) {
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
        if (width == 0 || height == 0 || (!softness.active && cornerRadius == 0)) {
            mask.shader = null
            return
        }
        val limit = min(width, height) / 2f
        val radius = limit * cornerRadius / 100f
        val top = Ramp(limit, softness.top, falloff.top)
        val bottom = Ramp(limit, softness.bottom, falloff.bottom)
        val left = Ramp(limit, softness.left, falloff.left)
        val right = Ramp(limit, softness.right, falloff.right)

        if (radius == 0f) {
            mask.shader = ComposeShader(
                gradient(width.toFloat(), 0f, left, right),
                gradient(0f, height.toFloat(), top, bottom), PorterDuff.Mode.DST_IN)
            return
        }

        // Cache the rounded mask until shape or size changes. Mirror identical sides.
        val mirrorX = softness.left == softness.right && falloff.left == falloff.right
        val mirrorY = softness.top == softness.bottom && falloff.top == falloff.bottom
        val w = if (mirrorX) (width + 1) / 2 else width
        val h = if (mirrorY) (height + 1) / 2 else height
        val bitmap = createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val pixels = ByteArray(bitmap.byteCount)
        for (y in 0 until h) {
            val vertical = if (y < height / 2f) top else bottom
            val fromY = min(y, height - 1 - y) + 0.5f
            val dy = radius - fromY
            val row = y * bitmap.rowBytes
            for (x in 0 until w) {
                val horizontal = if (x < width / 2f) left else right
                val fromX = min(x, width - 1 - x) + 0.5f
                val dx = radius - fromX
                // Shift both ramps inward by the cut made by the rounded outline.
                val inset = if (dx > 0 && dy > 0) sqrt(dx * dx + dy * dy) - max(dx, dy) else 0f
                pixels[row + x] = min(horizontal.at(fromX - inset), vertical.at(fromY - inset)).toByte()
            }
        }
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(pixels))
        mask.shader = BitmapShader(bitmap, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply {
            setLocalMatrix(Matrix().apply {
                setScale(if (mirrorX) width / (2f * w) else 1f, if (mirrorY) height / (2f * h) else 1f)
            })
        }
    }

    private class Ramp(limit: Float, softness: Int, falloff: Int) {
        val width = limit * softness / 100f
        val steps = if (width == 0f || falloff == 50) 1 else 64
        private val exponent = 2f.pow((falloff - 50) / 25f)
        fun alpha(t: Float) = (255 * t.pow(exponent)).roundToInt()
        private val curve by lazy { IntArray(1025) { alpha(it / 1024f) } }
        fun at(distance: Float): Int = when {
            width == 0f -> ((distance + 0.5f).coerceIn(0f, 1f) * 255).roundToInt()
            distance <= 0f -> 0
            distance >= width -> 255
            else -> curve[(distance * 1024 / width).roundToInt()]
        }
    }

    private fun gradient(x: Float, y: Float, start: Ramp, end: Ramp): Shader {
        val colors = IntArray(start.steps + end.steps + 2)
        val stops = FloatArray(colors.size)
        for (i in colors.indices) {
            val first = i <= start.steps
            val ramp = if (first) start else end
            val t = (if (first) i else colors.lastIndex - i) / ramp.steps.toFloat()
            val fraction = ramp.width / (x + y) * t
            stops[i] = if (first) fraction else 1f - fraction
            colors[i] = Color.argb(if (ramp.width == 0f) 255 else ramp.alpha(t), 255, 255, 255)
        }
        return LinearGradient(0f, 0f, x, y, colors, stops, Shader.TileMode.CLAMP)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (mask.shader != null) canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
    }
}
