package app.pippyplayer.tv

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.AdapterView
import java.net.URI
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SettingsActivity : Activity() {
    private val scope = MainScope()
    private lateinit var stopObserving: () -> Unit

    override fun onDestroy() {
        stopObserving()
        scope.cancel()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = PlaybackSettings(this)
        val playerIds = shared.playerIds
        var settings = playerIds.firstOrNull()?.let { shared.player(it) }
        val padding = (24 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        fun label(value: String, size: Float = 16f) = TextView(this).apply {
            text = value
            if (value.isEmpty()) visibility = View.GONE
            textSize = size
            if (size == 20f) setTextColor(getColor(R.color.brand_blue))
            setPadding(0, padding / 4, 0, padding / 4)
            content.addView(this)
        }
        content.brandTitle("Settings")
        fun serverField(title: String, keyboard: Int) = EditText(this).apply {
            id = View.generateViewId()
            inputType = keyboard
            setSingleLine(true)
            contentDescription = title
            label(title).labelFor = id
            content.addView(this)
        }
        label("Playback errors", 20f)
        val actionsOnError = Spinner(this).apply {
            contentDescription = "Playback errors"
            adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item,
                PlaybackErrorAction.entries.map { it.label })
            setSelection(shared.playbackErrors.ordinal)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                    val action = PlaybackErrorAction.entries[position]
                    if (shared.playbackErrors != action) shared.playbackErrors = action
                }
                override fun onNothingSelected(parent: AdapterView<*>) = Unit
            }
        }
        content.addView(actionsOnError)
        stopObserving = shared.observePlaybackErrors { actionsOnError.setSelection(it.ordinal) }
        label("Stash API", 20f)
        val stashServer = serverField("Stash server URL", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        stashServer.setText(shared.stashServer)
        val apiKey = serverField("API key (optional)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        apiKey.isSaveEnabled = false
        apiKey.setText(shared.stashApiKey)
        val actions = LinearLayout(this)
        content.addView(actions)
        val result = label("")
        result.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        actions.addView(Button(this).apply {
            text = getString(R.string.save_stash_api_key)
            setOnClickListener {
                shared.stashServer = stashServer.text.toString().trim()
                shared.stashApiKey = apiKey.text.toString().trim()
                finish()
            }
        })
        actions.addView(Button(this).apply {
            text = getString(R.string.test_connection)
            setOnClickListener {
                val server = stashServer.text.toString().trim()
                val key = apiKey.text.toString().trim()
                isEnabled = false
                result.visibility = View.VISIBLE
                result.setText(R.string.testing_connection)
                scope.launch {
                    val connected = withContext(Dispatchers.IO) { StashApiVideoProvider.testConnection(server, key) }
                    result.setText(if (connected) R.string.connection_success else R.string.connection_failed)
                    isEnabled = true
                }
            }
        })
        label("DLNA server", 20f)
        val saved = URI(shared.upnpServer)
        val server = serverField("Server address", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        server.setText(saved.host)
        val port = serverField("Port", InputType.TYPE_CLASS_NUMBER)
        if (saved.port != -1) port.setText(saved.port.toString())
        content.addView(Button(this).apply {
            text = getString(R.string.save_dlna_server)
            setOnClickListener {
                val host = server.text.toString().trim()
                val portNumber = if (port.text.isEmpty()) -1 else port.text.toString().toInt()
                shared.upnpServer = if (host.isEmpty()) "" else URI("upnp", null, host, portNumber, null, null, null).toString()
                finish()
            }
        })
        label("Playlist cache", 20f)
        val hoursLabel = label("Cache duration (hours)")
        val hours = EditText(this).apply {
            id = View.generateViewId()
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(shared.playlistCacheHours.toString())
            contentDescription = "Playlist cache duration in hours"
        }
        hoursLabel.labelFor = hours.id
        content.addView(hours)
        content.addView(Button(this).apply {
            text = "Save cache duration"
            setOnClickListener {
                shared.playlistCacheHours = hours.text.toString().toInt()
                finish()
            }
        })
        val cacheStatus = label("", 14f).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        content.addView(Button(this).apply {
            text = "Clear playlist cache"
            setOnClickListener {
                scope.launch {
                    PlaylistCache(this@SettingsActivity).clear()
                    cacheStatus.visibility = View.VISIBLE
                    cacheStatus.text = "Playlist cache cleared."
                }
            }
        })
        label("Import recent URLs", 20f)
        val importStatus = label("")
        for (type in PlayerType.entries.filterNot { it.usesStashServer }) {
            content.addView(Button(this).apply {
                text = getString(R.string.recent_import, type.label)
                setOnClickListener {
                    val history = shared.history(type)
                    history.importLegacy()
                    importStatus.visibility = View.VISIBLE
                    importStatus.text = getString(R.string.recent_count, type.label, history.recentUrls.size)
                }
            })
        }
        label("Player buffer settings", 20f)
        if (playerIds.isEmpty()) label("No players", 16f)
        val playerSelector = Spinner(this).apply {
            contentDescription = "Player"
            adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item,
                playerIds.map { shared.player(it).name })
        }
        content.addView(playerSelector)
        val cacheLabel = label("Resume buffer after a stall (milliseconds)")
        val cache = EditText(this).apply {
            id = View.generateViewId()
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(settings?.networkCacheMs?.toString().orEmpty())
            contentDescription = "Resume buffer after a stall in milliseconds"
        }
        cacheLabel.labelFor = cache.id
        content.addView(cache)
        playerSelector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                settings = shared.player(playerIds[position])
                cache.setText(settings?.networkCacheMs?.toString().orEmpty())
            }
            override fun onNothingSelected(parent: AdapterView<*>) {}
        }
        content.addView(Button(this).apply {
            text = "Save player buffer"
            isEnabled = playerIds.isNotEmpty()
            setOnClickListener {
                shared.player(playerIds[playerSelector.selectedItemPosition]).saveNetworkCacheMs(cache.text.toString().toInt())
                finish()
            }
        })
        label("Device info", 20f)
        val deviceInfo = label("Reading device information…", 14f).apply { setTextIsSelectable(true) }
        scope.launch {
            val report = withContext(Dispatchers.IO) { DeviceInfo.report(this@SettingsActivity) }
            deviceInfo.text = report
            DiagnosticLog.write(this@SettingsActivity, "DEVICE_INFO\n$report")
        }
        setContentView(ScrollView(this).apply { addView(content) })
        apiKey.requestFocus()
    }
}
