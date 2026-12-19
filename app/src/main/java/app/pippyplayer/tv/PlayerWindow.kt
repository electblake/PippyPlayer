package app.pippyplayer.tv

import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Shader
import android.widget.FrameLayout
import kotlin.math.min

/** Mask the cropped window, independent of the video scale and position inside it. */
internal class PlayerWindow(context: Context) : FrameLayout(context) {
    private val mask = Paint().apply { blendMode = BlendMode.DST_IN }
    var softness = 0
        set(value) {
            field = value
            updateMask()
            invalidate()
        }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateMask()
    }

    private fun updateMask() {
        if (softness == 0 || width == 0 || height == 0) {
            mask.shader = null
            return
        }
        // At 100% the two fades meet at the centre of the shorter axis.
        val fade = min(width, height) * (softness / 200f)
        val colors = intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.WHITE, Color.TRANSPARENT)
        fun ramp(x: Float, y: Float): Shader {
            val fraction = fade / (x + y)
            return LinearGradient(0f, 0f, x, y, colors,
                floatArrayOf(0f, fraction, 1f - fraction, 1f), Shader.TileMode.CLAMP)
        }
        mask.shader = ComposeShader(ramp(width.toFloat(), 0f), ramp(0f, height.toFloat()), PorterDuff.Mode.DST_IN)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (softness > 0) canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
    }
}
