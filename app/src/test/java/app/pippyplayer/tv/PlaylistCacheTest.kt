package app.pippyplayer.tv

import android.app.Application
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlaylistCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val entries = listOf(PlaylistEntry("https://media.test/a", "Name ç‰‡", 42.5, "video/mp4"))

    @Test fun diskCacheSurvivesNewInstancesAndExpiresAtConfiguredDuration() = runBlocking {
        val directory = folder.newFolder()
        var time = 0L
        var requests = 0
        val fetch: (String) -> LoadedPlaylist = { requests++; LoadedPlaylist(entries, true) }
        val first = PlaylistCache(directory, PlayerType.STASH_DLNA, fetch) { time }
        assertEquals(entries, first.load("performers/1", "http://server.test:1338", 2))
        val reopened = PlaylistCache(directory, PlayerType.STASH_DLNA, fetch) { time }
        time = 7_199_999
        assertEquals(entries, reopened.load("https://stash.test/performers/1/scenes", "http://server.test:1338", 2))
        assertEquals(1, requests)
        time = 7_200_000
        assertEquals(entries, reopened.load("performers/1", "http://server.test:1338", 2))
        assertEquals(2, requests)
        reopened.load("performers/1", "http://another.test:1338", 2)
        assertEquals(3, requests)
    }

    @Test fun targetedExpiryAndSixHourDefaultApplyToMemoryAndDisk() = runBlocking {
        val hours = PlaybackSettings(RuntimeEnvironment.getApplication()).playlistCacheHours
        assertEquals(6, hours)
        for (type in listOf(PlayerType.STASH_API, PlayerType.STASH_DLNA)) {
            var time = 0L
            val directory = folder.newFolder()
            var requests = 0
            val fetch: (String) -> LoadedPlaylist = {
                LoadedPlaylist(listOf(PlaylistEntry("http://media.test/" + ++requests, null, sceneId = "7")), true)
            }
            fun cache() = PlaylistCache(directory, type, fetch) { time }
            val server = "http://server.test"
            val a = "$server/performers/1/scenes"
            val b = "$server/performers/2/scenes"
            val first = cache().load(a, server, hours)
            val other = cache().load(b, server, hours)
            time = 1000L
            cache().expire(a, server)
            val fresh = cache().load(a, server, hours)
            assertNotEquals(first, fresh)
            time = 21_599_999L
            assertEquals(other, cache().load(b, server, hours))
            assertEquals(3, requests)
            time++
            assertNotEquals(other, cache().load(b, server, hours))
            assertEquals(fresh, cache().load(a, server, hours))
            assertEquals(4, requests)
            cache().clear()
            assertNotEquals(fresh, cache().load(a, server, hours))
        }
    }

    @Test fun concurrentPlayersShareOneFetch() = runBlocking {
        val directory = folder.newFolder()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val requests = AtomicInteger()
        val fetch: (String) -> LoadedPlaylist = {
            requests.incrementAndGet()
            entered.countDown()
            release.await()
            LoadedPlaylist(entries, true)
        }
        val first = async(Dispatchers.Default) { PlaylistCache(directory, PlayerType.DEFAULT, fetch).load("http://media.test/list.m3u", "", 24) }
        withContext(Dispatchers.IO) { entered.await() }
        val waiting = SourceRequest { url, server, _ ->
            PlaylistCache(directory, PlayerType.DEFAULT, fetch).load(url, server, 24)
        }
        var committed = false
        val cancelled = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            waiting.load("http://media.test/list.m3u", "", "waiting") { committed = true }
        }
        assertTrue(waiting.loading)
        waiting.cancel()
        cancelled.join()
        assertFalse(waiting.loading)
        assertTrue(cancelled.isCancelled)
        assertFalse(committed)
        val second = async(Dispatchers.Default) { PlaylistCache(directory, PlayerType.DEFAULT, fetch).load("http://media.test/list.m3u", "", 24) }
        release.countDown()
        assertEquals(entries, first.await())
        assertEquals(entries, second.await())
        assertEquals(1, requests.get())
    }

    @Test fun clearDuringFetchDoesNotRepopulateCacheOrTouchSavedState() = runBlocking {
        val directory = folder.newFolder()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val cache = PlaylistCache(directory, PlayerType.DEFAULT, {
            entered.countDown()
            release.await()
            LoadedPlaylist(entries, true)
        })
        val shared = PlaybackSettings(RuntimeEnvironment.getApplication())
        shared.upnpServer = "http://saved.test"
        shared.playlistCacheHours = 5
        shared.history(PlayerType.DEFAULT).recordPlayedUrl("http://saved.test/list")
        shared.history(PlayerType.DEFAULT).nameRecentUrl("http://saved.test/list", "Saved name")
        val history = shared.history(PlayerType.DEFAULT).recentUrls
        val names = shared.history(PlayerType.DEFAULT).recentUrlNames.toString()
        val players = shared.playerIds
        val pending = async(Dispatchers.Default) { cache.load("http://media.test/list.m3u", "", 24) }
        withContext(Dispatchers.IO) { entered.await() }
        cache.clear()
        release.countDown()
        assertEquals(entries, pending.await())
        assertTrue(directory.listFiles()!!.isEmpty())
        assertEquals("http://saved.test", shared.upnpServer)
        assertEquals(5, PlaybackSettings(RuntimeEnvironment.getApplication()).playlistCacheHours)
        assertEquals(history, shared.history(PlayerType.DEFAULT).recentUrls)
        assertEquals(names, shared.history(PlayerType.DEFAULT).recentUrlNames.toString())
        assertEquals(players, shared.playerIds)
    }

    @Test fun zeroDurationAndNonPlaylistSourcesDoNotCacheAndClearForcesRefetch() = runBlocking {
        val directory = File(folder.root, "cache")
        var requests = 0
        val cache = PlaylistCache(directory, PlayerType.DEFAULT, { requests++; LoadedPlaylist(entries, true) })
        repeat(2) { cache.load("http://media.test/list.m3u", "", 0) }
        assertEquals(2, requests)
        assertFalse(directory.exists())
        repeat(2) { cache.load("http://media.test/list.m3u", "", 24) }
        assertEquals(3, requests)
        cache.clear()
        cache.load("http://media.test/list.m3u", "", 24)
        assertEquals(4, requests)
        val direct = PlaylistCache(directory, PlayerType.DEFAULT, { requests++; LoadedPlaylist(entries, false) })
        repeat(2) { direct.load("http://media.test/video", "", 24) }
        assertEquals(6, requests)
    }
}
