package app.pippyplayer.tv

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.IBinder
import io.ktor.http.ContentType
import io.ktor.util.AttributeKey
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.CallFailed
import io.ktor.server.application.hooks.ResponseSent
import io.ktor.server.application.install
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondText
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class PlayerService : Service() {
    private lateinit var shared: PlaybackSettings
    private lateinit var playbackResources: PlaybackResources
    private var stateRevision = 0L
    private val players = linkedMapOf<String, PlayerRuntime>()
    private val faces by lazy { FaceCapture(this, players) }
    private lateinit var notification: Notification
    private var hiddenAll = false

    private fun addPlayer(id: String): PlayerRuntime = PlayerRuntime(this, id, shared, playbackResources).also {
        it.setGlobalHidden(hiddenAll)
        players[id] = it
        PlayerState.facePreviews.value++
    }
    private fun shareLayout(source: PlayerRuntime, fields: Set<String>) {
        val values = shared.linkedChanges(source.settings, fields)
        if (values.isEmpty()) return
        for (target in players.values) {
            if (target !== source) target.applyLinks(values)
        }
    }

    private fun logStash(event: String) = DiagnosticLog.write(this, "REMOTE Stash $event")
    private fun logRequest(call: ApplicationCall, outcome: String) {
        val path = call.request.path().substringAfter("/${PlayerState.token}", "[unknown route]")
        DiagnosticLog.write(this, "SERVER ${call.request.httpMethod.value} $path $outcome")
    }

    private val server = embeddedServer(CIO, host = "0.0.0.0", port = 0) {
        val requestFailure = AttributeKey<Throwable>("requestFailure")
        install(createApplicationPlugin("RequestDiagnostics") {
            on(CallFailed) { call, cause ->
                call.attributes.put(requestFailure, cause)
            }
            on(ResponseSent) { call ->
                val status = call.response.status()!!.value
                if (status >= 400 || call.request.httpMethod.value != "GET") {
                    val outcome = buildString {
                        append("status=$status")
                        call.attributes.getOrNull(requestFailure)?.let { append("\n").append(it.stackTraceToString()) }
                    }
                    logRequest(call, outcome)
                }
            }
        })
        routing {
            route("/${PlayerState.token}") {
                get {
                    call.respondText(assets.open("controller.html").bufferedReader().use { it.readText() }, ContentType.Text.Html)
                }
                get("/state") {
                    val state = withContext(Dispatchers.Main) {
                        JSONObject().put("revision", ++stateRevision).put("players", JSONArray(players.values.map { it.snapshot() }))
                            .put("hiddenAll", hiddenAll)
                            .put("faceCaptureReady", faces.captureReady)
                            .put("archivedPlayers", JSONArray(shared.archivedPlayers.map {
                                JSONObject().put("id", it.id).put("name", it.name)
                            }))
                            .put("histories", JSONObject().apply {
                                for (type in players.values.map { it.type }.distinct()) {
                                    val history = shared.history(type)
                                    put(type.name, JSONObject().put("recentUrls", JSONArray(history.recentUrls))
                                        .put("recentUrlNames", history.recentUrlNames))
                                }
                            })
                            .put("favourites", shared.favouritesJson())
                            .put("playbackErrors", shared.playbackErrors.name)
                            .put("debugEnabled", PlayerState.debugEnabled)
                    }
                    if (call.request.headers["X-Diagnostics"] == "snapshot") {
                        state.put("serverLogs", withContext(Dispatchers.IO) { DiagnosticLog.tail(this@PlayerService) })
                    }
                    call.response.headers.append("Cache-Control", "no-store")
                    call.respondText(state.toString(), ContentType.Application.Json)
                }
                get("/stash/scene-filters") {
                    val filters = withContext(Dispatchers.IO) {
                        StashApiVideoProvider.sceneFilters(shared.stashServer, shared.stashApiKey, ::logStash)
                    }
                    call.respondText(filters.toString(), ContentType.Application.Json)
                }
                for (collection in StashCollection.entries) {
                    get("/stash/${collection.field}") {
                        val params = call.request.queryParameters
                        val page = params["page"]
                        val records = withContext(Dispatchers.IO) {
                            if (collection == StashCollection.FOLDER) {
                                StashApiVideoProvider.folders(shared.stashServer, shared.stashApiKey,
                                    params["parent"], params["q"], params.getAll("page")!!.single().toInt(), ::logStash)
                            } else if (page != null) {
                                StashApiVideoProvider.browse(shared.stashServer, shared.stashApiKey, collection, page.toInt(), ::logStash)
                            } else {
                                StashApiVideoProvider.search(shared.stashServer, shared.stashApiKey, collection, params.getAll("q")!!.single(), ::logStash)
                            }
                        }
                        call.respondText(records.toString(), ContentType.Application.Json)
                    }
                }
                get("/diagnostics") {
                    val logs = withContext(Dispatchers.IO) { DiagnosticLog.tail(this@PlayerService) }
                    call.response.headers.append("Cache-Control", "no-store")
                    call.respondText(logs, ContentType.Text.Plain)
                }
                post("/stop-all") {
                    withContext(Dispatchers.Main) { players.values.forEach { it.stop() } }
                    call.respondText("OK")
                }
                post("/pause-all") {
                    withContext(Dispatchers.Main) {
                        players.values.forEach { it.pauseIfActive() }
                    }
                    call.respondText("OK")
                }
                post("/play-all") {
                    withContext(Dispatchers.Main.immediate) {
                        // A stopped or failed source must not cancel the other players' loads.
                        supervisorScope {
                            players.values.map { async { it.play() } }
                        }.awaitAll()
                    }
                    call.respondText("OK")
                }
                post("/toggle-hide-all") {
                    withContext(Dispatchers.Main) {
                        hiddenAll = !hiddenAll
                        players.values.forEach { it.setGlobalHidden(hiddenAll) }
                    }
                    call.respondText("OK")
                }
                post("/players") {
                    val type = PlayerType.valueOf(call.receiveParameters().getAll("type")!!.single())
                    val state = withContext(Dispatchers.Main) {
                        val id = shared.addPlayer(type)
                        addPlayer(id).snapshot().toString()
                    }
                    call.respondText(state, ContentType.Application.Json)
                }
                post("/favourite-delete") {
                    val uri = call.receiveParameters().getAll("uri")!!.single()
                    withContext(Dispatchers.Main) { shared.removeFavourite(uri) }
                    call.respondText("OK")
                }
                post("/playlist-cache/clear") {
                    PlaylistCache(this@PlayerService).clear()
                    call.respondText("OK")
                }
                post("/playback-errors") {
                    val action = PlaybackErrorAction.valueOf(call.receiveParameters().getAll("action")!!.single())
                    withContext(Dispatchers.Main) { shared.playbackErrors = action }
                    call.respondText("OK")
                }
                post("/debug") {
                    val fields = call.receiveParameters()
                    val enabled = fields.getAll("enabled")!!.single().toBooleanStrict()
                    withContext(Dispatchers.Main) { setDebugEnabled(enabled) }
                    call.respondText("OK")
                }
                route("/players/{playerId}") {
                    get("/face-preview/{version}") {
                        val preview = withContext(Dispatchers.Main) {
                            players[call.parameters["playerId"]]?.face?.preview(call.parameters["version"]!!)
                        }
                        call.response.headers.append("Cache-Control", "no-store")
                        if (preview != null) call.respondBytes(android.util.Base64.decode(preview, android.util.Base64.NO_WRAP), ContentType.Image.JPEG)
                        else call.respondText("", status = io.ktor.http.HttpStatusCode.NotFound)
                    }
                    post("/face") {
                        val fields = call.receiveParameters()
                        withContext(Dispatchers.Main) {
                            val player = players.getValue(call.parameters["playerId"]!!)
                            when (fields.getAll("field")!!.single()) {
                                "skipEnabled" -> player.face.enableSkip(fields["value"]!!.toBooleanStrict())
                                "skipDelay" -> player.face.setDelay(fields["value"]!!.toInt())
                                "capture" -> faces.capture(player)
                                "clear" -> if (!player.face.capturing) player.face.save(null)
                            }
                        }
                        call.respondText("OK")
                    }
                    post("/recent-url-delete") {
                        val url = call.receiveParameters().getAll("url")!!.single()
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).history.removeRecentUrl(url) }
                        call.respondText("OK")
                    }
                    post("/recent-url-name") {
                        val fields = call.receiveParameters()
                        val url = fields.getAll("url")!!.single()
                        val name = fields.getAll("name")!!.single()
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).history.nameRecentUrl(url, name) }
                        call.respondText("OK")
                    }
                    post("/archive") {
                        val id = call.parameters["playerId"]!!
                        withContext(Dispatchers.Main) {
                            players.remove(id)!!.release()
                            shared.archivePlayer(id)
                            PlayerState.facePreviews.value++
                        }
                        call.respondText("OK")
                    }
                    post("/restore") {
                        val id = call.parameters["playerId"]!!
                        withContext(Dispatchers.Main) {
                            shared.restorePlayer(id)
                            addPlayer(id)
                        }
                        call.respondText("OK")
                    }
                    post("/crossfade") {
                        val enabled = call.receiveParameters().getAll("enabled")!!.single().toBooleanStrict()
                        withContext(Dispatchers.Main) {
                            players.getValue(call.parameters["playerId"]!!).setCrossfade(enabled)
                        }
                        call.respondText("OK")
                    }
                    post("/loop-playlist") {
                        val enabled = call.receiveParameters().getAll("enabled")!!.single().toBooleanStrict()
                        withContext(Dispatchers.Main) {
                            players.getValue(call.parameters["playerId"]!!).setLoopPlaylist(enabled)
                        }
                        call.respondText("OK")
                    }
                    delete {
                        val id = call.parameters["playerId"]!!
                        withContext(Dispatchers.Main) {
                            players.getValue(id).release()
                            players.remove(id)
                            shared.removePlayer(id)
                            PlayerState.facePreviews.value++
                        }
                        call.respondText("OK")
                    }
                    post("/link") {
                        val fields = call.receiveParameters()
                        val field = fields.getAll("field")!!.single()
                        val enabled = fields.getAll("enabled")!!.single().toBooleanStrict()
                        withContext(Dispatchers.Main) {
                            val source = players.getValue(call.parameters["playerId"]!!)
                            source.applyLinks(shared.setLink(source.settings, field, enabled))
                        }
                        call.respondText("OK")
                    }
                    post("/config") {
                        val fields = call.receiveParameters()
                        withContext(Dispatchers.Main) {
                            val source = players.getValue(call.parameters["playerId"]!!)
                            val changes = fields.names().associateWith { fields[it]!! }
                            source.configureAudio(changes)
                            source.configure(
                                panX = fields["panX"]?.toInt(), panY = fields["panY"]?.toInt(),
                                autoCenter = fields["autoCenter"]?.toBooleanStrict(),
                                centeringSeconds = fields["centeringSeconds"]?.toFloat(),
                                centeringEasing = fields["centeringEasing"]?.let(CenteringEasing::valueOf),
                                showPersonBounds = fields["showPersonBounds"]?.toBooleanStrict(),
                                position = fields["position"]?.let { requested ->
                                    val occupied = shared.reservedPositions(call.parameters["playerId"])
                                    Position.entries.filter { it !in occupied }.single { it.name == requested }
                                },
                                size = fields["size"]?.toInt(), zoom = fields["zoom"]?.toFloat(),
                                volume = fields["volume"]?.toInt(),
                                cornerRadius = fields["cornerRadius"]?.toInt(), fadeFalloff = fields["fadeFalloff"]?.toInt(),
                                flipHorizontal = fields["flipHorizontal"]?.toBooleanStrict(),
                                flipVertical = fields["flipVertical"]?.toBooleanStrict(),
                                rotation = fields["rotation"]?.toInt(),
                                opacity = fields["opacity"]?.toInt(), edgeSoftness = fields["edgeSoftness"]?.toInt(),
                                edgeFields = changes,
                                offsetX = fields["offsetX"]?.toInt(), offsetY = fields["offsetY"]?.toInt(),
                                cropTop = fields["cropTop"]?.toInt(), cropRight = fields["cropRight"]?.toInt(),
                                cropBottom = fields["cropBottom"]?.toInt(), cropLeft = fields["cropLeft"]?.toInt())
                            shareLayout(source, fields.names())
                        }
                        call.respondText("OK")
                    }
                    post("/name") {
                        val name = call.receiveParameters().getAll("name")!!.single()
                        withContext(Dispatchers.Main) {
                            players.getValue(call.parameters["playerId"]!!).settings.name = name
                            PlayerState.facePreviews.value++
                        }
                        call.respondText("OK")
                    }
                    post("/cancel-source") {
                        val id = call.receiveParameters().getAll("requestId")!!.single()
                        withContext(Dispatchers.Main) {
                            val request = players.getValue(call.parameters["playerId"]!!).sourceRequest
                            if (request.loading && request.requestId == id) request.cancel()
                        }
                        call.respondText("OK")
                    }
                    post("/overlays") {
                        val fields = call.receiveParameters()
                        withContext(Dispatchers.Main) {
                            val source = players.getValue(call.parameters["playerId"]!!)
                            source.configureOverlays(
                                fields["ratingOverlayPosition"]?.toInt(), fields["ratingOverlayOpacity"]?.toInt(),
                                fields["speedOverlayPosition"]?.toInt(), fields["speedOverlayOpacity"]?.toInt(),
                                fields["showSpeedOverlay"]?.toBooleanStrict())
                            if ("showSpeedOverlay" in fields) shareLayout(source, setOf("showSpeedOverlay"))
                        }
                        call.respondText("OK")
                    }
                    post("/rating-overlay") {
                        val enabled = call.receiveParameters().getAll("enabled")!!.single().toBooleanStrict()
                        withContext(Dispatchers.Main) {
                            val source = players.getValue(call.parameters["playerId"]!!)
                            source.setRatingOverlay(enabled)
                            shareLayout(source, setOf("showRatingOverlay"))
                        }
                        call.respondText("OK")
                    }
                    post("/playlist-tag") {
                        val fields = call.receiveParameters()
                        val tag = fields.getAll("tagId")!!.single()
                        val exclude = fields.getAll("exclude")!!.single().toBooleanStrict()
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).filterTag(tag, exclude) }
                        call.respondText("OK")
                    }
                    post("/skip-stars") {
                        val stars = call.receiveParameters().getAll("stars")!!.single().toInt()
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).setSkipStars(stars) }
                        call.respondText("OK")
                    }
                    post("/source") {
                        val fields = call.receiveParameters()
                        val url = fields.getAll("url")!!.single()
                        withContext(Dispatchers.Main) {
                            val player = players.getValue(call.parameters["playerId"]!!)
                            fields["limit"]?.let { player.settings.playlistLimit = it.toInt() }
                            player.loadSource(
                                url, fields.getAll("requestId")!!.single(), fields["favouriteUri"], fields["selectionName"]
                            )
                        }
                        call.respondText("OK")
                    }
                    post("/sorting") {
                        val fields = call.receiveParameters()
                        val sorting = PlaylistSort.valueOf(fields.getAll("sorting")!!.single())
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).sort(sorting) }
                        call.respondText("OK")
                    }
                    post("/rating") {
                        val fields = call.receiveParameters()
                        val scene = withContext(Dispatchers.Main) {
                            players.getValue(call.parameters["playerId"]!!).rateScene(
                                fields["sourceRevision"]!!.toLong(), fields["sceneId"]!!, fields["stars"]?.toInt()
                            )
                        }
                        call.respondText(scene.toString(), ContentType.Application.Json)
                    }
                    post("/favourite") {
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).favourite() }
                        call.respondText("OK")
                    }
                    post("/next") {
                        val generation = call.request.queryParameters["generation"]?.toLong()
                        withContext(Dispatchers.Main) {
                            val player = players.getValue(call.parameters["playerId"]!!)
                            if (generation == null || player.frameGeneration == generation) player.next()
                        }
                        call.respondText("OK")
                    }
                    post("/previous") {
                        val generation = call.request.queryParameters["generation"]?.toLong()
                        withContext(Dispatchers.Main) {
                            val player = players.getValue(call.parameters["playerId"]!!)
                            if (generation == null || player.frameGeneration == generation) player.previous()
                        }
                        call.respondText("OK")
                    }
                    post("/jump") {
                        val offset = call.receiveParameters().getAll("offset")!!.single().toInt()
                        val generation = call.request.queryParameters["generation"]?.toLong()
                        withContext(Dispatchers.Main) {
                            val player = players.getValue(call.parameters["playerId"]!!)
                            if (generation == null || player.frameGeneration == generation) player.jump(offset)
                        }
                        call.respondText("OK")
                    }
                    post("/face-speed") {
                        val params = call.receiveParameters()
                        withContext(Dispatchers.Main) {
                            players.getValue(call.parameters["playerId"]!!).configureFaceSpeed(
                                params["enabled"]!!.toBooleanStrict(), params["speed"]!!.toFloat(), (params["delay"]!!.toDouble() * 1000).toLong())
                        }
                        call.respondText("OK")
                    }
                    post("/second-speed") {
                        val params = call.receiveParameters()
                        withContext(Dispatchers.Main) {
                            players.getValue(call.parameters["playerId"]!!).configureSecondSpeed(
                                params["enabled"]!!.toBooleanStrict(), params["speed"]!!.toFloat(), (params["delay"]!!.toDouble() * 1000).toLong())
                        }
                        call.respondText("OK")
                    }
                    post("/speed") {
                        val speed = call.receiveParameters().getAll("speed")!!.single().toFloat()
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).setSpeed(speed) }
                        call.respondText("OK")
                    }
                    post("/play") {
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).play() }
                        call.respondText("OK")
                    }
                    post("/pause") {
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).pause() }
                        call.respondText("OK")
                    }
                    post("/stop") {
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).stop() }
                        call.respondText("OK")
                    }
                    for (seconds in listOf(5, 10, 30, 60)) {
                        val suffix = if (seconds == 10) "" else "-$seconds"
                        post("/skip-backward$suffix") {
                            withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).skip(-seconds * 1000L) }
                            call.respondText("OK")
                        }
                        post("/skip-forward$suffix") {
                            withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).skip(seconds * 1000L) }
                            call.respondText("OK")
                        }
                    }
                    post("/seek") {
                        val positionMs = call.receiveParameters().getAll("positionMs")!!.single().toLong()
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).seek(positionMs) }
                        call.respondText("OK")
                    }
                    post("/toggle-visibility") {
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).toggleVisibility() }
                        call.respondText("OK")
                    }
                    post("/toggle-repeat") {
                        withContext(Dispatchers.Main) { players.getValue(call.parameters["playerId"]!!).toggleRepeat() }
                        call.respondText("OK")
                    }

                }
            }
        }
    }
    override fun onCreate() {
        super.onCreate()
        DiagnosticLog.write(this, "SERVICE START")
        DiagnosticLog.recordDeviceInfo(this)
        shared = PlaybackSettings(this)
        playbackResources = PlaybackResources(this)
        PlayerState.token = UUID.randomUUID().toString()
        PlayerState.debugEnabled = shared.debugEnabled
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("playback", "PippyPlayer", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        notification = Notification.Builder(this, "playback").setContentTitle("PippyPlayer")
            .setContentText("Local controller is running").setSmallIcon(R.drawable.icon)
            .setContentIntent(open).setOngoing(true).build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        shared.playerIds.forEach { addPlayer(it) }
        server.start(wait = false)
        PlayerState.controllerPort = runBlocking { server.engine.resolvedConnectors().single().port }
        PlayerState.running = true
    }
    private fun setDebugEnabled(enabled: Boolean) {
        PlayerState.debugEnabled = enabled
        shared.debugEnabled = enabled
        players.values.forEach { it.setDebugEnabled(enabled) }
    }
    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
        if (intent.hasExtra("debugEnabled")) setDebugEnabled(intent.getBooleanExtra("debugEnabled", false))
        return START_NOT_STICKY
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        players.values.forEach(PlayerRuntime::updateWindow)
    }
    override fun onDestroy() {
        faces.close()
        DiagnosticLog.write(this, "SERVICE STOP begin")
        server.stop(0, 0)
        players.values.forEach { it.release() }
        players.clear()
        playbackResources.release()
        PlayerState.running = false
        super.onDestroy()
    }
    override fun onBind(intent: Intent): IBinder? = null

}
