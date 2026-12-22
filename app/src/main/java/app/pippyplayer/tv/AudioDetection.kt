package app.pippyplayer.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors

internal data class AudioRules(
    val detectMusic: Boolean = false, val musicConfidence: Int = 30, val musicVolume: Int = 0,
    val detectTalking: Boolean = false, val talkingConfidence: Int = 50, val talkingVolume: Int = 50
) {
    val enabled get() = detectMusic || detectTalking

    fun volume(scores: AudioScores?, regular: Int): Int = when {
        scores == null -> regular
        scores.music >= musicConfidence / 100f -> if (detectMusic) musicVolume else regular
        detectTalking && scores.speech >= talkingConfidence / 100f -> talkingVolume
        else -> regular
    }
}

internal data class AudioScores(val music: Float, val speech: Float)

// One 975 ms mono window at 16 kHz. Keep fractional phase across decoder buffers.
internal class AudioSample {
    val waveform = FloatArray(15600)
    var submitted = false
    private var count = 0
    private var phase = 0
    private var sum = 0f
    private var values = 0

    fun append(buffer: ByteBuffer, rate: Int, channels: Int, floating: Boolean): Boolean {
        val stride = channels * if (floating) 4 else 2
        while (buffer.remaining() >= stride && count < waveform.size) {
            repeat(channels) {
                sum += if (floating) buffer.float else buffer.short / 32768f
            }
            values += channels
            phase += 16000
            if (phase >= rate) {
                val value = sum / values
                while (phase >= rate && count < waveform.size) {
                    waveform[count++] = value
                    phase -= rate
                }
                sum = 0f
                values = 0
            }
        }
        return count == waveform.size
    }
}

// Interpreter access is serialized across all players, including crossfade decoders.
internal class AudioClassifier(private val context: Context) {
    private val worker = lazy { Executors.newSingleThreadExecutor() }
    private val model = lazy {
        val buffer = context.assets.openFd("yamnet.tflite").use { fd ->
            FileInputStream(fd.fileDescriptor).use { input ->
                input.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
        }
        Interpreter(buffer, Interpreter.Options().setNumThreads(1))
    }

    fun classify(sample: AudioSample, result: (AudioScores, Long) -> Unit) {
        worker.value.execute {
            val start = SystemClock.elapsedRealtime()
            val scores = FloatArray(521)
            model.value.run(sample.waveform, arrayOf(scores))
            // yamnet_label_list.txt in the bundled model: Speech 0, Music 132.
            result(AudioScores(scores[132], scores[0]), SystemClock.elapsedRealtime() - start)
        }
    }

    fun release() {
        if (!worker.isInitialized()) return
        worker.value.execute { if (model.isInitialized()) model.value.close() }
        worker.value.shutdown()
    }
}

internal class AudioDetection(
    private val classifier: AudioClassifier,
    private val rules: () -> AudioRules,
    private val changed: (String?) -> Unit
) : Player.Listener {
    private val main = Handler(Looper.getMainLooper())
    private var started = 0L
    private var active = false
    private var scores: AudioScores? = null
    @Volatile private var sample: AudioSample? = null

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
        clear()
        active = mediaItem != null
        update()
        changed(null)
    }

    fun clear() {
        active = false
        sample = null
        scores = null
    }

    fun update() {
        if (!rules().enabled) {
            sample = null
            return
        }
        if (active && scores == null && sample == null) {
            started = SystemClock.elapsedRealtime()
            sample = AudioSample()
        }
    }

    fun volume(regular: Int) = rules().volume(scores, regular) / 100f

    @UnstableApi
    fun wrap(sink: AudioSink): AudioSink = object : ForwardingAudioSink(sink) {
        private lateinit var format: Format

        // Encoded passthrough bypasses PCM. Request decoding when detection is selected.
        override fun supportsFormat(format: Format): Boolean =
            (!rules().enabled || format.sampleMimeType == MimeTypes.AUDIO_RAW) && super.supportsFormat(format)

        override fun getFormatSupport(format: Format): Int =
            if (rules().enabled && format.sampleMimeType != MimeTypes.AUDIO_RAW) AudioSink.SINK_FORMAT_UNSUPPORTED
            else super.getFormatSupport(format)

        override fun configure(config: AudioSink.AudioSinkConfig) {
            super.configure(config)
            format = config.format
        }

        override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
            val window = sample
            if (window == null || window.submitted || format.sampleMimeType != MimeTypes.AUDIO_RAW)
                return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)

            // Media3 can retry a partial write. Read only bytes accepted by the sink.
            val pcm = buffer.duplicate().order(ByteOrder.nativeOrder())
            val handled = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            pcm.limit(buffer.position())
            if (window.append(pcm, format.sampleRate, format.channelCount, format.pcmEncoding == C.ENCODING_PCM_FLOAT)) {
                window.submitted = true
                classifier.classify(window) { result, inference ->
                    main.post {
                        if (sample !== window) return@post
                        scores = result
                        sample = null
                        val elapsed = SystemClock.elapsedRealtime() - started
                        changed("music=${result.music} speech=${result.speech} inferenceMs=$inference decisionMs=$elapsed")
                    }
                }
            }
            return handled
        }
    }
}
