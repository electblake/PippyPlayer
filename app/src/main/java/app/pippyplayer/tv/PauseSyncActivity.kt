package app.pippyplayer.tv

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch

class PauseSyncActivity : Activity() {
    private lateinit var toggle: Switch
    private lateinit var grant: Button
    private var requested: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requested = savedInstanceState?.getString("requested")
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (20 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
            brandTitle(getString(R.string.remote_settings))
        }
        toggle = Switch(this).apply {
            setText(R.string.pause_sync_switch)
            textSize = 22f
            minHeight = (48 * resources.displayMetrics.density).toInt()
            setOnClickListener {
                if (isChecked) enableSync() else PauseSync.enable(context, false)
            }
        }
        grant = Button(this).apply {
            setText(R.string.grant_permissions)
            isAllCaps = false
            setOnClickListener { enableSync() }
        }
        content.addView(toggle)
        content.addView(grant)
        setContentView(ScrollView(this).apply { addView(content) })
        toggle.requestFocus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("requested", requested)
        super.onSaveInstanceState(outState)
    }

    private fun hasKeys() = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?.split(':')?.any { ComponentName.unflattenFromString(it) == ComponentName(this, PauseKeyService::class.java) } == true

    private fun missingPermission() = when {
        !hasKeys() -> Settings.ACTION_ACCESSIBILITY_SETTINGS
        !PauseSync.granted(this) -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
        else -> null
    }

    private fun enableSync() {
        requested = missingPermission()
        toggle.isChecked = requested == null
        PauseSync.enable(this, toggle.isChecked)
        requested?.let { startActivity(Intent(it)) }
    }

    override fun onResume() {
        super.onResume()
        val returningFrom = requested
        requested = null
        val missing = missingPermission()
        grant.visibility = if (missing == null) View.GONE else View.VISIBLE
        if (missing != null && PauseSync.enabled(this)) PauseSync.enable(this, false)
        toggle.isChecked = PauseSync.enabled(this)
        // Only a successful accessibility grant can advance to the second settings screen.
        if (returningFrom != null && (missing == null ||
                returningFrom == Settings.ACTION_ACCESSIBILITY_SETTINGS && hasKeys())) {
            enableSync()
        }
    }
}
