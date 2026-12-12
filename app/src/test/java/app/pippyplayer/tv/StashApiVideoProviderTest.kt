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
                {"title":"Part $page","paths":{"stream":"/media/$page.mp4"},"files":[{"duration":3.5}]}
            ]}}}""".toByteArray()
            exchange.sendResponseHeaders(200, data.size.toLong())
            exchange.responseBody.use { it.write(data) }
        }
        server.start()
        val context = RuntimeEnvironment.getApplication()
        val provider = PlaylistCache(context, PlayerType.STASH_API, "test-key")
        val entries = provider.load("$origin/performers/7/scenes?sortby=date&sortdir=desc", "upnp://unused.test", 24)
        assertEquals(listOf(1, 2).map { PlaylistEntry("$origin/media/$it.mp4", "Part $it", 3.5) }, entries)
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
