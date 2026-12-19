package app.pippyplayer.tv

import android.content.Context
import android.os.SystemClock
import java.net.HttpURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal class SourceTrace(
    private val context: Context, private val player: String, request: String, type: PlayerType
) {
    lateinit var operation: Job
    @Volatile private var connection: HttpURLConnection? = null

    fun track(http: HttpURLConnection) {
        connection = http
        operation.ensureActive()
    }

    fun disconnect() {
        // A blocking socket read can outlive a thread interrupt.
        connection?.let { http -> CoroutineScope(Dispatchers.IO).launch { http.disconnect() } }
    }

    private val started = SystemClock.elapsedRealtime()
    private val details = "request=$request type=$type"

    fun record(event: String) {
        DiagnosticLog.write(context, "player=$player SOURCE $event $details elapsedMs=${SystemClock.elapsedRealtime() - started}")
    }

    fun failed(failure: Exception) {
        // Exception messages can contain signed URLs, server responses and library metadata.
        val causes = generateSequence<Throwable>(failure) { it.cause }.take(8).joinToString(" causedBy=") { cause ->
            val frames = cause.stackTrace.filter { it.className.startsWith("app.pippyplayer.tv.") }.take(4)
            "${cause.javaClass.name} at ${frames.joinToString()}"
        }
        record("failed error=$causes")
    }
}
