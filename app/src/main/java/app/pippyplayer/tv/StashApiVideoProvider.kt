package app.pippyplayer.tv

import android.net.Uri
import java.net.HttpURLConnection
import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

internal object StashApiVideoProvider : VideoProvider {
    private const val PAGE_SIZE = 100
    private const val QUERY = """
        query PlaybackScenes(${'$'}filter: FindFilterType!, ${'$'}criteria: SceneFilterType, ${'$'}ids: [ID!]) {
            findScenes(filter: ${'$'}filter, scene_filter: ${'$'}criteria, ids: ${'$'}ids) {
                count
                scenes { title paths { stream } files { duration } }
            }
        }
    """
    private val collections = setOf("performers", "tags", "studios", "groups", "movies")

    override fun resolveUrl(url: String, upnpServer: String) = url

    override fun read(url: String, apiKey: String): LoadedPlaylist {
        val page = Uri.parse(url)
        val endpoint = URI(url).resolve("/graphql")
        val (kind, id) = page.pathSegments
        val filter = JSONObject().put("per_page", PAGE_SIZE)
        page.getQueryParameter("sortby")?.let { filter.put("sort", it) }
        page.getQueryParameter("sortdir")?.let { filter.put("direction", it.uppercase()) }
        val variables = JSONObject().put("filter", filter)
        val ids = JSONArray().put(id)
        if (kind == "scenes") {
            variables.put("ids", ids)
        } else {
            val field = collections.single { it == kind }
            val criterion = JSONObject().put("modifier", "INCLUDES").put("value", ids)
            variables.put("criteria", JSONObject().put(field, criterion))
        }

        val entries = mutableListOf<PlaylistEntry>()
        var number = 1
        do {
            filter.put("page", number++)
            val result = fetchPage(endpoint, variables, apiKey)
            val scenes = result.getJSONArray("scenes")
            for (index in 0 until scenes.length()) {
                val scene = scenes.getJSONObject(index)
                val stream = scene.getJSONObject("paths").getString("stream")
                val files = scene.getJSONArray("files")
                entries.add(PlaylistEntry(
                    endpoint.resolve(stream).toString(),
                    if (scene.isNull("title")) null else scene.getString("title"),
                    if (files.length() == 0) null else files.getJSONObject(0).getDouble("duration")
                ))
            }
        } while (entries.size < result.getInt("count") && scenes.length() > 0)
        // Stash can issue session-specific stream URLs. Resolve them afresh on each play.
        return LoadedPlaylist(entries, cacheable = false)
    }

    private fun fetchPage(endpoint: URI, variables: JSONObject, apiKey: String): JSONObject {
        val connection = endpoint.toURL().openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        if (apiKey.isNotEmpty()) connection.setRequestProperty("ApiKey", apiKey)
        val request = JSONObject().put("query", QUERY).put("variables", variables)
        connection.outputStream.use { it.write(request.toString().toByteArray()) }
        val response = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        connection.disconnect()
        return response.getJSONObject("data").getJSONObject("findScenes")
    }
}
