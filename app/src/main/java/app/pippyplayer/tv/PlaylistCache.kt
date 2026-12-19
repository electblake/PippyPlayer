package app.pippyplayer.tv

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Stores parsed playlist metadata only; video bytes and player settings are not cached here. */
internal class PlaylistCache(
    private val directory: File,
    private val type: PlayerType,
    private val fetch: (String) -> LoadedPlaylist = { type.provider.read(it) },
    private val apiKey: String = "",
    private val limit: Int = DEFAULT_PLAYLIST_LIMIT,
    private val now: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context, type: PlayerType = PlayerType.DEFAULT, apiKey: String = "", trace: SourceTrace? = null, limit: Int = DEFAULT_PLAYLIST_LIMIT) :
        this(File(context.cacheDir, "playlists-v1"), type, { type.provider.read(it, apiKey, trace, limit) }, apiKey, limit)

    private val memoryOnly = type.usesStashServer || type == PlayerType.STASH_API
    private fun fileFor(resolved: String): File {
        val namespace = when {
            memoryOnly -> type.name + ":" + apiKey
            else -> "${type.name}_V3:$limit"
        }
        val key = MessageDigest.getInstance("SHA-256").digest(("$namespace:$resolved").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$key.json")
    }

    private fun lock(file: File) = sources[(file.absolutePath.hashCode() and Int.MAX_VALUE) % sources.size]

    suspend fun expire(url: String, server: String) {
        val file = fileFor(type.provider.resolveUrl(url, server))
        lock(file).withLock {
            withContext(Dispatchers.IO) {
                synchronized(filesLock) {
                    if (memoryOnly) playlists.remove(file) else Files.deleteIfExists(file.toPath())
                }
            }
        }
    }

    suspend fun load(url: String, server: String, hours: Int): List<PlaylistEntry> {
        val resolved = type.provider.resolveUrl(url, server)
        val file = fileFor(resolved)
        return lock(file).withLock {
            val (cached, startedGeneration) = withContext(Dispatchers.IO) {
                synchronized(filesLock) {
                    val cached = if (memoryOnly) {
                        playlists[file]?.takeIf { it.limit == limit && hours > 0 && now() - it.savedAt < hours * 3_600_000L }?.playlist
                    } else if (hours > 0 && file.exists()) {
                        val json = JSONObject(file.readText(Charsets.UTF_8))
                        if (now() - json.getLong("savedAt") < hours * 3_600_000L) {
                            val entries = json.getJSONArray("entries")
                            val items = List(entries.length()) { index ->
                                val entry = entries.getJSONObject(index)
                                PlaylistEntry(entry.getString("uri"),
                                    if (entry.isNull("title")) null else entry.getString("title"),
                                    if (entry.isNull("durationSeconds")) null else entry.getDouble("durationSeconds"),
                                    if (entry.isNull("mimeType")) null else entry.getString("mimeType"),
                                    if (entry.isNull("sceneId")) null else entry.getString("sceneId"))
                            }
                            LoadedPlaylist(items, cacheable = true)
                        } else null
                    } else null
                    cached to generation
                }
            }
            if (cached != null) return@withLock if (cached.shuffleOnReplay) cached.entries.shuffled() else cached.entries
            val loaded = runInterruptible(Dispatchers.IO) { fetch(resolved) }
            if (hours > 0 && loaded.cacheable) {
                withContext(Dispatchers.IO) {
                    synchronized(filesLock) {
                        // Clearing while a fetch is running must not restore the cleared cache.
                        if (generation == startedGeneration) {
                            if (memoryOnly) {
                                val savedAt = now()
                                playlists.entries.removeAll { savedAt - it.value.savedAt >= hours * 3_600_000L }
                                playlists[file] = CachedPlaylist(savedAt, loaded, limit)
                                return@synchronized
                            }
                            Files.createDirectories(directory.toPath())
                            val entries = JSONArray(loaded.entries.map { entry ->
                                JSONObject().put("uri", entry.uri)
                                    .put("title", entry.title ?: JSONObject.NULL)
                                    .put("durationSeconds", entry.durationSeconds ?: JSONObject.NULL)
                                    .put("sceneId", entry.sceneId)
                                    .put("mimeType", entry.mimeType ?: JSONObject.NULL)
                            })
                            val pending = File(directory, "${file.nameWithoutExtension}.tmp")
                            pending.writeText(JSONObject().put("savedAt", now()).put("entries", entries).toString(), Charsets.UTF_8)
                            Files.move(pending.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                        }
                    }
                }
            }
            loaded.entries
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        synchronized(filesLock) {
            generation++
            playlists.clear()
            if (directory.exists()) {
                Files.list(directory.toPath()).use { paths -> paths.forEach { Files.delete(it) } }
            }
        }
    }

    private data class CachedPlaylist(val savedAt: Long, val playlist: LoadedPlaylist, val limit: Int)

    private companion object {
        // GraphQL stream and transcode links are session-specific. Never persist them on disk.
        val playlists = mutableMapOf<File, CachedPlaylist>()
        // Bound coordination memory even when sources contain unique query strings.
        val sources = Array(64) { Mutex() }
        val filesLock = Any()
        var generation = 0L
    }
}
