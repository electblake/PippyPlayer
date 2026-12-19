package app.pippyplayer.tv

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

class PauseSyncActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var test: Button
    private lateinit var accessibility: Button
    private lateinit var notifications: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (20 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        content.addView(Switch(this).apply {
            setText(R.string.pause_sync_switch)
            textSize = 22f
            minHeight = (48 * resources.displayMetrics.density).toInt()
            isChecked = PauseSync.enabled(context)
            setOnCheckedChangeListener { _, value -> PauseSync.enable(context, value) }
        })
        status = TextView(this).apply { textSize = 16f }
        content.addView(status)
        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { action() }
            content.addView(this)
        }
        fun settings(label: String, action: String): Button {
            val intent = Intent(action)
            return button(label) { startActivity(intent) }.apply {
                isEnabled = intent.resolveActivity(packageManager) != null
            }
        }
        accessibility = settings("Accessibility settings", Settings.ACTION_ACCESSIBILITY_SETTINGS)
        notifications = settings("Notification access", Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        test = button("Test remote") { PauseSync.test() }
        button("Copy diagnostics") {
            refresh()
            val report = buildString {
                appendLine("PippyPlayer ${packageManager.getPackageInfo(packageName, 0).versionName}")
                appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                appendLine("Pause sync: ${PauseSync.enabled(this@PauseSyncActivity)}")
                append(status.text)
            }
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Pause sync", report))
        }
        setContentView(ScrollView(this).apply { addView(content) })
    }

    override fun onResume() {
        super.onResume()
        PauseSync.changed = ::refresh
        refresh()
    }

    override fun onPause() {
        PauseSync.changed = null
        super.onPause()
    }

    private fun refresh() {
        val configured = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { ComponentName.unflattenFromString(it) == ComponentName(this, PauseKeyService::class.java) } == true
        val granted = PauseSync.granted(this)
        fun connection(configured: Boolean, connected: Boolean, button: Button) = when {
            configured && connected -> "Connected"
            configured -> "Enabled, disconnected"
            !button.isEnabled -> "Settings unavailable"
            else -> "Access required"
        }
        status.text = buildString {
            appendLine("Remote keys: ${connection(configured, PauseSync.keys != null, accessibility)}")
            appendLine("Media sessions: ${connection(granted, PauseSync.sessionsConnected, notifications)}")
            appendLine("Controller: " + if (PlayerState.running) "Running" else "Stopped")
            append(PauseSync.report())
        }
        test.isEnabled = PauseSync.enabled(this) && configured && PauseSync.keys != null
    }
}
