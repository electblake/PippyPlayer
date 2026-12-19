package app.pippyplayer.tv

import android.net.Uri
import java.net.HttpURLConnection
import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

internal enum class StashCollection(val field: String, val search: String) : VideoProvider {
    PERFORMER("performers", "findPerformers"),
    FOLDER("folders", "findFolders"),
    TAG("tags", "findTags");

    override fun resolveUrl(url: String, serverAddress: String): String {
        val selection = Uri.parse(url)
        return Uri.parse(serverAddress).buildUpon()
            .path("/$field/${selection.path}/scenes")
            .encodedQuery(selection.encodedQuery)
            .build().toString()
    }

    override fun read(url: String, apiKey: String, trace: SourceTrace?, limit: Int) =
        StashApiVideoProvider.readScenes(url, apiKey, trace, limit, includeChildTags = this == TAG)
}

internal object StashApiVideoProvider : VideoProvider {
    private const val PAGE_SIZE = 100
    private const val QUERY = """
        query PlaybackScenes(${'$'}filter: FindFilterType!, ${'$'}criteria: SceneFilterType, ${'$'}ids: [ID!]) {
            findScenes(filter: ${'$'}filter, scene_filter: ${'$'}criteria, ids: ${'$'}ids) {
                count
                scenes { id title rating100 tags { id name } paths { stream } files { duration } sceneStreams { url label } }
            }
        }
    """
    private val collections = setOf("folders", "performers", "tags", "studios", "groups", "movies")

    override fun resolveUrl(url: String, serverAddress: String) = url

    override fun read(url: String, apiKey: String, trace: SourceTrace?, limit: Int) = readScenes(url, apiKey, trace, limit, includeChildTags = false)

    fun readScenes(url: String, apiKey: String, trace: SourceTrace?, limit: Int, includeChildTags: Boolean): LoadedPlaylist {
        val page = Uri.parse(url)
        val endpoint = URI(url).resolve("/graphql")
        val (kind, id) = page.pathSegments
        val filter = JSONObject()
        applySort(page, filter)
        val variables = JSONObject().put("filter", filter)
        val ids = JSONArray().put(id)
        if (kind == "scenes") {
            variables.put("ids", ids)
        } else {
            val field = collections.single { it == kind }
            val criterion = JSONObject().put("value", ids)
            val criteria = if (field == "folders") {
                val parent = criterion.put("modifier", "INCLUDES").put("depth", -1)
                JSONObject().put("files_filter", JSONObject().put("parent_folder", parent))
            } else if (includeChildTags) {
                // Stash 0.30.1 loses the performer_tags SQL table inside OR.
                // Match either hierarchy by negating the case where neither matches.
                criterion.put("modifier", "EXCLUDES").put("depth", -1)
                JSONObject().put("NOT", JSONObject().put("tags", criterion).put("performer_tags", criterion))
            } else {
                JSONObject().put(field, criterion.put("modifier", "INCLUDES"))
            }
            val orientation = page.getQueryParameter("orientation")
            trace?.record("collection=$field hierarchy=$includeChildTags savedFilter=${page.getQueryParameter("savedFilter") != null} orientation=${orientation != null}")
            page.getQueryParameter("savedFilter")?.let { filterId ->
                val saved = savedVariables(endpoint, filterId, apiKey, trace)
                val savedFilter = saved.getJSONObject("filter")
                if (savedFilter.has("q")) filter.put("q", savedFilter.get("q"))
                return playlist(endpoint, saved.put("filter", filter), apiKey, trace, limit, orientation, criteria)
            }
            if (includeChildTags) return playlist(endpoint, variables, apiKey, trace, limit, orientation, criteria)
            variables.put("criteria", criteria)
        }

        return playlist(endpoint, variables, apiKey, trace, limit, page.getQueryParameter("orientation"))
    }

    fun rating(server: String, apiKey: String, id: String, stars: Int?, log: (String) -> Unit = {}): JSONObject {
        val variables = JSONObject().put("id", id)
        val query = if (stars == null) {
            "query Rating(\$id: ID!) { scene: findScene(id: \$id) { rating100 } }"
        } else {
            variables.put("rating", stars * 20)
            "mutation Rate(\$id: ID!, \$rating: Int!) { scene: sceneUpdate(input: {id: \$id, rating100: \$rating}) { rating100 } }"
        }
        return graphql(URI(server).resolve("/graphql"), query, variables, apiKey, log).getJSONObject("scene")
    }

    fun folders(server: String, apiKey: String, parent: String?, search: String?, page: Int, log: (String) -> Unit): JSONObject {
        val query = """
            query BrowseFolders(${'$'}criteria: FolderFilterType!, ${'$'}page: Int!) {
                findFolders(folder_filter: ${'$'}criteria, filter: { sort: "path", direction: ASC, page: ${'$'}page, per_page: $PAGE_SIZE }) {
                    count
                    folders { id name: path basename }
                }
            }
        """
        val criteria = JSONObject()
        when {
            search != null -> criteria.put("path", JSONObject().put("modifier", "INCLUDES").put("value", search))
            parent != null -> criteria.put("parent_folder", JSONObject().put("modifier", "INCLUDES")
                .put("value", JSONArray().put(parent)).put("depth", 0))
            else -> criteria.put("parent_folder", JSONObject().put("modifier", "IS_NULL"))
        }
        val variables = JSONObject().put("criteria", criteria).put("page", page)
        val result = graphql(URI(server).resolve("/graphql"), query, variables, apiKey, log).getJSONObject("findFolders")
        return result.put("hasNext", page * PAGE_SIZE < result.getInt("count"))
    }

    fun browse(server: String, apiKey: String, collection: StashCollection, page: Int, log: (String) -> Unit = {}): JSONObject {
        val query = """
            query Browse(${'$'}page: Int!) {
                ${collection.search}(filter: { sort: "name", direction: ASC, page: ${'$'}page, per_page: $PAGE_SIZE }) {
                    count
                    ${collection.field} { id name }
                }
            }
        """
        return graphql(URI(server).resolve("/graphql"), query, JSONObject().put("page", page), apiKey, log)
            .getJSONObject(collection.search)
    }

    fun search(server: String, apiKey: String, collection: StashCollection, q: String, log: (String) -> Unit = {}): JSONArray {
        val query = """
            query SearchCollection(${'$'}q: String!) {
                ${collection.search}(filter: { q: ${'$'}q, per_page: 20 }) {
                    ${collection.field} { id name }
                }
            }
        """
        return graphql(URI(server).resolve("/graphql"), query, JSONObject().put("q", q), apiKey, log)
            .getJSONObject(collection.search).getJSONArray(collection.field)
    }

    fun sceneFilters(server: String, apiKey: String, log: (String) -> Unit = {}): JSONArray {
        val query = "query SceneFilters { findSavedFilters(mode: SCENES) { id name object_filter } }"
        val filters = graphql(URI(server).resolve("/graphql"), query, JSONObject(), apiKey, log).getJSONArray("findSavedFilters")
        for (index in 0 until filters.length()) {
            val item = filters.getJSONObject(index)
            val values = item.optJSONObject("object_filter")?.optJSONObject("orientation")?.getJSONArray("value")
            item.remove("object_filter")
            if (values?.length() == 1) item.put("orientation", values.getString(0).uppercase())
        }
        return filters
    }

    private fun applySort(page: Uri, filter: JSONObject) {
        page.getQueryParameter("sortby")?.let {
            filter.put("sort", it)
            filter.remove("direction")
        }
        page.getQueryParameter("sortdir")?.let { filter.put("direction", it.uppercase()) }
    }

    fun savedScenes(endpoint: URI, page: Uri, apiKey: String, trace: SourceTrace?, limit: Int): LoadedPlaylist {
        val variables = savedVariables(endpoint, page.path!!, apiKey, trace)
        applySort(page, variables.getJSONObject("filter"))
        return playlist(endpoint, variables, apiKey, trace, limit, page.getQueryParameter("orientation"))
    }

    private fun savedVariables(endpoint: URI, id: String, apiKey: String, trace: SourceTrace?): JSONObject {
        trace?.record("findSavedFilter")
        val query = """
            query SceneFilter(${'$'}id: ID!) {
                findSavedFilter(id: ${'$'}id) { find_filter { q sort direction } object_filter }
            }
        """
        val saved = graphql(endpoint, query, JSONObject().put("id", id), apiKey, { trace?.record(it) }, trace).getJSONObject("findSavedFilter")
        val filter = if (saved.isNull("find_filter")) JSONObject() else saved.getJSONObject("find_filter")
        val variables = JSONObject().put("filter", filter)
        if (!saved.isNull("object_filter")) {
            variables.put("criteria", sceneCriteria(saved.getJSONObject("object_filter")))
        }
        return variables
    }

    private fun withTagMatch(saved: JSONObject, match: JSONObject): JSONObject {
        // Stash permits only one logical operator per level. Append to an existing AND chain.
        var tail = saved
        while (tail.has("AND")) tail = tail.getJSONObject("AND")
        if (tail.has("OR") || tail.has("NOT")) {
            // Keep the entire saved expression grouped: NOT (neither tag matches OR NOT saved).
            match.getJSONObject("NOT").put("OR", JSONObject().put("NOT", saved))
            return match
        }
        tail.put("AND", match)
        return saved
    }

    private fun hlsPriority(label: String) = when {
        "480p" in label -> 0
        "240p" in label -> 1
        "720p" in label -> 2
        else -> 3
    }

    private fun playlist(
        endpoint: URI, variables: JSONObject, apiKey: String, trace: SourceTrace?, limit: Int, orientation: String?, collection: JSONObject? = null
    ): LoadedPlaylist {
        if (orientation != null) {
            if (!variables.has("criteria")) variables.put("criteria", JSONObject())
            variables.getJSONObject("criteria").put("orientation", JSONObject().put("value", JSONArray().put(orientation)))
        }
        if (collection != null) {
            // Keep the saved expression intact even when both sides constrain the same field.
            val saved = variables.optJSONObject("criteria")
            val combined = when {
                saved == null -> collection
                collection.has("NOT") -> withTagMatch(saved, collection)
                else -> collection.put("AND", saved)
            }
            variables.put("criteria", combined)
        }
        val filter = variables.getJSONObject("filter").put("per_page", minOf(PAGE_SIZE, limit))
        val random = filter.opt("sort") == "random"
        if (random) filter.put("sort", "random_${kotlin.random.Random.nextInt(100_000_000)}")
        val entries = mutableListOf<PlaylistEntry>()
        var number = 1
        do {
            trace?.record("findScenes page=$number loaded=${entries.size}")
            filter.put("page", number)
            val result = graphql(endpoint, QUERY, variables, apiKey, { trace?.record(it) }, trace).getJSONObject("findScenes")
            val scenes = result.getJSONArray("scenes")
            trace?.record("page=$number received=${scenes.length()} total=${result.getInt("count")}")
            number++
            for (index in 0 until minOf(scenes.length(), limit - entries.size)) {
                val scene = scenes.getJSONObject(index)
                val stream = scene.getJSONObject("paths").getString("stream")
                val files = scene.getJSONArray("files")
                val streams = scene.getJSONArray("sceneStreams")
                // Use the server-issued HLS URL, including its signed parameters.
                val transcode = (0 until streams.length()).asSequence().map(streams::getJSONObject)
                    .filter { it.optString("label").startsWith("HLS") }
                    .minByOrNull { hlsPriority(it.optString("label")) }
                val tags = scene.getJSONArray("tags")
                entries.add(PlaylistEntry(
                    tags = (0 until tags.length()).associate { i ->
                        val tag = tags.getJSONObject(i)
                        tag.getString("id") to tag.getString("name")
                    },
                    uri = endpoint.resolve(stream).toString(),
                    title = if (scene.isNull("title")) null else scene.getString("title"),
                    durationSeconds = if (files.length() == 0) null else files.getJSONObject(0).getDouble("duration"),
                    sceneId = scene.getString("id"),
                    rating100 = if (scene.isNull("rating100")) null else scene.getInt("rating100"),
                    transcodeUri = transcode?.let { endpoint.resolve(it.getString("url")).toString() }
                ))
            }
        } while (entries.size < limit && entries.size < result.getInt("count") && scenes.length() > 0)
        return LoadedPlaylist(entries, cacheable = true, shuffleOnReplay = random)
    }

    private val diagnosticReason = Regex(
        """no such (?:table|column|function): [\w.]+|ambiguous column name: [\w.]+|database is (?:locked|busy)|""" +
            """too many SQL variables|context (?:canceled|deadline exceeded)|unauthorized|forbidden|permission denied|""" +
            """(?:unknown argument|cannot query field|unknown type) ["'][\w.]+["']|field ["'][\w.]+["'] is not defined""",
        RegexOption.IGNORE_CASE
    )

    private fun graphql(endpoint: URI, query: String, variables: JSONObject, apiKey: String, log: (String) -> Unit, trace: SourceTrace? = null): JSONObject {
        val connection = send(endpoint, query, variables, apiKey, trace)
        log("http=${connection.responseCode} operation=${query.trimStart().substringAfter(' ').substringBefore('(').substringBefore(' ')}")
        val response = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        response.optJSONArray("errors")?.let { errors ->
            log("GraphQL errors=${errors.length()}")
            for (index in 0 until errors.length()) {
                val error = errors.getJSONObject(index)
                // SQL and variable dumps can contain private records. Keep the diagnostic suffix.
                val message = error.optString("message")
                val reason = diagnosticReason.find(message)?.value
                val code = error.optJSONObject("extensions")?.optString("code")
                val path = error.optJSONArray("path")
                val locations = error.optJSONArray("locations")
                log(buildString {
                    append("GraphQL error[$index]")
                    if (path != null) append(" path=$path")
                    if (locations != null) append(" locations=$locations")
                    if (code != null) append(" code=$code")
                    if (reason != null) append(" reason=$reason")
                })
            }
        }
        connection.disconnect()
        return response.getJSONObject("data")
    }

    fun testConnection(server: String, apiKey: String): Boolean {
        val connection = send(URI(server).resolve("/graphql"), "query TestConnection { version { __typename } }", JSONObject(), apiKey)
        val connected = connection.responseCode == HttpURLConnection.HTTP_OK && connection.inputStream.bufferedReader().use {
            val response = JSONObject(it.readText())
            !response.has("errors") && response.optJSONObject("data")?.optJSONObject("version")?.opt("__typename") == "Version"
        }
        connection.disconnect()
        return connected
    }

    private fun send(endpoint: URI, query: String, variables: JSONObject, apiKey: String, trace: SourceTrace? = null): HttpURLConnection {
        val connection = endpoint.toURL().openConnection() as HttpURLConnection
        trace?.track(connection)
        connection.instanceFollowRedirects = false
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        if (apiKey.isNotEmpty()) connection.setRequestProperty("ApiKey", apiKey)
        val request = JSONObject().put("query", query).put("variables", variables)
        connection.outputStream.use { it.write(request.toString().toByteArray()) }
        return connection
    }
}
