package app.pippyplayer.tv

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.FrameLayout

internal class TvPlayerWindow(runtime: PlayerRuntime) : FrameLayout(runtime) {
    val controls = TvControlsView(runtime)

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        controls.setPlayerVisible(visibility == VISIBLE)
    }
}

internal class TvControlsView(private val runtime: PlayerRuntime) : View(runtime), TvPlayer {
    companion object {
        val visiblePlayers = linkedSetOf<TvPlayer>()
        var controller: TvControls? = null
    }

    private val location = IntArray(2)
    override val centerX: Int get() {
        getLocationOnScreen(location)
        return location[0] + width / 2
    }
    override val centerY: Int get() {
        getLocationOnScreen(location)
        return location[1] + height / 2
    }

    fun setPlayerVisible(visible: Boolean) {
        val changed = if (visible) visiblePlayers.add(this) else visiblePlayers.remove(this)
        if (changed) controller?.updatePlayers(visiblePlayers)
    }

    override fun onDetachedFromWindow() {
        setPlayerVisible(false)
        super.onDetachedFromWindow()
    }

    private var dimmed = false
    private var selected = false
    private var choice: TvAction? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accent = 0xFF58F5CF.toInt()
    private val triangle = Path().apply {
        moveTo(-9f, -10f)
        lineTo(5f, 0f)
        lineTo(-9f, 10f)
        close()
    }

    override fun show(dim: Boolean, focused: Boolean, action: TvAction?) {
        dimmed = dim
        selected = focused
        choice = action
        invalidate()
    }

    override fun execute(action: TvAction) {
        when (action) {
            TvAction.PREVIOUS -> runtime.previous()
            TvAction.STOP -> runtime.stop()
            TvAction.NEXT -> runtime.next()
            TvAction.EXIT -> Unit
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (dimmed) canvas.drawColor(0x66000000)
        if (!selected) return
        val scale = minOf(width / 172f, height / 120f, 1.3f * resources.displayMetrics.density)
        val edge = 2f * scale
        paint.style = Paint.Style.STROKE
        paint.color = accent
        paint.strokeWidth = edge * 2
        canvas.drawRect(edge, edge, width - edge, height - edge, paint)
        val active = choice ?: return
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(scale, scale)
        paint.style = Paint.Style.FILL
        paint.color = 0xCF0B1420.toInt()
        canvas.drawRoundRect(-76f, -50f, 76f, 50f, 18f, 18f, paint)
        for (icon in TvAction.entries) {
            canvas.save()
            if (icon == TvAction.EXIT) canvas.translate(0f, 23f)
            else canvas.translate((icon.ordinal - 1) * 47f, -23f)
            if (icon == active) {
                paint.color = accent
                canvas.drawRoundRect(-20f, -20f, 20f, 20f, 12f, 12f, paint)
                paint.color = 0xFF081522.toInt()
            } else paint.color = Color.WHITE
            when (icon) {
                TvAction.PREVIOUS, TvAction.NEXT -> {
                    if (icon == TvAction.PREVIOUS) canvas.scale(-1f, 1f)
                    canvas.drawPath(triangle, paint)
                    canvas.drawRect(6f, -10f, 10f, 10f, paint)
                }
                TvAction.STOP -> canvas.drawRoundRect(-9f, -9f, 9f, 9f, 2f, 2f, paint)
                TvAction.EXIT -> {
                    paint.strokeWidth = 3f
                    canvas.drawLine(-10f, -11f, -10f, 11f, paint)
                    canvas.drawLine(-11f, -10f, 1f, -10f, paint)
                    canvas.drawLine(-11f, 10f, 1f, 10f, paint)
                    canvas.drawLine(-4f, 0f, 11f, 0f, paint)
                    canvas.drawLine(5f, -6f, 11f, 0f, paint)
                    canvas.drawLine(5f, 6f, 11f, 0f, paint)
                }
            }
            canvas.restore()
        }
        canvas.restore()
    }
}
