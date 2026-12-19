package app.pippyplayer.tv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.runInterruptible

/** One source operation per player. All state and commit callbacks belong to the main dispatcher. */
internal class SourceRequest(
    private val fetch: suspend (String, String, SourceTrace?) -> List<PlaylistEntry>
) {
    internal constructor(provider: VideoProvider) : this({ url, server, trace ->
        runInterruptible(Dispatchers.IO) { provider.read(provider.resolveUrl(url, server), trace = trace).entries }
    })

    private var active: Job? = null
    private var activeTrace: SourceTrace? = null

    private fun interruptLoad() {
        active?.cancel()
        activeTrace?.disconnect()
        activeTrace = null
    }

    var revision = 0L
        private set
    var requestId = ""
        private set
    var loading = false
        private set
    var error: String? = null
        private set

    suspend fun load(url: String, server: String, requestId: String = "", trace: SourceTrace? = null, commit: (List<PlaylistEntry>) -> Unit = {}): List<PlaylistEntry> = coroutineScope {
        interruptLoad()
        val operation = currentCoroutineContext().job
        active = operation
        trace?.operation = operation
        activeTrace = trace
        revision++
        this@SourceRequest.requestId = requestId
        loading = true
        error = null
        try {
            val entries = fetch(url, server, trace)
            currentCoroutineContext().ensureActive()
            commit(entries)
            entries
        } catch (cancelled: CancellationException) {
            trace?.record("cancelled")
            throw cancelled
        } catch (failure: Exception) {
            trace?.failed(failure)
            if (active === operation) error = failure.stackTraceToString()
            throw failure
        } finally {
            if (active === operation) {
                active = null
                activeTrace = null
                loading = false
            }
        }
    }

    fun cancel() {
        interruptLoad()
        active = null
        revision++
        requestId = ""
        loading = false
        error = null
    }
}
