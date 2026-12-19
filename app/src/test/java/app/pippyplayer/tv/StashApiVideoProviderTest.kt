package app.pippyplayer.tv

import android.app.Application
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StashApiVideoProviderTest {
    @Test fun folderQueuesDescendantsAndKeepsSortOrientationAndLimit() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val pages = java.util.concurrent.CopyOnWriteArrayList<JSONObject>()
        server.createContext("/graphql") { exchange ->
            val variables = JSONObject(exchange.requestBody.bufferedReader().readText()).getJSONObject("variables")
            pages.add(variables)
            val index = variables.getJSONObject("filter").getInt("page")
            val bytes = """{"data":{"findScenes":{"count":3,"scenes":[{"id":"$index","tags":[{"id":"$index","name":"Tag $index"}],"sceneStreams":[],"paths":{"stream":"/$index"},"files":[]}]}}}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val provider = PlaylistCache(RuntimeEnvironment.getApplication(), PlayerType.STASH_PATH, limit = 2)
        val items = provider.load("42?sortby=title&sortdir=asc&orientation=LANDSCAPE", "http://127.0.0.1:${server.address.port}", 0)
        server.stop(0)
        assertEquals(listOf("1", "2"), items.map { it.sceneId })
        assertEquals(listOf("Tag 1", "Tag 2"), items.flatMap { it.tags.values })
        assertEquals(2, pages.size)
        for (page in pages) {
            assertEquals("title", page.getJSONObject("filter").getString("sort"))
            val criteria = page.getJSONObject("criteria")
            assertEquals("LANDSCAPE", criteria.getJSONObject("orientation").getJSONArray("value").getString(0))
            val parent = criteria.getJSONObject("files_filter").getJSONObject("parent_folder")
            assertEquals("42", parent.getJSONArray("value").getString(0))
            assertEquals("INCLUDES", parent.getString("modifier"))
            assertEquals(-1, parent.getInt("depth"))
        }
    }

    @Test fun performerWithSavedFilter() = combinedScenes(PlayerType.STASH_PERFORMER, "performers")

    @Test fun tagWithSavedFilter() = combinedScenes(PlayerType.STASH_TAG, "tags")

    private fun assertTagMatch(criteria: JSONObject, id: String) {
        val neither = criteria.getJSONObject("NOT")
        val scene = neither.getJSONObject("tags")
        val performer = neither.getJSONObject("performer_tags")
        for (tag in listOf(scene, performer)) {
            assertEquals("EXCLUDES", tag.getString("modifier"))
            assertEquals("[\"$id\"]", tag.getJSONArray("value").toString())
            assertEquals(-1, tag.getInt("depth"))
        }
    }

    private fun combinedScenes(type: PlayerType, field: String) = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val origin = "http://127.0.0.1:${server.address.port}"
        val pages = java.util.concurrent.CopyOnWriteArrayList<JSONObject>()
        server.createContext("/graphql") { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            val variables = body.getJSONObject("variables")
            val data = if ("findSavedFilter(" in body.getString("query")) {
                val operator = if (variables.getString("id") == "9") "OR" else "AND"
                """{"findSavedFilter":{"find_filter":{"q":"sample","sort":"date","direction":"DESC"},
                    "object_filter":{"$field":{"modifier":"INCLUDES","value":[{"id":"3"}]},
                    "$operator":{"organized":{"value":"true","modifier":"EQUALS"}},
                    "orientation":{"value":["Portrait"]}}}}"""
            } else {
                pages.add(variables)
                val index = variables.getJSONObject("filter").getInt("page")
                val criteria = variables.getJSONObject("criteria")
                var selection = criteria
                if (type == PlayerType.STASH_TAG) {
                    while (selection.has("AND")) selection = selection.getJSONObject("AND")
                    selection = selection.getJSONObject("NOT")
                }
                if (selection.getJSONObject(field).getJSONArray("value").getString(0) == "0")
                    """{"findScenes":{"count":0,"scenes":[]}}"""
                else """{"findScenes":{"count":2,"scenes":[{"id":"$index","title":null,"tags":[],"sceneStreams":[],"paths":{"stream":"/$index"},"files":[]}]}}"""
            }
            val bytes = """{"data":$data}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val provider = PlaylistCache(RuntimeEnvironment.getApplication(), type, "key")
        val base = "?sortby=title&sortdir=asc"
        val combined = "$base&savedFilter=8&orientation=LANDSCAPE"
        assertEquals(listOf("1", "2"), provider.load("7$combined", origin, 0).map { it.sceneId })
        assertEquals(2, pages.size)
        pages.forEachIndexed { i, variables ->
            val filter = variables.getJSONObject("filter")
            assertEquals(i + 1, filter.getInt("page"))
            assertEquals("sample", filter.getString("q"))
            assertEquals("title", filter.getString("sort"))
            assertEquals("ASC", filter.getString("direction"))
            val criteria = variables.getJSONObject("criteria")
            val saved = if (type == PlayerType.STASH_TAG) {
                assertTagMatch(criteria.getJSONObject("AND").getJSONObject("AND"), "7")
                criteria
            } else {
                assertEquals("7", criteria.getJSONObject(field).getJSONArray("value").getString(0))
                criteria.getJSONObject("AND")
            }
            assertEquals("3", saved.getJSONObject(field).getJSONArray("value").getString(0))
            assertTrue(saved.getJSONObject("AND").getBoolean("organized"))
            assertEquals("[\"LANDSCAPE\"]", saved.getJSONObject("orientation").getJSONArray("value").toString())
        }
        assertTrue(provider.load("0$combined", origin, 0).isEmpty())
        provider.load("7$base&orientation=PORTRAIT", origin, 0)
        val cleared = pages.last().getJSONObject("criteria")
        if (type == PlayerType.STASH_TAG) {
            assertFalse(cleared.has("tags"))
            assertTagMatch(cleared.getJSONObject("AND"), "7")
        } else assertFalse(cleared.has("AND"))
        assertEquals("PORTRAIT", cleared.getJSONObject("orientation").getJSONArray("value").getString(0))
        assertFalse(pages.last().getJSONObject("filter").has("q"))
        if (type == PlayerType.STASH_TAG) {
            provider.load("7$base&savedFilter=9", origin, 0)
            val neither = pages.last().getJSONObject("criteria").getJSONObject("NOT")
            for (key in listOf("tags", "performer_tags")) {
                val excluded = neither.getJSONObject(key)
                assertEquals("EXCLUDES", excluded.getString("modifier"))
                assertEquals(-1, excluded.getInt("depth"))
                assertEquals("7", excluded.getJSONArray("value").getString(0))
            }
            val original = neither.getJSONObject("OR").getJSONObject("NOT")
            assertTrue(original.getJSONObject("OR").getBoolean("organized"))
            assertEquals("3", original.getJSONObject("tags").getJSONArray("value").getString(0))
        }
        server.stop(0)
    }

    @Test fun sceneRatingsReadAndWriteTheServerScale() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val origin = "http://127.0.0.1:${server.address.port}"
        var rating: Any = JSONObject.NULL
        server.createContext("/graphql") { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            val variables = body.getJSONObject("variables")
            assertEquals("key", exchange.requestHeaders.getFirst("ApiKey"))
            assertEquals("7", variables.getString("id"))
            if ("sceneUpdate" in body.getString("query")) rating = variables.getInt("rating")
            else assertTrue("findScene(" in body.getString("query"))
            val bytes = """{"data":{"scene":{"rating100":$rating}}}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        fun rate(stars: Int?) = StashApiVideoProvider.rating(origin, "key", "7", stars)
        assertTrue(rate(null).isNull("rating100"))
        for (stars in 0..5) {
            assertEquals(stars * 20, rate(stars).getInt("rating100"))
            assertEquals(stars * 20, rate(null).getInt("rating100"))
        }
        server.stop(0)
    }

    @Test fun fullTextSelectionsMatchSortedCollectionUrlsAcrossPages() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val origin = "http://127.0.0.1:${server.address.port}"
        val requests = java.util.concurrent.CopyOnWriteArrayList<Pair<String?, JSONObject>>()
        server.createContext("/graphql") { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            requests.add(exchange.requestHeaders.getFirst("ApiKey") to body)
            val query = body.getString("query")
            val data = when {
                "findPerformers" in query -> """{"findPerformers":{"performers":[{"name":"Sample Person","id":"37"}]}}"""
                "findTags" in query -> """{"findTags":{"tags":[{"name":"Sample Person","id":"58"}]}}"""
                else -> {
                    val filter = body.getJSONObject("variables").getJSONObject("filter")
                    val index = filter.getInt("page")
                    val id = if (filter.getString("direction") == "ASC") index else 3 - index
                    """{"findScenes":{"count":2,"scenes":[{"id":"$id","title":"$id","tags":[],"sceneStreams":[],"paths":{"stream":"/$id.mp4"},"files":[]}]}}"""
                }
            }
            val bytes = """{"data":$data}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val context = RuntimeEnvironment.getApplication()
        val urls = PlaylistCache(context, PlayerType.STASH_API, "key")
        for ((type, field, id) in listOf(Triple(PlayerType.STASH_PERFORMER, "performers", "37"),
                                        Triple(PlayerType.STASH_TAG, "tags", "58"))) {
            requests.clear()
            val records = StashApiVideoProvider.search(origin, "key", type.provider as StashCollection, "Sample Person")
            val search = requests.single().second
            assertEquals("Sample Person", search.getJSONObject("variables").getString("q"))
            assertTrue("filter: { q: \$q" in search.getString("query"))
            assertTrue("_filter:" !in search.getString("query"))
            val record = records.getJSONObject(0)
            assertEquals("Sample Person", record.getString("name"))
            val direction = if (field == "tags") "asc" else "desc"
            val sort = "sortby=date&sortdir=$direction"
            val selected = PlaylistCache(context, type, "key").load("${record.getString("id")}?$sort", origin, 24)
            val pasted = urls.load("$origin/$field/$id/scenes?$sort", "", 24)
            assertEquals(pasted, selected)
            assertEquals(if (direction == "asc") listOf("1", "2") else listOf("2", "1"), selected.map { it.title })
            assertEquals(5, requests.size)
            assertTrue(requests.all { it.first == "key" })
            requests.drop(1).forEachIndexed { index, (_, body) ->
                val variables = body.getJSONObject("variables")
                val criteria = variables.getJSONObject("criteria")
                if (type == PlayerType.STASH_TAG && index < 2) assertTagMatch(criteria, id)
                else {
                    val criterion = criteria.getJSONObject(field)
                    assertEquals("INCLUDES", criterion.getString("modifier"))
                    assertEquals(id, criterion.getJSONArray("value").getString(0))
                }
                val filter = variables.getJSONObject("filter")
                assertEquals("date", filter.getString("sort"))
                assertEquals(direction.uppercase(), filter.getString("direction"))
                assertEquals(index % 2 + 1, filter.getInt("page"))
            }
        }
        server.stop(0)
    }

    @Test fun sceneCriteriaConvertScalarOptionsAndFolderSelections() {
        val criteria = sceneCriteria(JSONObject("""{
            "folder":{"value":{"items":[{"id":"12"}],"depth":2},"modifier":"INCLUDES"},
            "resolution":{"value":"1080p","modifier":"GREATER_THAN"},
            "orientation":{"value":["Portrait","Square"]},
            "galleries":{"value":[{"id":"31","label":"Example"}],"modifier":"EXCLUDES"},
            "created_at":{"value":{"value":"2026-01-01 12:00"},"modifier":"GREATER_THAN"},
            "has_markers":{"value":"false"}
        }"""))
        val folder = criteria.getJSONObject("files_filter").getJSONObject("parent_folder")
        assertEquals(2, folder.getInt("depth"))
        assertEquals("12", folder.getJSONArray("value").getString(0))
        assertEquals("FULL_HD", criteria.getJSONObject("resolution").getString("value"))
        assertEquals("SQUARE", criteria.getJSONObject("orientation").getJSONArray("value").getString(1))
        assertEquals("31", criteria.getJSONObject("galleries").getJSONArray("value").getString(0))
        assertEquals("EXCLUDES", criteria.getJSONObject("galleries").getString("modifier"))
        assertEquals("2026-01-01T12:00", criteria.getJSONObject("created_at").getString("value"))
        assertEquals("false", criteria.get("has_markers"))
    }

    @Test fun savedSceneFilterUsesAuthenticatedSelectionAndKeepsPageOrder() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val origin = "http://127.0.0.1:" + server.address.port
        val requests = java.util.concurrent.CopyOnWriteArrayList<Pair<String?, JSONObject>>()
        server.createContext("/graphql") { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            requests.add(exchange.requestHeaders.getFirst("ApiKey") to body)
            val query = body.getString("query")
            val data = when {
                "findSavedFilters(mode: SCENES)" in query -> """{"findSavedFilters":[{"id":"42","name":"Sample","object_filter":{"orientation":{"value":["Portrait"]}}}]}"""
                "findSavedFilter(" in query -> """{"findSavedFilter":{
                    "find_filter":{"q":"sample","sort":"date","direction":"DESC"},
                    "object_filter":{"orientation":{"value":["Portrait"]},"tags":{"modifier":"INCLUDES_ALL","value":{
                        "items":[{"id":"5","label":"A"}],"excluded":[{"id":"7"}],"depth":-1}},
                        "AND":{"organized":{"value":"true","modifier":"EQUALS"},
                            "OR":{"duration":{"modifier":"BETWEEN","value":{"value":10,"value2":20}},
                                "NOT":{"performers":{"modifier":"INCLUDES","value":{
                                    "items":[{"id":"9"}],"excluded":[{"id":"8"}]}}}}}}
                }}"""
                else -> {
                    val page = body.getJSONObject("variables").getJSONObject("filter").getInt("page")
                    val ids = if (page == 1) listOf(6, 2) else listOf(4)
                    val scenes = ids.joinToString { """{"id":"$it","title":"$it","tags":[],"sceneStreams":[],"paths":{"stream":"/$it.mp4"},"files":[]}""" }
                    """{"findScenes":{"count":3,"scenes":[$scenes]}}"""
                }
            }
            val bytes = """{"data":$data}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val suggestions = StashApiVideoProvider.sceneFilters(origin, "key")
        assertTrue("findSavedFilters(mode: SCENES)" in requests.single().second.getString("query"))
        assertEquals(listOf("Sample"), List(suggestions.length()) { suggestions.getJSONObject(it).getString("name") })
        val provider = PlaylistCache(RuntimeEnvironment.getApplication(), PlayerType.STASH_SCENES, "key")
        assertEquals("PORTRAIT", suggestions.getJSONObject(0).getString("orientation"))
        val entries = provider.load("42?orientation=LANDSCAPE", origin, 24)
        server.stop(0)
        val queue = PlaybackQueue().apply { load(entries) }
        assertEquals(listOf(6, 2, 4).map { "$origin/$it.mp4" }, queue.entries.map { it.uri })
        assertEquals(4, requests.size)
        assertTrue(requests.all { it.first == "key" })
        assertEquals("42", requests[1].second.getJSONObject("variables").getString("id"))
        requests.drop(2).forEachIndexed { index, (_, body) ->
            val variables = body.getJSONObject("variables")
            val filter = variables.getJSONObject("filter")
            assertEquals(index + 1, filter.getInt("page"))
            assertEquals("sample", filter.getString("q"))
            assertEquals("date", filter.getString("sort"))
            assertEquals("DESC", filter.getString("direction"))
            val criteria = variables.getJSONObject("criteria")
            assertEquals("[\"LANDSCAPE\"]", criteria.getJSONObject("orientation").getJSONArray("value").toString())
            val tags = criteria.getJSONObject("tags")
            assertEquals("INCLUDES_ALL", tags.getString("modifier"))
            assertEquals(-1, tags.getInt("depth"))
            assertEquals("5", tags.getJSONArray("value").getString(0))
            assertEquals("7", tags.getJSONArray("excludes").getString(0))
            val and = criteria.getJSONObject("AND")
            assertEquals(true, and.get("organized"))
            val or = and.getJSONObject("OR")
            assertEquals(20, or.getJSONObject("duration").getInt("value2"))
            val performers = or.getJSONObject("NOT").getJSONObject("performers")
            assertEquals("9", performers.getJSONArray("value").getString(0))
            assertEquals("8", performers.getJSONArray("excludes").getString(0))
        }
    }

    @Test fun performerPaginationAndSingleSceneUseThePageOrigin() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val origin = "http://127.0.0.1:" + server.address.port
        val requests = java.util.concurrent.CopyOnWriteArrayList<Pair<String?, JSONObject>>()
        server.createContext("/graphql") { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            val variables = body.getJSONObject("variables")
            requests.add(exchange.requestHeaders.getFirst("ApiKey") to variables)
            val page = variables.getJSONObject("filter").getInt("page")
            val count = if (variables.has("ids")) 1 else 2
            val data = """{"data":{"findScenes":{"count":$count,"scenes":[
                {"id":"$page","title":"Part $page","tags":[],"sceneStreams":[],"paths":{"stream":"/media/$page.mp4"},"files":[{"duration":3.5}]}
            ]}}}""".toByteArray()
            exchange.sendResponseHeaders(200, data.size.toLong())
            exchange.responseBody.use { it.write(data) }
        }
        server.start()
        val context = RuntimeEnvironment.getApplication()
        val provider = PlaylistCache(context, PlayerType.STASH_API, "test-key")
        val entries = provider.load("$origin/performers/7/scenes?sortby=date&sortdir=desc", "upnp://unused.test", 24)
        assertEquals(listOf(1, 2).map { PlaylistEntry("$origin/media/$it.mp4", "Part $it", 3.5, sceneId = "$it") }, entries)
        assertEquals(2, requests.size)
        requests.forEachIndexed { index, (key, variables) ->
            assertEquals("test-key", key)
            val filter = variables.getJSONObject("filter")
            assertEquals(index + 1, filter.getInt("page"))
            assertEquals("date", filter.getString("sort"))
            assertEquals("DESC", filter.getString("direction"))
            val criterion = variables.getJSONObject("criteria").getJSONObject("performers")
            assertEquals("INCLUDES", criterion.getString("modifier"))
            assertEquals("7", criterion.getJSONArray("value").getString(0))
        }
        context.getSharedPreferences("player_1", Application.MODE_PRIVATE).edit()
            .putString("type", "STASH_API").commit()
        context.getSharedPreferences("playback", Application.MODE_PRIVATE).edit()
            .putString("recentUrls.STASH_API", """["$origin/scenes/9"]""").commit()
        val settings = PlaybackSettings(context)
        val type = settings.player("1").type
        assertEquals("Stash URL Player", type.label)
        val savedUrl = settings.history(type).recentUrls.single()
        val scenes = PlaylistCache(context, type).load(savedUrl, "", 24)
        server.stop(0)
        assertEquals(1, scenes.size)
        assertNull(requests.last().first)
        assertEquals("9", requests.last().second.getJSONArray("ids").getString(0))
    }
}
