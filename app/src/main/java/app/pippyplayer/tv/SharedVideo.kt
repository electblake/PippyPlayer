package app.pippyplayer.tv

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** Main-thread handoff. Android can stop publishing frames as soon as the shared app is hidden. */
internal class ProjectionFrames {
    private var pending: CancellableContinuation<Sample?>? = null
    private var visible = true
    private var current: Lazy<Sample>? = null
    private var consumed = false

    // A paused display need not publish another image when a reference or overlay changes.
    fun requestRescan() {
        consumed = false
        current?.let { deliver(it) }
    }

    var lastFrameAt: Long? = null
        private set

    var generation = 0L
        private set

    fun visibilityChanged(value: Boolean) {
        visible = value
        if (!visible) {
            current = null
            lastFrameAt = null
            generation++
            val request = pending
            pending = null
            request?.resume(null)
        }
    }

    suspend fun latest(): Sample? {
        if (!visible) return null
        val frame = current
        if (frame != null && !consumed) {
            consumed = true
            return frame.value
        }
        return suspendCancellableCoroutine { pending = it }
    }

    fun offer(copy: () -> Sample) {
        if (!visible) return
        val frame = lazy(LazyThreadSafetyMode.NONE, copy)
        lastFrameAt = SystemClock.elapsedRealtime()
        current = frame
        consumed = false
        deliver(frame)
    }

    private fun deliver(frame: Lazy<Sample>) {
        val request = pending ?: return
        pending = null
        if (request.isActive) {
            consumed = true
            request.resume(frame.value)
        }
    }

    fun close() {
        current = null
        lastFrameAt = null
        pending?.cancel()
        pending = null
    }
}

/** The consent token and captured pixels live for one projection session only. */
internal class SharedVideo(
    context: Context, private val projection: MediaProjection, private val stopped: () -> Unit
) : AutoCloseable {
    private val run = FaceRun(context)
    private val metrics = context.resources.displayMetrics
    private val scale = minOf(1f, 960f / maxOf(metrics.widthPixels, metrics.heightPixels))
    private val width = (metrics.widthPixels * scale).roundToInt()
    private val height = (metrics.heightPixels * scale).roundToInt()
    private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
    private var latestImage: android.media.Image? = null
    val frames = ProjectionFrames()
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() = stopped()
        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            if (!isVisible) {
                latestImage?.close()
                latestImage = null
            }
            frames.visibilityChanged(isVisible)
            run.log("Projection visible=$isVisible")
        }
    }
    private val display = projection.run {
        registerCallback(callback, Handler(Looper.getMainLooper()))
        createVirtualDisplay("Face matching", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, null)!!
    }

    private val packed = ByteBuffer.allocateDirect(width * height * 4)

    init {
        run.log("Projection started ${width}x$height")
        // A static display may never publish another image. Hold one of the three
        // reader slots and copy only when the scanner consumes that image.
        reader.setOnImageAvailableListener({ source ->
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            latestImage?.close()
            latestImage = image
            val time = SystemClock.elapsedRealtime()
            frames.offer {
                val plane = image.planes.single()
                val buffer = plane.buffer
                val bitmap = createBitmap(width, height)
                if (plane.rowStride == width * 4) bitmap.copyPixelsFromBuffer(buffer)
                else {
                    packed.clear()
                    for (y in 0 until height) {
                        val start = y * plane.rowStride
                        buffer.limit(start + width * 4)
                        buffer.position(start)
                        packed.put(buffer)
                    }
                    packed.flip()
                    bitmap.copyPixelsFromBuffer(packed)
                }
                Sample(bitmap, time)
            }
        }, Handler(Looper.getMainLooper()))
    }

    override fun close() {
        reader.setOnImageAvailableListener(null, null)
        frames.close()
        latestImage?.close()
        latestImage = null
        projection.unregisterCallback(callback)
        display.release()
        reader.close()
        projection.stop()
        run.log("Projection stopped")
    }
}
