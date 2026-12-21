package app.pippyplayer.tv

import android.content.Context
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import kotlin.math.roundToLong

@UnstableApi
internal class PlaybackRenderers(context: Context) : DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(
        context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean, eventHandler: Handler, eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>
    ) {
        out.add(FastVideoRenderer(MediaCodecVideoRenderer.Builder(context)
            .setCodecAdapterFactory(codecAdapterFactory)
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEventHandler(eventHandler)
            .setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)))
    }
}

@UnstableApi
private class FastVideoRenderer(builder: MediaCodecVideoRenderer.Builder) : MediaCodecVideoRenderer(builder) {
    private var anchorUs = 0L

    override fun shouldDiscardDecoderInputBuffer(buffer: DecoderInputBuffer): Boolean {
        if (buffer.isKeyFrame) anchorUs = buffer.timeUs
        if (super.shouldDiscardDecoderInputBuffer(buffer)) return true
        if (!canSkipSample(buffer, playbackSpeed)) return false
        // Protect the end of the stream even when the extractor has no last-sample flag.
        if (streamEndPositionUs == C.TIME_UNSET || streamEndPositionUs - (buffer.timeUs - outputStreamOffsetUs) <= 100_000L) return false
        if (!skipFastFrame(buffer.timeUs - anchorUs, codecInputFormat!!.frameRate, playbackSpeed)) return false
        buffer.clear()
        decoderCounters.skippedInputBufferCount++
        return true
    }
}

@UnstableApi
internal fun canSkipSample(buffer: DecoderInputBuffer, speed: Float) =
    speed >= 3f && buffer.notDependedOn() && !buffer.isKeyFrame && !buffer.isLastSample && !buffer.isEndOfStream &&
        !buffer.hasSupplementalData() && !buffer.isEncrypted && !buffer.isFirstSample

// Use presentation time because B frames arrive in decode order.
internal fun skipFastFrame(offsetUs: Long, rate: Float, speed: Float): Boolean {
    val demand = rate * speed
    if (demand <= 60f || offsetUs <= 0) return false
    // Halve or quarter the nominal rate. Always decode reference frames even off this cadence.
    val stride = if (demand > 120f) 4 else 2
    return (offsetUs * rate.toDouble() / 1_000_000).roundToLong() % stride != 0L
}
