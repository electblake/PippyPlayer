package app.pippyplayer.tv

import android.app.Application
import android.content.Context
import android.os.Looper
import com.sun.net.httpserver.HttpServer
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class PlayerServiceTest {
    private fun checkStashSearch(context: Context, get: (String) -> String) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val settings = PlaybackSettings(context)
        settings.stashServer = "http://127.0.0.1:${server.address.port}"
        settings.stashApiKey = "test-key"
        val searches = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
        server.createContext("/graphql") { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            val variables = body.getJSONObject("variables")
            if ("findFolders" in body.getString("query")) {
                searches.add(exchange.requestHeaders.getFirst("ApiKey") to variables.getJSONObject("criteria").toString())
                val bytes = """{"data":{"findFolders":{"count":101,"folders":[{"id":"5","name":"/Videos","basename":"Videos"}]}}}""".toByteArray()
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
                return@createContext
            }
            val key = if (variables.has("page")) "page" else "q"
            searches.add(exchange.requestHeaders.getFirst("ApiKey") to variables.get(key).toString())
            val result = if ("findTags" in body.getString("query")) "findTags" else "findPerformers"
            val field = result.removePrefix("find").lowercase()
            val bytes = """{"data":{"$result":{"count":101,"$field":[{"id":"8","name":"A & B"}]}}}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        for (field in listOf("performers", "tags")) {
            val record = org.json.JSONArray(get("/stash/$field?q=A+%26+B")).getJSONObject(0)
            assertEquals("8", record.getString("id"))
            assertEquals("A & B", record.getString("name"))
            val page = JSONObject(get("/stash/$field?page=2"))
            assertEquals(101, page.getInt("count"))
            assertEquals("8", page.getJSONArray(field).getJSONObject(0).getString("id"))
        }
        assertEquals(List(2) { listOf("test-key" to "A & B", "test-key" to "2") }.flatten(), searches)
        searches.clear()
        val root = JSONObject(get("/stash/folders?page=1"))
        assertTrue(root.getBoolean("hasNext"))
        assertEquals("/Videos", root.getJSONArray("folders").getJSONObject(0).getString("name"))
        assertFalse(JSONObject(get("/stash/folders?page=2&parent=5")).getBoolean("hasNext"))
        get("/stash/folders?page=1&q=A+%26+B")
        server.stop(0)
        assertTrue(searches.all { it.first == "test-key" })
        assertEquals("IS_NULL", JSONObject(searches[0].second).getJSONObject("parent_folder").getString("modifier"))
        val parent = JSONObject(searches[1].second).getJSONObject("parent_folder")
        assertEquals("5", parent.getJSONArray("value").getString(0))
        assertEquals(0, parent.getInt("depth"))
        assertEquals("A & B", JSONObject(searches[2].second).getJSONObject("path").getString("value"))
    }

    @Test fun actualHttpRoutesKeepPlayerConfigurationAndLifecycleIndependent() {
        val context = RuntimeEnvironment.getApplication()
        listOf("playback", "player_1", "player_2").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        val executor = Executors.newSingleThreadExecutor()
        var controller = Robolectric.buildService(PlayerService::class.java).create()
        fun request(path: String, method: String = "GET", body: String = "", expectedCode: Int = 200, snapshot: Boolean = false): String {
            val base = "http://127.0.0.1:${PlayerState.controllerPort}/${PlayerState.token}"
            val future = executor.submit(Callable {
                val connection = URI(base + path).toURL().openConnection() as HttpURLConnection
                connection.requestMethod = method
                if (snapshot) connection.setRequestProperty("X-Diagnostics", "snapshot")
                if (method == "POST") {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    connection.outputStream.use { it.write(body.toByteArray()) }
                }
                val code = connection.responseCode
                val result = (if (code < 400) connection.inputStream else connection.errorStream).bufferedReader().use { it.readText() }
                connection.disconnect()
                assertEquals(result, expectedCode, code)
                result
            })
            val deadline = System.nanoTime() + 10_000_000_000L
            while (!future.isDone && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
            return future.get(1, java.util.concurrent.TimeUnit.SECONDS)
        }
        try {
            assertTrue(request("").contains("playerTemplate"))
            checkStashSearch(context) { request(it) }
            DiagnosticLog.write(context, "REMOTE diagnostic test")
            assertTrue(request("/diagnostics").contains("REMOTE diagnostic test"))
            val firstState = JSONObject(request("/state"))
            assertFalse(firstState.has("serverLogs"))
            assertFalse(firstState.getJSONArray("players").getJSONObject(0).has("frameDrops"))
            assertTrue(JSONObject(request("/state", snapshot = true)).getString("serverLogs").contains("REMOTE diagnostic test"))
            assertEquals("WAIT", firstState.getString("playbackErrors"))
            request("/playback-errors", "POST", "action=NEXT")
            assertEquals(PlaybackErrorAction.NEXT, PlaybackSettings(context).playbackErrors)
            PlaybackSettings(context).playbackErrors = PlaybackErrorAction.TRANSCODE
            assertEquals("TRANSCODE", JSONObject(request("/state")).getString("playbackErrors"))
            assertEquals(1, firstState.getJSONArray("players").length())
            assertEquals("DEFAULT", firstState.getJSONArray("players").getJSONObject(0).getString("type"))
            val created = JSONObject(request("/players", "POST", "type=STASH_DLNA"))
            assertEquals("STASH_DLNA", created.getString("type"))
            val secondId = created.getString("id")
            request("/players/$secondId/face", "POST", "field=enabled&value=true")
            request("/players/$secondId/face", "POST", "field=capture&value=true")
            val faces = JSONObject(request("/state"))
            assertFalse(faces.has("screenSharing"))
            assertFalse(faces.has("faceMarkers"))
            assertFalse(faces.has("faceSource"))
            val target = faces.getJSONArray("players").getJSONObject(1).getJSONObject("face")
            assertFalse(target.getBoolean("saved"))
            assertFalse(target.has("enabled"))
            assertFalse(target.has("monitoring"))
            assertFalse(target.has("delay"))
            assertEquals("Video frame unavailable", target.getString("message"))
            val shared = PlaybackSettings(context)
            PlayerType.entries.forEach { shared.history(it).recordPlayedUrl("same") }
            request("/players/$secondId/recent-url-name", "POST", "url=same&name=Named")
            request("/players/1/recent-url-delete", "POST", "url=same")
            val histories = JSONObject(request("/state")).getJSONObject("histories")
            assertEquals(0, histories.getJSONObject("DEFAULT").getJSONArray("recentUrls").length())
            assertEquals("Named", histories.getJSONObject("STASH_DLNA").getJSONObject("recentUrlNames").getString("same"))
            val favourite = PlaylistEntry("http://127.0.0.1:1/favourite.mp4", "Saved video", 15.0, "video/mp4")
            PlaybackSettings(context).addFavourite(favourite)
            request("/players/1/source", "POST", "url=favourites%3A&requestId=favourites-test")
            request("/players/1/favourite", "POST")
            assertEquals(0, JSONObject(request("/state")).getJSONArray("favourites").length())
            request("/players/1/favourite", "POST")
            val favouritesState = JSONObject(request("/state"))
            assertEquals(1, favouritesState.getJSONArray("favourites").length())
            assertTrue(favouritesState.getJSONArray("players").getJSONObject(0).getBoolean("favourite"))
            request("/players/$secondId/source", "POST", "url=favourites%3A&requestId=shared-favourites-test")
            assertEquals(1, JSONObject(request("/state")).getJSONArray("players").getJSONObject(1).getInt("queueLength"))
            request("/favourite-delete", "POST", "uri=http%3A%2F%2F127.0.0.1%3A1%2Ffavourite.mp4")
            assertEquals(0, JSONObject(request("/state")).getJSONArray("favourites").length())
            request("/players/$secondId/pause", "POST")
            request("/toggle-pause-all", "POST")
            request("/stop-all", "POST")
            assertTrue(JSONObject(request("/state")).getBoolean("pausedAll"))
            request("/toggle-pause-all", "POST")
            val stoppedPlayers = JSONObject(request("/state")).getJSONArray("players")
            assertEquals(2, stoppedPlayers.length())
            repeat(2) {
                assertEquals(0, stoppedPlayers.getJSONObject(it).getInt("queueLength"))
                assertFalse(stoppedPlayers.getJSONObject(it).getBoolean("playing"))
            }
            request("/players/1/config", "POST", "size=60&position=TOP_LEFT&volume=23")
            request("/players/$secondId/config", "POST", "position=TOP_LEFT", expectedCode = 500)
            val distinctPositions = JSONObject(request("/state")).getJSONArray("players")
            assertEquals("TOP_LEFT", distinctPositions.getJSONObject(0).getString("position"))
            assertNotEquals("TOP_LEFT", distinctPositions.getJSONObject(1).getString("position"))
            request("/players/1/stop", "POST")
            request("/players/1/config", "POST", "size=60")
            val stopped = JSONObject(request("/state")).getJSONArray("players").getJSONObject(0)
            assertTrue(stopped.getBoolean("positionReleased"))
            request("/players/$secondId/config", "POST", "position=TOP_LEFT")
            request("/players/$secondId/pause", "POST")
            request("/players/1/config", "POST", "position=TOP_LEFT", expectedCode = 500)
            val diagnostics = request("/diagnostics")
            assertTrue(diagnostics.contains("SERVER POST /players/1/config status=500"))
            assertTrue(diagnostics.contains("NoSuchElementException"))
            assertFalse(diagnostics.contains(PlayerState.token))
            request("/players/$secondId/config", "POST", "volume=81&showPersonBounds=true&autoCenter=true&centeringSeconds=0.5&centeringEasing=EASE_OUT&panX=75&panY=-50")
            request("/players/$secondId/config", "POST", "offsetX=-14&offsetY=5")
            request("/players/$secondId/config", "POST", "offsetX=21")
            request("/players/$secondId/config", "POST", "opacity=53&cornerRadius=75&fadeFalloff=10")
            request("/players/$secondId/config", "POST", "flipHorizontal=true&flipVertical=true&rotation=-75")
            request("/players/$secondId/config", "POST", "edgeSoftness=28")
            request("/players/$secondId/config", "POST", "edgeSoftnessAdvanced=true&fadeFalloffAdvanced=true")
            request("/players/$secondId/config", "POST", "edgeSoftnessLeft=65&fadeFalloffRight=90")
            request("/players/$secondId/config", "POST", "edgeSoftnessAdvanced=false")
            request("/players/$secondId/config", "POST", "cropTop=-10&cropRight=-15&cropBottom=-20&cropLeft=-25")
            request("/players/$secondId/config", "POST", "cropLeft=-30")
            request("/players/1/config", "POST", "zoom=2")
            for ((route, field) in listOf("toggle-pause-all" to "pausedAll", "toggle-hide-all" to "hiddenAll")) {
                assertFalse(JSONObject(request("/state")).getBoolean(field))
                request("/$route", "POST")
                assertTrue(JSONObject(request("/state")).getBoolean(field))
                request("/$route", "POST")
                assertFalse(JSONObject(request("/state")).getBoolean(field))
            }
            assertFalse(JSONObject(request("/state")).getBoolean("pausedAll"))
            request("/toggle-hide-all", "POST")
            request("/toggle-pause-all", "POST")
            val hiddenAndPaused = JSONObject(request("/state"))
            assertTrue(hiddenAndPaused.getBoolean("pausedAll"))
            assertTrue(hiddenAndPaused.getBoolean("hiddenAll"))
            request("/toggle-pause-all", "POST")
            val resumed = JSONObject(request("/state"))
            assertFalse(resumed.getBoolean("pausedAll"))
            assertTrue(resumed.getBoolean("hiddenAll"))
            request("/toggle-hide-all", "POST")
            val secondName = "Kitchen & TV"
            request("/players/$secondId/name", "POST", "name=+Kitchen+%26+TV+")
            val state = JSONObject(request("/state"))
            assertTrue(state.getLong("revision") > firstState.getLong("revision"))
            val first = state.getJSONArray("players").getJSONObject(0)
            val second = state.getJSONArray("players").getJSONObject(1)
            assertEquals("Default Player 1", first.getString("name"))
            assertEquals(secondName, second.getString("name"))
            assertEquals(100, first.getInt("opacity"))
            assertFalse(first.getBoolean("flipHorizontal"))
            assertFalse(first.getBoolean("flipVertical"))
            assertEquals(0, first.getInt("rotation"))
            assertEquals(0, first.getInt("edgeSoftness"))
            assertEquals(0, first.getInt("cornerRadius"))
            assertEquals(50, first.getInt("fadeFalloff"))
            assertEquals(75, second.getInt("cornerRadius"))
            assertEquals(10, second.getInt("fadeFalloff"))
            assertEquals(53, second.getInt("opacity"))
            assertEquals(28, second.getInt("edgeSoftness"))
            assertFalse(first.getBoolean("fadeFalloffAdvanced"))
            assertFalse(second.getBoolean("edgeSoftnessAdvanced"))
            assertTrue(second.getBoolean("fadeFalloffAdvanced"))
            assertEquals(28, second.getInt("edgeSoftnessTop"))
            assertEquals(65, second.getInt("edgeSoftnessLeft"))
            assertEquals(10, second.getInt("fadeFalloffBottom"))
            assertEquals(90, second.getInt("fadeFalloffRight"))
            assertEquals(60, first.getInt("size"))
            assertEquals(23, first.getInt("volume"))
            assertEquals(0, first.getInt("offsetX"))
            assertEquals(0, first.getInt("offsetY"))
            assertEquals(0, first.getInt("cropTop"))
            assertEquals(0, first.getInt("cropRight"))
            assertEquals(0, first.getInt("cropBottom"))
            assertEquals(0, first.getInt("cropLeft"))
            assertEquals(2.0, first.getDouble("zoom"), 0.0)
            assertEquals(30, second.getInt("size"))
            assertFalse(first.getBoolean("showPersonBounds"))
            assertTrue(second.getBoolean("showPersonBounds"))
            assertEquals(81, second.getInt("volume"))
            assertEquals(21, second.getInt("offsetX"))
            assertEquals(5, second.getInt("offsetY"))
            assertEquals(-10, second.getInt("cropTop"))
            assertEquals(-15, second.getInt("cropRight"))
            assertEquals(-20, second.getInt("cropBottom"))
            assertEquals(-30, second.getInt("cropLeft"))
            request("/players/1/play", "POST")
            for (rate in listOf(0.5, 1.25, 1.5, 2.0, 1.0)) {
                request("/players/1/speed", "POST", "speed=$rate")
                val players = JSONObject(request("/state")).getJSONArray("players")
                assertEquals(rate, players.getJSONObject(0).getDouble("speed"), 0.0)
                assertEquals(1.0, players.getJSONObject(1).getDouble("speed"), 0.0)
            }
            for (direction in listOf("backward", "forward")) {
                for (suffix in listOf("", "-5", "-30", "-60")) {
                    request("/players/1/skip-$direction$suffix", "POST")
                }
            }
            request("/players/1/seek", "POST", "positionMs=15000")
            request("/players/$secondId/rating-overlay", "POST", "enabled=false")
            val overlayState = JSONObject(request("/state")).getJSONArray("players")
            assertTrue(overlayState.getJSONObject(0).getBoolean("showRatingOverlay"))
            assertFalse(overlayState.getJSONObject(1).getBoolean("showRatingOverlay"))
            assertTrue(first.has("duration"))
            assertFalse(JSONObject(request("/state")).getJSONArray("players").getJSONObject(0).getBoolean("visible"))
            java.net.ServerSocket(0).use { sourceServer ->
                sourceServer.soTimeout = 10000
                val responder = kotlin.concurrent.thread {
                    sourceServer.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        while (reader.readLine().isNotEmpty()) { }
                        val playlist = "#EXTM3U\n".toByteArray()
                        socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: audio/x-mpegurl\r\nContent-Length: ${playlist.size}\r\nConnection: close\r\n\r\n").toByteArray() + playlist)
                    }
                }
                val sourceUrl = "http://127.0.0.1:${sourceServer.localPort}/empty.m3u"
                request("/players/1/source", "POST", "limit=12&requestId=api-source&url=" + java.net.URLEncoder.encode(sourceUrl, "UTF-8"))
                responder.join()
                val loaded = JSONObject(request("/state")).getJSONArray("players").getJSONObject(0)
                assertFalse(loaded.getBoolean("positionReleased"))
                assertNotEquals("TOP_LEFT", loaded.getString("position"))
                assertEquals(750, first.getInt("playlistLimit"))
                assertEquals(12, loaded.getInt("playlistLimit"))
                request("/players/1/skip-stars", "POST", "stars=2")
                assertEquals(2, JSONObject(request("/state")).getJSONArray("players").getJSONObject(0).getInt("skipStars"))
                assertEquals("api-source", loaded.getString("sourceRequestId"))
                assertEquals(first.getLong("sourceRevision") + 1, loaded.getLong("sourceRevision"))
                assertFalse(loaded.getBoolean("sourceLoading"))
                assertFalse(loaded.getBoolean("visible"))
                assertEquals(sourceUrl, loaded.getString("url"))
                request("/players/1/stop", "POST")
            }
            request("/players/1", "DELETE")
            val remaining = JSONObject(request("/state")).getJSONArray("players")
            assertEquals(1, remaining.length())
            assertEquals(secondId, remaining.getJSONObject(0).getString("id"))
            assertEquals(81, remaining.getJSONObject(0).getInt("volume"))

            assertTrue(remaining.getJSONObject(0).getBoolean("loopPlaylist"))
            request("/players/$secondId/loop-playlist", "POST", "enabled=false")
            request("/players/$secondId/archive", "POST")
            val archived = JSONObject(request("/state"))
            assertEquals(0, archived.getJSONArray("players").length())
            assertEquals(secondName, archived.getJSONArray("archivedPlayers").getJSONObject(0).getString("name"))
            controller.destroy()
            controller = Robolectric.buildService(PlayerService::class.java).create()
            request("/players/$secondId/restore", "POST")
            val afterRestore = JSONObject(request("/state"))
            assertEquals(0, afterRestore.getJSONArray("archivedPlayers").length())
            assertEquals(1, afterRestore.getJSONArray("players").length())
            val restored = afterRestore.getJSONArray("players").getJSONObject(0)
            assertFalse(restored.getBoolean("loopPlaylist"))
            assertEquals(secondId, restored.getString("id"))
            assertEquals("STASH_DLNA", restored.getString("type"))
            assertEquals(secondName, restored.getString("name"))
            assertTrue(restored.getBoolean("autoCenter"))
            assertEquals("EASE_OUT", restored.getString("centeringEasing"))
            assertEquals(.5, restored.getDouble("centeringSeconds"), 0.0)
            assertEquals(75, restored.getInt("panX"))
            assertEquals(-50, restored.getInt("panY"))
            assertTrue(restored.getBoolean("showPersonBounds"))
            assertEquals(81, restored.getInt("volume"))
            assertEquals(21, restored.getInt("offsetX"))
            assertEquals(5, restored.getInt("offsetY"))
            assertEquals(-10, restored.getInt("cropTop"))
            assertEquals(-15, restored.getInt("cropRight"))
            assertEquals(-20, restored.getInt("cropBottom"))
            assertTrue(restored.getBoolean("flipHorizontal"))
            assertTrue(restored.getBoolean("flipVertical"))
            assertEquals(-75, restored.getInt("rotation"))
            assertEquals(-30, restored.getInt("cropLeft"))
            request("/players/$secondId/name", "POST", "name=")
            val reset = JSONObject(request("/state")).getJSONArray("players").getJSONObject(0)
            assertEquals("Stash DLNA Player $secondId", reset.getString("name"))
        } finally {
            controller.destroy()
            executor.shutdownNow()
        }
    }
}
