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
    var active = false
        private set
    private var firstMiss: Long? = null
    private var positive = false

    fun reset() {
        firstMiss = null
        positive = false
        active = false
    }

    fun sample(face: Boolean?, time: Long, delayMs: Long) {
        if (face != false) firstMiss = null
        if (face == true && positive) active = false
        positive = face == true
        if (face == false && !active) {
            val start = firstMiss
            if (start == null) firstMiss = time
            else if (time - start >= delayMs) active = true
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal class FaceSpeedMonitor(private val runtime: PlayerRuntime, private val apply: () -> Unit) {
    private val evidence = FaceSpeed()
    val active get() = evidence.active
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
                Tasks.await(detector.process(InputImage.fromBitmap(it.bitmap, 0))).isNotEmpty()
            }
        }
        if (version != revision || !runtime.player.isPlaying || runtime.sourceRequest.loading) return
        val wasActive = active
        evidence.sample(face, start, runtime.settings.absentDelay * 1000L)
        if (wasActive != active) apply()
        if (PlayerState.debugEnabled) {
            android.util.Log.d("FaceSpeed", "id=${runtime.id} pos=${runtime.player.currentPosition} face=$face " +
                "active=$active interval=$interval cost=${SystemClock.elapsedRealtime() - start}")
        }
    }
}
