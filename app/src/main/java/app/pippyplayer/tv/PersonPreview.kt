package app.pippyplayer.tv

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.TextureView
import android.view.View
import androidx.core.graphics.createBitmap
import androidx.core.view.isVisible
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Map normalized source coordinates into a padded, upright model input. */
internal class PersonInput(aspect: Float, rotation: Int) {
    val transform = Matrix().apply {
        setScale(aspect, 1f)
        postRotate(rotation.toFloat())
    }
    private val upright = RectF(0f, 0f, 1f, 1f).also { transform.mapRect(it) }
    val height = if (upright.width() / upright.height() >= 16f / 9f) 144 else 256
    val asset = if (height == 144) "selfie_segmenter_landscape.tflite" else "selfie_segmenter.tflite"
    private val inverse = Matrix()

    fun modelBuffer(assets: AssetManager): ByteBuffer {
        // Keep each graph independent of MediaPipe's shared, writable asset cache (SZ-358).
        val bytes = assets.open(asset).use { it.readBytes() }
        return ByteBuffer.allocateDirect(bytes.size).apply {
            put(bytes)
            rewind()
        }
    }

    init {
        val fit = Matrix()
        fit.setRectToRect(upright, RectF(0f, 0f, 256f, height.toFloat()), Matrix.ScaleToFit.CENTER)
        transform.postConcat(fit)
        transform.invert(inverse)
    }

    fun prepare(frame: Bitmap): Bitmap {
        val input = createBitmap(256, height)
        val matrix = Matrix(transform).apply { preScale(1f / frame.width, 1f / frame.height) }
        Canvas(input).apply {
            drawColor(Color.BLACK)
            drawBitmap(frame, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return input
    }

    private val row = FloatArray(512)

    fun bounds(mask: FloatBuffer): RectF? {
        // Map foreground pixels individually so diagonal rotations cannot inflate the box.
        val values = FloatArray(9)
        inverse.getValues(values)
        val dx = (kotlin.math.abs(values[0]) + kotlin.math.abs(values[1])) / 2
        val dy = (kotlin.math.abs(values[3]) + kotlin.math.abs(values[4])) / 2
        val result = RectF(1f, 1f, 0f, 0f)
        for (y in 0 until height) {
            for (x in 0..255) {
                row[2*x] = x + .5f
                row[2*x+1] = y + .5f
            }
            inverse.mapPoints(row)
            for (x in 0..255) {
                val i = y*256 + x
                if (mask[i] < .5f) continue
                val u = row[2*x]
                val v = row[2*x+1]
                if (u !in 0f..1f || v !in 0f..1f) continue
                // Require support along both axes without discarding small subjects.
                if (!(x > 0 && mask[i-1] >= .5f || x < 255 && mask[i+1] >= .5f)) continue
                if (!(y > 0 && mask[i-256] >= .5f || y+1 < height && mask[i+256] >= .5f)) continue
                result.left = minOf(result.left, u-dx)
                result.right = maxOf(result.right, u+dx)
                result.top = minOf(result.top, v-dy)
                result.bottom = maxOf(result.bottom, v+dy)
            }
        }
        return result.takeIf { !it.isEmpty && it.intersect(0f, 0f, 1f, 1f) }
    }
}

internal class PersonPreview(private val owner: PlayerRuntime) {
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.CYAN
        style = Paint.Style.STROKE
        strokeWidth = 2f * owner.resources.displayMetrics.density
    }
    // A separate child keeps SurfaceView from marking the entire video as transparent.
    val overlay: View = object : View(owner) {
        init { visibility = GONE }
        override fun onDraw(canvas: Canvas) = drawBounds(canvas)
    }
    private var bounds: RectF? = null
    private val displayBox = RectF()
    private val textureTransform = Matrix()
    private var job: Job? = null
    private var current: Source? = null
    private data class Source(val generation: Long, val aspect: Float, val rotation: Int)

    fun stop(restore: Boolean = true) {
        if (current == null) return
        job?.cancel()
        job = null
        current = null
        lastSeen = 0L
        show(null)
        if (restore) owner.restoreFraming()
    }

    private fun show(box: RectF?) {
        val visible = box != null && owner.settings.showPersonBounds
        if (bounds == box && overlay.isVisible == visible) return
        bounds = box
        overlay.isVisible = visible
        if (visible) overlay.invalidate()
    }

    private var lastSeen = 0L

    fun retarget() {
        if (!owner.settings.autoCenter) return
        val now = SystemClock.uptimeMillis()
        if (bounds != null) lastSeen = now
        if (bounds != null || now - lastSeen >= 1000) owner.follow(bounds)
    }

    fun update() {
        if (owner.fading) return
        if ((!owner.settings.showPersonBounds && !owner.settings.autoCenter) ||
            !owner.player.isPlaying || !owner.frameReady) return stop()
        val source = Source(owner.frameGeneration, owner.aspect, owner.settings.rotation)
        if (source == current) {
            show(bounds)
            if (owner.settings.autoCenter) retarget() else owner.restoreFraming()
            return
        }
        stop()
        current = source
        val input = PersonInput(source.aspect, source.rotation)
        job = CoroutineScope(Dispatchers.Default).launch {
            // Coalesce first-frame, geometry and playback callbacks before opening the model.
            delay(50)
            val options = ImageSegmenter.ImageSegmenterOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetBuffer(input.modelBuffer(owner.applicationContext.assets)).build())
                .setOutputConfidenceMasks(true).setOutputCategoryMask(false).build()
            ImageSegmenter.createFromOptions(owner.applicationContext, options).use { segmenter ->
                while (isActive) {
                    val frame = withContext(Dispatchers.Main) { owner.frame(384, raw = true) }
                    val box = frame?.let {
                        val bitmap = input.prepare(it.bitmap)
                        it.bitmap.recycle()
                        BitmapImageBuilder(bitmap).build().use { image ->
                            segmenter.segment(image).confidenceMasks().get().single().use { mask ->
                                input.bounds(ByteBufferExtractor.extract(mask).order(ByteOrder.nativeOrder()).asFloatBuffer())
                            }
                        }
                    }
                    withContext(Dispatchers.Main) {
                        if (current !== source || owner.frameGeneration != source.generation) return@withContext
                        show(box)
                        retarget()
                    }
                    delay(200)
                }
            }
        }
    }

    private fun drawBounds(canvas: Canvas) {
        val box = displayBox
        box.set(bounds ?: return)
        val view = owner.videoSurface
        box.set(box.left*view.width, box.top*view.height, box.right*view.width, box.bottom*view.height)
        if (view is TextureView) view.getTransform(textureTransform).mapRect(box) else view.matrix.mapRect(box)
        box.offset(view.left.toFloat(), view.top.toFloat())
        canvas.drawRect(box, outline)
    }
}
