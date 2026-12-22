package app.pippyplayer.tv

import android.app.Application
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.json.JSONObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerRuntimeTest {
    @Test fun audioOverridesPersistWithoutChangingNormalVolumeOrOtherPlayers() {
        val shared = PlaybackSettings(context)
        val a = PlayerRuntime(context, "1", shared, resources)
        val b = PlayerRuntime(context, shared.addPlayer(), shared, resources)
        a.configureAudio(mapOf("detectMusic" to "true", "musicVolume" to "6", "talkingVolume" to "39"))
        a.configureAudio(mapOf("detectTalking" to "true", "talkingConfidence" to "62"))
        assertEquals(AudioRules(true, 30, 6, true, 62, 39), PlayerSettings(context, "1").audioRules)
        assertEquals(50, a.snapshot().getInt("volume"))
        assertEquals(AudioRules(), b.settings.audioRules)
        a.release()
        b.release()
    }

    @Test fun linkedRequestsUseTheIntersectionOfBothPlayersFields() {
        val shared = PlaybackSettings(context)
        val a = PlayerRuntime(context, "1", shared, resources)
        val b = PlayerRuntime(context, shared.addPlayer(), shared, resources)
        val c = PlayerRuntime(context, shared.addPlayer(), shared, resources)
        fun link(runtime: PlayerRuntime, field: String) {
            runtime.applyLinks(shared.setLink(runtime.settings, field, true))
        }
        a.configure(null, null, null, null, offsetY = 10)
        b.configure(null, 35, null, null, offsetY = 25)
        c.configure(null, 45, null, null, offsetY = 40)
        link(a, "offsetY")
        link(b, "offsetY")
        link(b, "size")
        link(c, "size")
        link(a, "zoom")
        assertEquals(10, b.settings.offsetY)
        assertEquals(35, c.settings.size)
        b.configure(null, 52, 1.4f, null, offsetY = 15)
        val updates = shared.linkedChanges(b.settings, setOf("size", "zoom", "offsetY"))
        a.applyLinks(updates)
        c.applyLinks(updates)
        assertEquals(15, a.settings.offsetY)
        assertEquals(30, a.settings.size)
        assertEquals(1f, a.settings.zoom)
        assertEquals(40, c.settings.offsetY)
        assertEquals(52, c.snapshot().getInt("size"))
        assertEquals("size", c.snapshot().getJSONArray("linkedFields").getString(0))
        listOf(a, b, c).forEach { it.release() }
    }

    @Test fun overlaysKeepSeparateAppearanceAcrossRestartAndLeaveTheWindowAlone() {
        val shared = PlaybackSettings(context)
        val runtime = PlayerRuntime(context, "1", shared, resources)
        val position = runtime.position
        fun slot(view: View) = (view.layoutParams as FrameLayout.LayoutParams).gravity
        assertEquals(Gravity.BOTTOM or Gravity.END, slot(runtime.stars))
        assertEquals(Gravity.TOP or Gravity.END, slot(runtime.speedLabel))
        assertTrue(runtime.settings.showSpeedOverlay)
        runtime.configure(null, null, null, null, opacity = 50)
        for (index in 1..9) {
            runtime.configureOverlays(index, 50, 10 - index, 0, true)
            val x = listOf(Gravity.START, Gravity.CENTER_HORIZONTAL, Gravity.END)
            val y = listOf(Gravity.TOP, Gravity.CENTER_VERTICAL, Gravity.BOTTOM)
            assertEquals(x[(index-1)%3] or y[(index-1)/3], slot(runtime.stars))
            assertEquals(x[(9-index)%3] or y[(9-index)/3], slot(runtime.speedLabel))
        }
        assertEquals(position, runtime.position)
        assertEquals(0.5f, runtime.layout.alpha)
        assertEquals(0.34f, runtime.stars.alpha)
        assertEquals(0f, runtime.speedLabel.alpha)
        runtime.player.setPlaybackSpeed(2.5f)
        runtime.configureOverlays(5, null, 7, 100, false)
        assertEquals(View.GONE, runtime.speedLabel.visibility)
        runtime.configureOverlays(null, null, null, null, true)
        assertEquals(View.VISIBLE, runtime.speedLabel.visibility)
        assertEquals(2.5f, runtime.player.playbackParameters.speed)
        runtime.configureOverlays(null, null, null, null, false)
        runtime.release()
        val restored = PlayerRuntime(context, "1", shared, resources)
        assertFalse(restored.settings.showSpeedOverlay)
        assertTrue(restored.settings.showRatingOverlay)
        assertEquals(Gravity.CENTER, slot(restored.stars))
        assertEquals(Gravity.BOTTOM or Gravity.START, slot(restored.speedLabel))
        assertEquals(0.34f, restored.stars.alpha)
        assertEquals(0.68f, restored.speedLabel.alpha)
        restored.release()
    }

    @Test fun savedSpeedDelaysMigrateOnceFromWholeSeconds() {
        context.getSharedPreferences("player_1", Context.MODE_PRIVATE).edit()
            .putInt("absentDelay", 0).putInt("secondDelay", 8).commit()
        val settings = PlaybackSettings(context).player("1")
        assertEquals(0L, settings.absentDelayMs)
        assertEquals(8000L, settings.secondDelayMs)
        settings.secondDelayMs = 1500
        assertEquals(1500L, PlaybackSettings(context).player("1").secondDelayMs)
    }

    @Test fun faceSpeedPreferencesAreLocalAndSeparateFromManualSpeed() {
        val shared = PlaybackSettings(context)
        val runtime = PlayerRuntime(context, "1", shared, resources)
        val other = shared.player(shared.addPlayer())
        runtime.setSpeed(1.25f)
        runtime.configureFaceSpeed(true, 1.5f, 500)
        runtime.configureSecondSpeed(true, 6f, 1500)
        val saved = PlaybackSettings(context).player("1")
        assertTrue(saved.faceSpeedEnabled)
        assertEquals(1.5f, saved.absentSpeed)
        assertEquals(500L, saved.absentDelayMs)
        assertEquals(0.5, runtime.snapshot().getDouble("absentDelay"), 0.0)
        assertTrue(saved.secondSpeedEnabled)
        assertEquals(6f, saved.secondSpeed)
        assertEquals(1500L, saved.secondDelayMs)
        assertEquals(1.5, runtime.snapshot().getDouble("secondDelay"), 0.0)
        assertFalse(other.secondSpeedEnabled)
        assertEquals(3f, other.secondSpeed)
        assertEquals(5000L, other.secondDelayMs)
        assertFalse(other.faceSpeedEnabled)
        assertEquals(2f, other.absentSpeed)
        assertEquals(1000L, other.absentDelayMs)
        assertEquals(1.25, runtime.snapshot().getDouble("speed"), 0.0)
        assertEquals(1.25, runtime.snapshot().getDouble("effectiveSpeed"), 0.0)
        runtime.release()
    }

    @Test fun crossfadeOwnsOnlyTheEligibleSuccessorAndRespectsManualNavigation() {
        val shared = PlaybackSettings(context)
        val runtime = PlayerRuntime(context, "1", shared, resources)
        val other = shared.player(shared.addPlayer())
        runtime.configure(null, null, null, null, opacity = 50)
        runtime.setLoopPlaylist(false)
        runtime.queue.load(List(4) { PlaylistEntry("http://127.0.0.1:1/$it.mp4", "$it",
            rating100 = if (it == 1) 20 else 100) }, 1)
        runtime.loadQueue()
        assertFalse(runtime.snapshot().getBoolean("crossfade"))
        assertEquals(2, runtime.player.mediaItemCount)
        runtime.setCrossfade(true)
        assertEquals(1, runtime.player.mediaItemCount)
        assertFalse(other.crossfade)
        assertTrue(PlaybackSettings(context).player("1").crossfade)
        assertFalse(runtime.settings.loopPlaylist)
        assertEquals(0.5f, runtime.layout.alpha)
        runtime.next()
        assertEquals("2", runtime.player.currentMediaItem!!.mediaId)
        runtime.previous()
        assertEquals("0", runtime.player.currentMediaItem!!.mediaId)
        runtime.setCrossfade(false)
        assertEquals(2, runtime.player.mediaItemCount)
        assertEquals("2", runtime.player.getMediaItemAt(1).mediaId)
        runtime.setCrossfade(true)
        runtime.jump(2)
        runtime.finishPlaylist()
        assertEquals(0, runtime.queue.count)
        assertTrue(runtime.settings.positionReleased)
        runtime.release()
    }

    @Test fun navigationDropsTemporaryFramingAndPreservesManualZoom() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        runtime.settings.centeringSeconds = 0f
        runtime.configure(null, null, 1.2f, null, panX = 50, autoCenter = true)
        runtime.queue.load(List(2) { PlaylistEntry("http://media.test/$it.mp4", null) })
        runtime.loadQueue()
        assertTrue(runtime.player.pauseAtEndOfMediaItems)
        val surface = runtime.videoSurface
        val manualX = surface.translationX
        val edge = android.graphics.RectF(.8f, .4f, .9f, .6f)
        runtime.follow(edge)
        assertTrue(surface.scaleX > 2f)
        runtime.next()
        assertFalse(runtime.player.pauseAtEndOfMediaItems)
        assertNotNull(runtime.picture.foreground)
        assertEquals(1.2f, surface.scaleX)
        assertEquals(manualX, surface.translationX)
        runtime.follow(edge)
        runtime.previous()
        assertEquals(1.2f, surface.scaleX)
        assertEquals(50, runtime.settings.panX)
        runtime.release()
    }

    @Test fun replacingVideoInvalidatesSamplesUntilFirstFrame() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        val entry = PlaylistEntry("http://media.test/first.mp4", null)
        runtime.queue.load(listOf(entry))
        runtime.loadQueue()
        val generation = runtime.frameGeneration
        runtime.queue.load(listOf(PlaylistEntry("http://media.test/second.mp4", null)))
        runtime.loadQueue()
        assertNotEquals(generation, runtime.frameGeneration)
        assertFalse(runtime.frameReady)
        runtime.release()
    }

    @Test fun mismatchRequiresConsecutiveSamplesWithoutAnyMatch() {
        val timer = MismatchTimer()
        fun sample(time: Long, vararg distances: Double) = timer.sample(time, distances.toList(), 0.55, 3000)
        assertNull(sample(0, 0.9))
        assertNull(sample(2999, 0.8, 0.55))
        assertNull(sample(3000, 0.9))
        assertNull(sample(4900))
        assertNull(sample(5000, 0.8))
        assertNull(sample(7900, 0.7, 0.9))
        assertEquals(3000L, sample(8000, 0.551))
    }

    @Test fun unmatchedAdvanceFollowsFiltersAndNeverRestartsASingleItem() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        runtime.settings.loopPlaylist = true
        val tagged = mapOf("a" to "A")
        val entries = listOf(80, 20, 100, 60).mapIndexed { i, rating ->
            PlaylistEntry("http://media.test/$i.mp4", null, rating100 = rating, tags = if (i == 2) emptyMap() else tagged)
        }
        runtime.queue.load(entries, 1)
        runtime.queue.filterTag("a", false)
        runtime.loadQueue()
        runtime.skipUnmatched(3000)
        assertEquals(entries.last(), runtime.queue.current)
        runtime.skipUnmatched(3000)
        assertEquals(entries.first(), runtime.queue.current)
        runtime.settings.loopPlaylist = false
        runtime.jump(1)
        runtime.skipUnmatched(3000)
        assertFalse(runtime.player.playWhenReady)
        assertEquals(entries.last(), runtime.queue.current)
        runtime.settings.loopPlaylist = true
        runtime.queue.load(entries.take(1))
        runtime.loadQueue()
        runtime.skipUnmatched(3000)
        assertFalse(runtime.player.playWhenReady)
        runtime.release()
    }

    @Test fun savedFaceIsPrivatePerPlayerAndSurvivesReopening() {
        val shared = PlaybackSettings(context)
        val first = PlayerRuntime(context, "1", shared, resources)
        val reference = FaceReference(Recognition.MOBILE, Embedding("version/rgb", floatArrayOf(1f,0f)))
        assertEquals(3, first.face.skipDelay)
        first.face.enableSkip(true)
        assertFalse(first.face.skipEnabled)
        first.face.setDelay(5)
        first.face.save(reference)
        first.face.enableSkip(true)
        first.release()
        val restored = PlayerRuntime(context, "1", shared, resources)
        val other = PlayerRuntime(context, shared.addPlayer(PlayerType.DEFAULT), shared, resources)
        assertEquals(0.0, restored.face.reference!!.vector.distance(reference.vector), 1e-6)
        assertEquals(Recognition.MOBILE, restored.face.reference!!.encoder)
        assertNull(other.face.reference)
        assertFalse(other.face.skipEnabled)
        assertTrue(restored.face.skipEnabled)
        assertEquals(5, restored.face.skipDelay)
        val state = restored.snapshot().getJSONObject("face")
        assertTrue(state.getBoolean("saved"))
        assertFalse(state.toString().contains("version/rgb"))
        val replacement = FaceReference(Recognition.MOBILE, Embedding("version/rgb", floatArrayOf(0f,1f)))
        restored.face.save(replacement)
        assertEquals(replacement, restored.face.reference)
        restored.face.save(null)
        assertFalse(restored.face.skipEnabled)
        assertEquals(5, restored.face.skipDelay)
        assertNull(restored.face.reference)
        restored.face.save(reference.copy(preview = "crop"))
        val previewId = restored.face.snapshot().getString("preview")
        assertEquals("crop", restored.face.preview(previewId))
        restored.release()
        shared.removePlayer("1")
        assertNull(restored.face.preview(previewId))
        other.release()
    }
    @Test fun playbackErrorsRespectPolicyManualNavigationAndTranscodeLimit() {
        val shared = PlaybackSettings(context)
        val runtime = PlayerRuntime(context, "1", shared, resources)
        val loop = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        val stream = "http://127.0.0.1:1/video.m3u8"
        runtime.queue.load(List(3) { PlaylistEntry("http://127.0.0.1:1/$it.mp4", null, transcodeUri = stream) })
        runtime.loadQueue()
        runtime.scheduleErrorAction()
        loop.idleFor(3, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(0, runtime.queue.index)
        shared.playbackErrors = PlaybackErrorAction.NEXT
        runtime.scheduleErrorAction()
        loop.idleFor(2999, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(0, runtime.queue.index)
        loop.idleFor(1, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(1, runtime.queue.index)
        runtime.scheduleErrorAction()
        runtime.previous()
        loop.idleFor(3, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(0, runtime.queue.index)
        shared.playbackErrors = PlaybackErrorAction.TRANSCODE
        runtime.scheduleErrorAction()
        loop.idle()
        assertEquals(stream, runtime.player.currentMediaItem!!.localConfiguration!!.uri.toString())
        runtime.scheduleErrorAction()
        loop.idle()
        assertEquals(1, DiagnosticLog.tail(context).lines().count { it.contains(" TRANSCODE mediaId=") })
        runtime.next()
        assertEquals(1, runtime.queue.index)
        shared.playbackErrors = PlaybackErrorAction.NEXT
        runtime.scheduleErrorAction()
        runtime.stop()
        loop.idleFor(3, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(0, runtime.queue.count)
        runtime.release()
    }

    @Test fun failedTagPageIsInTheRemoteLogWithoutPrivateData() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/graphql") { exchange ->
            val bytes = """{"errors":[{"message":"private SQL: no such table: performer_tags","path":["findScenes"]},{"message":"private detail","locations":[{"line":3,"column":9}],"extensions":{"code":"GRAPHQL_VALIDATION_FAILED"}}],"data":null}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val shared = PlaybackSettings(context)
        shared.stashServer = "http://127.0.0.1:${server.address.port}"
        val runtime = PlayerRuntime(context, shared.addPlayer(PlayerType.STASH_TAG), shared, resources)
        val failure = assertThrows(org.json.JSONException::class.java) {
            runBlocking { runtime.loadSource("42", "tag-test", selectionName = "private tag") }
        }
        assertEquals(failure.stackTraceToString(), runtime.sourceRequest.error)
        val logs = DiagnosticLog.tail(context).lines().filter { it.contains("request=tag-test") }.joinToString()
        assertTrue(logs.contains("player=${runtime.id} SOURCE begin request=tag-test type=STASH_TAG"))
        assertTrue(logs.contains("findScenes page=1 loaded=0"))
        assertTrue(logs.contains("http=200"))
        assertTrue(logs.contains("GraphQL errors=2"))
        assertTrue(logs.contains("""path=["findScenes"] reason=no such table: performer_tags"""))
        assertTrue(logs.contains("GraphQL error[1] locations="))
        assertTrue(logs.contains("code=GRAPHQL_VALIDATION_FAILED"))
        assertTrue(logs.contains("SOURCE failed error=org.json.JSONException"))
        assertTrue(logs.contains("StashApiVideoProvider"))
        assertFalse(logs.contains("private"))
        assertFalse(logs.contains("127.0.0.1"))
        runtime.release()
        server.stop(0)
    }

    @Test fun tagFilterKeepsOriginalOrderAndComposesWithRatings() {
        val items = listOf("A", "B", "A", "", "B").mapIndexed { i, tag ->
            PlaylistEntry("https://media.test/$i", null, rating100 = if (i == 0) 20 else null,
                tags = if (tag.isEmpty()) emptyMap() else mapOf(tag to tag))
        }
        val queue = PlaybackQueue()
        queue.load(items, 1)
        queue.filterTag("A", false)
        assertEquals(listOf("2"), queue.itemIds)
        queue.filterTag("A", true)
        assertEquals(listOf("1", "3", "4"), queue.itemIds)
        queue.filterTag("B", false)
        assertEquals(listOf("1", "4"), queue.itemIds)
        queue.filterTag("", true)
        assertEquals(listOf("1", "2", "3", "4"), queue.itemIds)
        queue.filterRatings(0, true)
        assertEquals(5, queue.count)
        queue.filterTag("A", true)
        queue.load(items.take(1))
        assertEquals("", queue.tagId)
        assertFalse(queue.excludeTag)
        queue.filterTag("A", true)
        assertFalse(queue.allSkipped)
        assertEquals(0, queue.count)
        queue.filterTag("", false)
        assertEquals(1, queue.count)
    }

    @Test fun ratingFilterRespectsOrderMissingRatingsLoopingAndThresholdChanges() {
        val items = listOf(20, null, 40, 20, 40, 80, 0).mapIndexed { index, score ->
            PlaylistEntry("http://media.test/$index", "$index", sceneId = "$index", rating100 = score)
        }
        val queue = PlaybackQueue()
        queue.load(items, 1)
        assertEquals(listOf("1", "2", "4", "5", "6"), queue.itemIds)
        queue.next()
        assertTrue(queue.filterRatings(2, true))
        assertEquals("5", queue.current.sceneId)
        assertEquals(listOf("1", "5", "6"), queue.itemIds)
        assertFalse(queue.filterRatings(0, true))
        assertEquals("5", queue.current.sceneId)
        queue.load(listOf(items[0], items[2]), 2)
        assertTrue(queue.allSkipped)
        assertEquals(0, queue.count)
        queue.filterRatings(0, true)
        assertEquals(2, queue.count)
        queue.select(1)
        queue.filterRatings(2, true)
        assertEquals(0, queue.count)
        queue.load(listOf(items[1], items[0]), 0)
        queue.next()
        queue.filterRatings(1, true)
        assertEquals("1", queue.current.sceneId)
        queue.load(listOf(items[1], items[0]), 0)
        queue.next()
        queue.filterRatings(1, false)
        assertEquals(0, queue.count)
    }

    @Test fun limitedScenesAreCachedByLimitAndRatedBeforePlayback() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = java.util.concurrent.CopyOnWriteArrayList<Int>()
        server.createContext("/graphql") { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().readText())
            val filter = body.getJSONObject("variables").getJSONObject("filter")
            requests.add(filter.getInt("per_page"))
            val clips = listOf(20, null, 40, 20, 100).mapIndexed { i, rating ->
                """{"id":"$i","rating100":$rating,"paths":{"stream":"/$i.mp4"},"files":[],"tags":[],"sceneStreams":[]}"""
            }.joinToString()
            val bytes = """{"data":{"findScenes":{"count":1000,"scenes":[$clips]}}}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val url = "http://127.0.0.1:" + server.address.port + "/performers/7/scenes"
        suspend fun load(limit: Int) = PlaylistCache(context, PlayerType.STASH_API, limit = limit).load(url, "", 24)
        val clips = load(3)
        assertEquals(listOf(20, null, 40), clips.map { it.rating100 })
        assertEquals(clips, load(3))
        assertEquals(5, load(5).size)
        assertEquals(listOf(3, 5), requests)
        server.stop(0)
    }

    @Test fun ratingsFollowThePlayingSceneAndOnlyWritesExpireTheQueueSource() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var fetches = 0
        var score = 60
        server.createContext("/graphql") { exchange ->
            val request = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            val variables = request.getJSONObject("variables")
            val data = if ("findScenes(" in request.getString("query")) {
                fetches++
                val clips = listOf(1, 2).joinToString { """{"id":"$it","title":null,"paths":{"stream":"/$it.mp4"},"files":[],"tags":[],"sceneStreams":[]}""" }
                """{"findScenes":{"count":2,"scenes":[$clips]}}"""
            } else {
                if (variables.has("rating")) score = variables.getInt("rating")
                val value = if (variables.getString("id") == "1") score else null
                """{"scene":{"rating100":$value}}"""
            }
            val bytes = """{"data":$data}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val settings = PlaybackSettings(context)
        val runtime = PlayerRuntime(context, settings.addPlayer(PlayerType.STASH_API), settings, resources)
        val url = "http://127.0.0.1:" + server.address.port + "/performers/7/scenes"
        suspend fun rating(id: String): JSONObject {
            val response = async(start = CoroutineStart.UNDISPATCHED) {
                runtime.rateScene(runtime.sourceRequest.revision, id, null)
            }
            val loop = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            val deadline = System.nanoTime() + 10_000_000_000L
            while (!response.isCompleted && System.nanoTime() < deadline) {
                loop.idle()
                kotlinx.coroutines.delay(5)
            }
            assertTrue(response.isCompleted)
            return response.await()
        }
        runtime.loadSource(url, "first")
        assertEquals(60, rating("1").getInt("rating100"))
        assertEquals("★★★", runtime.stars.text.toString())
        runtime.setRatingOverlay(false)
        assertEquals(View.GONE, runtime.stars.visibility)
        runtime.loadSource(url, "again")
        rating("1")
        assertEquals(1, fetches)
        assertEquals(View.GONE, runtime.stars.visibility)
        runtime.setRatingOverlay(true)
        assertEquals(View.VISIBLE, runtime.stars.visibility)
        assertEquals("★★★", runtime.stars.text.toString())
        val revision = runtime.sourceRequest.revision
        runtime.setSkipStars(0)
        for (stars in listOf(1, 5, 2, 0, 3)) {
            runtime.rateScene(revision, "1", stars)
            assertEquals("★".repeat(stars), runtime.stars.text.toString())
            assertEquals(stars != 0, runtime.stars.visibility == View.VISIBLE)
            assertEquals(revision, runtime.sourceRequest.revision)
            assertEquals(2, runtime.queue.count)
        }
        runtime.next()
        assertEquals(View.GONE, runtime.stars.visibility)
        assertTrue(rating("2").isNull("rating100"))
        assertEquals(View.GONE, runtime.stars.visibility)
        runtime.loadSource(url, "refresh")
        assertEquals(2, fetches)
        runtime.release()
        server.stop(0)
    }

    @Test fun uncachedRecentSelectionsReplayFreshScenesAcrossPlayersOfOnlyTheSameType() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = java.util.concurrent.CopyOnWriteArrayList<JSONObject>()
        var definitions = 0
        server.createContext("/graphql") { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            val variables = body.getJSONObject("variables")
            requests.add(variables)
            val data = if ("findSavedFilter(" in body.getString("query")) {
                val direction = if (++definitions == 1) "DESC" else "ASC"
                """{"findSavedFilter":{"find_filter":{"sort":"title","direction":"$direction"}}}"""
            } else {
                val ascending = variables.getJSONObject("filter").optString("direction") == "ASC"
                val titles = if (ascending) listOf("A", "B") else listOf("B", "A")
                // This tag has scenes only on its children.
                val tags = variables.optJSONObject("criteria")?.optJSONObject("NOT")?.optJSONObject("tags")
                val matches = titles.filter { tags == null || tags.optInt("depth") == -1 }
                val scenes = matches.joinToString { """{"id":"$it","title":"$it","tags":[],"sceneStreams":[],"paths":{"stream":"/$it.mp4"},"files":[]}""" }
                """{"findScenes":{"count":${matches.size},"scenes":[$scenes]}}"""
            }
            val bytes = """{"data":$data}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val shared = PlaybackSettings(context)
        shared.stashServer = "http://127.0.0.1:${server.address.port}"
        shared.playlistCacheHours = 0
        for (type in listOf(PlayerType.STASH_TAG, PlayerType.STASH_PERFORMER, PlayerType.STASH_SCENES)) {
            val firstId = shared.addPlayer(type)
            shared.player(firstId).sorting = PlaylistSort.NAME
            val first = PlayerRuntime(context, firstId, shared, resources)
            assertEquals(PlaylistSort.DEFAULT, first.queue.sorting)
            val secondId = shared.addPlayer(type)
            val saved = type == PlayerType.STASH_SCENES
            val source = if (saved) "42" else "42?sortby=title&sortdir=asc"
            if (!saved) first.loadSource("42?sortby=date&sortdir=desc", "old", selectionName = "Old")
            first.loadSource(source, "first", selectionName = "Sample")
            assertEquals(if (saved) listOf("B", "A") else listOf("A", "B"), first.queue.entries.map { it.title })
            assertTrue(first.snapshot().getBoolean("visible"))
            assertTrue(first.player.playWhenReady)
            first.history.recordSelection(source.replace("42", "43"), "Other")
            val second = PlayerRuntime(context, secondId, PlaybackSettings(context), resources)
            assertEquals(listOf(source.replace("42", "43"), source), second.history.recentUrls)
            assertEquals(2, second.history.recentUrlNames.length())
            val recent = second.history.recentUrls.last()
            requests.clear()
            second.loadSource(recent, "replay", selectionName = second.history.recentUrlNames.getString(recent))
            assertEquals(listOf("A", "B"), second.queue.entries.map { it.title })
            assertEquals("title", requests.last().getJSONObject("filter").getString("sort"))
            if (saved) assertEquals("42", requests.first().getString("id"))
            else {
                val field = (type.provider as StashCollection).field
                val criteria = requests.single().getJSONObject("criteria")
                val selection = if (type == PlayerType.STASH_TAG) criteria.getJSONObject("NOT") else criteria
                assertEquals("42", selection.getJSONObject(field).getJSONArray("value").getString(0))
            }
            assertEquals(listOf(source, source.replace("42", "43")), first.history.recentUrls)
            assertEquals("Sample", first.history.recentUrlNames.getString(source))
            second.history.removeRecentUrl(source)
            assertEquals(listOf(source.replace("42", "43")), first.history.recentUrls)
            assertFalse(PlaybackSettings(context).history(type).recentUrlNames.has(source))
            first.loadSource("42?sortby=random", "random", selectionName = "Sample")
            val filter = requests.last().getJSONObject("filter")
            assertTrue(filter.getString("sort").matches(Regex("random_[0-9]+")))
            assertFalse(filter.has("direction"))
            first.sort(PlaylistSort.NAME)
            assertEquals(listOf("B", "A"), first.queue.entries.map { it.title })
            first.release()
            second.release()
        }
        assertTrue(shared.history(PlayerType.DEFAULT).recentUrls.isEmpty())
        server.stop(0)
    }

    @Test fun favouritesPersistCurrentEntriesAcrossPlayersAndRetainMetadataAndSorting() = runBlocking {
        val shared = PlaybackSettings(context)
        val secondId = shared.addPlayer()
        val first = PlayerRuntime(context, "1", shared, resources)
        val second = PlayerRuntime(context, secondId, shared, resources)
        val a = PlaylistEntry("http://127.0.0.1:1/a.mp4", "Alpha", 12.0, "video/mp4")
        val b = PlaylistEntry("http://127.0.0.1:1/b.mp4", "Beta", 24.0, "video/mp4")
        first.queue.load(listOf(a, b))
        first.queue.select(1)
        first.favourite()
        first.favourite()
        assertTrue(PlaybackSettings(context).favourites.isEmpty())
        assertFalse(first.snapshot().getBoolean("favourite"))
        assertEquals(b, first.queue.current)
        first.favourite()
        second.queue.load(listOf(a))
        second.favourite()
        assertEquals(listOf(a, b), PlaybackSettings(context).favourites)
        assertTrue(first.snapshot().getBoolean("favourite"))
        second.sort(PlaylistSort.LENGTH_LONGEST)
        second.loadSource("favourites:", "faves", a.uri)
        assertEquals(listOf(b, a), second.queue.entries)
        assertEquals(a, second.queue.current)
        assertEquals(emptyList<String>(), shared.history(PlayerType.DEFAULT).recentUrls)
        second.previous()
        assertEquals(b, second.queue.current)
        second.settings.playlistLimit = 1
        second.loadSource("favourites:", "limited", b.uri)
        assertEquals(listOf(b), second.queue.entries)
        second.settings.playlistLimit = 750
        second.loadSource("favourites:", "all")
        shared.removeFavourite(b.uri)
        assertEquals(listOf(a), PlaybackSettings(context).favourites)
        assertFalse(first.snapshot().getBoolean("favourite"))
        // Loaded playlists keep their queue until explicitly selected again.
        assertEquals(2, second.queue.count)
        second.loadSource("favourites:", "reload")
        assertEquals(listOf(a), second.queue.entries)
        shared.removeFavourite(a.uri)
        second.loadSource("favourites:", "empty")
        assertEquals(0, second.queue.count)
        first.release()
        second.release()
    }

    @Test fun playRestoresLatestPlaylistPerPlayerOnlyOnRequest() = runBlocking {
        val shared = PlaybackSettings(context)
        val secondId = shared.addPlayer()
        val loads = mutableListOf<String>()
        fun create(id: String) = PlayerRuntime(context, id, PlaybackSettings(context), resources,
            sourceRequest = SourceRequest { url, _, _ ->
                loads.add(url)
                listOf(PlaylistEntry("http://127.0.0.1:1/$url.mp4", url))
            })
        val first = create("1")
        val second = create(secondId)
        first.play()
        assertTrue(loads.isEmpty())
        first.loadSource("one", "a")
        second.loadSource("two", "b")
        first.pause()
        first.play()
        assertEquals(listOf("one", "two"), loads)
        first.loadSource("changed", "c")
        first.stop()
        second.stop()
        first.play()
        assertEquals("changed", loads.last())
        assertEquals(0, second.queue.count)
        first.release()
        second.release()
        val restored = listOf(create("1"), create(secondId))
        assertTrue(restored.all { it.queue.count == 0 })
        loads.clear()
        restored.forEach { it.play() }
        assertEquals(listOf("changed", "two"), loads)
        restored.forEach { it.release() }
    }

    @Test fun globalHidePreservesIndividualVisibilityAndPlayback() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        runtime.setGlobalHidden(true)
        runtime.queue.load(List(6) { PlaylistEntry("http://127.0.0.1:1/$it.mp4", "$it") })
        runtime.loadQueue()
        runtime.jump(5)
        assertTrue(runtime.player.playWhenReady)
        assertEquals(0f, runtime.layout.alpha)
        runtime.setGlobalHidden(false)
        assertEquals(1f, runtime.layout.alpha)
        runtime.toggleVisibility()
        runtime.setGlobalHidden(true)
        runtime.setGlobalHidden(false)
        assertEquals(android.view.View.GONE, runtime.window.visibility)
        assertFalse(runtime.player.playWhenReady)
        runtime.release()
    }

    @Test fun jumpsStartTheDestinationAndKeepThePreparedWindowBounded() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        runtime.queue.load(List(101) { PlaylistEntry("http://127.0.0.1:1/$it.mp4", "$it") })
        runtime.loadQueue()
        runtime.pause()
        for ((offset, target) in listOf(50 to 50, -10 to 40, 5 to 45, -5 to 40, 10 to 50, -50 to 0)) {
            runtime.jump(offset)
            assertEquals(target, runtime.queue.index)
            assertEquals(target.toString(), runtime.player.currentMediaItem!!.mediaId)
            assertTrue(runtime.player.playWhenReady)
            assertEquals(0L, runtime.player.currentPosition)
            assertTrue(runtime.player.mediaItemCount <= 3)
        }
        runtime.jump(-5)
        assertEquals(0, runtime.queue.index)
        runtime.release()
    }

    @Test fun navigationAndUnchangedSortingRetainNeighbourMediaSources() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        runtime.queue.load(List(5) { PlaylistEntry("http://127.0.0.1:1/$it.mp4", "$it") })
        runtime.loadQueue()
        fun identities() = (0 until runtime.player.mediaItemCount).associate {
            runtime.player.getMediaItemAt(it).mediaId to runtime.player.currentTimeline.getUidOfPeriod(it)
        }
        val initial = identities()
        runtime.sort(PlaylistSort.DEFAULT)
        assertEquals(initial, identities())
        runtime.configure(null, null, 1.4f, null, cropLeft = -8)
        val oldSurface = runtime.videoSurface
        runtime.next()
        assertSame(oldSurface, runtime.videoSurface)
        assertSame(runtime.picture, oldSurface.parent)
        assertSame(runtime.videoSurface, runtime.picture.getChildAt(0))
        assertEquals(1.4f, runtime.videoSurface.scaleX)
        assertTrue((runtime.videoSurface.layoutParams as FrameLayout.LayoutParams).leftMargin < 0)
        val next = identities()
        assertEquals(initial.getValue("0"), next.getValue("0"))
        assertEquals(initial.getValue("1"), next.getValue("1"))
        runtime.previous()
        assertEquals(initial, identities())
        runtime.recordPlaybackProgress()
        val logs = DiagnosticLog.tail(context)
        assertTrue(logs.contains("TRANSITION reason="))
        assertTrue(logs.contains("QUEUE_WINDOW begin"))
        assertTrue(logs.contains("QUEUE_WINDOW done"))
        assertTrue(logs.contains("PROGRESS state="))
        assertTrue(logs.contains("sharedSampleBytes="))
        assertTrue(logs.contains("renderedDelta="))
        runtime.release()
    }

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var resources: PlaybackResources
    @After fun releaseResources() { resources.release() }
    @Before fun clearSettings() {
        resources = PlaybackResources(context)
        listOf("playback", "player_1", "player_2").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test fun pauseAllCoversPendingPlaybackWithoutReloadingOrStartingIdlePlayers() = runBlocking {
        val gate = CompletableDeferred<List<PlaylistEntry>>()
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources,
            sourceRequest = SourceRequest { _, _, _ -> gate.await() })
        runtime.settings.lastPlayedUrl = "saved"
        val pending = async(start = CoroutineStart.UNDISPATCHED) { runtime.play() }
        runtime.play()
        assertEquals(1L, runtime.sourceRequest.revision)
        runtime.pauseIfActive()
        gate.complete(listOf(PlaylistEntry("http://media.test/video.mp4", null)))
        pending.await()
        assertFalse(runtime.player.playWhenReady)
        runtime.play()
        assertTrue(runtime.player.playWhenReady)
        runtime.stop()
        runtime.pauseIfActive()
        assertEquals(0, runtime.queue.count)
        runtime.release()
    }

    @Test fun stopDuringSourceLoadingCannotRestartPlaybackWhenTheResultArrives() = runBlocking {
        val shared = PlaybackSettings(context)
        val gate = CompletableDeferred<List<PlaylistEntry>>()
        val runtime = PlayerRuntime(context, "1", shared, resources, sourceRequest = SourceRequest { _, _, _ -> gate.await() })
        val pending = async(start = CoroutineStart.UNDISPATCHED) { runtime.loadSource("old", "request") }
        runtime.stop()
        gate.complete(listOf(PlaylistEntry("http://media.test/video.mp4", null)))
        pending.join()
        assertTrue(pending.isCancelled)
        assertEquals(0, runtime.queue.count)
        assertEquals(View.GONE, runtime.window.visibility)
        assertFalse(runtime.sourceRequest.loading)
        assertEquals("", runtime.settings.lastPlayedUrl)
        assertTrue(shared.history(PlayerType.DEFAULT).recentUrls.isEmpty())
        runtime.release()
    }

    @Test fun deletingALoadingPlayerDoesNotResurrectSettingsOrAffectAnotherPlayer() = runBlocking {
        val shared = PlaybackSettings(context)
        val secondId = shared.addPlayer()
        val gate = CompletableDeferred<List<PlaylistEntry>>()
        val first = PlayerRuntime(context, "1", shared, resources, sourceRequest = SourceRequest { _, _, _ -> gate.await() })
        val second = PlayerRuntime(context, secondId, shared, resources)
        second.configure(Position.TOP_LEFT, 45, 1.5f, 72)
        val pending = async(start = CoroutineStart.UNDISPATCHED) { first.loadSource("old", "request") }
        first.release()
        shared.removePlayer("1")
        gate.complete(emptyList())
        pending.join()
        assertTrue(pending.isCancelled)
        assertEquals(listOf(secondId), shared.playerIds)
        assertThrows(NoSuchElementException::class.java) { shared.player("1") }
        assertEquals(72, second.volume)
        assertEquals(Position.TOP_LEFT, second.position)
        second.release()
    }

    @Test fun partialConfigurationKeepsOtherFieldsAndOtherPlayersUnchanged() {
        val shared = PlaybackSettings(context)
        val first = PlayerRuntime(context, "1", shared, resources)
        val second = PlayerRuntime(context, shared.addPlayer(), shared, resources)
        first.configure(Position.TOP_RIGHT, 50, 2f, 12)
        first.configure(null, null, null, 81)
        assertEquals(Position.TOP_RIGHT, first.position)
        assertEquals(50, first.size)
        assertEquals(2f, first.zoom)
        assertEquals(81, first.volume)
        assertEquals(50, second.volume)
        assertEquals(30, second.size)
        assertEquals(81, shared.player("1").volume)
        first.stop()
        assertEquals(50f, second.player.volume * 100f, 0.001f)
        first.release()
        second.release()
    }

    @Test fun emptySourcesAndResumeWithoutMediaDoNotShowBlackWindows() = runBlocking {
        val shared = PlaybackSettings(context)
        val runtime = PlayerRuntime(context, "1", shared, resources, sourceRequest = SourceRequest { _, _, _ -> emptyList() })
        runtime.resume()
        assertEquals(View.GONE, runtime.window.visibility)
        runtime.loadSource("empty", "request")
        assertEquals(0, runtime.player.mediaItemCount)
        assertEquals(View.GONE, runtime.window.visibility)
        assertFalse(runtime.loading.visible)
        runtime.skip(10000L)
        runtime.release()
    }

    @Test fun allFifteenAnchorsFollowTheUncroppedFrameInBothLayoutDirections() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        val metrics = runtime.resources.displayMetrics
        val screen = android.graphics.Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
        val bounds = android.graphics.Rect()
        assertEquals(15, Position.entries.size)
        for (size in listOf(15, 37, 90)) {
            val (w, h) = WindowGeometry.dimensions(screen.width(), screen.height(), size, 16f / 9f)
            val crop = WindowGeometry.crop(w, h, -7, -12, -15, -20)
            for ((i, anchor) in Position.entries.withIndex()) {
                runtime.configure(anchor, size, null, null, offsetX = 3, offsetY = -4,
                    cropTop = -7, cropRight = -12, cropBottom = -15, cropLeft = -20)
                val x = (screen.width() - w) * (i % 5) / 4 + crop.left + WindowGeometry.percentPixels(3, screen.width())
                val y = (screen.height() - h) * (i / 5) / 2 + crop.top + WindowGeometry.percentPixels(-4, screen.height())
                for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                    with(runtime.layout) {
                        Gravity.apply(gravity, width, height, screen, this.x, this.y, bounds, direction)
                    }
                    assertEquals(anchor.name, android.graphics.Rect(x, y, x + crop.width(), y + crop.height()), bounds)
                }
                assertEquals(anchor, PlayerSettings(context, "1").position)
            }
        }
        runtime.release()
    }

    @Test fun screenOffsetsFollowPhysicalAxesAcrossPositionPresets() {
        val shared = PlaybackSettings(context)
        val runtime = PlayerRuntime(context, "1", shared, resources)
        val metrics = runtime.resources.displayMetrics
        val initialFlags = runtime.layout.flags
        assertEquals(0, runtime.layout.x)
        assertEquals(0, runtime.layout.y)
        runtime.configure(Position.TOP_LEFT, null, null, null, offsetX = 10, offsetY = -20)
        val right = WindowGeometry.percentPixels(10, metrics.widthPixels)
        val up = WindowGeometry.percentPixels(-20, metrics.heightPixels)
        assertEquals(right, runtime.layout.x)
        assertEquals(up, runtime.layout.y)
        assertTrue(runtime.layout.flags and WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS != 0)
        assertEquals(initialFlags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, runtime.layout.flags)
        runtime.configure(Position.MIDDLE_CENTER, null, null, null)
        assertEquals(right, runtime.layout.x)
        assertEquals(up, runtime.layout.y)
        runtime.configure(Position.BOTTOM_RIGHT, null, null, null)
        assertEquals(-right, runtime.layout.x)
        assertEquals(-up, runtime.layout.y)
        runtime.configure(null, null, null, null, offsetX = 0, offsetY = 0)
        assertEquals(0, runtime.layout.x)
        assertEquals(0, runtime.layout.y)
        assertEquals(initialFlags, runtime.layout.flags)
        runtime.release()
    }

    @Test fun edgeCropKeepsTheFullVideoSurfaceAndScalesWithPlayerDimensions() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        val width = runtime.layout.width
        val height = runtime.layout.height
        runtime.configure(Position.BOTTOM_RIGHT, null, 1.5f, null, cropTop = -10, cropRight = -15, cropBottom = -20, cropLeft = -25)
        val left = -WindowGeometry.percentPixels(-25, width)
        val right = -WindowGeometry.percentPixels(-15, width)
        val top = -WindowGeometry.percentPixels(-10, height)
        val bottom = -WindowGeometry.percentPixels(-20, height)
        assertEquals(width - left - right, runtime.layout.width)
        assertEquals(height - top - bottom, runtime.layout.height)
        assertEquals(right, runtime.layout.x)
        assertEquals(bottom, runtime.layout.y)
        assertEquals(width, runtime.videoSurface.layoutParams.width)
        assertEquals(height, runtime.videoSurface.layoutParams.height)
        val videoLayout = runtime.videoSurface.layoutParams as FrameLayout.LayoutParams
        assertEquals(-left, videoLayout.leftMargin)
        assertEquals(-top, videoLayout.topMargin)
        assertEquals(1.5f, runtime.videoSurface.scaleX)

        runtime.configure(Position.TOP_LEFT, 60, null, null)
        runtime.aspect = 9f / 16f
        runtime.updateWindow()
        val (portraitWidth, portraitHeight) = WindowGeometry.dimensions(
            runtime.resources.displayMetrics.widthPixels, runtime.resources.displayMetrics.heightPixels, 60, runtime.aspect,
        )
        val crop = WindowGeometry.crop(portraitWidth, portraitHeight, -10, -15, -20, -25)
        assertEquals(crop.left, runtime.layout.x)
        assertEquals(crop.top, runtime.layout.y)
        assertEquals(crop.width(), runtime.layout.width)
        assertEquals(crop.height(), runtime.layout.height)
        assertEquals(portraitWidth, runtime.videoSurface.layoutParams.width)
        assertEquals(portraitHeight, runtime.videoSurface.layoutParams.height)

        runtime.configure(null, null, null, null, cropTop = -50, cropRight = -50, cropBottom = -50, cropLeft = -50)
        assertEquals(1, runtime.layout.width)
        assertEquals(1, runtime.layout.height)
        runtime.configure(null, null, null, null, cropTop = 0, cropRight = 0, cropBottom = 0, cropLeft = 0)
        assertEquals(portraitWidth, runtime.layout.width)
        assertEquals(portraitHeight, runtime.layout.height)
        assertEquals(FrameLayout.LayoutParams.MATCH_PARENT, videoLayout.width)
        assertEquals(FrameLayout.LayoutParams.MATCH_PARENT, videoLayout.height)
        assertEquals(0, videoLayout.leftMargin)
        assertEquals(0, videoLayout.topMargin)
        runtime.release()
    }

    @Test fun rotatedCropIncludesCornersOnBothOrientationsWithoutChangingTheMask() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        for (aspect in listOf(16f / 9, 9f / 16)) {
            runtime.aspect = aspect
            runtime.configure(Position.MIDDLE_CENTER, 40, 1.3f, null, rotation = 0,
                cropTop = -10, cropRight = -20, cropBottom = -15, cropLeft = -5,
                cornerRadius = 22, edgeFields = mapOf("edgeSoftnessAdvanced" to "true", "edgeSoftnessTop" to "42"))
            val w = runtime.layout.width
            val h = runtime.layout.height
            for (angle in listOf(90, -90, 180, 45, 0)) {
                runtime.configure(null, null, null, null, rotation = angle)
                val side = kotlin.math.ceil((w + h) / kotlin.math.sqrt(2.0)).toInt()
                val quarter = kotlin.math.abs(angle) == 90
                assertEquals(if (quarter) h else if (angle == 45) side else w, runtime.layout.width)
                assertEquals(if (quarter) w else if (angle == 45) side else h, runtime.layout.height)
                assertEquals(w, runtime.picture.layoutParams.width)
                assertEquals(h, runtime.picture.layoutParams.height)
                assertEquals(Edges(42, 0, 0, 0), runtime.picture.softness)
                assertEquals(22, runtime.picture.cornerRadius)
                assertEquals(1.3f, runtime.zoom)
            }
            runtime.configure(null, null, null, null, rotation = 90)
            runtime.configure(null, null, null, null, cropLeft = -30)
            assertTrue(runtime.layout.height < w)
            assertEquals(h, runtime.layout.width)
        }
        runtime.release()
    }

    @Test fun flipsAndRotationUseTheCroppedCenterAndResetToDirectPlayback() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        runtime.configure(null, null, null, null, cropLeft = -20, flipHorizontal = true)
        val texture = runtime.videoSurface as android.view.TextureView
        val x = runtime.layout.width / 2f - (texture.layoutParams as FrameLayout.LayoutParams).leftMargin
        val y = runtime.layout.height / 2f
        fun checkPoint(dx: Float, dy: Float) {
            val point = floatArrayOf(x + 4f, y + 2f)
            texture.getTransform(null).mapPoints(point)
            assertEquals(x + dx, point[0], 0.01f)
            assertEquals(y + dy, point[1], 0.01f)
        }
        checkPoint(-4f, 2f)
        runtime.configure(null, null, null, null, flipVertical = true, rotation = 90)
        assertSame(texture, runtime.videoSurface)
        checkPoint(-4f, -2f)
        assertEquals(90f, runtime.picture.rotation)
        assertEquals(runtime.picture.layoutParams.width, runtime.layout.height)
        assertEquals(runtime.picture.layoutParams.height, runtime.layout.width)
        runtime.configure(null, null, null, null, flipHorizontal = false, rotation = -90)
        checkPoint(4f, -2f)
        assertEquals(-90f, runtime.picture.rotation)
        runtime.configure(null, null, null, null, flipVertical = false, rotation = 360)
        assertTrue(runtime.videoSurface is android.view.SurfaceView)
        runtime.release()
    }

    @Test fun displaySettingsSurviveHideCropResizeAndRecreation() {
        val shared = PlaybackSettings(context)
        val runtime = PlayerRuntime(context, "1", shared, resources)
        assertTrue(runtime.videoSurface is android.view.SurfaceView)
        val player = runtime.player
        runtime.configure(null, null, null, null, opacity = 0)
        assertTrue(runtime.videoSurface is android.view.TextureView)
        assertEquals(0f, runtime.layout.alpha)
        runtime.setGlobalHidden(true)
        runtime.configure(null, null, null, null, opacity = 42, edgeSoftness = 50)
        assertEquals(0f, runtime.layout.alpha)
        runtime.setGlobalHidden(false)
        assertEquals(0.42f, runtime.layout.alpha)
        val texture = runtime.videoSurface
        assertTrue(texture is android.view.TextureView)
        runtime.configure(null, 45, 1.5f, null, cropLeft = -12, edgeSoftness = 75, cornerRadius = 100, fadeFalloff = 88)
        assertSame(texture, runtime.videoSurface)
        assertTrue((texture.layoutParams as FrameLayout.LayoutParams).leftMargin < 0)
        val matrix = FloatArray(9)
        (texture as android.view.TextureView).getTransform(null).getValues(matrix)
        assertEquals(1.5f, matrix[android.graphics.Matrix.MSCALE_X])
        assertSame(player, runtime.player)
        runtime.release()
        val restored = PlayerRuntime(context, "1", shared, resources)
        assertEquals(0.42f, restored.layout.alpha)
        assertEquals(Edges(75), restored.picture.softness)
        assertEquals(100, restored.picture.cornerRadius)
        assertEquals(Edges(88), restored.picture.falloff)
        assertTrue(restored.videoSurface is android.view.TextureView)
        restored.configure(null, null, null, null, edgeSoftness = 0)
        assertTrue(restored.videoSurface is android.view.TextureView)
        assertEquals(0.42f, restored.layout.alpha)
        restored.configure(null, null, null, null, opacity = 100)
        assertTrue(restored.videoSurface is android.view.TextureView)
        restored.configure(null, null, null, null, cornerRadius = 0)
        assertTrue(restored.videoSurface is android.view.SurfaceView)
        restored.release()
    }

    @Test fun uncroppedPlaybackKeepsTheSurfaceMatchedAndSkipsUnchangedWindowLayouts() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        val actualManager = runtime.manager
        var windowUpdates = 0
        runtime.manager = object : WindowManager by actualManager {
            override fun updateViewLayout(view: View, params: ViewGroup.LayoutParams) {
                windowUpdates++
                actualManager.updateViewLayout(view, params)
            }
        }
        val surface = runtime.videoSurface
        val initialFlags = runtime.layout.flags
        assertEquals(FrameLayout.LayoutParams.MATCH_PARENT, surface.layoutParams.width)
        assertEquals(FrameLayout.LayoutParams.MATCH_PARENT, surface.layoutParams.height)
        runtime.configure(null, null, null, 12)
        runtime.configure(null, null, 1.5f, null)
        runtime.updateWindow()
        assertEquals(12, runtime.settings.volume)
        assertEquals(1.5f, surface.scaleX)
        assertEquals(0, windowUpdates)
        assertEquals(initialFlags, runtime.layout.flags)
        runtime.configure(Position.TOP_LEFT, 50, null, null)
        assertEquals(1, windowUpdates)
        assertEquals(FrameLayout.LayoutParams.MATCH_PARENT, surface.layoutParams.width)
        assertEquals(FrameLayout.LayoutParams.MATCH_PARENT, surface.layoutParams.height)
        runtime.configure(Position.TOP_LEFT, 50, null, null)
        assertEquals(1, windowUpdates)
        runtime.release()
    }

    @Test fun pauseAndHideDuringALoadRemainInEffectWhenTheSourceCompletes() = runBlocking {
        val shared = PlaybackSettings(context)
        var gate = CompletableDeferred<List<PlaylistEntry>>()
        val runtime = PlayerRuntime(context, "1", shared, resources, sourceRequest = SourceRequest { _, _, _ -> gate.await() })
        val entries = listOf(PlaylistEntry("http://127.0.0.1:1/video.mp4", "Video"))
        val first = async(start = CoroutineStart.UNDISPATCHED) { runtime.loadSource("one", "one") }
        runtime.pause()
        gate.complete(entries)
        first.await()
        assertFalse(runtime.player.playWhenReady)
        assertEquals(View.VISIBLE, runtime.window.visibility)
        gate = CompletableDeferred()
        val second = async(start = CoroutineStart.UNDISPATCHED) { runtime.loadSource("two", "two") }
        runtime.toggleVisibility()
        gate.complete(entries)
        second.await()
        assertFalse(runtime.player.playWhenReady)
        assertEquals(View.GONE, runtime.window.visibility)
        runtime.release()
    }
    @Test fun playlistEndLoopsFromTheFullQueueOrStopsAndReleasesItsPosition() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        runtime.queue.load(List(5) { PlaylistEntry("http://127.0.0.1:1/$it.mp4", "$it") })
        runtime.queue.select(4)
        runtime.loadQueue()
        runtime.finishPlaylist()
        assertEquals(0, runtime.queue.index)
        assertEquals("0", runtime.player.currentMediaItem!!.mediaId)
        assertEquals(0L, runtime.player.currentPosition)
        runtime.settings.loopPlaylist = false
        runtime.finishPlaylist()
        assertEquals(0, runtime.queue.count)
        assertTrue(runtime.settings.positionReleased)
        assertEquals(View.GONE, runtime.window.visibility)
        runtime.release()
    }

    @Test fun largeQueueKeepsOnlyNeighboursAndPreservesDuplicateIdentityAcrossSortAndPause() {
        val runtime = PlayerRuntime(context, "1", PlaybackSettings(context), resources)
        runtime.queue.load(List(1778) { PlaylistEntry("http://127.0.0.1:1/same.mp4", "Item ${1778 - it}") })
        runtime.loadQueue()
        assertEquals(2, runtime.player.mediaItemCount)
        repeat(30) { runtime.next(); assertEquals(3, runtime.player.mediaItemCount) }
        assertEquals(30, runtime.queue.index)
        assertEquals("30", runtime.player.currentMediaItem!!.mediaId)
        runtime.player.seekTo(12_000L)
        runtime.sort(PlaylistSort.NAME)
        assertEquals("30", runtime.player.currentMediaItem!!.mediaId)
        assertEquals(12_000L, runtime.player.currentPosition)
        runtime.pause()
        assertEquals(androidx.media3.common.Player.STATE_IDLE, runtime.player.playbackState)
        assertEquals("Paused", runtime.playbackState())
        assertEquals(12_000L, runtime.player.currentPosition)
        runtime.resume()
        assertTrue(runtime.player.playWhenReady)
        assertEquals(12_000L, runtime.player.currentPosition)
        runtime.toggleVisibility()
        assertEquals(View.GONE, runtime.window.visibility)
        assertEquals(androidx.media3.common.Player.STATE_IDLE, runtime.player.playbackState)
        runtime.toggleVisibility()
        assertTrue(runtime.player.playWhenReady)
        runtime.sort(PlaylistSort.DEFAULT)
        runtime.previous()
        assertEquals(29, runtime.queue.index)
        runtime.release()
    }

}
