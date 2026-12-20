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
    var capturing = false
    var message = ""

    fun save(value: FaceReference?) {
        reference = value
        prefs.edit {
            putString("facePreview", value?.preview)
            putString("facePreviewId", value?.preview?.let { java.util.UUID.randomUUID().toString() })
            putString("faceVector", value?.vector?.serialize())
            putString("faceEncoder", value?.encoder?.name)
        }
        PlayerState.facePreviews.value++
        message = ""
    }

    fun snapshot() = JSONObject()
        .put("saved", reference != null)
        .put("preview", prefs.getString("facePreviewId", null))
        .put("capturing", capturing).put("message", message)
}
