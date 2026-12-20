package app.pippyplayer.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.TextView
import kotlin.math.roundToInt

// Secure windows are masked in the projection. Keep each window as small as its
// visible stroke or caption so the face inside the rectangle stays available.
internal class FaceMarkers(private val context: Context) {
    private val manager = context.getSystemService(WindowManager::class.java)
    private val parts = mutableListOf<TextView>()
    private val density = context.resources.displayMetrics.density
    private val stroke = (2 * density).roundToInt()

    fun clear() = trim(0)

    private fun trim(count: Int) {
        while (parts.size > count) manager.removeView(parts.removeAt(parts.lastIndex))
    }

    fun show(frame: Bitmap, regions: List<FaceRegion>, names: List<List<String>>,
             boxes: Boolean, labels: Boolean) {
        if (!boxes && !labels) return clear()
        val screen = context.resources.displayMetrics
        val sx = screen.widthPixels.toFloat() / frame.width
        val sy = screen.heightPixels.toFloat() / frame.height
        var index = 0
        fun part(x: Int, y: Int, width: Int, height: Int, color: Int, caption: String = "") {
            val view = if (index < parts.size) parts[index] else TextView(context).apply {
                textSize = 14f
                setTextColor(Color.WHITE)
                setSingleLine()
                gravity = Gravity.CENTER
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            if (view.tag != color) {
                view.setBackgroundColor(color)
                view.tag = color
            }
            if (view.text != caption) view.text = caption
            val params = if (index < parts.size) view.layoutParams as LayoutParams else
                LayoutParams(width, height, LayoutParams.TYPE_APPLICATION_OVERLAY,
                    LayoutParams.FLAG_SECURE or LayoutParams.FLAG_NOT_TOUCHABLE or
                    LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT).apply {
                        gravity = Gravity.TOP or Position.TOP_LEFT.gravity
                        title = "Face marker"
                    }
            // Ignore detector jitter so stationary faces do not relayout every overlay window.
            if (index < parts.size && kotlin.math.abs(params.x - x) <= stroke &&
                kotlin.math.abs(params.y - y) <= stroke && kotlin.math.abs(params.width - width) <= stroke &&
                kotlin.math.abs(params.height - height) <= stroke) {
                index++
                return
            }
            params.x = x
            params.y = y
            params.width = width
            params.height = height
            if (index == parts.size) {
                manager.addView(view, params)
                parts.add(view)
            } else manager.updateViewLayout(view, params)
            index++
        }
        regions.forEachIndexed { i, face ->
            val b = face.bounds
            val rect = Rect((b.left*sx).roundToInt(), (b.top*sy).roundToInt(),
                (b.right*sx).roundToInt(), (b.bottom*sy).roundToInt())
            if (!rect.intersect(0, 0, screen.widthPixels, screen.heightPixels)) return@forEachIndexed
            val matched = names[i].isNotEmpty()
            if (boxes) {
                val color = if (matched) Color.rgb(59, 232, 167) else Color.WHITE
                part(rect.left, rect.top, rect.width(), stroke, color)
                part(rect.left, rect.bottom - stroke, rect.width(), stroke, color)
                part(rect.left, rect.top, stroke, rect.height(), color)
                part(rect.right - stroke, rect.top, stroke, rect.height(), color)
            }
            if (labels) {
                val height = (24*density).roundToInt()
                val width = maxOf(rect.width(), (120*density).roundToInt()).coerceAtMost(screen.widthPixels)
                val x = (rect.centerX() - width/2).coerceIn(0, screen.widthPixels - width)
                val y = if (rect.top >= height) rect.top - height else minOf(rect.bottom, screen.heightPixels - height)
                part(x, y, width, height, if (matched) Color.rgb(0, 83, 63) else Color.DKGRAY,
                    if (matched) names[i].joinToString(", ") else "Unmatched")
            }
        }
        trim(index)
    }
}
