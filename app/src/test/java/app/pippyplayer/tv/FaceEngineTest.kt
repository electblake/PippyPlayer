package app.pippyplayer.tv

import android.graphics.Rect
import android.widget.Button
import android.widget.SeekBar
import androidx.core.view.descendants
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InterruptedIOException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class FaceEngineTest {
    @Test fun matchingChecksEveryFaceOncePerEncoderAcrossPlayers() {
        val a = Embedding("rgb", floatArrayOf(1f, 0f))
        val b = Embedding("rgb", floatArrayOf(0f, 1f))
        val c = Embedding("rgb", floatArrayOf(-1f, 0f))
        val refs = mapOf("a" to FaceReference(Recognition.BUILTIN, a),
            "b" to FaceReference(Recognition.BUILTIN, b), "c" to FaceReference(Recognition.BUILTIN, c))
        var calls = 0
        val encoder = object : FaceEncoder {
            override fun encode(aligned: android.graphics.Bitmap) = listOf(a, b)[calls++]
            override fun close() = Unit
        }
        val points = floatArrayOf(38f,52f,74f,52f,56f,72f,42f,92f,71f,92f)
        val regions = listOf(FaceRegion(Rect(0,0,112,112),points),FaceRegion(Rect(112,0,224,112),points))
        val frame = androidx.core.graphics.createBitmap(224,112)
        val engines = mapOf(Recognition.BUILTIN to encoder)
        val distances = compareFaces(frame, regions, refs, engines)
        assertEquals(2, calls)
        assertEquals(0.0, distances.getValue("a")[0], .001)
        assertEquals(0.0, distances.getValue("b")[1], .001)
        assertTrue(distances.getValue("c").all { it > .55 })
        assertTrue(compareFaces(frame, emptyList(), refs, engines).values.all { it.isEmpty() })
        assertEquals(2, calls)
    }
    private val reference = Embedding("a", floatArrayOf(2f, 0f))

    @Test fun tvRestoresSelectionsAndBlocksTestUntilWeightsAreInstalled() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences("face", 0)
        prefs.edit().putString("detector", "INT8").putString("encoder", "MOBILE")
            .putInt("mobile192Distance", 42).putInt("cosineDistance", 76).apply()
        val controller = Robolectric.buildActivity(FaceActivity::class.java).setup()
        val content = controller.get().findViewById<android.view.ViewGroup>(android.R.id.content)
        val buttons = content.descendants.filterIsInstance<Button>().toList()
        assertTrue(buttons.any { it.text == "YuNet INT8" })
        assertTrue(buttons.any { it.text == "MobileFaceNet 192" })
        assertFalse(buttons.single { it.text == "Test models with photos" }.isEnabled)
        assertEquals(listOf(42,65), content.descendants.filterIsInstance<SeekBar>().map { it.progress }.toList())
        controller.close()
    }

    @Test fun interruptedAndTruncatedTransfersCannotPublishWeights() {
        val app = RuntimeEnvironment.getApplication()
        val model = FaceModel.YUNET
        val run = FaceRun(app)
        val interruption = InterruptedIOException("interrupted transfer")
        val thrown = assertThrows(InterruptedIOException::class.java) {
            runBlocking {
                withContext(Dispatchers.IO) {
                    run.traceWorker(model.title, "Download")
                    model.receive(app, run, ByteArray(32768).inputStream()) { throw interruption }
                }
            }
        }
        assertSame(interruption, thrown)
        val report = DiagnosticLog.tail(app)
        assertTrue(report.contains("run=${run.id}"))
        assertTrue(report.contains("YuNet FP32 stage=Download java.io.InterruptedIOException: interrupted transfer"))
        assertFalse(model.file(app).exists())
        assertThrows(IllegalStateException::class.java) {
            runBlocking { model.receive(app, run, ByteArray(42).inputStream()) {} }
        }
        assertFalse(model.file(app).exists())
        assertTrue(DiagnosticLog.tail(app).contains("verified=false"))
    }

    @Test fun overlappingDetectionsRetainStrongestAndReturnInSourceOrder() {
        fun region(x: Int, score: Float) = FaceRegion(Rect(x, 0, x+60, 60), FloatArray(10), score)
        val left = region(10, .8f)
        val right = region(100, .95f)
        assertEquals(listOf(left, right), suppressOverlaps(listOf(right, region(14, .7f), left)))
    }

    @Test fun offlineLauncherCanResume() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.getSystemService(android.net.ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        Robolectric.buildActivity(MainActivity::class.java).setup().close()
    }

    @Test fun faceRunAppearsInRemoteAndTvLogsWithPrivateDetailsRedacted() {
        val app = RuntimeEnvironment.getApplication()
        val run = FaceRun(app, "sample-player")
        run.stage("test") { run.log("match=false https://example.org/private") }
        for (report in listOf(DiagnosticLog.read(app), DiagnosticLog.tail(app))) {
            assertTrue(report.contains("Facial Recognition run=${run.id} player=sample-player"))
            assertTrue(report.contains("match=false [redacted]"))
            assertFalse(report.contains("example.org/private"))
        }
    }

    @Test fun distancesUseNormalizedVectors() {
        val orthogonal = Embedding("a", floatArrayOf(0f, 3f))
        val opposite = Embedding("a", floatArrayOf(-1f, 0f))
        assertEquals(0.0, reference.distance(reference), 1e-6)
        assertEquals(1.0, reference.distance(orthogonal), 1e-6)
        assertEquals(2.0, reference.distance(opposite), 1e-6)
        assertEquals(-1.0, reference.similarity(opposite), 1e-6)
        assertEquals(2.0, reference.euclidean(opposite), 1e-6)
        assertEquals(kotlin.math.sqrt(2.0), reference.euclidean(orthogonal), 1e-6)
    }

    @Test(expected = IllegalArgumentException::class)
    fun incompatibleMethodsCannotMatch() {
        reference.distance(Embedding("b", floatArrayOf(2f, 0f)))
    }

    @Test fun sceneChecksEveryPersonRegardlessOfDetectorOrder() {
        val first = Rect(0, 0, 100, 100)
        val second = Rect(100, 0, 200, 100)
        val slots = listOf(first, second)
        val a = Comparison(first, 0.9)
        val b = Comparison(second, 0.4)
        assertTrue(scenePassed(listOf(b, a), slots, second, 0.4))
        assertFalse(scenePassed(listOf(a, b), slots, first, 0.4))
        assertFalse(scenePassed(listOf(a, b), slots, second, 1.0))
        assertTrue(scenePassed(listOf(a, b), slots, null, 0.3))
        assertFalse(scenePassed(listOf(a), slots, null, 0.3))
        assertFalse(scenePassed(listOf(a, a), slots, null, 0.3))
    }
}
