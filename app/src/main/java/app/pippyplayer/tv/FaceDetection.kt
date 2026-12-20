package app.pippyplayer.tv

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.tensorflow.lite.Interpreter

internal fun suppressOverlaps(candidates: List<FaceRegion>): List<FaceRegion> {
    val kept = mutableListOf<FaceRegion>()
    for (face in candidates.sortedByDescending { it.confidence }) {
        val a = face.bounds
        if (kept.none {
            val b = it.bounds
            val w = minOf(a.right, b.right) - maxOf(a.left, b.left)
            val h = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
            w > 0 && h > 0 && w*h > .4f * (a.width()*a.height() + b.width()*b.height() - w*h)
        }) kept.add(face)
    }
    return kept.sortedBy { it.bounds.left }
}

private const val SIDE = 640
private const val AREA = SIDE * SIDE
private val strides = intArrayOf(8, 16, 32)

// Letterbox at the top left so both boxes and landmarks invert the same scale.
private class Frame(val source: Bitmap, val cutoff: Float) {
    val scale = SIDE.toFloat() / maxOf(source.width, source.height)
    val pixels = IntArray(AREA)
    val candidates = mutableListOf<FaceRegion>()

    init {
        val image = createBitmap(SIDE, SIDE)
        val canvas = Canvas(image)
        canvas.scale(scale, scale)
        canvas.drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        image.getPixels(pixels, 0, SIDE, 0, 0, SIDE, SIDE)
    }

    fun add(cx: Float, cy: Float, w: Float, h: Float, points: FloatArray, score: Float) {
        val bounds = Rect(((cx-w/2)/scale).roundToInt(), ((cy-h/2)/scale).roundToInt(),
            ((cx+w/2)/scale).roundToInt(), ((cy+h/2)/scale).roundToInt())
        if (bounds.intersect(0, 0, source.width, source.height)) {
            for (i in points.indices) points[i] /= scale
            candidates.add(FaceRegion(bounds, points, score))
        }
    }

    fun retina(boxes: FloatBuffer, scores: FloatBuffer, landmarks: FloatBuffer) {
        var i = 0
        for (stride in strides) {
            val side = SIDE / stride
            for (y in 0 until side) for (x in 0 until side) for (size in 0..1) {
                val index = i++
                val score = scores[2*index+1]
                if (score < cutoff) continue
                val ax = (x + .5f) * stride
                val ay = (y + .5f) * stride
                // RetinaFace uses pairs of 16/32, 64/128 and 256/512 pixel anchors.
                val prior = ((stride * stride / 4) shl size).toFloat()
                val start = index * 4
                val points = FloatArray(10) { j ->
                    (if (j%2 == 0) ax else ay) + .1f * prior * landmarks[index*10+j]
                }
                add(ax + .1f * prior * boxes[start], ay + .1f * prior * boxes[start+1],
                    prior * exp(.2f * boxes[start+2]), prior * exp(.2f * boxes[start+3]), points, score)
            }
        }
    }

    fun yunet(stride: Int, cls: FloatBuffer, obj: FloatBuffer, boxes: FloatBuffer, points: FloatBuffer) {
        val side = SIDE / stride
        for (i in 0 until side * side) {
            val score = sqrt(cls[i].coerceIn(0f,1f) * obj[i].coerceIn(0f,1f))
            if (score < cutoff) continue
            val x = i % side
            val y = i / side
            val landmarks = FloatArray(10) { j -> ((if (j%2 == 0) x else y) + points[i*10+j]) * stride }
            add((x+boxes[i*4])*stride, (y+boxes[i*4+1])*stride,
                exp(boxes[i*4+2])*stride, exp(boxes[i*4+3])*stride, landmarks, score)
        }
    }
}

internal class OnnxDetector(model: FaceModel, context: Context, run: FaceRun, private val cutoff: Float) : LandmarkDetector {
    private val env = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(2)
        env.createSession(model.file(context).absolutePath, options)
    }
    private val retina = model == FaceModel.RETINA
    private val input = ByteBuffer.allocateDirect(AREA*12).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        run.log("ONNX Runtime ${env.version} ${session.inputInfo} ${session.outputInfo}")
    }

    override fun detect(bitmap: Bitmap): List<FaceRegion> {
        val frame = Frame(bitmap, cutoff)
        input.clear()
        val mean = if (retina) intArrayOf(104,117,123) else intArrayOf(0,0,0)
        for (c in 0..2) for (pixel in frame.pixels) input.put((((pixel ushr (8*c)) and 255) - mean[c]).toFloat())
        input.rewind()
        OnnxTensor.createTensor(env, input, longArrayOf(1,3,640,640)).use { tensor ->
            session.run(mapOf(session.inputNames.single() to tensor)).use { result ->
                fun data(name: String) = (result.get(name).get() as OnnxTensor).floatBuffer
                if (retina) frame.retina(data("output0"), data("593"), data("592"))
                else for (stride in strides) frame.yunet(stride, data("cls_$stride"), data("obj_$stride"),
                    data("bbox_$stride"), data("kps_$stride"))
            }
        }
        return suppressOverlaps(frame.candidates)
    }

    override fun close() = session.close()
}

internal fun FaceModel.interpreter(context: Context, run: FaceRun): Interpreter {
    val engine = Interpreter(file(context))
    val tensors = List(engine.inputTensorCount) { engine.getInputTensor(it) } +
        List(engine.outputTensorCount) { engine.getOutputTensor(it) }
    run.log("LiteRT CPU $filename " + tensors.joinToString { "${it.name()} ${it.shape().contentToString()} ${it.dataType()}" })
    return engine
}

internal class QualcommDetector(context: Context, run: FaceRun, private val cutoff: Float) : LandmarkDetector {
    private val engine = FaceModel.QUALCOMM.interpreter(context, run)
    private val input = ByteBuffer.allocateDirect(AREA*12).order(ByteOrder.nativeOrder())
    private val outputs = (0..2).associateWith { ByteBuffer.allocateDirect(engine.getOutputTensor(it).numBytes()).order(ByteOrder.nativeOrder()) }

    override fun detect(bitmap: Bitmap): List<FaceRegion> {
        val frame = Frame(bitmap, cutoff)
        input.clear()
        for (pixel in frame.pixels) {
            input.putFloat(((pixel ushr 16) and 255)/255f)
            input.putFloat(((pixel ushr 8) and 255)/255f)
            input.putFloat((pixel and 255)/255f)
        }
        input.rewind()
        outputs.values.forEach { it.clear() }
        engine.runForMultipleInputsOutputs(arrayOf(input), outputs)
        fun data(index: Int) = outputs.getValue(index).apply { rewind() }.asFloatBuffer()
        frame.retina(data(0), data(1), data(2))
        return suppressOverlaps(frame.candidates)
    }

    override fun close() = engine.close()
}

internal class Mobile192(context: Context, run: FaceRun) : FaceEncoder {
    private val engine = FaceModel.MOBILE.interpreter(context, run)
    override fun encode(aligned: Bitmap): Embedding {
        val pixels = IntArray(112*112)
        aligned.getPixels(pixels, 0, 112, 0, 0, 112, 112)
        val input = ByteBuffer.allocateDirect(pixels.size*12).order(ByteOrder.nativeOrder())
        for (pixel in pixels) for (shift in 16 downTo 0 step 8) {
            input.putFloat((((pixel ushr shift) and 255) - 128) / 128f)
        }
        input.rewind()
        val output = Array(1) { FloatArray(192) }
        engine.run(input, output)
        return Embedding("mobile192-${FaceModel.MOBILE.hash}/arcface112-rgb128-v1", output.single())
    }

    override fun close() = engine.close()
}
