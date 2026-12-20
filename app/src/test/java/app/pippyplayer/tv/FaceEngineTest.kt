package app.pippyplayer.tv

import android.graphics.Rect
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
    private val reference = Embedding("a", floatArrayOf(2f, 0f))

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
