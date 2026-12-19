package app.pippyplayer.tv

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI

internal const val DEFAULT_PLAYLIST_LIMIT = 750

internal data class LoadedPlaylist(
    val entries: List<PlaylistEntry>,
    val cacheable: Boolean,
    val shuffleOnReplay: Boolean = false,
)

enum class PlayerType(
    val label: String,
    internal val provider: VideoProvider,
    val usesStashServer: Boolean = false
) {
    DEFAULT("Default Player", DefaultVideoProvider),
    STASH_DLNA("Stash DLNA Player", StashDlnaVideoProvider),
    STASH_API("Stash URL Player", StashApiVideoProvider),
    STASH_SCENES("Stash Scenes Player", StashScenesVideoProvider, usesStashServer = true),
    STASH_PERFORMER("Stash Performer Player", StashCollection.PERFORMER, usesStashServer = true),
    STASH_PATH("Stash Path Player", StashCollection.FOLDER, usesStashServer = true),
    STASH_TAG("Stash Tag Player", StashCollection.TAG, usesStashServer = true);

    val supportsLocalSorting get() = this == DEFAULT || this == STASH_DLNA
}

internal interface VideoProvider {
    fun resolveUrl(url: String, serverAddress: String): String
    fun read(url: String, apiKey: String = "", trace: SourceTrace? = null, limit: Int = DEFAULT_PLAYLIST_LIMIT): LoadedPlaylist
}

internal object StashDlnaVideoProvider : VideoProvider {
    override fun read(url: String, apiKey: String, trace: SourceTrace?, limit: Int) = LoadedPlaylist(DlnaPlaylist(onConnection = { trace?.track(it) }).load(url, limit), true)

    override fun resolveUrl(url: String, serverAddress: String): String {
        val source = URI(url)
        if (source.scheme != null && source.scheme.lowercase() !in setOf("http", "https")) return url
        val path = source.path.trim('/')
        if (!Regex("(?:scenes/[0-9]+|(?:performers|studios|tags|movies|groups)/[0-9]+(?:/scenes)?)").matches(path)) return url
        val objectId = path.removeSuffix("/scenes")
        val server = URI(serverAddress)
        return URI("upnp", server.userInfo, server.host, server.port, "/ctl", "ObjectID=$objectId", null).toString()
    }
}

internal object DefaultVideoProvider : VideoProvider {
    override fun resolveUrl(url: String, serverAddress: String) = url

    override fun read(url: String, apiKey: String, trace: SourceTrace?, limit: Int): LoadedPlaylist {
        val uri = URI(url)
        return when (uri.scheme.lowercase()) {
            "http", "https" -> {
                val connection = uri.toURL().openConnection() as HttpURLConnection
                trace?.track(connection)
                trace?.record("http=${connection.responseCode}")
                val entries = connection.inputStream.buffered().use { input ->
                    input.mark(256)
                    val bytes = ByteArrayOutputStream()
                    while (bytes.size() < 256) {
                        val byte = input.read()
                        if (byte == -1) break
                        bytes.write(byte)
                    }
                    input.reset()
                    val source = connection.url.toURI()
                    if (isPlaylist(source, connection.contentType, bytes.toString("UTF-8"))) {
                        val playlist = VideoPlaylist.parse(input.bufferedReader(Charsets.UTF_8).lineSequence(), source, limit)
                        LoadedPlaylist(playlist, playlist.none { it.mimeType == "application/x-mpegURL" })
                    } else {
                        LoadedPlaylist(listOf(PlaylistEntry(url, null, mimeType = connection.contentType?.substringBefore(';')?.trim())), false)
                    }
                }
                connection.disconnect()
                entries
            }
            else -> LoadedPlaylist(listOf(PlaylistEntry(url, null)), false)
        }
    }

    internal fun isPlaylist(uri: URI, contentType: String?, prefix: String): Boolean {
        val path = uri.path.lowercase()
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase()
        val text = prefix.removePrefix("\uFEFF").trimStart()
        return path.endsWith(".m3u") || path.endsWith(".m3u8") ||
            mime in setOf("application/vnd.apple.mpegurl", "application/x-mpegurl", "application/mpegurl", "audio/mpegurl", "audio/x-mpegurl") ||
            text.startsWith("#EXTM3U") || text.startsWith("http://") || text.startsWith("https://") || text.startsWith("rtsp://")
    }
}
