package app.pippyplayer.tv

import android.app.Application
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DiagnosticLogTest {
    @Test fun remoteTailIncludesRotationAndBoundsLinesAndBytes() {
        val context = RuntimeEnvironment.getApplication()
        val previous = java.io.File(context.filesDir, "diagnostic-previous.txt")
        val current = java.io.File(context.filesDir, "diagnostic-current.txt")
        DiagnosticLog.flush()
        previous.writeText("previous event\n")
        current.writeText("current event\n")
        assertEquals("previous event\ncurrent event\n", DiagnosticLog.tail(context))
        current.writeText((1..300).joinToString("") { "event $it\n" })
        val tail = DiagnosticLog.tail(context)
        assertTrue(tail.startsWith("event 101\n"))
        assertTrue(tail.endsWith("event 300\n"))
        current.writeText("x".repeat(100_000) + "\nlatest\n")
        assertEquals("latest\n", DiagnosticLog.tail(context))
        DiagnosticLog.write(context, "queued event")
        assertTrue(DiagnosticLog.tail(context).contains("queued event"))
    }

    @Test fun copiedHistoryRedactsCredentialsAndKeepsTheCause() {
        val context = RuntimeEnvironment.getApplication()
        DiagnosticLog.write(context, "player=3 ERROR code=IO https://name:secret@host/video?key=secret\nCaused by: failure\nAuthorization: Bearer secret")
        val report = DiagnosticLog.tail(context)
        assertTrue(report.contains("player=3 ERROR code=IO"))
        assertTrue(report.contains("Caused by: failure"))
        assertFalse(report.contains("secret"))
    }

    @Test fun rotationRetainsPreviousEventsAndBoundsStorage() {
        val context = RuntimeEnvironment.getApplication()
        DiagnosticLog.write(context, "previous " + "x".repeat(512 * 1024))
        DiagnosticLog.write(context, "current")
        DiagnosticLog.flush()
        val previous = java.io.File(context.filesDir, "diagnostic-previous.txt")
        assertTrue(previous.readText().contains("previous"))
        assertTrue(DiagnosticLog.tail(context).contains("current"))
        DiagnosticLog.write(context, "y".repeat(512 * 1024))
        DiagnosticLog.write(context, "newest")
        DiagnosticLog.flush()
        assertTrue(previous.readText().contains("current"))
        assertTrue(DiagnosticLog.tail(context).contains("newest"))
    }
}
