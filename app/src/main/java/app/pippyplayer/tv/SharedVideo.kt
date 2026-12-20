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
    private var available = true
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() = stopped()
        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            available = isVisible
            run.log("Projection visible=$isVisible")
        }
    }
    private val display = projection.run {
        registerCallback(callback, Handler(Looper.getMainLooper()))
        createVirtualDisplay("Face matching", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, null)!!
    }

    private var pending: CancellableContinuation<Sample?>? = null
    private val packed = ByteBuffer.allocateDirect(width * height * 4)

    init {
        run.log("Projection started ${width}x$height")
        // Drain the producer even during inference. Only copy a requested, current frame.
        reader.setOnImageAvailableListener({ source ->
            source.acquireLatestImage()?.use { image ->
                val request = pending ?: return@use
                pending = null
                if (!request.isActive) return@use
                if (!available) {
                    request.resume(null)
                    return@use
                }
                val time = SystemClock.elapsedRealtime()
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
                request.resume(Sample(bitmap, time))
            }
        }, Handler(Looper.getMainLooper()))
    }

    suspend fun latest(): Sample? = suspendCancellableCoroutine { pending = it }

    override fun close() {
        reader.setOnImageAvailableListener(null, null)
        pending?.cancel()
        projection.unregisterCallback(callback)
        display.release()
        reader.close()
        projection.stop()
        run.log("Projection stopped")
    }
}
