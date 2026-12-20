package app.pippyplayer.tv

import android.content.Context
import android.os.Build
import java.io.File
import java.io.InputStream
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class FaceModel(val title: String, val bytes: Int, val url: String, val hash: String) {
    YUNET("YuNet FP32", 232589,
        "https://huggingface.co/opencv/face_detection_yunet/resolve/main/face_detection_yunet_2023mar.onnx",
        "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4"),
    YUNET_INT8("YuNet INT8", 100416,
        "https://huggingface.co/opencv/face_detection_yunet/resolve/main/face_detection_yunet_2023mar_int8.onnx",
        "321aa5a6afabf7ecc46a3d06bfab2b579dc96eb5c3be7edd365fa04502ad9294"),
    RETINA("RetinaFace MobileNet 0.25", 1729289,
        "https://github.com/clibdev/Pytorch_Retinaface/releases/latest/download/retinaface-mobilenet-0.25.onnx",
        "4aa128919a621c913b3bf78befa33eaaba086a7a7e142cdb739839a9340f2420"),
    QUALCOMM("Qualcomm RetinaFace 0.70.0", 5308070,
        "https://qaihub-public-assets.s3.us-west-2.amazonaws.com/qai-hub-models/models/mobile_facenet/releases/v0.70.0/mobile_facenet-tflite-float.zip",
        "110a1469df475c818a2b7f7744676f42160e0925367cb3b1a162460e37f2b0e7"),
    BLAZE("BlazeFace Short Range FP16", 229746,
        "https://storage.googleapis.com/mediapipe-models/face_detector/blaze_face_short_range/float16/1/blaze_face_short_range.tflite",
        "b4578f35940bf5a1a655214a1cce5cab13eba73c1297cd78e1a04c2380b0152f"),
    MOBILE("MobileFaceNet 192", 5243108,
        "https://raw.githubusercontent.com/estebanuri/face_recognition/master/android/app/src/main/assets/mobile_face_net.tflite",
        "b67366e085ec9f6c2afb05c10397a46edeb823367abaec77f64f5ce946ac2847");

    val filename get() = if (this == QUALCOMM) "face_detector.tflite" else url.substringAfterLast('/')
    fun file(context: Context) = File(context.filesDir, "${hash.take(16)}-$filename")

    suspend fun install(context: Context, run: FaceRun, progress: (Int) -> Unit) {
        run.log("Download $title ${url.substringAfterLast('/')} expected=$bytes")
        val connection = URL(url).openConnection() as HttpsURLConnection
        run.log("HTTP ${connection.responseCode}")
        connection.inputStream.use { receive(context, run, it, progress) }
    }

    internal suspend fun receive(context: Context, run: FaceRun, source: InputStream, progress: (Int) -> Unit) {
        val destination = file(context)
        val partial = File(context.cacheDir, "${run.id}.part")
        val sha = MessageDigest.getInstance("SHA-256")
        var received = 0
        partial.outputStream().use { output ->
            val buffer = ByteArray(32768)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = source.read(buffer)
                if (count == -1) break
                output.write(buffer, 0, count)
                sha.update(buffer, 0, count)
                val previous = received * 100 / bytes
                received += count
                val percent = received * 100 / bytes
                if (percent != previous) progress(percent)
            }
        }
        val digest = sha.digest().joinToString("") { "%02x".format(it) }
        run.log("$filename actual=$received expected=$bytes SHA256=$digest verified=${digest == hash}")
        check(digest == hash)
        val model = if (this == QUALCOMM) run.stage("Extract $filename expected=1727532") {
            val extracted = File(context.cacheDir, "${run.id}.tflite")
            ZipFile(partial).use { zip ->
                val entry = zip.getEntry("mobile_facenet-tflite-float/$filename")
                zip.getInputStream(entry).use { input -> extracted.outputStream().use { input.copyTo(it) } }
            }
            Files.delete(partial.toPath())
            extracted
        } else partial
        currentCoroutineContext().ensureActive()
        Files.move(model.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
        run.log("Installed $filename actual=${destination.length()}")
    }
}

internal enum class Detection(val title: String, val asset: FaceModel?) {
    BUILTIN("Built-in ML Kit", null),
    YUNET(FaceModel.YUNET.title, FaceModel.YUNET),
    INT8(FaceModel.YUNET_INT8.title, FaceModel.YUNET_INT8),
    RETINA(FaceModel.RETINA.title, FaceModel.RETINA),
    QUALCOMM(FaceModel.QUALCOMM.title, FaceModel.QUALCOMM),
    BLAZE(FaceModel.BLAZE.title, FaceModel.BLAZE);

    val confidenceKey get() = "confidence_$name"
    val defaultConfidence get() = when (this) {
        BUILTIN -> null
        YUNET, INT8 -> 65
        RETINA, QUALCOMM -> 75
        BLAZE -> 50
    }
    fun confidence(context: Context) = context.getSharedPreferences("face", Context.MODE_PRIVATE)
        .getInt(confidenceKey, defaultConfidence!!)

    fun open(context: Context, run: FaceRun): LandmarkDetector {
        fun cutoff() = confidence(context) / 100f
        run.log("Detector $title CPU ABI=${Build.SUPPORTED_ABIS.first()}")
        asset?.let { run.log("${it.filename} version=${it.hash.take(16)} actual=${it.file(context).length()}") }
        return when (this) {
            BUILTIN -> BundledDetector()
            BLAZE -> BlazeDetector(context, run, cutoff())
            QUALCOMM -> QualcommDetector(context, run, cutoff())
            YUNET, INT8, RETINA -> OnnxDetector(asset!!, context, run, cutoff())
        }
    }
}

internal enum class Recognition(val title: String, val asset: FaceModel?, val thresholdKey: String, val limit: Int) {
    BUILTIN("Built-in MobileFaceNet", null, "cosineDistance", 55),
    MOBILE(FaceModel.MOBILE.title, FaceModel.MOBILE, "mobile192Distance", 60);

    fun open(context: Context, run: FaceRun): FaceEncoder {
        asset?.let { run.log("${it.filename} version=${it.hash.take(16)} actual=${it.file(context).length()}") }
        return when (this) {
            BUILTIN -> MobileFaceNet(context, run)
            MOBILE -> Mobile192(context, run)
        }
    }
}
