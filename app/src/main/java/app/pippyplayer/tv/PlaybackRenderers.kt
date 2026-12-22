package app.pippyplayer.tv

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.view.Display
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.NalUnitUtil
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.nio.ByteBuffer
import kotlin.math.abs

@UnstableApi
internal class PlaybackRenderers(context: Context, private val detection: AudioDetection) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
        detection.wrap(super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)!!)

    override fun buildVideoRenderers(
        context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean, eventHandler: Handler, eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>
    ) {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        out.add(FastVideoRenderer(display.refreshRate, MediaCodecVideoRenderer.Builder(context)
            .setCodecAdapterFactory(codecAdapterFactory)
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEventHandler(eventHandler)
            .setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)))
    }
}

@UnstableApi
private class FastVideoRenderer(refreshHz: Float, builder: MediaCodecVideoRenderer.Builder) :
    MediaCodecVideoRenderer(builder) {
    private val references = ReferenceFrames(refreshHz)

    override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
        super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
        references.reset()
    }

    override fun shouldDiscardDecoderInputBuffer(buffer: DecoderInputBuffer): Boolean {
        if (super.shouldDiscardDecoderInputBuffer(buffer)) return true
        if (playbackSpeed < 3f || buffer.isEncrypted || buffer.isEndOfStream ||
            buffer.hasSupplementalData() || codecInputFormat?.sampleMimeType != MimeTypes.VIDEO_H264) return false
        if (buffer.isKeyFrame) references.reset()
        if (buffer.isKeyFrame || buffer.isFirstSample || buffer.isLastSample ||
            streamEndPositionUs == C.TIME_UNSET ||
            streamEndPositionUs - (buffer.timeUs - outputStreamOffsetUs) <= 100_000L) return false
        val disposable = buffer.notDependedOn() || disposableAvc(buffer.data!!)
        if (!references.skip(buffer.timeUs, playbackSpeed, disposable)) return false
        buffer.clear()
        decoderCounters.skippedInputBufferCount++
        return true
    }
}

// B pictures arrive after their references in decode order. Prefer the required
// picture when two presentation times are less than a display refresh apart.
internal class ReferenceFrames(refreshHz: Float) {
    private val refreshUs = 1_000_000f / refreshHz
    private var latest = C.TIME_UNSET
    private var previous = C.TIME_UNSET

    fun reset() {
        latest = C.TIME_UNSET
        previous = C.TIME_UNSET
    }

    fun skip(timeUs: Long, speed: Float, disposable: Boolean): Boolean {
        if (!disposable) {
            previous = latest
            latest = timeUs
            return false
        }
        val interval = refreshUs * speed
        return abs(timeUs - latest) < interval || abs(timeUs - previous) < interval
    }
}

// TS extractors mark sync samples only. Inspect the first AVC slice in place,
// accepting an optional access unit delimiter but retaining parameter sets and SEI.
@UnstableApi
internal fun disposableAvc(data: ByteBuffer): Boolean {
    val end = data.position()
    var i = 0
    while (i + 4 <= end) {
        if (data.getShort(i).toInt() != 0) return false
        i += 2
        if (data[i].toInt() == 0) i++
        if (i + 1 >= end || data[i++].toInt() != 1) return false
        val header = data[i++]
        when (header.toInt() and 0x1f) {
            9 -> i++ // The access unit delimiter payload is one byte.
            1 -> return !NalUnitUtil.isH264NalUnitDependedOn(header)
            else -> return false
        }
    }
    return false
}
