package app.pippyplayer.tv

import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject

internal data class ReleaseNotes(val tag: String, val body: String)
internal data class AppRelease(val tag: String, val history: List<ReleaseNotes>, val apkUrl: String, val size: Long)
internal data class ReleasePage(val body: String, val hasNext: Boolean)

internal object GitHubUpdates {
    private fun request(path: String): ReleasePage {
        val connection = URI("https://api.github.com/repos/electblake/PippyPlayer/releases$path")
            .toURL().openConnection() as HttpURLConnection
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("X-GitHub-Api-Version", "2026-03-10")
        connection.setRequestProperty("User-Agent", "PippyPlayer")
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        val hasNext = connection.getHeaderField("Link")?.contains("rel=\"next\"") == true
        connection.disconnect()
        return ReleasePage(body, hasNext)
    }

    fun latest(installed: ReleaseVersion, fetch: (String) -> ReleasePage = ::request): AppRelease {
        val release = JSONObject(fetch("/latest").body)
        val tag = release.getString("tag_name")
        val latest = ReleaseVersion.parse(tag)
        val assets = release.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject)
            .single { it.getString("name") == "pippyplayer.apk" }
        val history = sortedMapOf<ReleaseVersion, ReleaseNotes>(reverseOrder())
        if (latest > installed) {
            history[latest] = ReleaseNotes(tag, release.getString("body"))
            var page = 1
            do {
                val result = fetch("?per_page=100&page=$page")
                val entries = JSONArray(result.body)
                for (index in 0 until entries.length()) {
                    val entry = entries.getJSONObject(index)
                    if (entry.getBoolean("draft") || entry.getBoolean("prerelease")) continue
                    val name = entry.getString("tag_name")
                    val version = ReleaseVersion.parse(name)
                    if (version > installed && version < latest && version !in history) {
                        history[version] = ReleaseNotes(name, entry.getString("body"))
                    }
                }
                page++
            } while (result.hasNext)
        }
        return AppRelease(tag, history.values.toList(), apk.getString("browser_download_url"), apk.getLong("size"))
    }

    suspend fun download(release: AppRelease, destination: File, progress: suspend (Int) -> Unit) {
        val connection = URI(release.apkUrl).toURL().openConnection() as HttpURLConnection
        connection.inputStream.use { input ->
            destination.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                var reportedPercent = -1
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count == -1) break
                    output.write(buffer, 0, count)
                    total += count
                    val percent = (total * 100 / release.size).toInt()
                    if (percent != reportedPercent) {
                        progress(percent)
                        reportedPercent = percent
                    }
                }
            }
        }
        connection.disconnect()
    }
}
