package app.pippyplayer.tv

import android.app.Application
import android.content.Context
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlaybackSettingsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private val shared get() = PlaybackSettings(context)

    @Before fun clearSettings() {
        listOf("playback", "player_1", "player_2", "player_3").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun join(player: PlayerSettings, field: String) {
        player.applyLinks(shared.setLink(player, field, true))
    }

    @Test fun linksArePerPlayerAndRestoreOnlyJoinedValues() {
        val first = shared.player("1")
        first.saveLayout(Position.TOP_LEFT, 45, 1.6f, 12, -8)
        join(first, "size")
        join(first, "offsetY")
        val second = shared.player(shared.addPlayer())
        assertTrue(second.linkedFields.isEmpty())
        assertEquals(30, second.size)
        assertEquals(0, second.offsetY)
        join(second, "offsetY")
        assertEquals(-8, second.offsetY)
        assertNotEquals(first.position, second.position)
        shared.archivePlayer(second.id)
        first.saveLayout(first.position, 60, 2f, 5, 14)
        join(first, "zoom")
        shared.restorePlayer(second.id)
        assertEquals(setOf("offsetY"), shared.player(second.id).linkedFields)
        assertEquals(30, second.size)
        assertEquals(14, second.offsetY)
        assertEquals(1f, second.zoom)
        shared.removePlayer(first.id)
        assertEquals(setOf("offsetY"), second.linkedFields)
        shared.setLink(second, "offsetY", false)
        val third = shared.player(shared.addPlayer())
        join(third, "offsetY")
        assertEquals(0, third.offsetY)
        assertEquals(14, second.offsetY)
        join(second, "offsetY")
        assertEquals(0, second.offsetY)
    }

    @Test fun upgradeMigratesGlobalLinksOnceForExistingPlayers() {
        val id = shared.addPlayer(PlayerType.STASH_API)
        context.getSharedPreferences("playback", Context.MODE_PRIVATE).edit()
            .putInt("settingsSchemaVersion", 2).putInt("link.offsetX", 17)
            .putBoolean("link.showRatingOverlay", false).commit()
        val upgraded = PlaybackSettings(context)
        assertEquals(setOf("offsetX"), upgraded.player("1").linkedFields)
        assertEquals(17, upgraded.player("1").offsetX)
        assertEquals(setOf("offsetX", "showRatingOverlay"), upgraded.player(id).linkedFields)
        assertFalse(upgraded.player(id).showRatingOverlay)
        val added = upgraded.addPlayer(PlayerType.STASH_API)
        assertTrue(shared.player(added).linkedFields.isEmpty())
        assertTrue(shared.player(added).showRatingOverlay)
    }

    @Test fun linkedVisualsKeepEdgesModesAndRatingsIndependent() {
        val source = shared.player(shared.addPlayer(PlayerType.STASH_TAG))
        source.showRatingOverlay = false
        source.flipHorizontal = true
        source.rotation = -180
        source.opacity = 73
        source.edgeSoftness = 14
        source.softnessEdges.update(mapOf("edgeSoftnessTop" to "32"))
        source.saveLayout(source.position, 42, 1.5f, cropLeft = -12, cropRight = -6)
        val fields = setOf("showRatingOverlay", "flipHorizontal", "rotation", "opacity", "edgeSoftnessTop", "cropLeft")
        fields.forEach { join(source, it) }
        val target = shared.player("1")
        target.edgeSoftness = 28
        target.flipVertical = true
        (fields - "showRatingOverlay").forEach { join(target, it) }
        assertTrue(target.showRatingOverlay)
        assertEquals(Edges(28), target.softnessEdges.effective)
        target.softnessEdges.update(mapOf("edgeSoftnessAdvanced" to "true"))
        assertEquals(Edges(32, 28, 28, 28), target.softnessEdges.effective)
        assertEquals(Edges(50), target.falloffEdges.effective)
        assertTrue(target.flipVertical)
        assertEquals(-12, target.cropLeft)
        assertEquals(0, target.cropRight)
        assertEquals(30, target.size)
        assertEquals(1f, target.zoom)
        val added = shared.player(shared.addPlayer(PlayerType.STASH_DLNA))
        assertTrue(added.showRatingOverlay)
        fields.forEach { join(added, it) }
        assertFalse(added.showRatingOverlay)
        assertTrue(added.flipHorizontal)
        assertFalse(added.flipVertical)
        assertEquals(-180, added.rotation)
        assertEquals(73, added.opacity)
        assertEquals(32, added.softnessEdges.value("edgeSoftnessTop"))
        assertEquals(Edges(0), added.softnessEdges.effective)
        shared.setLink(source, "rotation", false)
        source.fadeFalloff = 65
        join(source, "fadeFalloffTop")
        join(target, "fadeFalloffTop")
        assertEquals(65, target.falloffEdges.value("fadeFalloffTop"))
        assertEquals(50, target.falloffEdges.value("fadeFalloffRight"))
        assertEquals(32, target.softnessEdges.effective.top)
        assertFalse("rotation" in source.linkedFields)
        assertTrue("rotation" in added.linkedFields)
    }

    @Test fun originalStashTabAndHistoryBecomeDlnaOnly() {
        context.getSharedPreferences("player_1", Context.MODE_PRIVATE).edit()
            .putString("type", "STASH").putString("name", "Living room").commit()
        context.getSharedPreferences("playback", Context.MODE_PRIVATE).edit()
            .putInt("settingsSchemaVersion", 1)
            .putString("recentUrls.STASH", """["tags/7"]""")
            .putString("recentUrlNames.STASH", """{"tags/7":"Seven"}""").commit()
        assertEquals(PlayerType.STASH_DLNA, shared.player("1").type)
        assertEquals("Living room", shared.player("1").name)
        val dlna = shared.history(PlayerType.STASH_DLNA)
        assertEquals(listOf("tags/7"), dlna.recentUrls)
        assertEquals("Seven", dlna.recentUrlNames.getString("tags/7"))
        assertTrue(shared.history(PlayerType.STASH_API).recentUrls.isEmpty())
    }

    @Test fun playersPersistIndependentSettingsAndShareServerAndHistory() {
        val first = shared.player("1")
        assertEquals(listOf("1"), shared.playerIds)
        val id = shared.addPlayer()
        assertEquals(listOf("1", "2"), PlaybackSettings(context).playerIds)
        val second = shared.player(id)
        first.volume = 12
        first.saveLayout(Position.TOP_LEFT, 45, 1.5f)
        first.sorting = PlaylistSort.NAME
        first.repeatOne = true
        shared.upnpServer = "http://first.test"
        first.saveNetworkCacheMs(5000)
        first.lastPlayedUrl = "https://first.test/video"
        shared.history(PlayerType.DEFAULT).recordPlayedUrl("https://first.test/video")
        second.volume = 78
        second.saveLayout(Position.BOTTOM_LEFT, 25, 2f)
        shared.upnpServer = "http://second.test"
        second.saveNetworkCacheMs(2000)
        second.lastPlayedUrl = "https://second.test/video"
        shared.history(PlayerType.DEFAULT).recordPlayedUrl("https://second.test/video")
        shared.history(PlayerType.DEFAULT).nameRecentUrl("https://first.test/video", "Shared name")
        val reopened = shared.player("1")
        assertEquals(12, reopened.volume)
        assertEquals(45, reopened.size)
        assertEquals(1.5f, reopened.zoom)
        assertEquals(Position.TOP_LEFT, reopened.position)
        assertEquals(PlaylistSort.NAME, reopened.sorting)
        assertTrue(reopened.repeatOne)
        assertEquals("http://second.test", shared.upnpServer)
        assertEquals(2000, second.networkCacheMs)
        assertEquals(5000, reopened.networkCacheMs)
        assertEquals("https://first.test/video", reopened.lastPlayedUrl)
        assertEquals("https://second.test/video", second.lastPlayedUrl)
        assertEquals(78, shared.player("2").volume)
        assertEquals(PlaylistSort.DEFAULT, second.sorting)
        assertFalse(second.repeatOne)
        assertEquals("Shared name", shared.history(PlayerType.DEFAULT).recentUrlNames.getString("https://first.test/video"))
    }

    @Test fun editingBeforeEnablingPerEdgePreservesTheEditWithoutChangingProcessing() {
        val player = shared.player("1")
        player.fadeFalloff = 38
        player.falloffEdges.update(mapOf("fadeFalloffLeft" to "76"))
        assertEquals(Edges(38), player.falloffEdges.effective)
        val reopened = shared.player("1")
        reopened.falloffEdges.update(mapOf("fadeFalloffAdvanced" to "true"))
        assertEquals(Edges(38, 38, 76, 38), reopened.falloffEdges.effective)
        reopened.falloffEdges.update(mapOf("fadeFalloffAdvanced" to "false"))
        assertEquals(Edges(38), reopened.falloffEdges.effective)
    }

    @Test fun newPlayersUseFreePositionsAndDeletedPositionsCanBeReused() {
        val settings = shared
        repeat(8) { settings.addPlayer() }
        assertEquals(Position.entries.filter { it.column % 2 == 0 }.toSet(), settings.reservedPositions())
        repeat(6) { settings.addPlayer(PlayerType.entries[it]) }
        val positions = settings.playerIds.map { settings.player(it).position }
        assertEquals(15, positions.toSet().size)
        assertThrows(NoSuchElementException::class.java) { settings.addPlayer() }
        assertEquals(15, settings.playerIds.size)
        assertEquals(positions, PlaybackSettings(context).playerIds.map { PlaybackSettings(context).player(it).position })
        val released = settings.player("2").position
        settings.removePlayer("2")
        assertEquals(released, settings.player(settings.addPlayer()).position)
        val stopped = settings.player("15")
        stopped.positionReleased = true
        assertEquals(stopped.position, settings.player(settings.addPlayer()).position)
    }

    @Test fun upgradeMigratesExistingSinglePlayerSettingsWithoutReentry() {
        context.getSharedPreferences("playback", Context.MODE_PRIVATE).edit()
            .putString("upnpServer", "http://saved-server.test:9999")
            .putInt("networkCacheMs", 7000).putInt("volume", 23)
            .putString("sorting", "NAME").putString("lastPlayedUrl", "https://stash.test/performers/1")
            .putString("recentUrls", "[\"https://stash.test/performers/1\"]").commit()
        val settings = shared.player("1")
        assertEquals("http://saved-server.test:9999", shared.upnpServer)
        assertEquals(7000, settings.networkCacheMs)
        assertEquals(23, settings.volume)
        assertEquals(PlaylistSort.NAME, settings.sorting)
        assertEquals("https://stash.test/performers/1", settings.lastPlayedUrl)
        assertEquals("upnp://saved-server.test:9999/ctl?ObjectID=performers/1",
            StashDlnaVideoProvider.resolveUrl(settings.lastPlayedUrl, shared.upnpServer))
        shared.history(PlayerType.DEFAULT).importLegacy()
        assertEquals(listOf(settings.lastPlayedUrl), shared.history(PlayerType.DEFAULT).recentUrls)
        shared.addPlayer()
        assertEquals("http://saved-server.test:9999", shared.upnpServer)
    }

    @Test fun upgradeThrough012RestoresMissingServerWithoutOverwritingNewPlayerSettings() {
        context.getSharedPreferences("playback", Context.MODE_PRIVATE).edit()
            .putString("players", "[\"1\",\"2\"]").putInt("nextPlayerId", 3)
            .putString("upnpServer", "http://saved-server.test:9999")
            .putInt("volume", 23).putInt("networkCacheMs", 7000).commit()
        context.getSharedPreferences("player_1", Context.MODE_PRIVATE).edit()
            .putInt("volume", 81).putInt("size", 45).commit()
        context.getSharedPreferences("player_2", Context.MODE_PRIVATE).edit()
            .putString("upnpServer", "http://second.test").commit()
        val settings = shared.player("1")
        assertEquals("http://saved-server.test:9999", shared.upnpServer)
        assertEquals(7000, settings.networkCacheMs)
        assertEquals(81, settings.volume)
        assertEquals(45, settings.size)
        assertEquals("http://saved-server.test:9999", shared.upnpServer)
        shared.upnpServer = "http://changed.test"
        settings.saveNetworkCacheMs(2000)
        assertEquals("http://changed.test", PlaybackSettings(context).upnpServer)
        shared.removePlayer("1")
        assertEquals("http://changed.test", PlaybackSettings(context).upnpServer)
        assertEquals(listOf("2"), PlaybackSettings(context).playerIds)
    }

    @Test fun upgradeKeepsAnAlreadyReenteredServer() {
        context.getSharedPreferences("playback", Context.MODE_PRIVATE).edit()
            .putString("upnpServer", "http://old.test").commit()
        context.getSharedPreferences("player_1", Context.MODE_PRIVATE).edit()
            .putString("upnpServer", "http://new.test").commit()
        assertEquals("http://new.test", shared.upnpServer)
        assertEquals("http://new.test", PlaybackSettings(context).upnpServer)
        PlaybackSettings(context).upnpServer = "http://latest.test"
        assertEquals("http://latest.test", shared.upnpServer)
    }

    @Test fun deletionKeepsOtherPlayersAndHistoryAndAllowsAnEmptyCollection() {
        val first = shared.player("1")
        val secondId = shared.addPlayer()
        val second = shared.player(secondId)
        first.volume = 12
        second.volume = 78
        second.lastPlayedUrl = "https://shared.test/video"
        shared.history(PlayerType.DEFAULT).recordPlayedUrl("https://shared.test/video")
        shared.removePlayer(secondId)
        assertEquals(listOf("1"), shared.playerIds)
        assertEquals(12, first.volume)
        assertThrows(NoSuchElementException::class.java) { shared.player(secondId) }
        assertEquals(listOf("https://shared.test/video"), shared.history(PlayerType.DEFAULT).recentUrls)
        shared.removePlayer("1")
        assertEquals(emptyList<String>(), PlaybackSettings(context).playerIds)
        assertEquals("3", shared.addPlayer())
        assertEquals(listOf("3"), PlaybackSettings(context).playerIds)
    }

    @Test fun newInstallationHasNoHistory() {
        assertEquals(emptyList<String>(), PlaybackSettings(context).history(PlayerType.DEFAULT).recentUrls)
    }

    @Test fun displayNamesPersistWithoutChangingUrlsOrHistoryOrder() {
        val first = "https://media.test/video?q=one&name=\"A\""
        val second = "performer:Example"
        val settings = shared.player("1")
        settings.lastPlayedUrl = first
        shared.history(PlayerType.DEFAULT).recordPlayedUrl(first)
        settings.lastPlayedUrl = second
        shared.history(PlayerType.DEFAULT).recordPlayedUrl(second)
        shared.history(PlayerType.DEFAULT).nameRecentUrl(first, "My favourites ç‰‡")
        val reopened = shared.player("1")
        assertEquals("My favourites ç‰‡", shared.history(PlayerType.DEFAULT).recentUrlNames.getString(first))
        assertEquals(listOf(second, first), shared.history(PlayerType.DEFAULT).recentUrls)
        assertEquals(second, reopened.lastPlayedUrl)
        reopened.lastPlayedUrl = first
        shared.history(PlayerType.DEFAULT).recordPlayedUrl(first)
        assertEquals("My favourites ç‰‡", PlaybackSettings(context).history(PlayerType.DEFAULT).recentUrlNames.getString(first))
        assertEquals(first, reopened.lastPlayedUrl)
        shared.history(PlayerType.DEFAULT).nameRecentUrl(first, "Renamed")
        assertEquals("Renamed", PlaybackSettings(context).history(PlayerType.DEFAULT).recentUrlNames.getString(first))
        shared.history(PlayerType.DEFAULT).nameRecentUrl(first, "")
        assertFalse(PlaybackSettings(context).history(PlayerType.DEFAULT).recentUrlNames.has(first))
        assertEquals(listOf(first, second), shared.history(PlayerType.DEFAULT).recentUrls)
    }

    @Test fun deletingRecentUrlPersistsWithoutChangingPlayback() {
        val first = "https://media.test/first"
        val second = "https://media.test/second"
        shared.history(PlayerType.DEFAULT).recordPlayedUrl(first)
        shared.history(PlayerType.DEFAULT).recordPlayedUrl(second)
        shared.history(PlayerType.DEFAULT).nameRecentUrl(first, "First")
        shared.history(PlayerType.DEFAULT).nameRecentUrl(second, "Second")
        shared.player("1").lastPlayedUrl = first

        shared.history(PlayerType.DEFAULT).removeRecentUrl(first)

        val reopened = PlaybackSettings(context)
        assertEquals(listOf(second), reopened.history(PlayerType.DEFAULT).recentUrls)
        assertFalse(reopened.history(PlayerType.DEFAULT).recentUrlNames.has(first))
        assertEquals("Second", reopened.history(PlayerType.DEFAULT).recentUrlNames.getString(second))
        assertEquals(first, reopened.player("1").lastPlayedUrl)
    }

    @Test fun volumePersistsAcrossSettingsInstancesIncludingMute() {
        assertEquals(50, shared.player("1").volume)
        shared.player("1").volume = 23
        val reopened = shared.player("1")
        assertEquals(23, reopened.volume)
        shared.upnpServer = "http://server.test"
        reopened.saveNetworkCacheMs(5000)
        reopened.lastPlayedUrl = "https://media.test/video.mp4"
        shared.history(PlayerType.DEFAULT).recordPlayedUrl("https://media.test/video.mp4")
        assertEquals(23, shared.player("1").volume)
        reopened.volume = 0
        assertEquals(0, shared.player("1").volume)
    }

    @Test fun historyPersistsAcrossSettingsInstancesAndReplayMovesUrlToFront() {
        val settings = shared.player("1")
        val first = "https://media.test/video?q=one&name=\"A\"#ç‰‡"
        val second = "performer:Example"
        shared.upnpServer = "http://server.test"
        settings.saveNetworkCacheMs(5000)
        settings.lastPlayedUrl = first
        shared.history(PlayerType.DEFAULT).recordPlayedUrl(first)
        settings.lastPlayedUrl = second
        shared.history(PlayerType.DEFAULT).recordPlayedUrl(second)
        assertEquals(listOf(second, first), PlaybackSettings(context).history(PlayerType.DEFAULT).recentUrls)
        shared.player("1").lastPlayedUrl = first
        shared.history(PlayerType.DEFAULT).recordPlayedUrl(first)

        val reopened = shared.player("1")
        assertEquals(listOf(first, second), shared.history(PlayerType.DEFAULT).recentUrls)
        assertEquals(first, reopened.lastPlayedUrl)
        assertEquals("http://server.test", shared.upnpServer)
        assertEquals(5000, reopened.networkCacheMs)
        shared.upnpServer = "http://new-server.test"
        reopened.saveNetworkCacheMs(3000)
        assertEquals(listOf(first, second), PlaybackSettings(context).history(PlayerType.DEFAULT).recentUrls)
    }
}
