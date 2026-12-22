package app.pippyplayer.tv

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SettingsActivityTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun clearSettings() {
        listOf("playback", "player_1", "player_2").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun descendants(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()

    @Config(qualifiers = "television-notouch-dpad")
    @Test fun navigationAndSavingUnchangedFieldsDoNotWriteDefaults() {
        val settings = PlaybackSettings(context)
        settings.upnpServer = "http://saved.test/path"
        settings.stashApiKey = "existing"
        val prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        val before = prefs.all
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val views = descendants(activity.window.decorView)
            shadowOf(Looper.getMainLooper()).idle()
            val first = views.single { it.isFocusedByDefault }
            assertEquals("Playback errors", first.contentDescription)
            assertTrue(first is Spinner)
            for (field in views.filterIsInstance<EditText>()) {
                field.requestFocus()
                assertFalse(field.showSoftInputOnFocus)
                assertFalse(field.isCursorVisible)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(before, prefs.all)
            views.filterIsInstance<Button>().single { it.text == "Save" }.performClick()
            assertEquals(before, prefs.all)
            assertFalse(context.getSharedPreferences("player_1", Context.MODE_PRIVATE).contains("networkCacheMs"))
        }
    }

    @Test fun bufferDraftsFollowTheSelectedPlayerAndOnlyEditedValuesAreSaved() {
        val settings = PlaybackSettings(context)
        val second = settings.addPlayer()
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            val views = descendants(controller.get().window.decorView)
            val selector = views.filterIsInstance<Spinner>().single { it.contentDescription == "Player" }
            val buffer = views.filterIsInstance<EditText>().single { it.contentDescription.startsWith("Resume") }
            buffer.setText("4100")
            selector.setSelection(1)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("3000", buffer.text.toString())
            selector.setSelection(0)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("4100", buffer.text.toString())
            views.filterIsInstance<Button>().single { it.text == "Save" }.performClick()
            assertEquals(4100, settings.player("1").networkCacheMs)
            assertFalse(context.getSharedPreferences("player_$second", Context.MODE_PRIVATE).contains("networkCacheMs"))
        }
    }

    @Test fun playbackErrorSelectionTracksTheSharedRemoteSetting() {
        val settings = PlaybackSettings(context)
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            val selector = descendants(controller.get().window.decorView).filterIsInstance<Spinner>()
                .single { it.contentDescription == "Playback errors" }
            assertEquals("Wait for Next", selector.selectedItem)
            settings.playbackErrors = PlaybackErrorAction.NEXT
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Next after 3 seconds", selector.selectedItem)
            selector.setSelection(2)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(PlaybackErrorAction.TRANSCODE, PlaybackSettings(context).playbackErrors)
        }
    }

    @Test fun connectionProbeUsesUnsavedFieldsWithoutSavingOrLeavingSettings() {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val calls = java.util.concurrent.LinkedBlockingQueue<String>()
        server.createContext("/graphql") { exchange ->
            calls.add(exchange.requestHeaders.getFirst("ApiKey").orEmpty())
            val errors = if (exchange.requestHeaders.containsKey("ApiKey")) "" else ""","errors":[{"message":"denied"}]"""
            val bytes = """{"data":{"version":{"__typename":"Version"}}$errors}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            val views = descendants(controller.get().window.decorView)
            val fields = views.filterIsInstance<EditText>()
            fields.single { it.contentDescription == "Stash server URL" }.setText("http://127.0.0.1:${server.address.port}")
            val button = views.filterIsInstance<Button>().single { it.text == "Test connection" }
            for ((key, result) in listOf("secret" to "Connected to Stash", "" to "Connection test failed")) {
                fields.single { it.contentDescription == "API key (optional)" }.setText(key)
                button.performClick()
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(key, calls.poll(5, java.util.concurrent.TimeUnit.SECONDS))
                val deadline = System.nanoTime() + 5_000_000_000L
                while (!button.isClickable && System.nanoTime() < deadline) shadowOf(Looper.getMainLooper()).idle()
                assertTrue(views.filterIsInstance<android.widget.TextView>().any { it.text == result })
                assertFalse(controller.get().isFinishing)
                assertEquals("", PlaybackSettings(context).stashServer)
                assertEquals("", PlaybackSettings(context).stashApiKey)
            }
        }
        server.stop(0)
    }

    @Test fun optionalApiKeyIsIndependentOfDlnaAndCanBeCleared() {
        val settings = PlaybackSettings(context)
        settings.upnpServer = "upnp://dlna.test:1338"
        for (value in listOf("sample-key", "")) {
            Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
                val views = descendants(controller.get().window.decorView)
                val field = views.filterIsInstance<EditText>().single { it.contentDescription == "API key (optional)" }
                assertEquals(settings.stashApiKey, field.text.toString())
                val server = views.filterIsInstance<EditText>().single { it.contentDescription == "Stash server URL" }
                assertEquals(settings.stashServer, server.text.toString())
                server.setText("https://media.test:9999")
                field.setText(value)
                views.filterIsInstance<Button>().single { it.text == "Save" }.performClick()
                assertEquals("https://media.test:9999", PlaybackSettings(context).stashServer)
                assertEquals(value, PlaybackSettings(context).stashApiKey)
                assertEquals("upnp://dlna.test:1338", settings.upnpServer)
            }
        }
    }

    @Test fun changingSelectedPlayerDoesNotReplaceTheSharedServerInput() {
        val settings = PlaybackSettings(context)
        settings.upnpServer = "http://saved.test"
        settings.player(settings.addPlayer()).name = "Kitchen TV"
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            val views = descendants(controller.get().window.decorView)
            val server = views.filterIsInstance<EditText>().single { it.contentDescription == "Server address" }
            val port = views.filterIsInstance<EditText>().single { it.contentDescription == "Port" }
            assertEquals("saved.test", server.text.toString())
            assertEquals("", port.text.toString())
            server.setText("new.test")
            port.setText("4321")
            val selector = views.filterIsInstance<Spinner>().single { it.contentDescription == "Player" }
            assertEquals("Default Player 1", selector.adapter.getItem(0))
            assertEquals("Kitchen TV", selector.adapter.getItem(1))
            selector.setSelection(1)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("new.test", server.text.toString())
            assertEquals("4321", port.text.toString())
            views.filterIsInstance<Button>().single { it.text == "Save" }.performClick()
            assertEquals("upnp://new.test:4321", PlaybackSettings(context).upnpServer)
        }
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            val fields = descendants(controller.get().window.decorView).filterIsInstance<EditText>()
            assertEquals("new.test", fields.single { it.contentDescription == "Server address" }.text.toString())
            assertEquals("4321", fields.single { it.contentDescription == "Port" }.text.toString())
        }
    }

    @Test fun cacheDurationSavesIndependentlyOfServerAndPlayerSettings() {
        val settings = PlaybackSettings(context)
        settings.upnpServer = "http://saved.test"
        settings.player("1").volume = 37
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            val views = descendants(controller.get().window.decorView)
            views.filterIsInstance<EditText>().single { it.contentDescription == "Playlist cache duration in hours" }
                .setText("14")
            views.filterIsInstance<Button>().single { it.text == "Save" }.performClick()
            assertEquals(14, PlaybackSettings(context).playlistCacheHours)
            assertEquals("http://saved.test", settings.upnpServer)
            assertEquals(37, settings.player("1").volume)
        }
    }

    @Test fun migrationButtonsMergeOriginalHistoryIndependentlyAndKeepNewNames() {
        context.getSharedPreferences("playback", Context.MODE_PRIVATE).edit()
            .putString("recentUrls", """["a","b","c"]""")
            .putString("recentUrlNames", """{"a":"Old","b":"Named"}""").commit()
        val shared = PlaybackSettings(context)
        val stash = shared.history(PlayerType.STASH_DLNA)
        stash.recordPlayedUrl("b")
        stash.recordPlayedUrl("a")
        stash.recordPlayedUrl("new")
        stash.nameRecentUrl("a", "Updated")
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            val buttons = descendants(controller.get().window.decorView).filterIsInstance<Button>()
            repeat(2) { buttons.single { it.text == "Stash DLNA Player" }.performClick() }
            assertEquals(listOf("new", "a", "b", "c"), stash.recentUrls)
            assertEquals("Updated", stash.recentUrlNames.getString("a"))
            assertEquals("Named", stash.recentUrlNames.getString("b"))
            val direct = PlaybackSettings(context).history(PlayerType.DEFAULT)
            assertTrue(direct.recentUrls.isEmpty())
            buttons.single { it.text == "Default Player" }.performClick()
            assertEquals(listOf("a", "b", "c"), direct.recentUrls)
            assertEquals("Old", direct.recentUrlNames.getString("a"))
            assertEquals("Updated", stash.recentUrlNames.getString("a"))
        }
    }

    @Test fun sharedServerCanBeSavedWithoutAnyPlayers() {
        PlaybackSettings(context).removePlayer("1")
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            val views = descendants(controller.get().window.decorView)
            views.filterIsInstance<EditText>().single { it.contentDescription == "Server address" }
                .setText("shared.test")
            val save = views.filterIsInstance<Button>().single { it.text == "Save" }
            assertTrue(save.isEnabled)
            save.performClick()
            assertEquals("upnp://shared.test", PlaybackSettings(context).upnpServer)
        }
    }
}
