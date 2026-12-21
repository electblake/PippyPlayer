package app.pippyplayer.tv

import android.content.Intent
import androidx.core.graphics.createBitmap
import android.net.ConnectivityManager
import androidx.core.net.toUri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.net.Inet4Address
import java.io.File

class MainActivity : ComponentActivity() {
    private var allowed by mutableStateOf(false)
    private var controllerOrigin by mutableStateOf<String?>(null)
    override fun onResume() {
        super.onResume()
        allowed = Settings.canDrawOverlays(this)
        if (intent.hasExtra("controller_origin")) {
            controllerOrigin = intent.getStringExtra("controller_origin")!!
        } else {
            val network = getSystemService(ConnectivityManager::class.java)
            controllerOrigin = network.getLinkProperties(network.activeNetwork)?.linkAddresses
                ?.firstOrNull { it.address is Inet4Address }?.let { "http://${it.address.hostAddress}" }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (File(filesDir, PippyPlayerApplication.CRASH_REPORT).exists()) {
            startActivity(Intent(this, CrashActivity::class.java))
            finish()
            return
        }
        setContent {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { createContent() }, update = {
                permission.visibility = if (allowed) View.GONE else View.VISIBLE
                start.isEnabled = allowed && !PlayerState.running
                stop.isEnabled = PlayerState.running
                debug.isEnabled = PlayerState.running
                debug.text = if (PlayerState.debugEnabled) "Debug info: On" else "Debug info: Off"
                val connected = PlayerState.running && controllerOrigin != null
                remoteTitle.text = if (connected) "Remote control" else "Remote offline"
                qr.visibility = if (connected) View.VISIBLE else View.GONE
                address.visibility = qr.visibility
                val host = controllerOrigin ?: return@AndroidView
                val origin = if (intent.hasExtra("controller_origin")) host else "$host:${PlayerState.controllerPort}"
                val url = "$origin/${PlayerState.token}"
                if (PlayerState.running && address.text.toString() != url) {
                    address.text = url
                    drawCode()
                }
            })
        }
    }

    private lateinit var permission: Button
    private lateinit var start: Button
    private lateinit var stop: Button
    private lateinit var debug: Button
    private lateinit var qr: ImageView
    private lateinit var remoteTitle: TextView
    private lateinit var address: TextView

    private fun drawCode() {
        val side = minOf(qr.width, qr.height)
        if (side == 0 || address.text.isEmpty()) return
        val matrix = QRCodeWriter().encode(address.text.toString(), BarcodeFormat.QR_CODE, side, side)
        qr.setImageBitmap(createBitmap(side, side).apply {
            val pixels = IntArray(side * side) { i ->
                if (matrix[i % side, i / side]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }
            setPixels(pixels, 0, side, 0, 0, side, side)
        })
    }

    private fun createContent(): View {
        val padding = (24 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(padding, padding, padding, padding)
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val remote = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, 0, 0, 0)
        }
        content.addView(ScrollView(this).apply { addView(actions) }, LinearLayout.LayoutParams(0, -1, 1f))
        content.addView(remote, LinearLayout.LayoutParams(0, -1, 1f))
        fun label(parent: LinearLayout, value: String, size: Float = 16f) = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(getColor(R.color.home_text))
            setPadding(0, 0, 0, padding / 3)
            parent.addView(this)
        }
        fun action(value: String, click: () -> Unit) = Button(this).apply {
            text = value
            isAllCaps = false
            setOnClickListener { click() }
            actions.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        actions.brandTitle("PippyPlayer")
        permission = action("Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
        }
        start = action("Start PippyPlayer") {
            startForegroundService(Intent(this, PlayerService::class.java))
        }
        stop = action("Stop PippyPlayer") {
            stopService(Intent(this, PlayerService::class.java))
        }
        debug = action("Debug info: Off") {
            startService(Intent(this, PlayerService::class.java).putExtra("debugEnabled", !PlayerState.debugEnabled))
        }
        action("App updates") { startActivity(Intent(this, UpdateActivity::class.java)) }
        action("Settings") { startActivity(Intent(this, SettingsActivity::class.java)) }
        action(getString(R.string.remote_settings)) { startActivity(Intent(this, PauseSyncActivity::class.java)) }
        action(getString(R.string.face_title)) { startActivity(Intent(this, FaceActivity::class.java)) }
        start.addOnLayoutChangeListener { _, _, top, _, _, _, _, _, _ ->
            remote.post { remote.setPadding(padding, top, 0, 0) }
        }
        remoteTitle = label(remote, "", 20f).apply {
            setTextColor(getColor(R.color.brand_blue))
        }
        qr = ImageView(this).apply {
            contentDescription = "Scan to open your PippyPlayer controller"
            scaleType = ImageView.ScaleType.CENTER
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> drawCode() }
            remote.addView(this, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        address = label(remote, "", 14f).apply {
            setTextIsSelectable(true)
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(0, padding / 2, 0, 0)
        }
        return content
    }
}
