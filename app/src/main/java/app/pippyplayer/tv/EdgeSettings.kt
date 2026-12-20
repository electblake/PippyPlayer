package app.pippyplayer.tv

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONObject

internal data class Edges(val top: Int, val bottom: Int, val left: Int, val right: Int) {
    constructor(all: Int) : this(all, all, all, all)
    val uniform get() = top == bottom && top == left && top == right
    val active get() = top != 0 || bottom != 0 || left != 0 || right != 0
}

internal class EdgeSettings(private val preferences: SharedPreferences, prefix: String, private val shared: () -> Int) {
    companion object {
        val sides = listOf("Top", "Bottom", "Left", "Right")
        val edgeKeys = sides.flatMap { listOf("edgeSoftness$it", "fadeFalloff$it") }.toSet()
    }

    private val mode = prefix + "Advanced"
    private val keys = sides.map { prefix + it }
    private val advanced get() = preferences.getBoolean(mode, false)

    val effective: Edges get() {
        val value = shared()
        if (!advanced) return Edges(value)
        val (top, bottom, left, right) = keys.map { preferences.getInt(it, value) }
        return Edges(top, bottom, left, right)
    }

    fun value(key: String): Int = preferences.getInt(key, shared())

    fun snapshot(state: JSONObject) {
        state.put(mode, advanced)
        val value = shared()
        for (key in keys) state.put(key, preferences.getInt(key, value))
    }

    fun update(fields: Map<String, String>): Boolean {
        val editing = keys.any { it in fields }
        if (mode !in fields && !editing) return false
        val enabled = fields[mode]?.toBooleanStrict()
        preferences.edit {
            if (enabled != null) putBoolean(mode, enabled)
            if ((editing || enabled == true) && !preferences.contains(keys.first())) {
                val value = shared()
                for (key in keys) putInt(key, value)
            }
            for (key in keys) fields[key]?.let { putInt(key, it.toInt()) }
        }
        return true
    }
}
