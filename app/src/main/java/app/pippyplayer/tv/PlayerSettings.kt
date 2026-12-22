package app.pippyplayer.tv

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

internal fun SharedPreferences.Editor.putVisual(key: String, value: Any) {
    when (value) {
        is Boolean -> putBoolean(key, value)
        is Float -> putFloat(key, value)
        is Int -> putInt(key, value)
    }
}

/** Persistent settings belonging to one registered player; shared settings live in PlaybackSettings. */
class PlayerSettings internal constructor(context: Context, val id: String) {
    private val preferences = context.getSharedPreferences("player_$id", Context.MODE_PRIVATE)
    var type: PlayerType
        get() = PlayerType.valueOf(preferences.getString("type", PlayerType.DEFAULT.name)!!)
        internal set(value) { preferences.edit { putString("type", value.name) } }
    var name: String
        get() = preferences.getString("name", "${type.label} $id")!!
        set(value) {
            val name = value.trim()
            preferences.edit { if (name.isEmpty()) remove("name") else putString("name", name) }
        }
    val size: Int get() = preferences.getInt("size", 30)
    val zoom: Float get() = preferences.getFloat("zoom", 1f)
    val position: Position get() = Position.valueOf(preferences.getString("position", Position.BOTTOM_RIGHT.name)!!)
    var positionReleased: Boolean
        get() = preferences.getBoolean("positionReleased", false)
        set(value) { preferences.edit { putBoolean("positionReleased", value) } }
    var showSpeedOverlay: Boolean
        get() = preferences.getBoolean("showSpeedOverlay", true)
        set(value) { preferences.edit { putBoolean("showSpeedOverlay", value) } }
    var ratingOverlayOpacity: Int
        get() = preferences.getInt("ratingOverlayOpacity", 100)
        set(value) { preferences.edit { putInt("ratingOverlayOpacity", value) } }
    var speedOverlayOpacity: Int
        get() = preferences.getInt("speedOverlayOpacity", 100)
        set(value) { preferences.edit { putInt("speedOverlayOpacity", value) } }
    var ratingOverlayPosition: Int
        get() = preferences.getInt("ratingOverlayPosition", 9)
        set(value) { preferences.edit { putInt("ratingOverlayPosition", value) } }
    var speedOverlayPosition: Int
        get() = preferences.getInt("speedOverlayPosition", 3)
        set(value) { preferences.edit { putInt("speedOverlayPosition", value) } }
    var showRatingOverlay: Boolean
        get() = preferences.getBoolean("showRatingOverlay", true)
        set(value) { preferences.edit { putBoolean("showRatingOverlay", value) } }
    var opacity: Int
        get() = preferences.getInt("opacity", 100)
        set(value) { preferences.edit { putInt("opacity", value) } }
    var panX: Int
        get() = preferences.getInt("panX", 0)
        set(value) { preferences.edit { putInt("panX", value) } }
    var panY: Int
        get() = preferences.getInt("panY", 0)
        set(value) { preferences.edit { putInt("panY", value) } }
    var autoCenter: Boolean
        get() = preferences.getBoolean("autoCenter", false)
        set(value) { preferences.edit { putBoolean("autoCenter", value) } }
    var centeringSeconds: Float
        get() = preferences.getFloat("centeringSeconds", 1f)
        set(value) { preferences.edit { putFloat("centeringSeconds", value) } }
    internal var centeringEasing: CenteringEasing
        get() = CenteringEasing.valueOf(preferences.getString("centeringEasing", CenteringEasing.SMOOTH.name)!!)
        set(value) { preferences.edit { putString("centeringEasing", value.name) } }
    var manualSpeed: Float
        get() = preferences.getFloat("manualSpeed", 1f)
        set(value) { preferences.edit { putFloat("manualSpeed", value) } }
    var showPersonBounds: Boolean
        get() = preferences.getBoolean("showPersonBounds", false)
        set(value) { preferences.edit { putBoolean("showPersonBounds", value) } }
    var flipHorizontal: Boolean
        get() = preferences.getBoolean("flipHorizontal", false)
        set(value) { preferences.edit { putBoolean("flipHorizontal", value) } }

    var flipVertical: Boolean
        get() = preferences.getBoolean("flipVertical", false)
        set(value) { preferences.edit { putBoolean("flipVertical", value) } }

    var rotation: Int
        get() = preferences.getInt("rotation", 0)
        set(value) { preferences.edit { putInt("rotation", value) } }

    internal val softnessEdges = EdgeSettings(preferences, "edgeSoftness") { edgeSoftness }
    internal val falloffEdges = EdgeSettings(preferences, "fadeFalloff") { fadeFalloff }
    var edgeSoftness: Int
        get() = preferences.getInt("edgeSoftness", 0)
        set(value) { preferences.edit { putInt("edgeSoftness", value) } }
    var cornerRadius: Int
        get() = preferences.getInt("cornerRadius", 0)
        set(value) { preferences.edit { putInt("cornerRadius", value) } }
    var fadeFalloff: Int
        get() = preferences.getInt("fadeFalloff", 50)
        set(value) { preferences.edit { putInt("fadeFalloff", value) } }
    val offsetX: Int get() = preferences.getInt("offsetX", 0)
    val offsetY: Int get() = preferences.getInt("offsetY", 0)
    val cropTop: Int get() = preferences.getInt("cropTop", 0)
    val cropRight: Int get() = preferences.getInt("cropRight", 0)
    val cropBottom: Int get() = preferences.getInt("cropBottom", 0)
    val cropLeft: Int get() = preferences.getInt("cropLeft", 0)
    var sorting: PlaylistSort
        get() = PlaylistSort.valueOf(preferences.getString("sorting", PlaylistSort.DEFAULT.name)!!)
        set(value) { preferences.edit { putString("sorting", value.name) } }
    var playlistLimit: Int
        get() = preferences.getInt("playlistLimit", DEFAULT_PLAYLIST_LIMIT)
        set(value) { preferences.edit { putInt("playlistLimit", value) } }
    var skipStars: Int
        get() = preferences.getInt("skipStars", 1)
        set(value) { preferences.edit { putInt("skipStars", value) } }
    var faceSpeedEnabled: Boolean
        get() = preferences.getBoolean("faceSpeedEnabled", false)
        set(value) { preferences.edit { putBoolean("faceSpeedEnabled", value) } }
    var absentSpeed: Float
        get() = preferences.getFloat("absentSpeed", 2f)
        set(value) { preferences.edit { putFloat("absentSpeed", value) } }
    init {
        for (key in listOf("absentDelay", "secondDelay")) {
            if (preferences.contains(key)) preferences.edit {
                putLong("${key}Ms", preferences.getInt(key, 0) * 1000L)
                remove(key)
            }
        }
    }
    var absentDelayMs: Long
        get() = preferences.getLong("absentDelayMs", 1000L)
        set(value) { preferences.edit { putLong("absentDelayMs", value) } }
    var secondSpeedEnabled: Boolean
        get() = preferences.getBoolean("secondSpeedEnabled", false)
        set(value) { preferences.edit { putBoolean("secondSpeedEnabled", value) } }
    var secondSpeed: Float
        get() = preferences.getFloat("secondSpeed", 3f)
        set(value) { preferences.edit { putFloat("secondSpeed", value) } }
    var secondDelayMs: Long
        get() = preferences.getLong("secondDelayMs", 5000L)
        set(value) { preferences.edit { putLong("secondDelayMs", value) } }
    var crossfade: Boolean
        get() = preferences.getBoolean("crossfade", false)
        set(value) { preferences.edit { putBoolean("crossfade", value) } }
    var loopPlaylist: Boolean
        get() = preferences.getBoolean("loopPlaylist", true)
        set(value) { preferences.edit { putBoolean("loopPlaylist", value) } }
    var repeatOne: Boolean
        get() = preferences.getBoolean("repeatOne", false)
        set(value) { preferences.edit { putBoolean("repeatOne", value) } }
    var linkedFields: Set<String>
        get() = preferences.getStringSet("linkedFields", emptySet())!!
        internal set(value) { preferences.edit { putStringSet("linkedFields", value) } }

    internal fun applyLinks(values: Map<String, Any>) {
        if (values.isEmpty()) return
        preferences.edit {
            for ((key, value) in values) {
                if (key == "showRatingOverlay" && type == PlayerType.DEFAULT) continue
                if (key !in EdgeSettings.edgeKeys) putVisual(key, value)
            }
        }
        // Seed untouched sides from this player's shared slider on the first individual edit.
        val edges = values.filterKeys { it in EdgeSettings.edgeKeys }.mapValues { it.value.toString() }
        if (edges.isNotEmpty()) {
            softnessEdges.update(edges)
            falloffEdges.update(edges)
        }
    }

    fun saveLayout(
        position: Position, size: Int, zoom: Float, offsetX: Int? = null, offsetY: Int? = null,
        cropTop: Int? = null, cropRight: Int? = null, cropBottom: Int? = null, cropLeft: Int? = null,
    ) {
        preferences.edit {
            putString("position", position.name)
            putInt("size", size)
            putFloat("zoom", zoom)
            offsetX?.let { putInt("offsetX", it) }
            offsetY?.let { putInt("offsetY", it) }
            cropTop?.let { putInt("cropTop", it) }
            cropRight?.let { putInt("cropRight", it) }
            cropBottom?.let { putInt("cropBottom", it) }
            cropLeft?.let { putInt("cropLeft", it) }
        }
    }

    val networkCacheMs: Int get() = preferences.getInt("networkCacheMs", 3000)
    internal var audioRules: AudioRules
        get() = AudioRules(
            detectMusic = preferences.getBoolean("detectMusic", false),
            musicConfidence = preferences.getInt("musicConfidence", 30),
            musicVolume = preferences.getInt("musicVolume", 0),
            detectTalking = preferences.getBoolean("detectTalking", false),
            talkingConfidence = preferences.getInt("talkingConfidence", 50),
            talkingVolume = preferences.getInt("talkingVolume", 50),
        )
        set(value) = preferences.edit {
            putBoolean("detectMusic", value.detectMusic)
            putInt("musicConfidence", value.musicConfidence)
            putInt("musicVolume", value.musicVolume)
            putBoolean("detectTalking", value.detectTalking)
            putInt("talkingConfidence", value.talkingConfidence)
            putInt("talkingVolume", value.talkingVolume)
        }

    var volume: Int
        get() = preferences.getInt("volume", 50)
        set(value) { preferences.edit { putInt("volume", value) } }
    var lastPlayedUrl: String
        get() = preferences.getString("lastPlayedUrl", "")!!
        set(value) { preferences.edit { putString("lastPlayedUrl", value) } }
    fun saveNetworkCacheMs(networkCacheMs: Int) {
        preferences.edit {
            putInt("networkCacheMs", networkCacheMs)
        }
    }
}
