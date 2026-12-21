package app.pippyplayer.tv

import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.*

internal class FaceSpeed {
    enum class Stage { MANUAL, FIRST, SECOND }
    var stage = Stage.MANUAL
        private set
    val active get() = stage != Stage.MANUAL
    private var since: Long? = null
    private var positive = false

    fun reset() {
        since = null
        positive = false
        stage = Stage.MANUAL
    }

    fun resetSecond() {
        if (active) {
            stage = Stage.FIRST
            since = null
        }
    }

    fun sample(face: Boolean?, time: Long, delayMs: Long, additionalMs: Long? = null, detectedAt: Long = time) {
        if (face != false) {
            since = null
            if (face == true && positive) reset()
            positive = face == true
            return
        }
        positive = false
        val wait = when (stage) {
            Stage.MANUAL -> delayMs
            Stage.FIRST -> additionalMs ?: return
            Stage.SECOND -> return
        }
        val start = since
        if (start == null) since = time
        else if (time - start >= wait) {
            stage = if (active) Stage.SECOND else Stage.FIRST
            // The second delay starts at the decision, excluding first-stage inference time.
            since = detectedAt
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal class FaceSpeedMonitor(private val runtime: PlayerRuntime, private val apply: () -> Unit) {
    private val evidence = FaceSpeed()
    val stage get() = evidence.stage

    fun resetSecond() {
        revision++
        evidence.resetSecond()
    }
    private var job: Job? = null
    private var revision = 0L

    fun reset() {
        revision++
        val restore = evidence.active
        evidence.reset()
        if (restore) apply()
    }

    fun stop() {
        job?.cancel()
        job = null
        reset()
    }

    fun playing() {
        // Keep the requested rate through a rebuffer so load control budgets
        // playable time at that rate instead of restarting both speed stages.
        if (runtime.settings.faceSpeedEnabled && runtime.player.playWhenReady &&
            runtime.player.playbackState == androidx.media3.common.Player.STATE_BUFFERING) {
            job?.cancel()
            job = null
            return
        }
        if (!runtime.settings.faceSpeedEnabled || !runtime.player.isPlaying) {
            stop()
            return
        }
        if (job != null) return
        job = CoroutineScope(Dispatchers.Main).launch {
            val options = FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build()
            FaceDetection.getClient(options).use { detector ->
                // A serial loop bounds work to one capture and inference per player.
                var lastFrame = 0
                var previous = SystemClock.elapsedRealtime()
                while (isActive) {
                    val start = SystemClock.elapsedRealtime()
                    val counters = runtime.player.videoDecoderCounters
                    counters?.ensureUpdated()
                    val frame = counters?.renderedOutputBufferCount
                    if (frame == null || frame == 0) {
                        evidence.sample(null, start, 0)
                    } else if (frame != lastFrame) {
                        lastFrame = frame
                        inspect(detector, start, start - previous)
                        previous = start
                    }
                    delay(maxOf(1L, start + 60 - SystemClock.elapsedRealtime()))
                }
            }
        }
    }

    private suspend fun inspect(detector: FaceDetector, start: Long, interval: Long) {
        val version = revision
        val sample = runtime.frame(320)
        val face = sample?.let {
            withContext(Dispatchers.Default) {
                val faces = Tasks.await(detector.process(InputImage.fromBitmap(it.bitmap, 0)))
                it.bitmap.recycle()
                faces.isNotEmpty()
            }
        }
        if (version != revision || !runtime.player.isPlaying || runtime.sourceRequest.loading) return
        val previous = stage
        val settings = runtime.settings
        val additional = if (settings.secondSpeedEnabled) settings.secondDelayMs else null
        evidence.sample(face, start, settings.absentDelayMs, additional, SystemClock.elapsedRealtime())
        if (previous != stage) apply()
        if (PlayerState.debugEnabled) {
            android.util.Log.d("FaceSpeed", "id=${runtime.id} pos=${runtime.player.currentPosition} face=$face " +
                "stage=$stage interval=$interval cost=${SystemClock.elapsedRealtime() - start}")
        }
    }
}
