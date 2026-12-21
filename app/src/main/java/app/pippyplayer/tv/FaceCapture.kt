package app.pippyplayer.tv

import android.content.Context
import android.util.Base64
import java.io.ByteArrayOutputStream
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.math.roundToInt

internal data class Sample(val bitmap: Bitmap, val timestamp: Long)

internal suspend fun PlayerRuntime.frame(maxSide: Int = 960, raw: Boolean = false): Sample? {
    val view = videoSurface
    if (!frameReady || sourceRequest.loading || view.width == 0 || view.height == 0 || queue.count == 0) return null
    val scale = minOf(1f, maxSide.toFloat() / maxOf(view.width, view.height))
    val width = (view.width * scale).roundToInt()
    val height = (view.height * scale).roundToInt()
    val time = SystemClock.elapsedRealtime()
    val generation = frameGeneration
    val transform = if (view is TextureView && !raw) view.getTransform(Matrix()) else null
    if (transform != null && !transform.isIdentity) {
        transform.preScale(view.width.toFloat() / width, view.height.toFloat() / height)
        transform.postScale(width.toFloat() / view.width, height.toFloat() / view.height)
    }
    val surface = if (view is TextureView) android.view.Surface(view.surfaceTexture ?: return null)
        else (view as SurfaceView).holder.surface
    if (!surface.isValid) {
        if (view is TextureView) surface.release()
        return null
    }
    // PixelCopy submission itself can wait for a GPU fence on older Android.
    // Keep the owned texture surface alive until completion, even after cancellation.
    val image = createBitmap(width, height)
    val status = suspendCancellableCoroutine { continuation ->
        Dispatchers.IO.dispatch(continuation.context) {
            PixelCopy.request(surface, image, { result ->
                if (view is TextureView) surface.release()
                continuation.resume(result)
            }, main)
        }
    }
    if (PlayerState.debugEnabled && view is TextureView) {
        android.util.Log.d("FrameCopy", "id=$id generation=$generation status=$status ms=${SystemClock.elapsedRealtime() - time}")
    }
    if (status != PixelCopy.SUCCESS || generation != frameGeneration || view !== videoSurface) {
        image.recycle()
        return null
    }
    if (transform == null || transform.isIdentity) return Sample(image, time)
    return withContext(Dispatchers.Default) {
        val output = createBitmap(width, height)
        Canvas(output).drawBitmap(image, transform, Paint(Paint.FILTER_BITMAP_FLAG))
        image.recycle()
        Sample(output, time)
    }
}

internal class FaceCapture(
    private val context: Context,
    private val players: Map<String, PlayerRuntime>,
) {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("face", Context.MODE_PRIVATE)
    private val detector get() = Detection.valueOf(prefs.getString("detector", Detection.BUILTIN.name)!!)
    private val encoder get() = Recognition.valueOf(prefs.getString("encoder", Recognition.BUILTIN.name)!!)
    private val detectorReady get() = detector.asset?.file(context)?.isFile != false
    val captureReady get() = detectorReady && encoder.asset?.file(context)?.isFile != false

    fun capture(player: PlayerRuntime) {
        val face = player.face
        if (!captureReady || face.capturing) return
        face.capturing = true
        face.message = ""
        val run = FaceRun(context, player.id)
        val detection = detector
        val recognition = encoder
        scope.launch {
            run.log("Capture detector=$detection encoder=$recognition")
            val generation = player.frameGeneration
            val sample = player.frame()
            val reference = if (sample == null) {
                run.log("Capture unavailable")
                face.message = "Video frame unavailable"
                null
            } else withContext(Dispatchers.Default) {
                run.traceWorker("$detection / $recognition", "Capture")
                run.log("Frame acquired age=${SystemClock.elapsedRealtime()-sample.timestamp}ms")
                detection.open(context, run).use { engine ->
                    val regions = run.stage("Detection") { engine.detect(sample.bitmap) }
                    run.log("Capture count=${regions.size}")
                    val first = regions.minWithOrNull(compareBy({ it.bounds.left }, { it.bounds.top }))
                    first?.let {
                        val aligned = run.stage("Alignment") { alignedFace(sample.bitmap, it) }
                        recognition.open(context, run).use { model ->
                            val jpeg = ByteArrayOutputStream()
                            aligned.compress(Bitmap.CompressFormat.JPEG, 90, jpeg)
                            FaceReference(recognition, run.stage("Embedding") { model.encode(aligned) },
                                Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP))
                        }
                    }
                }
            }
            if (players[player.id] !== player) return@launch
            if (generation != player.frameGeneration || player.sourceRequest.loading) {
                face.message = "Video changed during capture"
                run.log("Discarded stale capture")
            } else if (reference != null) {
                face.save(reference)
                run.log("Saved ${reference.vector.method}")
            } else if (sample != null) face.message = "No face detected"
            face.capturing = false
        }
    }

    fun close() = scope.cancel()
}
