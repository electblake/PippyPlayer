package app.pippyplayer.tv

import android.content.Context
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.*

internal class MismatchTimer {
    private var since: Long? = null

    fun sample(position: Long, distances: List<Double>, threshold: Double, delayMs: Long): Long? {
        if (distances.isEmpty() || distances.any { it <= threshold }) {
            since = null
            return null
        }
        val start = since ?: position
        since = start
        return (position - start).takeIf { it >= delayMs }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal class FaceSkip(private val runtime: PlayerRuntime) {
    private val prefs = runtime.getSharedPreferences("face", Context.MODE_PRIVATE)
    private var job: Job? = null

    fun stop() {
        job?.cancel()
        job = null
    }

    fun restart() {
        stop()
        val face = runtime.face
        if (!face.skipEnabled || !runtime.player.isPlaying) return
        val reference = face.reference!!
        val detection = Detection.valueOf(prefs.getString("detector", Detection.BUILTIN.name)!!)
        val run = FaceRun(runtime, runtime.id)
        job = CoroutineScope(Dispatchers.Default).launch {
            detection.open(runtime, run).use { detector ->
                reference.encoder.open(runtime, run).use { encoder ->
                    withContext(Dispatchers.Main) { monitor(reference, detector, encoder) }
                }
            }
        }
    }

    private suspend fun monitor(reference: FaceReference, detector: LandmarkDetector, encoder: FaceEncoder) {
        val model = reference.encoder
        val generation = runtime.frameGeneration
        val timer = MismatchTimer()
        val delayMs = runtime.face.skipDelay * 1000L
        var lastFrame = 0
        while (currentCoroutineContext().isActive && generation == runtime.frameGeneration) {
            val counters = runtime.player.videoDecoderCounters
            counters?.ensureUpdated()
            val frame = counters?.renderedOutputBufferCount
            val position = runtime.player.currentPosition
            val sample = if (frame != null && frame > lastFrame) runtime.frame() else null
            if (frame != null) lastFrame = frame
            val distances = if (sample == null) emptyList() else withContext(Dispatchers.Default) {
                detector.detect(sample.bitmap).map {
                    reference.vector.distance(encoder.encode(alignedFace(sample.bitmap, it)))
                }
            }
            if (generation != runtime.frameGeneration || !runtime.player.isPlaying) return
            val threshold = prefs.getInt(model.thresholdKey, model.limit) / 100.0
            val elapsed = timer.sample(position, distances, threshold, delayMs)
            if (elapsed != null) {
                runtime.skipUnmatched(elapsed)
                return
            }
            delay(200)
        }
    }
}
