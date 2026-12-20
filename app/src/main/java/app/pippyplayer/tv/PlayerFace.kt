package app.pippyplayer.tv

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

internal data class FaceReference(val encoder: Recognition, val vector: Embedding, val preview: String? = null)

internal class PlayerFace(private val player: PlayerRuntime) {
    private val prefs = player.getSharedPreferences("player_${player.id}", Context.MODE_PRIVATE)
    var reference = prefs.getString("faceVector", null)?.let {
        FaceReference(Recognition.valueOf(prefs.getString("faceEncoder", null)!!), Embedding.deserialize(it),
            prefs.getString("facePreview", null))
    }
        private set
    fun preview(version: String) = if (version == prefs.getString("facePreviewId", null)) reference?.preview else null
    val skip = FaceSkip(player)
    val skipEnabled get() = prefs.getBoolean("skipUnmatched", false)
    val skipDelay get() = prefs.getInt("skipDelay", 3)

    fun enableSkip(enabled: Boolean) {
        prefs.edit { putBoolean("skipUnmatched", enabled && reference != null) }
        skip.restart()
    }

    fun setDelay(seconds: Int) {
        prefs.edit { putInt("skipDelay", seconds) }
        skip.restart()
    }

    var capturing = false
    var message = ""

    fun save(value: FaceReference?) {
        reference = value
        prefs.edit {
            if (value == null) putBoolean("skipUnmatched", false)
            putString("facePreview", value?.preview)
            putString("facePreviewId", value?.preview?.let { java.util.UUID.randomUUID().toString() })
            putString("faceVector", value?.vector?.serialize())
            putString("faceEncoder", value?.encoder?.name)
        }
        skip.restart()
        PlayerState.facePreviews.value++
        message = ""
    }

    fun snapshot() = JSONObject()
        .put("skipEnabled", skipEnabled).put("skipDelay", skipDelay)
        .put("saved", reference != null)
        .put("preview", prefs.getString("facePreviewId", null))
        .put("capturing", capturing).put("message", message)
}
