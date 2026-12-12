package app.pippyplayer.tv

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

class RecentHistory internal constructor(private val shared: SharedPreferences, type: PlayerType) {
    private val urlsKey = "recentUrls.${type.name}"
    private val namesKey = "recentUrlNames.${type.name}"

    val recentUrls: List<String>
        get() {
            val urls = JSONArray(shared.getString(urlsKey, "[]")!!)
            return List(urls.length()) { urls.getString(it) }
        }

    val recentUrlNames: JSONObject
        get() = JSONObject(shared.getString(namesKey, "{}")!!)

    fun nameRecentUrl(url: String, name: String) {
        val names = recentUrlNames
        if (name.isEmpty()) names.remove(url) else names.put(url, name)
        shared.edit { putString(namesKey, names.toString()) }
    }

    fun removeRecentUrl(url: String) {
        val urls = recentUrls.filterNot { it == url }
        val names = recentUrlNames
        names.remove(url)
        shared.edit {
            putString(urlsKey, JSONArray(urls).toString())
            putString(namesKey, names.toString())
        }
    }

    fun recordPlayedUrl(url: String) {
        val urls = listOf(url) + recentUrls.filterNot { it == url }
        shared.edit { putString(urlsKey, JSONArray(urls).toString()) }
    }

    fun recordSelection(source: String, name: String) {
        // Collection sources carry sort options after the ID.
        val id = source.substringBefore('?')
        val (previous, others) = recentUrls.partition { it.substringBefore('?') == id }
        val names = recentUrlNames
        previous.forEach { names.remove(it) }
        names.put(source, name)
        shared.edit {
            putString(urlsKey, JSONArray(listOf(source) + others).toString())
            putString(namesKey, names.toString())
        }
    }

    fun importLegacy() {
        val legacy = JSONArray(shared.getString("recentUrls", "[]")!!)
        val legacyNames = JSONObject(shared.getString("recentUrlNames", "{}")!!)
        val urls = recentUrls.toMutableSet()
        val names = recentUrlNames
        for (index in 0 until legacy.length()) {
            val url = legacy.getString(index)
            urls.add(url)
            if (!names.has(url) && legacyNames.has(url)) names.put(url, legacyNames.getString(url))
        }
        shared.edit {
            putString(urlsKey, JSONArray(urls).toString())
            putString(namesKey, names.toString())
        }
    }
}
