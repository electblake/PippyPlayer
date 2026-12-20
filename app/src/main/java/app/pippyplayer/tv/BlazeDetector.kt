package app.pippyplayer.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mediapipe.tasks.core.BaseOptions
import android.os.ParcelFileDescriptor
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import kotlin.math.ceil
import kotlin.math.roundToInt

internal class BlazeDetector(context: Context, run: FaceRun, cutoff: Float) : LandmarkDetector {
    private val detector = ParcelFileDescriptor.open(FaceModel.BLAZE.file(context), ParcelFileDescriptor.MODE_READ_ONLY).use {
        val base = BaseOptions.builder().setModelAssetFileDescriptor(it.fd).build()
        FaceDetector.createFromOptions(context, FaceDetector.FaceDetectorOptions.builder()
            .setBaseOptions(base).setMinDetectionConfidence(cutoff).build())
    }

    init {
        run.log("MediaPipe 0.10.32 BlazeFace CPU FP16 input FLOAT32 [1,128,128,3] outputs FLOAT32 [1,896,16] [1,896,1]")
    }

    override fun detect(bitmap: Bitmap): List<FaceRegion> {
        val regions = mutableListOf<FaceRegion>()
        // Short range needs a large face relative to the input. Overlap square windows on wide scenes.
        val side = minOf(bitmap.width, bitmap.height)
        val travel = maxOf(bitmap.width, bitmap.height) - side
        val steps = ceil(2.0 * travel / side).toInt()
        val windows = if (travel < side / 2) listOf(Rect(0, 0, bitmap.width, bitmap.height))
        else (0..steps).map { i ->
            val offset = i * travel / steps
            if (bitmap.width > bitmap.height) Rect(offset, 0, offset + side, side)
            else Rect(0, offset, side, offset + side)
        }
        for (window in windows) {
            val tile = Bitmap.createBitmap(bitmap, window.left, window.top, window.width(), window.height())
            val owned = if (tile === bitmap) tile.copy(Bitmap.Config.ARGB_8888, false) else tile
            BitmapImageBuilder(owned).build().use { image ->
                for (face in detector.detect(image).detections()) {
                    val keys = face.keypoints().get()
                    fun x(i: Int) = keys[i].x() * window.width() + window.left
                    fun y(i: Int) = keys[i].y() * window.height() + window.top
                    // Eyes, nose, mouth centre, then ears. Use the ear line for mouth angle.
                    val dx = (x(5)-x(4)) * .12f
                    val dy = (y(5)-y(4)) * .12f
                    val points = floatArrayOf(x(0),y(0),x(1),y(1),x(2),y(2),
                        x(3)-dx,y(3)-dy,x(3)+dx,y(3)+dy)
                    val b = face.boundingBox()
                    val bounds = Rect(b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt())
                    bounds.offset(window.left, window.top)
                    if (bounds.intersect(0,0,bitmap.width,bitmap.height)) {
                        regions.add(FaceRegion(bounds, points, face.categories().first().score()))
                    }
                }
            }
        }
        return suppressOverlaps(regions)
    }

    override fun close() = detector.close()
}
