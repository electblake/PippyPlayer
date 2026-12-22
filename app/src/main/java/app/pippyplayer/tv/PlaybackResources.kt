package app.pippyplayer.tv

import android.content.Context
import android.os.HandlerThread
import android.os.Process
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/** Service-owned resources; runtimes release their players before these are closed. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class PlaybackResources(private val context: Context) {
    private val thread = HandlerThread("PippyPlayback", Process.THREAD_PRIORITY_AUDIO).apply { start() }
    val playbackLooper get() = thread.looper
    val audioClassifier = AudioClassifier(context)
    val loadControl = PipLoadControl(3000)
    private val database = StandaloneDatabaseProvider(context)
    private val cache = SimpleCache(File(context.cacheDir, "media-v1"),
        LeastRecentlyUsedCacheEvictor(128L * 1024 * 1024), database)
    private val upstream = DefaultHttpDataSource.Factory()

    internal fun progressiveDataSourceFactory(network: DataSource.Factory): DataSource.Factory =
        CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(network)
            .setFlags(0) // Read upstream while another player owns a cache write span.

    fun mediaSourceFactory(listener: TransferListener): MediaSource.Factory {
        val network = DefaultDataSource.Factory(context, upstream).setTransferListener(listener)
        val cached = DefaultMediaSourceFactory(DefaultDataSource.Factory(context,
            progressiveDataSourceFactory(network)))
        val streaming = DefaultMediaSourceFactory(network)
        return object : MediaSource.Factory by streaming {
            override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                val configuration = mediaItem.localConfiguration!!
                val type = Util.inferContentTypeForUriAndMimeType(configuration.uri, configuration.mimeType)
                // Adaptive manifests must be fetched fresh; cache only progressive HTTP media.
                val http = configuration.uri.scheme in listOf("http", "https")
                return (if (http && type == C.CONTENT_TYPE_OTHER) cached else streaming).createMediaSource(mediaItem)
            }
        }
    }

    fun release() {
        audioClassifier.release()
        cache.release()
        database.close()
        thread.quitSafely()
    }
}
