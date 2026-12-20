package app.pippyplayer.tv

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

enum class PlaybackErrorAction(val label: String) {
    WAIT("Wait for Next"), NEXT("Next after 3 seconds"), TRANSCODE("Try transcode")
}

/** Shared configuration and registered players. Player settings require an explicit ID. */
class PlaybackSettings(private val context: Context) {
    private val shared = context.getSharedPreferences("playback", Context.MODE_PRIVATE)

    init {
        if (shared.getInt("settingsSchemaVersion", 0) == 0) {
            if (!shared.getBoolean("sharedUpnpServerRestored", false)) {
                val firstPlayerServer = context.getSharedPreferences("player_1", Context.MODE_PRIVATE)
                    .getString("upnpServer", "")!!
                shared.edit(commit = true) {
                    if ("1" in playerIds && firstPlayerServer.isNotEmpty()) {
                        putString("upnpServer", firstPlayerServer)
                    } else if (shared.getString("upnpServer", "")!!.isEmpty()) {
                        val configuredServer = playerIds.map {
                            context.getSharedPreferences("player_$it", Context.MODE_PRIVATE).getString("upnpServer", "")!!
                        }.firstOrNull { it.isNotEmpty() }
                        if (configuredServer != null) putString("upnpServer", configuredServer)
                    }
                    putBoolean("sharedUpnpServerRestored", true)
                }
            }
            if ("1" in playerIds && !shared.getBoolean("player1SettingsMigrated", false)) {
                val preferences = context.getSharedPreferences("player_1", Context.MODE_PRIVATE)
                preferences.edit(commit = true) {
                    for (key in listOf("lastPlayedUrl", "sorting")) {
                        if (shared.contains(key) && !preferences.contains(key)) putString(key, shared.getString(key, null))
                    }
                    for (key in listOf("networkCacheMs", "volume")) {
                        if (shared.contains(key) && !preferences.contains(key)) putInt(key, shared.getInt(key, 0))
                    }
                }
                shared.edit(commit = true) { putBoolean("player1SettingsMigrated", true) }
            }
            shared.edit(commit = true) { putInt("settingsSchemaVersion", 1) }
        }
        if (shared.getInt("settingsSchemaVersion", 0) == 1) {
            for (id in playerIds) {
                val prefs = context.getSharedPreferences("player_$id", Context.MODE_PRIVATE)
                if (prefs.getString("type", null) == "STASH") {
                    prefs.edit(commit = true) { putString("type", PlayerType.STASH_DLNA.name) }
                }
            }
            shared.edit(commit = true) {
                for (key in listOf("recentUrls", "recentUrlNames")) {
                    if (shared.contains("$key.STASH")) {
                        putString("$key.STASH_DLNA", shared.getString("$key.STASH", null))
                        remove("$key.STASH")
                    }
                }
                putInt("settingsSchemaVersion", 2)
            }
        }
    }

    var playbackErrors: PlaybackErrorAction
        get() = PlaybackErrorAction.valueOf(shared.getString("playbackErrors", PlaybackErrorAction.WAIT.name)!!)
        set(value) { shared.edit { putString("playbackErrors", value.name) } }

    internal fun observePlaybackErrors(onChange: (PlaybackErrorAction) -> Unit): () -> Unit {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "playbackErrors") onChange(playbackErrors)
        }
        shared.registerOnSharedPreferenceChangeListener(listener)
        return { shared.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    var stashServer: String
        get() = shared.getString("stashServer", "")!!
        set(value) { shared.edit { putString("stashServer", value) } }

    var stashApiKey: String
        get() = shared.getString("stashApiKey", "")!!
        set(value) { shared.edit { putString("stashApiKey", value) } }

    val playerIds: List<String> get() {
        val ids = JSONArray(shared.getString("players", "[\"1\"]")!!)
        return List(ids.length()) { ids.getString(it) }
    }

    val archivedPlayers: List<PlayerSettings> get() {
        val ids = JSONArray(shared.getString("archivedPlayers", "[]")!!)
        return List(ids.length()) { PlayerSettings(context, ids.getString(it)) }
    }

    fun archivePlayer(id: String) {
        val active = playerIds - id
        val archived = archivedPlayers.map { it.id } + id
        shared.edit {
            putString("players", JSONArray(active).toString())
            putString("archivedPlayers", JSONArray(archived).toString())
        }
    }

    private val layoutFields = buildMap<String, (PlayerSettings) -> Any> {
        put("size", PlayerSettings::size)
        put("zoom", PlayerSettings::zoom)
        put("offsetX", PlayerSettings::offsetX)
        put("offsetY", PlayerSettings::offsetY)
        put("cropTop", PlayerSettings::cropTop)
        put("cropBottom", PlayerSettings::cropBottom)
        put("cropLeft", PlayerSettings::cropLeft)
        put("cropRight", PlayerSettings::cropRight)
        put("flipHorizontal", PlayerSettings::flipHorizontal)
        put("flipVertical", PlayerSettings::flipVertical)
        put("rotation", PlayerSettings::rotation)
        put("opacity", PlayerSettings::opacity)
        put("cornerRadius", PlayerSettings::cornerRadius)
        put("edgeSoftness", PlayerSettings::edgeSoftness)
        put("fadeFalloff", PlayerSettings::fadeFalloff)
        put("showRatingOverlay", PlayerSettings::showRatingOverlay)
        for (side in EdgeSettings.sides) {
            put("edgeSoftness$side") { it.softnessEdges.value("edgeSoftness$side") }
            put("fadeFalloff$side") { it.falloffEdges.value("fadeFalloff$side") }
        }
    }

    val linkedFields: Set<String>
        get() = layoutFields.keys.filterTo(mutableSetOf()) { shared.contains("link.$it") }

    fun linkLayout(source: PlayerSettings, fields: Set<String>): Map<String, Any> {
        val values = fields.associateWith { layoutFields.getValue(it)(source) }
        shared.edit { values.forEach { (key, value) -> putVisual("link.$key", value) } }
        return values
    }

    fun unlinkLayout(field: String) {
        shared.edit { remove("link.$field") }
    }

    private fun PlayerSettings.inheritLayout(position: Position) {
        saveLayout(position, size, zoom)
        val saved = shared.all
        applyLinks(linkedFields.associateWith { saved.getValue("link.$it")!! })
    }

    fun restorePlayer(id: String) {
        val archived = archivedPlayers
        val settings = archived.single { it.id == id }
        val position = availablePosition(settings.position)
        settings.inheritLayout(position)
        settings.positionReleased = false
        shared.edit {
            putString("players", JSONArray(playerIds + id).toString())
            putString("archivedPlayers", JSONArray(archived.map { it.id } - id).toString())
        }
    }

    fun reservedPositions(excluding: String? = null): Set<Position> =
        playerIds.filter { it != excluding }.map { PlayerSettings(context, it) }
            .filterNot { it.positionReleased }.map { it.position }.toSet()

    fun availablePosition(preferred: Position = Position.BOTTOM_RIGHT): Position {
        val occupied = reservedPositions()
        return (listOf(preferred) + Position.placementOrder).first { it !in occupied }
    }

    fun addPlayer(type: PlayerType = PlayerType.DEFAULT): String {
        val ids = playerIds
        val position = availablePosition()
        val nextId = shared.getInt("nextPlayerId", 2)
        val id = nextId.toString()
        PlayerSettings(context, id).apply {
            this.type = type
            inheritLayout(position)
        }
        shared.edit {
            putString("players", JSONArray(ids + id).toString())
            putInt("nextPlayerId", nextId + 1)
        }
        return id
    }
    fun removePlayer(id: String) {
        shared.edit { putString("players", JSONArray(playerIds.filterNot { it == id }).toString()) }
        // Finish queued preference writes before deleting the reference and its preview.
        context.getSharedPreferences("player_$id", Context.MODE_PRIVATE).edit(commit = true) { clear() }
        context.deleteSharedPreferences("player_$id")
    }
    var upnpServer: String
        get() = shared.getString("upnpServer", "")!!
        set(value) { shared.edit { putString("upnpServer", value) } }
    fun history(type: PlayerType) = RecentHistory(shared, type)

    val favourites: List<PlaylistEntry>
        get() {
            val entries = JSONArray(shared.getString("favourites", "[]")!!)
            return List(entries.length()) {
                val entry = entries.getJSONObject(it)
                PlaylistEntry(entry.getString("uri"),
                    if (entry.isNull("title")) null else entry.getString("title"),
                    if (entry.isNull("durationSeconds")) null else entry.getDouble("durationSeconds"),
                    if (entry.isNull("mimeType")) null else entry.getString("mimeType"))
            }
        }

    fun addFavourite(entry: PlaylistEntry) {
        saveFavourites(listOf(entry) + favourites.filterNot { it.uri == entry.uri })
    }

    fun removeFavourite(uri: String) {
        saveFavourites(favourites.filterNot { it.uri == uri })
    }

    private fun saveFavourites(entries: List<PlaylistEntry>) {
        shared.edit { putString("favourites", favouritesJson(entries).toString()) }
    }

    fun favouritesJson(entries: List<PlaylistEntry> = favourites) = JSONArray(entries.map {
        JSONObject().put("uri", it.uri).put("title", it.title ?: JSONObject.NULL)
            .put("durationSeconds", it.durationSeconds ?: JSONObject.NULL)
            .put("mimeType", it.mimeType ?: JSONObject.NULL)
    })

    fun player(id: String): PlayerSettings {
        playerIds.single { it == id }
        return PlayerSettings(context, id)
    }

    var playlistCacheHours: Int
        get() = shared.getInt("playlistCacheHours", 6)
        set(value) { shared.edit { putInt("playlistCacheHours", value) } }

    var debugEnabled: Boolean
        get() = shared.getBoolean("debugEnabled", false)
        set(value) { shared.edit { putBoolean("debugEnabled", value) } }
}
