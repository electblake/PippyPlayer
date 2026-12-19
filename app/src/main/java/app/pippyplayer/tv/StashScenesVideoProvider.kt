package app.pippyplayer.tv

import androidx.core.net.toUri
import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

internal object StashScenesVideoProvider : VideoProvider {
    // Keep the selected ID local to the provider. Only GraphQL variables carry it to Stash.
    override fun resolveUrl(url: String, serverAddress: String): String =
        serverAddress.toUri().buildUpon().fragment(url).build().toString()

    override fun read(url: String, apiKey: String, trace: SourceTrace?, limit: Int): LoadedPlaylist {
        val source = URI(url)
        return StashApiVideoProvider.savedScenes(source.resolve("/graphql"), source.fragment.toUri(), apiKey, trace, limit)
    }
}

private val resolutions = mapOf(
    "144p" to "VERY_LOW", "240p" to "LOW", "360p" to "R360P", "480p" to "STANDARD",
    "540p" to "WEB_HD", "720p" to "STANDARD_HD", "1080p" to "FULL_HD", "1440p" to "QUAD_HD",
    "4k" to "FOUR_K", "5k" to "FIVE_K", "6k" to "SIX_K", "7k" to "SEVEN_K", "8k" to "EIGHT_K", "Huge" to "HUGE"
)
private val captions = mapOf(
    "Deutsche" to "de", "English" to "en", "Español" to "es", "Français" to "fr",
    "Italiano" to "it", "日本" to "ja", "한국인" to "ko", "Holandés" to "nl",
    "Português" to "pt", "Русский" to "ru", "Unknown" to "00", "" to ""
)

private fun JSONArray.ids() = JSONArray(List(length()) { getJSONObject(it).getString("id") })

// Stash saves UI values (including labels and nested ranges) separately from the modifier.
internal fun sceneCriteria(saved: JSONObject): JSONObject = JSONObject().apply {
    for (field in saved.keys()) {
        val criterion = saved.get(field)
        when {
            field == "folder" -> put("files_filter", JSONObject().put("parent_folder", input(field, criterion as JSONObject)))
            field in setOf("AND", "OR", "NOT") || field.endsWith("_filter") ->
                put(field, sceneCriteria(criterion as JSONObject))
            criterion is JSONObject && criterion.has("value") -> put(field, input(field, criterion))
            else -> put(field, criterion)
        }
    }
}

private fun input(field: String, criterion: JSONObject): Any {
    val value = criterion.get("value")
    return when (field) {
        "organized", "interactive", "performer_favorite" -> criterion.getBoolean("value")
        "has_markers", "is_missing" -> criterion.getString("value")
        "duplicated" -> value
        "orientation" -> {
            val options = value as JSONArray
            JSONObject().put("value", JSONArray(List(options.length()) { options.getString(it).uppercase() }))
        }
        "resolution" -> criterion.put("value", resolutions.getValue(value as String))
        "captions" -> criterion.put("value", captions.getValue(value as String))
        "stash_id_endpoint" -> {
            val stash = value as JSONObject
            JSONObject().put("modifier", criterion.getString("modifier"))
                .put("endpoint", stash.get("endpoint")).put("stash_id", stash.get("stashID"))
        }
        "tags", "performer_tags", "groups", "studios", "performers", "galleries", "movies", "folder", "parent_folder" -> {
            if (value is JSONArray) return criterion.put("value", value.ids())
            val selection = value as JSONObject
            criterion.put("value", selection.getJSONArray("items").ids())
            if (selection.has("excluded")) criterion.put("excludes", selection.getJSONArray("excluded").ids())
            if (selection.has("depth")) criterion.put("depth", selection.getInt("depth"))
            criterion
        }
        else -> {
            if (value is JSONObject) {
                criterion.remove("value")
                for (key in value.keys()) {
                    val bound = value.get(key)
                    criterion.put(key, if (field.endsWith("_at") && bound is String) bound.trim().replace(' ', 'T') else bound)
                }
            }
            criterion
        }
    }
}
