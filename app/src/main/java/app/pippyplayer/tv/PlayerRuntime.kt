package app.pippyplayer.tv

import android.graphics.RectF
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.view.SurfaceView
import android.view.TextureView
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import android.view.View
import androidx.core.view.isVisible
import androidx.core.view.doOnPreDraw
import androidx.core.graphics.drawable.toDrawable
import android.view.WindowManager
import org.json.JSONObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runInterruptible
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

@androidx.annotation.OptIn(UnstableApi::class)
internal class PlayerRuntime(context: android.content.Context, val id: String, private val shared: PlaybackSettings,
    private val playbackResources: PlaybackResources,
    val settings: PlayerSettings = shared.player(id),
    val sourceRequest: SourceRequest = SourceRequest { url, server, trace ->
        if (url == "favourites:") shared.favourites
        else PlaylistCache(context, settings.type, shared.stashApiKey, trace, settings.playlistLimit).load(url, server, shared.playlistCacheHours)
    }) : android.content.ContextWrapper(context) {
    val type = settings.type
    val history = shared.history(type)
    private var playWhenLoaded = true
    private var showWhenLoaded = true
    var size = settings.size
        private set
    var zoom = settings.zoom
        private set
    private val audio = mutableMapOf<ExoPlayer, AudioDetection>()
    @Volatile private var rules = settings.audioRules

    fun configureAudio(fields: Map<String, String>) {
        val next = rules.copy(
            detectMusic = fields["detectMusic"]?.toBooleanStrict() ?: rules.detectMusic,
            musicConfidence = fields["musicConfidence"]?.toInt() ?: rules.musicConfidence,
            musicVolume = fields["musicVolume"]?.toInt() ?: rules.musicVolume,
            detectTalking = fields["detectTalking"]?.toBooleanStrict() ?: rules.detectTalking,
            talkingConfidence = fields["talkingConfidence"]?.toInt() ?: rules.talkingConfidence,
            talkingVolume = fields["talkingVolume"]?.toInt() ?: rules.talkingVolume,
        )
        if (rules == next) return
        rules = next
        settings.audioRules = next
        audio.values.forEach { it.update() }
        applyVolume()
    }

    var volume = settings.volume
        private set
    var position = settings.position
        private set
    lateinit var player: ExoPlayer
    val queue = PlaybackQueue()
    private var playbackTitle = ""

    private fun rememberTitle() {
        if (player.isPlaying && queue.count > 0) {
            playbackTitle = queue.current.playbackTitle(player.mediaMetadata.title)
        }
    }

    val main = Handler(Looper.getMainLooper())
    internal val stars = overlayLabel()
    internal val speedLabel = overlayLabel()

    private fun overlayLabel() = TextView(this).apply {
        setTextColor(android.graphics.Color.WHITE)
        textSize = 16f
        setSingleLine()
        setShadowLayer(3f, 0f, 1f, android.graphics.Color.BLACK)
        setPadding(12, 4, 12, 6)
        visibility = View.GONE
    }
    lateinit var videoSurface: View
    lateinit var window: FrameLayout
    lateinit var picture: PlayerWindow
    private var globallyHidden = false
    private val personPreview = PersonPreview(this)
    val face = PlayerFace(this)
    private var manualSpeed = settings.manualSpeed
    private val faceSpeed = FaceSpeedMonitor(this, ::applySpeed)
    var frameGeneration = 0L
        private set
    var frameReady = false
        private set
    lateinit var manager: WindowManager
    lateinit var layout: WindowManager.LayoutParams
    var aspect = 16f / 9f
    lateinit var debugView: TextView
    var previousSample: PlaybackSample? = null
    lateinit var loadingListener: PlayerLoadingListener
    val loading get() = loadingListener.loading
    lateinit var loadingView: LinearLayout
    lateinit var loadingLabel: TextView
    var debugText = "No media loaded"
    private var updatingQueueWindow = false
    var rebufferMs = 0
    val networkBytes = AtomicLong()
    var decoderName: String? = null
    var lastResume = "No resume requested"
    val droppedFrames get() = player.videoDecoderCounters?.droppedBufferCount
    private var previousProgress: PlaybackSample? = null
    private var previousProgressPosition: Long? = null
    private val advanceAfterError = Runnable {
        if (shared.playbackErrors == PlaybackErrorAction.NEXT && queue.hasNext) next()
    }
    private val transcodeAfterError = Runnable {
        if (shared.playbackErrors != PlaybackErrorAction.TRANSCODE) return@Runnable
        val uri = queue.current.transcodeUri ?: return@Runnable
        val current = player.currentMediaItem!!
        if (current.localConfiguration!!.uri.toString() == uri) return@Runnable
        val items = queue.windowItems(includeNext = !settings.crossfade).toMutableList()
        val index = queue.index - queue.windowStart
        items[index] = current.buildUpon().setUri(uri).setMimeType("application/x-mpegURL").build()
        DiagnosticLog.write(this, "player=$id TRANSCODE mediaId=${current.mediaId}")
        player.setMediaItems(items, index, player.currentPosition)
        resume()
    }

    private fun cancelErrorAction() {
        main.removeCallbacks(advanceAfterError)
        main.removeCallbacks(transcodeAfterError)
    }

    internal fun scheduleErrorAction() {
        cancelFade()
        cancelErrorAction()
        if (sourceRequest.loading || queue.count == 0 || !playWhenLoaded) return
        val action = shared.playbackErrors
        DiagnosticLog.write(this, "player=$id PLAYBACK_ERROR action=$action hasNext=${queue.hasNext} transcodeAvailable=${queue.current.transcodeUri != null}")
        when (action) {
            PlaybackErrorAction.WAIT -> Unit
            PlaybackErrorAction.NEXT -> if (queue.hasNext) main.postDelayed(advanceAfterError, 3000)
            PlaybackErrorAction.TRANSCODE -> if (queue.current.transcodeUri != null) main.post(transcodeAfterError)
        }
    }

    private val progressTick = object : Runnable {
        override fun run() {
            recordPlaybackProgress()
            if (player.playWhenReady && player.playbackState != Player.STATE_ENDED &&
                player.playbackState != Player.STATE_IDLE) main.postDelayed(this, 5000)
        }
    }
    val debugTick = object : Runnable {
        override fun run() {
            updateDebugInfo()
            main.postDelayed(this, 1000)
        }
    }
    private class Incoming(val index: Int, val player: ExoPlayer, val view: TextureView) : Player.Listener, AnalyticsListener {
        var decoder: String? = null
        var rendered = false

        override fun onRenderedFirstFrame() { rendered = true }
        override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, name: String,
            initializedTimestampMs: Long, initializationDurationMs: Long) {
            decoder = name
        }
        override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, name: String) {
            decoder = null
        }


        var started = false
        var weight = 0f
    }

    private var incoming: Incoming? = null
    val fading get() = incoming?.started == true
    // Alternate names keep both decoders distinct in the shared load control.
    private var alternate = false
    private val fadeTick = Runnable { advanceFade() }

    fun setCrossfade(enabled: Boolean) {
        if (settings.crossfade == enabled) return
        cancelFade()
        settings.crossfade = enabled
        syncQueueWindow()
        updateDisplay()
        updateCrossfadeClock()
    }

    fun setLoopPlaylist(enabled: Boolean) {
        settings.loopPlaylist = enabled
        if (!queue.hasNext) {
            cancelFade()
            updateCrossfadeClock()
        }
    }

    private fun cancelFade() {
        main.removeCallbacks(fadeTick)
        val next = incoming ?: return
        incoming = null
        next.player.removeListener(next)
        next.player.removeAnalyticsListener(next)
        audio.remove(next.player)!!.clear()
        next.player.release()
        picture.removeView(next.view)
        videoSurface.alpha = 1f
        if (next.started) {
            restoreFraming()
            personPreview.update()
        }
        applyVolume()
    }

    private fun updateCrossfadeClock() {
        main.removeCallbacks(fadeTick)
        if (!settings.crossfade || settings.repeatOne || queue.count < 2 ||
            (!queue.hasNext && !settings.loopPlaylist)) return
        if (player.playbackState == Player.STATE_ENDED) return
        incoming?.let { if (it.started) it.player.playWhenReady = player.isPlaying }
        if (player.isPlaying) main.post(fadeTick)
    }

    private fun prepareIncoming(): Incoming {
        val index = if (queue.hasNext) queue.index + 1 else 0
        val next = buildPlayer(if (alternate) id else "$id-incoming")
        next.volume = 0f
        next.playbackParameters = player.playbackParameters
        val view = textureView(next)
        view.alpha = 0f
        picture.addView(view, 1, FrameLayout.LayoutParams(videoSurface.layoutParams as FrameLayout.LayoutParams))
        val prepared = Incoming(index, next, view)
        next.addListener(prepared)
        next.addAnalyticsListener(prepared)
        next.setMediaItem(queue.mediaItemAt(index))
        next.prepare()
        return prepared
    }

    private fun advanceFade() {
        if (!player.isPlaying || player.duration <= 0) return
        val speed = player.playbackParameters.speed
        val remaining = (player.duration - player.currentPosition) / speed
        if (remaining > 4000) {
            main.postDelayed(fadeTick, (remaining - 4000).toLong())
            return
        }
        val next = incoming ?: prepareIncoming().also { incoming = it }
        // Reserve half of short clips for their other transition.
        val incomingMs = next.player.duration
        val shortest = if (incomingMs > 0) minOf(player.duration, incomingMs) else player.duration
        val duration = minOf(1000f, shortest / (2 * speed))
        if (remaining > duration) {
            main.postDelayed(fadeTick, (remaining - duration).toLong())
            return
        }
        if (!next.started && next.player.playbackState == Player.STATE_READY) {
            next.started = true
            picture.removeCallbacks(animateFrame)
            personPreview.stop(restore = false)
            next.player.play()
        }
        if (next.started && next.rendered) {
            // Fit the new aspect inside the stationary outgoing window until promotion.
            val size = next.player.videoSize
            if (size.width > 0 && size.height > 0) {
                val ratio = size.width * size.pixelWidthHeightRatio / size.height / aspect
                next.view.pivotX = next.view.width * position.column / 4f
                next.view.pivotY = when (position.gravity and Gravity.VERTICAL_GRAVITY_MASK) {
                    Gravity.TOP -> 0f
                    Gravity.BOTTOM -> next.view.height.toFloat()
                    else -> next.view.height / 2f
                }
                next.view.scaleX = minOf(1f, ratio)
                next.view.scaleY = minOf(1f, 1f / ratio)
            }
            next.weight = (1f - remaining / duration).coerceIn(0f, 1f)
            next.view.alpha = next.weight
            // With different shapes the incoming layer cannot cover the old edges.
            if (next.view.scaleX < .999f || next.view.scaleY < .999f) videoSurface.alpha = 1f - next.weight
            applyVolume()
        }
        main.postDelayed(fadeTick, 16)
    }

    private fun applyVolume() {
        val level = audio.getValue(player).volume(volume)
        val next = incoming
        if (next == null) player.volume = level
        else {
            player.volume = level * (1f - next.weight)
            next.player.volume = audio.getValue(next.player).volume(volume) * next.weight
        }
    }

    private fun promote(next: Incoming) {
        main.removeCallbacks(fadeTick)
        personPreview.stop(restore = false)
        incoming = null
        val outgoing = player
        val previous = videoSurface
        player = next.player
        alternate = !alternate
        videoSurface = next.view
        videoSurface.scaleX = 1f
        videoSurface.scaleY = 1f
        restoreFraming()
        videoSurface.alpha = 1f
        queue.select(next.index)
        rememberTitle()
        frameGeneration++
        frameReady = next.rendered
        player.removeListener(next)
        player.removeAnalyticsListener(next)
        audio.remove(outgoing)!!.clear()
        outgoing.release()
        face.skip.stop()
        faceSpeed.stop()
        applySpeed()
        faceSpeed.playing()
        face.skip.restart()
        decoderName = next.decoder
        picture.removeView(previous)
        attachPlayer()
        applyVolume()
        player.playWhenReady = playWhenLoaded
        window.keepScreenOn = player.isPlaying
        loadingListener.update()
        val size = player.videoSize
        if (size.width > 0 && size.height > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
        personPreview.update()
        updateWindow()
        previousProgress = null
        previousProgressPosition = null
        resetDebugInfo()
        readRating()
        syncQueueWindow()
        scheduleProgress()
        updateCrossfadeClock()
        DiagnosticLog.write(this, "player=$id CROSSFADE index=${queue.index} positionMs=${player.currentPosition}")
    }

    private fun buildPlayer(name: String): ExoPlayer {
        // Keep decoder prewarming disabled; only compressed samples are preloaded.
        val detection = AudioDetection(playbackResources.audioClassifier, { rules }) { detail ->
            applyVolume()
            if (detail != null) DiagnosticLog.write(this, "player=$name AUDIO $detail")
        }
        val renderers = PlaybackRenderers(this@PlayerRuntime, detection)
            .setMediaCodecSelector { mime, secure, tunneling ->
                MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                    .filter { !mime.startsWith("video/") || it.hardwareAccelerated }
            }
        val mediaSources = playbackResources.mediaSourceFactory(object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
            override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                if (isNetwork) networkBytes.addAndGet(bytesTransferred.toLong())
            }
        })
        val player = ExoPlayer.Builder(this@PlayerRuntime, renderers)
            .setMediaSourceFactory(mediaSources)
            .setLoadControl(playbackResources.loadControl)
            .setPlaybackLooper(playbackResources.playbackLooper)
            .setName(name)
            .build()
        audio[player] = detection
        player.addListener(detection)
        player.preloadConfiguration = ExoPlayer.PreloadConfiguration(3_000_000L)
        player.setAudioAttributes(AudioAttributes.DEFAULT, false)
        player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(1280, 720)
            .setMaxVideoFrameRate(30)
            .build()
        player.volume = volume / 100f
        return player
    }

    private lateinit var motion: FramingMotion
    private lateinit var framing: Framing
    private val animateFrame = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            framing = motion.at(now)
            applyFraming()
            if (motion.moving(now)) picture.postOnAnimation(this)
        }
    }

    private fun applyFraming() {
        updateTransform(videoSurface)
        personPreview.overlay.invalidate()
    }

    fun restoreFraming() {
        picture.removeCallbacks(animateFrame)
        if (framing != motion.viewport.manual) {
            framing = motion.viewport.manual
            applyFraming()
        }
        motion = FramingMotion(motion.viewport)
    }

    fun follow(box: RectF?) {
        val target = if (box == null) motion.viewport.manual else motion.viewport.center(box)
        val now = SystemClock.uptimeMillis()
        if (!motion.steer(target, now, (settings.centeringSeconds * 1000).toLong(), settings.centeringEasing)) return
        picture.removeCallbacks(animateFrame)
        if (motion.moving(now)) picture.postOnAnimation(animateFrame) else animateFrame.run()
    }

    private val videoMatrix = Matrix()

    init {
        DiagnosticLog.write(this, "player=$id CREATE position=$position")
        if (type.supportsLocalSorting) queue.sort(settings.sorting)
        rebufferMs = settings.networkCacheMs
        updateReadAhead()
        player = buildPlayer(id)
        player.setPlaybackSpeed(manualSpeed)
        videoSurface = createVideoView()
        debugView = TextView(this@PlayerRuntime).apply {
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundColor(0xCC101820.toInt())
            textSize = 11f
            setPadding(8, 4, 8, 4)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        loadingLabel = TextView(this@PlayerRuntime).apply {
            setTextColor(android.graphics.Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
        }
        loadingView = LinearLayout(this@PlayerRuntime).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(16, 12, 16, 12)
            setBackgroundColor(0xDD101820.toInt())
            addView(ProgressBar(this@PlayerRuntime), LinearLayout.LayoutParams(
                (28 * resources.displayMetrics.density).toInt(),
                (28 * resources.displayMetrics.density).toInt()))
            addView(loadingLabel)
            visibility = View.GONE
        }
        picture = PlayerWindow(this@PlayerRuntime).apply {
            setShape(settings.softnessEdges.effective, settings.cornerRadius, settings.falloffEdges.effective)
            addView(videoSurface, FrameLayout.LayoutParams(-1, -1, Gravity.TOP or Gravity.LEFT))
            addView(personPreview.overlay, FrameLayout.LayoutParams(-1, -1))
        }
        window = object : FrameLayout(this@PlayerRuntime) {
            override fun gatherTransparentRegion(region: android.graphics.Region?): Boolean {
                // SurfaceView enables region tracking for the lifetime of the window.
                // Its axis-aligned hole would clip a rotated TextureView after switching.
                if (videoSurface is TextureView || picture.foreground != null) {
                    region?.setEmpty()
                    return false
                }
                return super.gatherTransparentRegion(region)
            }
        }.apply {
            addView(picture, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            addView(stars, FrameLayout.LayoutParams(-2, -2))
            addView(speedLabel, FrameLayout.LayoutParams(-2, -2))
            layoutOverlay(stars, settings.ratingOverlayPosition, settings.ratingOverlayOpacity)
            layoutOverlay(speedLabel, settings.speedOverlayPosition, settings.speedOverlayOpacity)
            addView(debugView, FrameLayout.LayoutParams(-1, -2))
            addView(loadingView, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            visibility = View.GONE
        }
        manager = getSystemService(WindowManager::class.java)
        layout = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT)
        layout.alpha = settings.opacity / 100f
        setLayout()
        manager.addView(window, layout)
        attachPlayer()
        setDebugEnabled(PlayerState.debugEnabled)
    }

    private fun attachPlayer() {
        loadingListener = PlayerLoadingListener(player, loadingView, loadingLabel)
        player.addListener(loadingListener)
        player.addListener(PlayerVisibilityListener(window))
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_MEDIA_METADATA_CHANGED)) rememberTitle()
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (settings.crossfade && player.isPlaying) updateCrossfadeClock()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                personPreview.update()
                faceSpeed.playing()
                face.skip.restart()
                updateCrossfadeClock()
            }
            override fun onRenderedFirstFrame() {
                frameReady = true
                revealAfterLayout()
                personPreview.update()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                DiagnosticLog.write(this@PlayerRuntime, "player=$id STATE $playbackState playing=${player.isPlaying} item=${queue.index}")
                scheduleProgress()
                if (playbackState == Player.STATE_ENDED && queue.count > 0 && !sourceRequest.loading) {
                    val next = incoming
                    if (next == null) finishPlaylist()
                    else main.post { if (incoming === next) promote(next) }
                }
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) faceSpeed.stop()
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                    player.pauseAtEndOfMediaItems && playWhenLoaded) {
                    next()
                }
                DiagnosticLog.write(this@PlayerRuntime, "player=$id PLAY_WHEN_READY value=$playWhenReady reason=$reason")
                scheduleProgress()
            }
            override fun onIsLoadingChanged(isLoading: Boolean) {
                DiagnosticLog.write(this@PlayerRuntime, "player=$id LOADING value=$isLoading bufferedMs=${player.totalBufferedDuration} sharedSampleBytes=${playbackResources.loadControl.allocatedBytes}")
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                frameGeneration++
                if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex ||
                    reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    resetItemFraming()
                }
                personPreview.update()
                faceSpeed.reset()
                face.skip.restart()
                DiagnosticLog.write(this@PlayerRuntime, "player=$id DISCONTINUITY reason=$reason from=${oldPosition.mediaItem?.mediaId}@${oldPosition.positionMs} to=${newPosition.mediaItem?.mediaId}@${newPosition.positionMs}")
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                DiagnosticLog.write(this@PlayerRuntime, "player=$id ERROR code=${error.errorCodeName} state=${playbackState()} item=${queue.index}\n${error.stackTraceToString()}")
                scheduleErrorAction()
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                cancelErrorAction()
                DiagnosticLog.write(this@PlayerRuntime, "player=$id TRANSITION reason=$reason mediaId=${mediaItem?.mediaId} queueIndex=${queue.index} updatingWindow=$updatingQueueWindow")
                previousProgress = null
                previousProgressPosition = null
                if (mediaItem != null && !updatingQueueWindow) {
                    queue.selectId(mediaItem.mediaId)
                    if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) readRating()
                    syncQueueWindow()
                }
                resetDebugInfo()
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val nextAspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                    if (settings.autoCenter && aspect != nextAspect) {
                        coverFrame()
                        if (frameReady) revealAfterLayout()
                    }
                    aspect = nextAspect
                    personPreview.update()
                    updateWindow()
                }
            }
        })
        val owner = player
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, name: String,
                initializedTimestampMs: Long, initializationDurationMs: Long) {
                if (owner !== player) return
                decoderName = name
                previousProgress = null
                DiagnosticLog.write(this@PlayerRuntime, "player=$id DECODER $name initMs=$initializationDurationMs")
                previousSample = null
            }
            override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, name: String) {
                if (owner !== player) return
                decoderName = null
                previousProgress = null
                DiagnosticLog.write(this@PlayerRuntime, "player=$id DECODER RELEASE $name")
                previousSample = null
            }
        })
        player.repeatMode = if (settings.repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }
    private data class RatingSource(val server: String, val key: String, val url: String, val playlistServer: String)
    private lateinit var ratingSource: RatingSource
    private var sceneRating: Deferred<JSONObject>? = null

    private fun clearRating() {
        sceneRating?.cancel()
        sceneRating = null
        stars.text = ""
        stars.visibility = View.GONE
    }

    private fun displayRating(scene: JSONObject) {
        val count = if (scene.isNull("rating100")) 0 else scene.getInt("rating100") / 20
        stars.text = "★".repeat(count)
        updateRatingVisibility()
    }

    private fun layoutOverlay(label: TextView, position: Int, opacity: Int) {
        val slot = position - 1
        val horizontal = intArrayOf(Gravity.START, Gravity.CENTER_HORIZONTAL, Gravity.END)[slot % 3]
        val vertical = intArrayOf(Gravity.TOP, Gravity.CENTER_VERTICAL, Gravity.BOTTOM)[slot / 3]
        val params = label.layoutParams as FrameLayout.LayoutParams
        if (params.gravity != (vertical or horizontal)) {
            params.gravity = vertical or horizontal
            label.layoutParams = params
        }
        // The slider scales the original label treatment within the window's opacity.
        label.alpha = 0.68f * opacity / 100f
    }

    fun configureOverlays(ratingPosition: Int?, ratingOpacity: Int?, speedPosition: Int?, speedOpacity: Int?, showSpeed: Boolean?) {
        if (ratingPosition != null) settings.ratingOverlayPosition = ratingPosition
        if (ratingOpacity != null) settings.ratingOverlayOpacity = ratingOpacity
        if (speedPosition != null) settings.speedOverlayPosition = speedPosition
        if (speedOpacity != null) settings.speedOverlayOpacity = speedOpacity
        if (ratingPosition != null || ratingOpacity != null)
            layoutOverlay(stars, settings.ratingOverlayPosition, settings.ratingOverlayOpacity)
        if (speedPosition != null || speedOpacity != null)
            layoutOverlay(speedLabel, settings.speedOverlayPosition, settings.speedOverlayOpacity)
        if (showSpeed != null) {
            settings.showSpeedOverlay = showSpeed
            updateSpeedLabel(player.playbackParameters.speed)
        }
    }

    private fun updateSpeedLabel(speed: Float) {
        speedLabel.isVisible = speed != manualSpeed && settings.showSpeedOverlay
        if (speedLabel.isVisible) speedLabel.text = java.text.DecimalFormat("0.##×").format(speed)
    }

    private fun updateRatingVisibility() {
        stars.visibility = if (settings.showRatingOverlay && stars.text.isNotEmpty()) View.VISIBLE else View.GONE
    }

    fun setRatingOverlay(enabled: Boolean) {
        settings.showRatingOverlay = enabled
        updateRatingVisibility()
    }

    private var playlistTags = org.json.JSONArray()

    fun filterTag(id: String, exclude: Boolean) {
        if (queue.filterTag(id, exclude)) loadQueue() else syncQueueWindow()
    }

    fun setSkipStars(stars: Int) {
        settings.skipStars = stars
        if (queue.filterRatings(stars, settings.loopPlaylist)) loadQueue() else syncQueueWindow()
    }

    private fun updateRating(scene: JSONObject) {
        displayRating(scene)
        val rating = if (scene.isNull("rating100")) null else scene.getInt("rating100")
        if (queue.recordRating(rating, settings.loopPlaylist)) {
            sceneRating = null
            loadQueue()
        }
    }

    private fun readRating() {
        clearRating()
        val sceneId = queue.current.sceneId ?: return
        val source = ratingSource
        sceneRating = CoroutineScope(Dispatchers.Main).async {
            val scene = runInterruptible(Dispatchers.IO) {
                StashApiVideoProvider.rating(source.server, source.key, sceneId, null)
            }
            updateRating(scene)
            scene
        }
    }

    suspend fun rateScene(revision: Long, sceneId: String, value: Int?): JSONObject {
        val entry = queue.current.takeIf { sourceRequest.revision == revision && it.sceneId == sceneId }!!
        val current = sceneRating!!
        if (value == null) return current.await()
        val source = ratingSource
        val scene = runInterruptible(Dispatchers.IO) {
            StashApiVideoProvider.rating(source.server, source.key, entry.sceneId!!, value)
        }
        if (sceneRating === current) {
            current.cancel()
            sceneRating = CompletableDeferred(scene)
            updateRating(scene)
        }
        PlaylistCache(this, type, source.key).expire(source.url, source.playlistServer)
        return scene
    }

    fun snapshot(): JSONObject =
        JSONObject().put("id", id).put("type", type.name).put("name", settings.name).put("url", settings.lastPlayedUrl).put("size", size)
            .put("linkedFields", org.json.JSONArray(settings.linkedFields))
            .put("panX", settings.panX).put("panY", settings.panY)
            .put("autoCenter", settings.autoCenter).put("centeringSeconds", settings.centeringSeconds)
            .put("centeringEasing", settings.centeringEasing.name)
            .put("showPersonBounds", settings.showPersonBounds)
            .put("zoom", zoom).put("volume", volume)
            .put("effectiveVolume", player.volume * 100)
            .put("detectMusic", rules.detectMusic)
            .put("musicConfidence", rules.musicConfidence)
            .put("musicVolume", rules.musicVolume)
            .put("detectTalking", rules.detectTalking)
            .put("talkingConfidence", rules.talkingConfidence)
            .put("talkingVolume", rules.talkingVolume)
            .put("playlistLimit", settings.playlistLimit).put("skipStars", settings.skipStars)
            .put("showRatingOverlay", settings.showRatingOverlay)
            .put("showSpeedOverlay", settings.showSpeedOverlay)
            .put("ratingOverlayOpacity", settings.ratingOverlayOpacity)
            .put("speedOverlayOpacity", settings.speedOverlayOpacity)
            .put("ratingOverlayPosition", settings.ratingOverlayPosition)
            .put("speedOverlayPosition", settings.speedOverlayPosition)
            .put("playlistTags", playlistTags).put("tagId", queue.tagId).put("excludeTag", queue.excludeTag)
            .put("allSkipped", queue.allSkipped)
            .put("queueLength", queue.count)
            .put("playbackTitle", playbackTitle)
            .put("sceneId", if (queue.count > 0) queue.current.sceneId else null)
            .put("favourite", queue.count > 0 && shared.favourites.any { it.uri == queue.current.uri })
            .put("preparedItems", player.mediaItemCount)
            .put("sampleBytes", playbackResources.loadControl.allocatedBytes)
            .put("speed", manualSpeed)
            .put("effectiveSpeed", player.playbackParameters.speed)
            .put("faceSpeedEnabled", settings.faceSpeedEnabled)
            .put("absentSpeed", settings.absentSpeed)
            .put("absentDelay", settings.absentDelayMs / 1000.0)
            .put("secondSpeedEnabled", settings.secondSpeedEnabled)
            .put("secondSpeed", settings.secondSpeed)
            .put("secondDelay", settings.secondDelayMs / 1000.0)
            .put("frameGeneration", frameGeneration)
            .put("queueIndex", queue.index)
            .put("sorting", queue.sorting.name)
            .put("sourceRequestId", sourceRequest.requestId).put("sourceRevision", sourceRequest.revision).put("sourceLoading", sourceRequest.loading)
            .put("hasPrevious", queue.hasPrevious).put("hasNext", queue.hasNext)
            .put("positionReleased", settings.positionReleased)
            .put("position", position.name).put("playing", player.isPlaying)
            .put("cornerRadius", settings.cornerRadius).put("fadeFalloff", settings.fadeFalloff)
            .put("flipHorizontal", settings.flipHorizontal).put("flipVertical", settings.flipVertical)
            .put("rotation", settings.rotation)
            .put("opacity", settings.opacity).put("edgeSoftness", settings.edgeSoftness)
            .also { settings.softnessEdges.snapshot(it); settings.falloffEdges.snapshot(it) }
            .put("offsetX", settings.offsetX).put("offsetY", settings.offsetY)
            .put("cropTop", settings.cropTop).put("cropRight", settings.cropRight)
            .put("cropBottom", settings.cropBottom).put("cropLeft", settings.cropLeft)
            .put("visible", window.visibility == View.VISIBLE)
            .put("face", face.snapshot())
            .put("loopPlaylist", settings.loopPlaylist).put("crossfade", settings.crossfade)
            .put("repeatOne", player.repeatMode == Player.REPEAT_MODE_ONE)
            .put("playbackState", playbackState())
            .put("loading", loading.visible).put("loadingText", loading.label)
            .put("bufferedMs", player.totalBufferedDuration)
            .put("decoder", decoderName ?: JSONObject.NULL)
            .put("seekable", player.isCurrentMediaItemSeekable && player.duration != C.TIME_UNSET)
            .put("error", sourceRequest.error ?: player.playerError?.toString() ?: JSONObject.NULL)
            .put("width", layout.width).put("height", layout.height)
            .put("debugText", debugText)
            .put("elapsed", player.currentPosition)
            .put("duration", player.duration)

    fun favourite() {
        val entry = queue.current
        if (shared.favourites.any { it.uri == entry.uri }) shared.removeFavourite(entry.uri)
        else shared.addFavourite(entry)
    }

    suspend fun loadSource(url: String, requestId: String, favouriteUri: String? = null, selectionName: String? = null) {
        loadPlaylist(url, requestId, favouriteUri)
        settings.lastPlayedUrl = url
        if (url != "favourites:") {
            if (type.usesStashServer) history.recordSelection(url, selectionName!!)
            else history.recordPlayedUrl(url)
        }
    }

    private suspend fun loadPlaylist(url: String, requestId: String, favouriteUri: String?) {
        cancelErrorAction()
        faceSpeed.reset()
        face.skip.stop()
        val trace = SourceTrace(this, id, requestId, type)
        trace.record("begin")
        playWhenLoaded = true
        showWhenLoaded = true
        val server = if (type.usesStashServer) shared.stashServer else shared.upnpServer
        val key = shared.stashApiKey
        sourceRequest.load(url, server, requestId, trace) { entries ->
            ratingSource = RatingSource(if (type == PlayerType.STASH_API) url else shared.stashServer, key, url, server)
            if (settings.positionReleased) configure(shared.availablePosition(position), null, null, null)
            val limit = settings.playlistLimit
            // Keep a specifically chosen favourite inside the limited list.
            val start = if (favouriteUri == null) 0 else (entries.indexOfFirst { it.uri == favouriteUri } - limit + 1).coerceAtLeast(0)
            val playlist = entries.subList(start, minOf(entries.size, start + limit))
            queue.load(playlist, settings.skipStars)
            playlistTags = org.json.JSONArray()
            if (type.usesStashServer || type == PlayerType.STASH_API) {
                playlist.asSequence().flatMap { it.tags.entries }.distinctBy { it.key }
                    .sortedBy { it.value.lowercase() }.forEach { (id, name) ->
                        playlistTags.put(JSONObject().put("id", id).put("name", name))
                    }
            }
            if (favouriteUri != null) queue.select(queue.entries.indexOfFirst { it.uri == favouriteUri })
            loadQueue()
            trace.record("loaded count=${queue.count}")
        }
    }

    fun sort(sorting: PlaylistSort) {
        if (!type.supportsLocalSorting) return
        queue.sort(sorting)
        syncQueueWindow()
        settings.sorting = sorting
    }

    suspend fun play() {
        if (sourceRequest.loading) {
            playWhenLoaded = true
            return
        }
        if (queue.count > 0) {
            resume()
            return
        }
        val url = settings.lastPlayedUrl
        if (url.isNotEmpty()) loadPlaylist(url, java.util.UUID.randomUUID().toString(), null)
    }

    fun setGlobalHidden(hidden: Boolean) {
        globallyHidden = hidden
        val alpha = if (hidden) 0f else settings.opacity / 100f
        if (layout.alpha == alpha) return
        layout.alpha = alpha
        manager.updateViewLayout(window, layout)
    }

    fun resume() {
        cancelErrorAction()
        DiagnosticLog.write(this, "player=$id RESUME")
        playWhenLoaded = true
        showWhenLoaded = true
        if (queue.count == 0) return
        lastResume = playbackSnapshot()
        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        window.visibility = View.VISIBLE
        player.playWhenReady = true
    }

    fun pauseIfActive() {
        if (playWhenLoaded && (sourceRequest.loading || queue.count > 0)) pause()
    }

    fun pause() {
        cancelErrorAction()
        DiagnosticLog.write(this, "player=$id PAUSE")
        playWhenLoaded = false
        player.pause()
        // Keep both playback positions while a blend is paused.
        if (incoming == null) player.stop()
    }

    fun skipUnmatched(elapsed: Long) {
        DiagnosticLog.write(this, "player=$id AUTO_SKIP reason=unmatched_faces elapsedMs=$elapsed item=${queue.index}")
        when {
            queue.hasNext -> next()
            settings.loopPlaylist && queue.count > 1 -> jump(-queue.index)
            else -> pause()
        }
    }

    // Gapless decoding can submit the next picture before the discontinuity
    // callback reaches the UI. Resume at the boundary after resetting the view.
    private fun updateItemBoundary() {
        player.pauseAtEndOfMediaItems = settings.autoCenter && !settings.crossfade &&
            !settings.repeatOne && queue.hasNext
    }

    private fun resetItemFraming() {
        personPreview.stop(restore = false)
        restoreFraming()
    }

    private fun coverFrame() {
        picture.foreground = android.graphics.Color.BLACK.toDrawable()
        // Recompute the SurfaceView hole when the shutter covers the decoder.
        window.requestTransparentRegion(picture)
    }

    private fun revealAfterLayout() {
        val cover = picture.foreground ?: return
        // First-frame callbacks can precede the surface resize. Wait for the
        // resized window to draw before revealing the new buffer.
        picture.invalidate()
        picture.doOnPreDraw {
            picture.postOnAnimation {
                if (picture.foreground === cover) {
                    picture.foreground = null
                    window.requestTransparentRegion(picture)
                }
            }
        }
    }

    private fun prepareItemSeek() {
        cancelFade()
        // SurfaceView can retain its old buffer through an aspect change.
        // Cover both surface types beneath the loading indicator until rendering.
        if (settings.autoCenter) coverFrame()
        frameReady = false
        resetItemFraming()
    }

    fun next() {
        if (!queue.hasNext) return
        prepareItemSeek()
        if (settings.crossfade) jump(1)
        else {
            player.seekToNextMediaItem()
            resume()
        }
    }
    fun previous() {
        if (queue.hasPrevious) {
            prepareItemSeek()
            player.seekToPreviousMediaItem()
            resume()
        }
    }
    fun setSpeed(speed: Float) {
        settings.manualSpeed = speed
        manualSpeed = speed
        applySpeed()
    }

    fun configureFaceSpeed(enabled: Boolean, speed: Float, delayMs: Long) {
        settings.faceSpeedEnabled = enabled
        settings.absentSpeed = speed
        updateReadAhead()
        if (settings.absentDelayMs != delayMs) faceSpeed.reset()
        settings.absentDelayMs = delayMs
        faceSpeed.playing()
        applySpeed()
    }

    fun configureSecondSpeed(enabled: Boolean, speed: Float, delayMs: Long) {
        if (enabled != settings.secondSpeedEnabled || delayMs != settings.secondDelayMs) faceSpeed.resetSecond()
        settings.secondSpeedEnabled = enabled
        settings.secondSpeed = speed
        updateReadAhead()
        settings.secondDelayMs = delayMs
        applySpeed()
    }

    private fun updateReadAhead() {
        val speed = when {
            !settings.faceSpeedEnabled -> 1f
            settings.secondSpeedEnabled -> maxOf(settings.absentSpeed, settings.secondSpeed)
            else -> settings.absentSpeed
        }
        playbackResources.loadControl.register(id, rebufferMs, speed)
        playbackResources.loadControl.register("$id-incoming", rebufferMs, speed)
    }

    private fun applySpeed() {
        val speed = when (faceSpeed.stage) {
            FaceSpeed.Stage.MANUAL -> manualSpeed
            FaceSpeed.Stage.FIRST -> settings.absentSpeed
            FaceSpeed.Stage.SECOND -> settings.secondSpeed
        }
        updateSpeedLabel(speed)
        player.setPlaybackSpeed(speed)
        incoming?.player?.setPlaybackSpeed(speed)
        updateCrossfadeClock()
    }

    fun jump(offset: Int) {
        val target = queue.index + offset
        if (target in 0 until queue.count) {
            queue.select(target)
            playWhenLoaded = true
            showWhenLoaded = true
            loadQueue()
        }
    }

    fun skip(offset: Long) = seek(player.currentPosition + offset)

    fun seek(positionMs: Long) {
        if (player.isCurrentMediaItemSeekable && player.duration != C.TIME_UNSET) {
            cancelFade()
            player.seekTo(positionMs.coerceIn(0L, player.duration))
            updateCrossfadeClock()
        }
    }
    fun toggleVisibility() {
        if (queue.count == 0) return
        if (window.visibility == View.VISIBLE) {
            showWhenLoaded = false
            pause()
            window.visibility = View.GONE
        } else resume()
    }

    internal fun finishPlaylist() {
        if (settings.crossfade && queue.hasNext) {
            queue.next()
            loadQueue()
        } else if (settings.loopPlaylist) {
            queue.select(0)
            loadQueue()
        } else {
            stop()
        }
    }

    fun toggleRepeat() {
        cancelFade()
        player.toggleRepeatOne()
        settings.repeatOne = player.repeatMode == Player.REPEAT_MODE_ONE
        updateItemBoundary()
        updateCrossfadeClock()
    }
    fun stop() {
        cancelFade()
        personPreview.stop()
        frameReady = false
        frameGeneration++
        cancelErrorAction()
        DiagnosticLog.write(this, "player=$id STOP")
        sourceRequest.cancel()
        playWhenLoaded = false
        showWhenLoaded = false
        player.stop()
        player.clearMediaItems()
        clearRating()
        queue.clear()
        playlistTags = org.json.JSONArray()
        settings.positionReleased = true
        resetDebugInfo()
        loadingListener.update()
        window.visibility = View.GONE
    }

    // A translucent SurfaceView also blends its black backing layer over the video below.
    private val displayKeys = setOf("flipHorizontal", "flipVertical", "rotation", "opacity",
        "edgeSoftness", "cornerRadius", "fadeFalloff")
    private val geometryKeys = setOf("size", "zoom", "offsetX", "offsetY", "cropTop", "cropBottom", "cropLeft", "cropRight")

    private val needsTexture get() = settings.crossfade || settings.flipHorizontal || settings.flipVertical || settings.rotation % 360 != 0 ||
        settings.opacity < 100 || settings.softnessEdges.effective.active || settings.cornerRadius > 0

    private fun createVideoView(): View =
        if (!needsTexture) SurfaceView(this).also { surface ->
            surface.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateTransform(surface) }
            player.setVideoSurfaceView(surface)
        }
        else textureView(player)

    private fun textureView(owner: ExoPlayer) =
        TextureView(this).also { texture ->
            texture.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateTransform(texture) }
            owner.setVideoTextureView(texture)
        }

    private fun updateTransform(view: View) {
        // The incoming decoder has no detections until promotion.
        val framing = if (view === videoSurface) this.framing else motion.viewport.manual
        if (view is TextureView) {
            // Zoom the source first, then transform around the visible window after asymmetric cropping.
            val params = view.layoutParams as FrameLayout.LayoutParams
            val x = picture.layoutParams.width / 2f - params.leftMargin
            val y = picture.layoutParams.height / 2f - params.topMargin
            view.setTransform(videoMatrix.apply {
                setScale(framing.zoom, framing.zoom, view.width / 2f, view.height / 2f)
                postTranslate(framing.x * view.width, framing.y * view.height)
                postScale(if (motion.viewport.flipX) -1f else 1f, if (motion.viewport.flipY) -1f else 1f, x, y)
            })
        } else {
            view.scaleX = framing.zoom
            view.scaleY = framing.zoom
            view.translationX = framing.x * view.width
            view.translationY = framing.y * view.height
        }
    }

    private fun updateDisplay() {
        if ((videoSurface is TextureView) != needsTexture) {
            val previous = videoSurface
            videoSurface = createVideoView()
            picture.addView(videoSurface, 0, previous.layoutParams)
            picture.removeView(previous)
        }
        updateTransform(videoSurface)
        personPreview.overlay.invalidate()
        incoming?.let { updateTransform(it.view) }
        picture.setShape(settings.softnessEdges.effective, settings.cornerRadius, settings.falloffEdges.effective)
        if (picture.rotation != (settings.rotation % 360).toFloat() || motion.viewport.flipX != settings.flipHorizontal ||
            motion.viewport.flipY != settings.flipVertical) {
            updateWindow()
            personPreview.update()
        }
        setGlobalHidden(globallyHidden)
    }

    fun applyLinks(changes: Map<String, Any>) {
        val links = settings.linkedFields
        val values = changes.filterKeys { it in links }
        if (values.isEmpty()) return
        settings.applyLinks(values)
        if ("showSpeedOverlay" in values) updateSpeedLabel(player.playbackParameters.speed)
        if ("showRatingOverlay" in values) updateRatingVisibility()
        if (values.keys.any { it in EdgeSettings.edgeKeys || it in displayKeys }) updateDisplay()
        if (values.keys.any { it in geometryKeys }) {
            size = settings.size
            zoom = settings.zoom
            updateWindow()
        }
    }

    fun configure(
        position: Position?, size: Int?, zoom: Float?, volume: Int?, offsetX: Int? = null, offsetY: Int? = null,
        cropTop: Int? = null, cropRight: Int? = null, cropBottom: Int? = null, cropLeft: Int? = null,
        flipHorizontal: Boolean? = null, flipVertical: Boolean? = null, rotation: Int? = null,
        opacity: Int? = null, edgeSoftness: Int? = null, cornerRadius: Int? = null, fadeFalloff: Int? = null,
        panX: Int? = null, panY: Int? = null, autoCenter: Boolean? = null, centeringSeconds: Float? = null,
        centeringEasing: CenteringEasing? = null, showPersonBounds: Boolean? = null,
        edgeFields: Map<String, String> = emptyMap(),
    ) {
        if (panX != null) settings.panX = panX
        if (panY != null) settings.panY = panY
        if (centeringSeconds != null) settings.centeringSeconds = centeringSeconds
        if (centeringEasing != null) settings.centeringEasing = centeringEasing
        if (autoCenter != null) {
            settings.autoCenter = autoCenter
            updateItemBoundary()
        }
        if (showPersonBounds != null) settings.showPersonBounds = showPersonBounds
        if (autoCenter != null || showPersonBounds != null || centeringSeconds != null || centeringEasing != null) personPreview.update()
        if (opacity != null) settings.opacity = opacity
        if (edgeSoftness != null) settings.edgeSoftness = edgeSoftness
        if (cornerRadius != null) settings.cornerRadius = cornerRadius
        if (fadeFalloff != null) settings.fadeFalloff = fadeFalloff
        val softnessChanged = settings.softnessEdges.update(edgeFields)
        val falloffChanged = settings.falloffEdges.update(edgeFields)
        if (flipHorizontal != null) settings.flipHorizontal = flipHorizontal
        if (flipVertical != null) settings.flipVertical = flipVertical
        if (rotation != null) settings.rotation = rotation
        if (opacity != null || edgeSoftness != null || cornerRadius != null || fadeFalloff != null ||
            softnessChanged || falloffChanged || flipHorizontal != null || flipVertical != null || rotation != null) updateDisplay()
        if (volume != null) {
            this.volume = volume
            settings.volume = volume
            applyVolume()
        }
        if (panX == null && panY == null && position == null && size == null && zoom == null && offsetX == null && offsetY == null &&
            cropTop == null && cropRight == null && cropBottom == null && cropLeft == null) return
        if (position != null) {
            this.position = position
            settings.positionReleased = false
        }
        if (size != null) this.size = size
        if (zoom != null) this.zoom = zoom
        settings.saveLayout(this.position, this.size, this.zoom, offsetX, offsetY, cropTop, cropRight, cropBottom, cropLeft)
        updateWindow()
    }

    fun loadQueue() {
        faceSpeed.reset()
        cancelFade()
        resetItemFraming()
        frameReady = false
        frameGeneration++
        cancelErrorAction()
        if (queue.count == 0) {
            clearRating()
            player.stop()
            player.clearMediaItems()
            window.visibility = View.GONE
            return
        }
        updatingQueueWindow = true
        updateItemBoundary()
        readRating()
        player.setMediaItems(queue.windowItems(includeNext = !settings.crossfade), queue.index - queue.windowStart, 0L)
        updatingQueueWindow = false
        if (playWhenLoaded) player.prepare()
        window.visibility = if (showWhenLoaded) View.VISIBLE else View.GONE
        player.playWhenReady = playWhenLoaded
        updateCrossfadeClock()
    }

    private fun syncQueueWindow() {
        if (queue.count == 0 || updatingQueueWindow) return
        cancelFade()
        DiagnosticLog.write(this, "player=$id QUEUE_WINDOW begin index=${queue.index} current=${player.currentMediaItem?.mediaId}")
        updatingQueueWindow = true
        updateItemBoundary()
        val items = queue.windowItems(includeNext = !settings.crossfade)
        // Retain matching MediaSources, including the next item's preloaded samples.
        val wanted = items.map { it.mediaId }.toSet()
        for (index in player.mediaItemCount - 1 downTo 0) {
            if (player.getMediaItemAt(index).mediaId !in wanted) player.removeMediaItem(index)
        }
        for ((index, item) in items.withIndex()) {
            val existing = (index until player.mediaItemCount).firstOrNull {
                player.getMediaItemAt(it).mediaId == item.mediaId
            }
            if (existing == null) player.addMediaItem(index, item)
            else if (existing != index) player.moveMediaItem(existing, index)
        }
        updatingQueueWindow = false
        updateCrossfadeClock()
        DiagnosticLog.write(this, "player=$id QUEUE_WINDOW done ids=${items.map { it.mediaId }} current=${player.currentMediaItem?.mediaId}")
    }

    private fun scheduleProgress() {
        main.removeCallbacks(progressTick)
        main.post(progressTick)
    }

    internal fun recordPlaybackProgress() {
        val counters = player.videoDecoderCounters
        counters?.ensureUpdated()
        val previous = previousProgress
        val position = player.currentPosition
        val now = SystemClock.elapsedRealtime()
        val bytes = networkBytes.get()
        DiagnosticLog.write(this, "player=$id PROGRESS state=${playbackState()} playing=${player.isPlaying}" +
            " playWhenReady=${player.playWhenReady} suppression=${player.playbackSuppressionReason}" +
            " mediaId=${player.currentMediaItem?.mediaId} queueIndex=${queue.index}/${queue.count} prepared=${player.mediaItemCount}" +
            " positionMs=$position positionDeltaMs=${previousProgressPosition?.let { position - it }}" +
            " speed=${player.playbackParameters.speed} playableMs=${(player.totalBufferedDuration / player.playbackParameters.speed).toLong()}" +
            " bufferedMs=${player.totalBufferedDuration} loading=${player.isLoading} sourceLoading=${sourceRequest.loading}" +
            " rendered=${counters?.renderedOutputBufferCount} renderedDelta=${counters?.let { current -> previous?.let { current.renderedOutputBufferCount - it.displayed } }}" +
            " queued=${counters?.queuedInputBufferCount} dropped=${counters?.droppedBufferCount}" +
            " skippedInput=${counters?.skippedInputBufferCount} skippedOutput=${counters?.skippedOutputBufferCount} droppedInput=${counters?.droppedInputBufferCount}" +
            " sampleIntervalMs=${previous?.let { now - it.timeMs }} networkBytes=$bytes networkDelta=${previous?.let { bytes - it.bytes }}" +
            " sharedSampleBytes=${playbackResources.loadControl.allocatedBytes} decoder=$decoderName")
        previousProgress = counters?.let { PlaybackSample(now, it.renderedOutputBufferCount, it.queuedInputBufferCount, bytes) }
        previousProgressPosition = position
    }

    private fun setLayout(): Boolean {
        val metrics = resources.displayMetrics
        val (width, height) = WindowGeometry.dimensions(metrics.widthPixels, metrics.heightPixels, size, aspect)
        val crop = WindowGeometry.crop(width, height, settings.cropTop, settings.cropRight, settings.cropBottom, settings.cropLeft)
        val viewport = VideoViewport(RectF(crop.left / width.toFloat(), crop.top / height.toFloat(),
            crop.right / width.toFloat(), crop.bottom / height.toFloat()), aspect, settings.rotation,
            settings.flipHorizontal, settings.flipVertical, zoom, settings.panX, settings.panY)
        if (!::motion.isInitialized || viewport != motion.viewport) {
            picture.removeCallbacks(animateFrame)
            motion = FramingMotion(viewport)
            framing = viewport.manual
            personPreview.retarget()
        }
        // Keep cropping and masking in video coordinates for both crossfade layers.
        val bounds = WindowGeometry.rotated(width, height, crop, settings.rotation)
        val windowWidth = bounds.crop.width()
        val windowHeight = bounds.crop.height()
        val pictureLayout = picture.layoutParams as FrameLayout.LayoutParams
        if (pictureLayout.width != crop.width() || pictureLayout.height != crop.height()) {
            pictureLayout.width = crop.width()
            pictureLayout.height = crop.height()
            picture.layoutParams = pictureLayout
        }
        picture.rotation = (settings.rotation % 360).toFloat()
        picture.translationX = (windowWidth - crop.width()) % 2 * 0.5f
        picture.translationY = (windowHeight - crop.height()) % 2 * 0.5f
        val gravity = position.gravity
        val x = WindowGeometry.percentPixels(settings.offsetX, metrics.widthPixels)
        val y = WindowGeometry.percentPixels(settings.offsetY, metrics.heightPixels)
        // Place the cropped window over the matching part of the original frame.
        val windowX = when (gravity and Gravity.HORIZONTAL_GRAVITY_MASK) {
            Gravity.LEFT -> x + bounds.crop.left + (metrics.widthPixels - bounds.width) * position.column / 4
            Gravity.RIGHT -> bounds.width - bounds.crop.right - x
            else -> x + bounds.crop.left + (metrics.widthPixels - bounds.width) / 2 - (metrics.widthPixels - windowWidth) / 2
        }
        val windowY = when (gravity and Gravity.VERTICAL_GRAVITY_MASK) {
            Gravity.TOP -> y + bounds.crop.top
            Gravity.BOTTOM -> bounds.height - bounds.crop.bottom - y
            else -> y + bounds.crop.top + (metrics.heightPixels - bounds.height) / 2 - (metrics.heightPixels - windowHeight) / 2
        }
        // Preserve the flags WindowManager adds when it attaches the overlay.
        val noLimits = WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        val flags = if (x != 0 || y != 0) layout.flags or noLimits else layout.flags and noLimits.inv()
        val windowChanged = layout.width != windowWidth || layout.height != windowHeight ||
            layout.gravity != gravity || layout.x != windowX || layout.y != windowY || layout.flags != flags
        if (windowChanged) {
            layout.width = windowWidth
            layout.height = windowHeight
            layout.gravity = gravity
            layout.x = windowX
            layout.y = windowY
            layout.flags = flags
        }

        // Match the overlay for normal playback. Crops use layout coordinates so the
        // SurfaceView and the transparent region that reveals its video stay aligned.
        val cropped = crop.left != 0 || crop.top != 0 || crop.width() != width || crop.height() != height
        val surfaceWidth = if (cropped) width else FrameLayout.LayoutParams.MATCH_PARENT
        val surfaceHeight = if (cropped) height else FrameLayout.LayoutParams.MATCH_PARENT
        val videoLayout = videoSurface.layoutParams as FrameLayout.LayoutParams
        if (videoLayout.width != surfaceWidth || videoLayout.height != surfaceHeight ||
            videoLayout.leftMargin != -crop.left || videoLayout.topMargin != -crop.top) {
            videoLayout.width = surfaceWidth
            videoLayout.height = surfaceHeight
            videoLayout.leftMargin = -crop.left
            videoLayout.topMargin = -crop.top
            videoSurface.layoutParams = videoLayout
        }
        updateTransform(videoSurface)
        personPreview.overlay.invalidate()
        incoming?.let {
            it.view.layoutParams = FrameLayout.LayoutParams(videoLayout)
            updateTransform(it.view)
        }
        return windowChanged
    }
    fun updateWindow() {
        if (setLayout()) manager.updateViewLayout(window, layout)
    }
    fun setDebugEnabled(enabled: Boolean) {
        previousSample = null
        main.removeCallbacks(debugTick)
        debugView.visibility = if (enabled) View.VISIBLE else View.GONE
        if (enabled) main.post(debugTick)
    }

    fun resetDebugInfo() {
        previousSample = null
        debugText = if (player.mediaItemCount == 0) "No media loaded" else "Waiting for playback statistics…"
        debugView.text = debugText
    }

    fun updateDebugInfo() {
        val counters = player.videoDecoderCounters
        counters?.ensureUpdated()
        val sample = counters?.let {
            PlaybackSample(SystemClock.elapsedRealtime(), it.renderedOutputBufferCount, it.queuedInputBufferCount, networkBytes.get())
        }
        val previous = previousSample
        val rates = if (sample != null && previous != null && sample.timeMs > previous.timeMs)
            sample.ratesSince(previous) else null
        previousSample = sample
        fun number(value: Double?) = if (value == null) "n/a" else String.format(Locale.US, "%.1f", value)
        val track = player.videoFormat
        val sourceFps = track?.frameRate?.takeIf { it > 0 }?.toDouble()
        debugText = listOf(
            playbackSnapshot(),
            "Hardware video decoder: ${decoderName ?: "n/a"}",
            "FPS shown ${number(rates?.displayedFps)} / queued ${number(rates?.decodedFps)} / source ${number(sourceFps)}",
            "Network input (including preload): ${number(rates?.megabitsPerSecond)} Mbps  Dropped ${counters?.droppedBufferCount ?: "n/a"}",
            if (track == null) "Video format n/a" else "${track.width}×${track.height}  ${track.sampleMimeType}",
            "Rebuffer threshold: $rebufferMs ms",
            "Before last Resume: $lastResume"
        ).joinToString("\n")
        debugView.text = debugText
    }

    fun playbackState(): String = when {
        player.playerError != null -> "Error"
        player.playbackState == Player.STATE_ENDED -> "Ended"
        player.playbackState == Player.STATE_IDLE && queue.count > 0 -> "Paused"
        player.playbackState == Player.STATE_IDLE -> "Stopped"
        !player.playWhenReady -> "Paused"
        player.playbackState == Player.STATE_BUFFERING -> "Buffering"
        player.isPlaying -> "Playing"
        else -> "Suppressed"
    }

    fun playbackSnapshot() = "${playbackState()}  ${player.currentPosition / 1000}s  " +
        "Buffered ${player.totalBufferedDuration} ms  playWhenReady=${player.playWhenReady}  " +
        "suppression=${player.playbackSuppressionReason}  rendered=${player.videoDecoderCounters?.renderedOutputBufferCount}"

    fun release() {
        cancelFade()
        personPreview.stop()
        face.skip.stop()
        faceSpeed.stop()
        DiagnosticLog.write(this, "player=$id RELEASE begin")
        sourceRequest.cancel()
        clearRating()
        player.stop()
        manager.removeView(window)
        audio.remove(player)!!.clear()
        player.release()
        main.removeCallbacksAndMessages(null)
        playbackResources.loadControl.unregister(id)
        playbackResources.loadControl.unregister("$id-incoming")
    }
}
