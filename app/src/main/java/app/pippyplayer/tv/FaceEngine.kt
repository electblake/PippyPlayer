package app.pippyplayer.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job

internal class FaceRun(private val context: Context, private val playerId: String? = null) {
    val id = UUID.randomUUID().toString().take(8)
    private val start = SystemClock.elapsedRealtime()
    val elapsed get() = SystemClock.elapsedRealtime() - start
    private lateinit var stage: String
    // Observe the worker before its failure reaches the activity's uncaught exception handler.
    suspend fun traceWorker(method: String, operation: String) {
        stage = operation
        currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause is kotlinx.coroutines.CancellationException) {
                log("$method stage=$stage cancelled")
            } else if (cause != null) {
                log("$method stage=$stage ${cause.stackTraceToString()}")
                DiagnosticLog.flush()
            }
        }
    }
    fun log(message: String) {
        val player = if (playerId == null) "" else " player=$playerId"
        DiagnosticLog.write(context, "Facial Recognition run=$id$player +${elapsed}ms $message")
    }
    fun <T> stage(name: String, operation: () -> T): T {
        stage = name
        log("$name started")
        val before = elapsed
        return operation().also { log("$name completed in ${elapsed - before}ms") }
    }
}

internal class Embedding(val method: String, values: FloatArray) {
    private val unit = sqrt(values.sumOf { it.toDouble() * it }).let { length ->
        FloatArray(values.size) { (values[it] / length).toFloat() }
    }

    fun similarity(other: Embedding): Double {
        require(method == other.method && unit.size == other.unit.size)
        return unit.indices.sumOf { unit[it].toDouble() * other.unit[it] }.coerceIn(-1.0, 1.0)
    }

    fun distance(other: Embedding) = 1.0 - similarity(other)
    fun euclidean(other: Embedding) = sqrt(2.0 * distance(other))

    fun serialize(): String {
        val bytes = ByteBuffer.allocate(unit.size * 4)
        unit.forEach { bytes.putFloat(it) }
        return method + ":" + android.util.Base64.encodeToString(bytes.array(), android.util.Base64.NO_WRAP)
    }

    companion object {
        fun deserialize(value: String): Embedding {
            val data = ByteBuffer.wrap(android.util.Base64.decode(value.substringAfter(':'), android.util.Base64.NO_WRAP))
            return Embedding(value.substringBefore(':'), FloatArray(data.remaining() / 4) { data.float })
        }
    }
}

internal class FaceRegion(val bounds: Rect, val points: FloatArray, val confidence: Float? = null)
internal interface LandmarkDetector : AutoCloseable {
    fun detect(bitmap: Bitmap): List<FaceRegion>
}
internal interface FaceEncoder : AutoCloseable {
    fun encode(aligned: Bitmap): Embedding
}

internal class BundledDetector : LandmarkDetector {
    private val detector = FaceDetection.getClient(FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build())

    override fun detect(bitmap: Bitmap): List<FaceRegion> =
        Tasks.await(detector.process(InputImage.fromBitmap(bitmap, 0))).sortedBy { it.boundingBox.left }.mapNotNull { face ->
            val types = intArrayOf(FaceLandmark.LEFT_EYE, FaceLandmark.RIGHT_EYE, FaceLandmark.NOSE_BASE,
                FaceLandmark.MOUTH_LEFT, FaceLandmark.MOUTH_RIGHT)
            val points = FloatArray(10)
            types.forEachIndexed { i, type ->
                val position = face.getLandmark(type)?.position ?: return@mapNotNull null
                points[2 * i] = position.x
                points[2 * i + 1] = position.y
            }
            FaceRegion(face.boundingBox, points)
        }

    override fun close() = detector.close()
}

// Least-squares similarity transform to the five ArcFace landmarks, without shear.
internal fun alignment(points: FloatArray): Matrix {
    val target = floatArrayOf(38.2946f, 51.6963f, 73.5318f, 51.5014f, 56.0252f, 71.7366f,
        41.5493f, 92.3655f, 70.7299f, 92.2041f)
    val indices = 0..8 step 2
    fun mean(p: FloatArray, offset: Int) = indices.sumOf { p[it + offset].toDouble() }.toFloat() / 5
    val x = mean(points, 0)
    val y = mean(points, 1)
    val u = mean(target, 0)
    val v = mean(target, 1)
    var norm = 0f
    var dot = 0f
    var cross = 0f
    for (i in indices) {
        val dx = points[i] - x
        val dy = points[i + 1] - y
        val du = target[i] - u
        val dv = target[i + 1] - v
        norm += dx * dx + dy * dy
        dot += dx * du + dy * dv
        cross += dx * dv - dy * du
    }
    val a = dot / norm
    val b = cross / norm
    return Matrix().apply {
        setValues(floatArrayOf(a, -b, u - a*x + b*y, b, a, v - b*x - a*y, 0f, 0f, 1f))
    }
}

internal fun alignedFace(bitmap: Bitmap, region: FaceRegion) = createBitmap(112, 112).also {
    Canvas(it).drawBitmap(bitmap, alignment(region.points), Paint(Paint.FILTER_BITMAP_FLAG))
}

internal class MobileFaceNet(context: Context, run: FaceRun) : FaceEncoder {
    private val interpreter: Interpreter

    init {
        run.log("MobileFaceNet v0.70.0 LiteRT CPU ABI=${Build.SUPPORTED_ABIS.joinToString()} face_recognizer.tflite expected=3988392")
        val model = context.assets.open("faces/face_recognizer.tflite").use { it.readBytes() }
        run.log("actual=${model.size}")
        interpreter = Interpreter(ByteBuffer.allocateDirect(model.size).order(ByteOrder.nativeOrder()).apply {
            put(model)
            rewind()
        })
        val tensors = List(interpreter.inputTensorCount) { interpreter.getInputTensor(it) } +
            interpreter.getOutputTensor(0)
        run.log(tensors.joinToString { "${it.name()} ${it.shape().contentToString()} ${it.dataType()}" })
    }

    override fun encode(aligned: Bitmap): Embedding {
        val pixels = IntArray(112 * 112)
        aligned.getPixels(pixels, 0, 112, 0, 0, 112, 112)
        val rgb = ByteBuffer.allocateDirect(pixels.size * 3 * 4).order(ByteOrder.nativeOrder())
        for (shift in intArrayOf(16, 8, 0)) {
            for (pixel in pixels) rgb.putFloat(((pixel shr shift) and 255) / 255f)
        }
        rgb.rewind()
        // The exported verification graph takes a pair and produces one vector per input.
        val output = Array(2) { FloatArray(128) }
        interpreter.runForMultipleInputsOutputs(arrayOf(rgb, rgb.duplicate().order(rgb.order())), mapOf(0 to output))
        return Embedding("qualcomm-mobilefacenet-0.70.0/arcface112-rgb01-v1", output[0])
    }

    override fun close() = interpreter.close()
}
