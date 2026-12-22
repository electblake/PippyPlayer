package app.pippyplayer.tv

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.core.text.inSpans
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun formatHistory(releases: List<ReleaseNotes>) = SpannableStringBuilder().apply {
    for ((tag, body) in releases) {
        if (isNotEmpty()) append("\n\n")
        inSpans(StyleSpan(Typeface.BOLD), RelativeSizeSpan(1.25f)) { append(tag) }
        val version = tag.removePrefix("v")
        for (line in body.trim().lines()) {
            if (line.startsWith("## [$version]") || line == "## $tag") continue
            val text = line.replace("**", "").replace("`", "")
            append('\n')
            if (text.startsWith("### ")) {
                inSpans(StyleSpan(Typeface.BOLD)) { append(text.removePrefix("### ")) }
            } else append(text)
        }
    }
}

class UpdateActivity : ComponentActivity() {
    private val scope = MainScope()
    private lateinit var status: TextView
    private lateinit var notes: TextView
    private lateinit var history: ScrollView
    private lateinit var check: Button
    private lateinit var download: Button
    private lateinit var permission: Button
    private lateinit var progress: ProgressBar
    private lateinit var installedVersion: String
    private var release: AppRelease? = null
    private var busy = false
    private var newer = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createContent()
        checkForUpdates()
    }

    internal fun createContent() {
        installedVersion = packageManager.getPackageInfo(packageName, 0).versionName!!
        val padding = (24 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        fun label(value: String, size: Float = 16f) = TextView(this).apply {
            text = value
            textSize = size
            setPadding(0, padding / 4, 0, padding / 4)
            content.addView(this)
        }
        content.brandTitle(getString(R.string.updates_title))
        label(getString(R.string.updates_installed, installedVersion))
        status = label("").apply {
            setTextColor(getColor(R.color.brand_blue))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        check = Button(this).apply {
            setText(R.string.updates_check)
            setOnClickListener { checkForUpdates() }
        }
        content.addView(check)
        permission = Button(this).apply {
            setText(R.string.updates_permission)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:$packageName".toUri()))
            }
        }
        content.addView(permission)
        download = Button(this).apply {
            setText(R.string.updates_download)
            setOnClickListener { downloadUpdate() }
        }
        content.addView(download)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = getColorStateList(R.color.brand_blue)
            progressBackgroundTintList = getColorStateList(R.color.brand_purple)
            max = 100
            visibility = View.GONE
        }
        content.addView(progress)
        notes = TextView(this).apply {
            textSize = 16f
            setTextColor(getColor(R.color.home_text))
            setPadding(padding / 2, padding / 2, padding / 2, padding / 2)
        }
        val outline = GradientDrawable().apply {
            cornerRadius = padding / 2f
            setStroke(padding / 12, getColor(R.color.brand_blue))
        }
        history = ScrollView(this).apply {
            isFocusable = true
            visibility = View.GONE
            setOnFocusChangeListener { view, focused -> view.background = if (focused) outline else null }
            addView(notes)
        }
        content.addView(history, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(content)
    }

    override fun onResume() {
        super.onResume()
        updateButtons()
    }

    private fun updateButtons() {
        val allowed = packageManager.canRequestPackageInstalls()
        check.isEnabled = !busy
        permission.visibility = if (newer && !allowed) View.VISIBLE else View.GONE
        permission.isEnabled = !busy
        download.visibility = if (newer) View.VISIBLE else View.GONE
        download.isEnabled = newer && allowed && !busy
    }

    private fun checkForUpdates() {
        busy = true
        newer = false
        updateButtons()
        progress.visibility = View.GONE
        status.setText(R.string.updates_checking)
        history.visibility = View.GONE
        scope.launch {
            val latest = withContext(Dispatchers.IO) { GitHubUpdates.latest(ReleaseVersion.parse(installedVersion)) }
            showRelease(latest)
        }
    }

    internal fun showRelease(latest: AppRelease) {
        release = latest
        newer = latest.history.isNotEmpty()
        status.text = if (newer) getString(R.string.updates_available, latest.tag)
            else getString(R.string.updates_current)
        notes.text = formatHistory(latest.history)
        history.scrollTo(0, 0)
        history.visibility = if (newer) View.VISIBLE else View.GONE
        busy = false
        updateButtons()
        if (newer) {
            if (packageManager.canRequestPackageInstalls()) download.requestFocus() else permission.requestFocus()
        } else check.requestFocus()
    }

    internal fun showProgress(percent: Int) {
        progress.visibility = View.VISIBLE
        progress.progress = percent
        status.text = getString(R.string.updates_downloading, percent)
    }

    internal fun showCompleted() {
        progress.visibility = View.GONE
        status.setText(R.string.updates_installing)
        busy = false
        updateButtons()
    }

    private fun downloadUpdate() {
        val latest = release!!
        busy = true
        updateButtons()
        showProgress(0)
        scope.launch {
            val apk = withContext(Dispatchers.IO) {
                val directory = File(filesDir, "updates")
                java.nio.file.Files.createDirectories(directory.toPath())
                val file = File(directory, "pippyplayer.apk")
                GitHubUpdates.download(latest, file) { percent ->
                    withContext(Dispatchers.Main) {
                        showProgress(percent)
                    }
                }
                file
            }
            val uri = FileProvider.getUriForFile(this@UpdateActivity, "$packageName.updates", apk)
            showCompleted()
            stopService(Intent(this@UpdateActivity, PlayerService::class.java))
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

class UpdateFileProvider : FileProvider()
