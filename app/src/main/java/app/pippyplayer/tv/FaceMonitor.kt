package app.pippyplayer.tv

import android.content.Context
import android.util.Base64
import java.io.ByteArrayOutputStream
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import androidx.core.graphics.createBitmap
import androidx.core.content.edit
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.math.roundToInt

internal data class Sample(val bitmap: Bitmap, val timestamp: Long)

private suspend fun PlayerRuntime.frame(): Sample? {
    val view = videoSurface
    if (!frameReady || sourceRequest.loading || view.width == 0 || view.height == 0 || queue.count == 0) return null
    val scale = minOf(1f, 960f / maxOf(view.width, view.height))
    val width = (view.width * scale).roundToInt()
    val height = (view.height * scale).roundToInt()
    val time = SystemClock.elapsedRealtime()
    if (view is TextureView) return view.getBitmap(width, height)?.let { Sample(it, time) }
    val surface = (view as SurfaceView).holder.surface
    if (!surface.isValid) return null
    val image = createBitmap(width, height)
    return suspendCancellableCoroutine { continuation ->
        PixelCopy.request(surface, image, { status ->
            continuation.resume(if (status == PixelCopy.SUCCESS) Sample(image, time) else null)
        }, main)
    }
}

internal fun compareFaces(
    bitmap: Bitmap, regions: List<FaceRegion>, references: Map<String, FaceReference>,
    encoders: Map<Recognition, FaceEncoder>
): Map<String, List<Double>> {
    val aligned = regions.map { alignedFace(bitmap, it) }
    val vectors = encoders.mapValues { (_, engine) -> aligned.map(engine::encode) }
    return references.mapValues { (_, ref) ->
        vectors.getValue(ref.encoder).map { ref.vector.distance(it) }
    }
}

internal class FaceMonitor(
    private val context: Context,
    private val players: Map<String, PlayerRuntime>
) {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("face", Context.MODE_PRIVATE)
    private val detector get() = Detection.valueOf(prefs.getString("detector", Detection.BUILTIN.name)!!)
    private val encoder get() = Recognition.valueOf(prefs.getString("encoder", Recognition.BUILTIN.name)!!)
    val detectorReady get() = detector.asset?.file(context)?.isFile != false
    val captureReady get() = detectorReady && encoder.asset?.file(context)?.isFile != false
    private var scan: Job? = null
    private var session = FaceRun(context)
    private var projection: SharedVideo? = null
    private val markers by lazy { FaceMarkers(context) }

    fun clearMarkers() = markers.clear()
    val showMarkers get() = prefs.getBoolean("markers", false)
    val showLabels get() = prefs.getBoolean("labels", false)

    fun modelsChanged() {
        if (projection == null) return
        scan?.cancel()
        scan = null
        clearMarkers()
        updateMonitoring()
    }

    fun capture(player: PlayerRuntime) {
        val face = player.face
        if (face.capturing) return
        face.capturing = true
        face.message = ""
        val run = FaceRun(context, player.id)
        val detection = detector
        val recognition = encoder
        scope.launch {
            run.log("Capture detector=$detection encoder=$recognition")
            val generation = player.frameGeneration
            val sample = player.frame()
            val reference = if (sample == null) {
                run.log("Capture unavailable")
                face.message = "Video frame unavailable"
                null
            } else withContext(Dispatchers.Default) {
                run.traceWorker("$detection / $recognition", "Capture")
                run.log("Frame acquired age=${SystemClock.elapsedRealtime()-sample.timestamp}ms")
                detection.open(context, run).use { engine ->
                    val regions = run.stage("Detection") { engine.detect(sample.bitmap) }
                    run.log("Capture count=${regions.size}")
                    val first = regions.minWithOrNull(compareBy({ it.bounds.left }, { it.bounds.top }))
                    first?.let {
                        val aligned = run.stage("Alignment") { alignedFace(sample.bitmap, it) }
                        recognition.open(context, run).use { model ->
                            val jpeg = ByteArrayOutputStream()
                            aligned.compress(Bitmap.CompressFormat.JPEG, 90, jpeg)
                            FaceReference(recognition, run.stage("Embedding") { model.encode(aligned) },
                                Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP))
                        }
                    }
                }
            }
            if (players[player.id] !== player) return@launch
            if (generation != player.frameGeneration || player.sourceRequest.loading) {
                face.message = "Video changed during capture"
                run.log("Discarded stale capture")
            } else if (reference != null) {
                face.save(reference)
                run.log("Saved ${reference.vector.method}")
                updateMonitoring()
            } else if (sample != null) face.message = "No face detected"
            face.capturing = false
        }
    }

    fun share(create: () -> SharedVideo) {
        reset()
        players.values.forEach { it.excludeFromProjection(true) }
        projection = create()
        updateMonitoring()
    }

    fun stopSharing() {
        val current = projection ?: return
        projection = null
        reset()
        current.close()
        players.values.forEach { it.excludeFromProjection(false) }
    }

    private fun reset() {
        clearMarkers()
        scan?.cancel()
        scan = null
        players.values.forEach { it.face.disable() }
        session = FaceRun(context)
    }

    fun removed(player: PlayerRuntime) {
        player.main.post { PlayerState.facePreviews.value++ }
        clearMarkers()
        player.face.disable()
        stopIfIdle()
    }

    private fun stopIfIdle() {
        if (scan != null && players.values.none { it.face.enabled }) {
            clearMarkers()
            scan?.cancel()
            scan = null
            session.log("Monitoring stopped")
            session = FaceRun(context)
        }
    }

    fun configure(player: PlayerRuntime, key: String, value: String) {
        val face = player.face
        when (key) {
            "debug" -> {
                val show = value.toBooleanStrict()
                prefs.edit { putBoolean("markers", show); putBoolean("labels", show) }
                if (!show) clearMarkers()
            }
            "start" -> {
                face.configure("enabled", "true")
                if (face.reference != null && detectorReady && projection == null) {
                    ShareScreenActivity.request(context)
                }
            }
            "capture" -> if (captureReady) capture(player)
            "clear" -> if (!face.capturing) face.save(null)
            else -> face.configure(key, value)
        }
        if (key == "start" || key == "enabled" || key == "clear") updateMonitoring()
    }

    fun updateMonitoring() {
        val shared = projection ?: return
        val ready = detectorReady
        for (player in players.values) {
            val face = player.face
            if (ready && face.automatic && face.reference != null) {
                if (!face.enabled) face.enable(session)
            } else face.disable()
        }
        if (scan == null && players.values.any { it.face.enabled }) {
            scan = scope.launch { monitor(session, shared.frames) }
        }
        stopIfIdle()
    }

    private suspend fun monitor(run: FaceRun, shared: ProjectionFrames) {
        val detection = detector
        run.log("Monitoring source=screen detector=$detection")
        var lastReport = -5000L
        var samples = 0
        var unavailable = false
        withContext(Dispatchers.Default) {
            run.traceWorker(detection.title, "Monitoring")
            detection.open(context, run).use { model ->
                val engines = mutableMapOf<Recognition, FaceEncoder>()
                currentCoroutineContext().job.invokeOnCompletion { engines.values.forEach { it.close() } }
                while (isActive) {
                    val start = SystemClock.elapsedRealtime()
                    val (sample, targets, generation) = withContext(Dispatchers.Main) {
                        val generation = shared.generation
                        val sample = shared.latest()
                        val targets = players.filterValues { it.face.enabled }.mapValues { it.value.face.reference!! }
                        Triple(sample, targets, generation)
                    }
                    if (sample == null) {
                        if (!unavailable) {
                            run.log("Frame unavailable source=screen")
                        }
                        withContext(Dispatchers.Main) {
                            clearMarkers()
                            players.values.filter { it.face.enabled }.forEach { it.face.unavailable() }
                        }
                        unavailable = true
                        delay(200)
                        continue
                    }
                    if (unavailable) run.log("Frames resumed")
                    unavailable = false
                    val acquired = SystemClock.elapsedRealtime()
                    val regions = model.detect(sample.bitmap)
                    val detected = SystemClock.elapsedRealtime()
                    val active = targets.values.map { it.encoder }.distinct().associateWith {
                        engines.getOrPut(it) { it.open(context, run) }
                    }
                    val distances = compareFaces(sample.bitmap, regions, targets, active)
                    val report = run.elapsed - lastReport >= 5000
                    samples++
                    if (report) {
                        run.log("samples=$samples acquisition=${acquired-start}ms detection=${detected-acquired}ms faces=${regions.size} alignment+embedding+comparison=${SystemClock.elapsedRealtime()-detected}ms PSS=${android.os.Debug.getPss()}KB")
                        samples = 0
                        lastReport = run.elapsed
                    }
                    withContext(Dispatchers.Main) {
                        if (generation != shared.generation) return@withContext
                        if (report) run.log(players.values.joinToString { "player=${it.id} dropped=${it.droppedFrames}" })
                        val names = List(regions.size) { mutableListOf<String>() }
                        for ((id, scores) in distances) {
                            val face = players[id]?.face ?: continue
                            val ref = targets.getValue(id)
                            if (!face.enabled || face.reference !== ref) continue
                            val limit = prefs.getInt(ref.encoder.thresholdKey, ref.encoder.limit) / 100.0
                            val distance = scores.minOrNull()
                            scores.forEachIndexed { index, value ->
                                if (value <= limit) names[index].add(players.getValue(id).settings.name)
                            }
                            val match = distance != null && distance <= limit
                            if (report || face.present != match)
                                run.log("player=$id method=${ref.encoder} distance=$distance threshold=$limit match=$match")
                            face.observe(match)
                        }
                        markers.show(sample.bitmap, regions, names, showMarkers, showLabels)
                    }
                    delay(250L - (SystemClock.elapsedRealtime() - start))
                }
            }
        }
    }

    fun close() {
        scope.cancel()
        stopSharing()
        reset()
    }
}
