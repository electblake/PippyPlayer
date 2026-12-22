package app.pippyplayer.tv

import android.app.Activity
import android.graphics.Rect
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.widget.doAfterTextChanged
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        val padding = (24 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        val scroll = ScrollView(this).apply { addView(content) }
        fun label(value: String, size: Float = 16f) = TextView(this).apply {
            text = value
            textSize = size
            setPadding(0, padding / 4, 0, padding / 4)
        }
        fun status() = label("").apply {
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            content.addView(this)
        }
        fun TextView.showStatus(message: String) {
            text = message
            visibility = View.VISIBLE
            doOnLayout { requestRectangleOnScreen(Rect(0, 0, width, height)) }
        }
        fun row(title: String) = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(title).apply { setTextColor(getColor(R.color.brand_blue)) },
                LinearLayout.LayoutParams(padding * 10, -2))
            content.addView(this)
        }
        var previous: View? = null
        fun LinearLayout.control(view: View, vertical: Boolean = true) {
            if (view.id == View.NO_ID) view.id = View.generateViewId()
            if (vertical) {
                previous?.let {
                    it.nextFocusDownId = view.id
                    view.nextFocusUpId = it.id
                }
                previous = view
            }
            view.foreground = ContextCompat.getDrawable(this@SettingsActivity, R.drawable.settings_focus)
            addView(view, LinearLayout.LayoutParams(0, -2, 1f))
        }
        fun field(title: String, initial: String, keyboard: Int, description: String = title): EditText {
            val input = EditText(this).apply {
                showSoftInputOnFocus = false
                isCursorVisible = false
                setOnClickListener {
                    // TV keyboards can float over the form without resizing the window.
                    scroll.scrollTo(0, (parent as View).top - padding)
                    isCursorVisible = true
                    getSystemService(InputMethodManager::class.java).showSoftInput(this, 0)
                }
                setOnKeyListener { _, key, event ->
                    when (key) {
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            if (event.action == KeyEvent.ACTION_UP) performClick()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            val direction = if (key == KeyEvent.KEYCODE_DPAD_UP) View.FOCUS_UP else View.FOCUS_DOWN
                            if (event.action == KeyEvent.ACTION_DOWN) focusSearch(direction).requestFocus()
                            true
                        }
                        else -> false
                    }
                }
                ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
                    if (!insets.isVisible(WindowInsetsCompat.Type.ime())) isCursorVisible = false
                    insets
                }
                setOnFocusChangeListener { _, focused -> if (!focused) isCursorVisible = false }
                id = View.generateViewId()
                setSingleLine(true)
                inputType = keyboard
                contentDescription = description
                setText(initial)
            }
            row(title).apply {
                getChildAt(0).labelFor = input.id
                control(input)
            }
            return input
        }
        fun button(title: String, action: Button.() -> Unit) = Button(this).apply {
            text = title
            setOnClickListener { action() }
        }
        content.brandTitle("Settings")
        val actionsOnError = Spinner(this).apply {
            isFocusedByDefault = true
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
        row("Playback errors").control(actionsOnError)
        stopObserving = shared.observePlaybackErrors { actionsOnError.setSelection(it.ordinal) }
        val urlInput = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        val savedServer = shared.stashServer
        val savedKey = shared.stashApiKey
        val stashServer = field("Stash server URL", savedServer, urlInput)
        val apiKey = field("API key (optional)", savedKey,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        apiKey.isSaveEnabled = false
        val test = row("")
        val result = status()
        test.control(button(getString(R.string.test_connection)) {
            val server = stashServer.text.toString().trim()
            val key = apiKey.text.toString().trim()
            isClickable = false
            result.showStatus(getString(R.string.testing_connection))
            scope.launch {
                val connected = withContext(Dispatchers.IO) { StashApiVideoProvider.testConnection(server, key) }
                result.setText(if (connected) R.string.connection_success else R.string.connection_failed)
                isClickable = true
            }
        })
        val saved = URI(shared.upnpServer)
        val savedHost = saved.host.orEmpty()
        val savedPort = if (saved.port == -1) "" else saved.port.toString()
        val server = field("DLNA server", savedHost, urlInput, "Server address")
        val port = field("Port", savedPort, InputType.TYPE_CLASS_NUMBER)
        val savedHours = shared.playlistCacheHours.toString()
        val hours = field("Playlist cache (hours)", savedHours, InputType.TYPE_CLASS_NUMBER,
            "Playlist cache duration in hours")
        val buffers = playerIds.associateWith { shared.player(it).networkCacheMs.toString() }
        val drafts = buffers.toMutableMap()
        if (playerIds.isNotEmpty()) {
            val selector = Spinner(this).apply {
                contentDescription = "Player"
                adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item,
                    playerIds.map { shared.player(it).name })
            }
            row("Player").control(selector)
            var selected = playerIds.first()
            val buffer = field("Resume after stall (ms)", drafts.getValue(selected), InputType.TYPE_CLASS_NUMBER,
                "Resume buffer after a stall in milliseconds")
            buffer.doAfterTextChanged { drafts[selected] = it.toString() }
            selector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                    selected = playerIds[position]
                    buffer.setText(drafts.getValue(selected))
                }
                override fun onNothingSelected(parent: AdapterView<*>) = Unit
            }
        }
        val actions = LinearLayout(this)
        content.addView(actions)
        actions.control(button("Save") {
            if (stashServer.text.toString() != savedServer) shared.stashServer = stashServer.text.toString().trim()
            if (apiKey.text.toString() != savedKey) shared.stashApiKey = apiKey.text.toString().trim()
            if (server.text.toString() != savedHost || port.text.toString() != savedPort) {
                val host = server.text.toString().trim()
                val portNumber = if (port.text.isEmpty()) -1 else port.text.toString().toInt()
                shared.upnpServer = if (host.isEmpty()) "" else URI("upnp", null, host, portNumber, null, null, null).toString()
            }
            if (hours.text.toString() != savedHours) shared.playlistCacheHours = hours.text.toString().toInt()
            for ((id, value) in drafts) {
                if (value != buffers.getValue(id)) shared.player(id).saveNetworkCacheMs(value.toInt())
            }
            finish()
        })
        val cacheStatus = status()
        actions.control(button("Clear playlist cache") {
            scope.launch {
                PlaylistCache(this@SettingsActivity).clear()
                cacheStatus.showStatus(getString(R.string.playlist_cache_cleared))
            }
        }, vertical = false)
        val imports = row("Import recent URLs")
        val importStatus = status()
        for (type in PlayerType.entries.filterNot { it.usesStashServer }) {
            imports.control(button(type.label) {
                val history = shared.history(type)
                history.importLegacy()
                importStatus.showStatus(getString(R.string.recent_count, type.label, history.recentUrls.size))
            }, vertical = imports.childCount == 1)
        }
        content.addView(label("Device info", 20f).apply { setTextColor(getColor(R.color.brand_blue)) })
        val deviceInfo = label("Reading device information…", 14f).apply { setTextIsSelectable(true) }
        content.addView(deviceInfo)
        scope.launch {
            val report = withContext(Dispatchers.IO) { DeviceInfo.summary(this@SettingsActivity) }
            deviceInfo.text = report
            DiagnosticLog.write(this@SettingsActivity, "DEVICE_INFO\n${DeviceInfo.diagnosticReport(report)}")
        }
        setContentView(scroll)
        actionsOnError.requestFocus()
    }
}
