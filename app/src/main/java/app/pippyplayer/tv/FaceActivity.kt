package app.pippyplayer.tv

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.widget.Switch
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FaceActivity : ComponentActivity() {
    private fun modelsChanged() {
        if (PlayerState.sharing) startService(Intent(this, PlayerService::class.java).setAction("faceModelsChanged"))
    }

    private fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()

    private fun LinearLayout.label(value: String, size: Float = 16f) = TextView(context).apply {
        text = value
        textSize = size
        setPadding(0, dp(3), 0, dp(2))
        this@label.addView(this)
    }

    private fun LinearLayout.photo(bitmap: Bitmap, name: String) {
        addView(ImageView(context).apply {
            setImageBitmap(bitmap)
            contentDescription = name
            adjustViewBounds = true
        }, LinearLayout.LayoutParams(0, dp(128), bitmap.width / 320f))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val prefs = getSharedPreferences("face", MODE_PRIVATE)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(10), dp(24), dp(10))
            brandTitle(getString(R.string.face_title))
        }
        val actions = LinearLayout(this)
        content.addView(actions)
        val share = Button(this)
        val live = Button(this).apply {
            setText(R.string.screen_test)
            setOnClickListener { startActivity(Intent(this@FaceActivity, ScreenTestActivity::class.java)) }
        }
        for (button in listOf(share, live)) actions.addView(button, LinearLayout.LayoutParams(0, -2, 1f))
        val status = content.label("")
        content.label("Share the TV screen to scan other apps. Protected video, player overlays and this settings screen are excluded. Use the remote to capture a player face and enable automatic matching.", 14f)
        val methods = LinearLayout(this)
        content.addView(methods)
        var detection = Detection.valueOf(prefs.getString("detector", Detection.BUILTIN.name)!!)
        var recognition = Recognition.valueOf(prefs.getString("encoder", Recognition.BUILTIN.name)!!)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val slider = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        content.addView(slider)
        val distance = slider.label("")
        val threshold = SeekBar(this).apply {
            min = 1
            max = 200
            keyProgressIncrement = 1
            progress = prefs.getInt(recognition.thresholdKey, recognition.limit)
            contentDescription = "Recognition threshold (maximum cosine distance)"
            fun update(value: Int) { distance.text = getString(R.string.face_distance, value / 100.0) }
            update(progress)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                    update(value)
                    if (user) {
                        results.removeAllViews()
                        prefs.edit { putInt(recognition.thresholdKey, value) }
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        slider.addView(threshold, LinearLayout.LayoutParams(0, dp(48), 1f))
        val confidenceRow = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        val confidenceLabel = confidenceRow.label("")
        val confidence = SeekBar(this).apply {
            contentDescription = "Minimum face detection confidence"
            min = 1
            max = 100
            keyProgressIncrement = 1
        }
        confidenceRow.addView(confidence, LinearLayout.LayoutParams(0, dp(48), 1f))
        content.addView(confidenceRow)
        fun showConfidence() {
            confidenceRow.visibility = if (detection.defaultConfidence == null) View.GONE else View.VISIBLE
            if (detection.defaultConfidence != null) {
                confidence.progress = detection.confidence(this)
                confidenceLabel.text = getString(R.string.face_confidence, confidence.progress)
            }
        }
        showConfidence()
        confidence.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                if (!user) return
                confidenceLabel.text = getString(R.string.face_confidence, value)
                prefs.edit { putInt(detection.confidenceKey, value) }
                results.removeAllViews()
                modelsChanged()
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        val overlays = LinearLayout(this)
        val switches = mutableMapOf<String, Switch>()
        for ((key, title) in listOf("markers" to "Show tracking outlines", "labels" to "Show identity labels")) {
            overlays.addView(Switch(this).apply {
                text = title
                switches[key] = this
                isChecked = prefs.getBoolean(key, false)
                setPadding(dp(12), 0, dp(12), 0)
                setOnCheckedChangeListener { _, checked ->
                    if (prefs.getBoolean(key, false) == checked) return@setOnCheckedChangeListener
                    prefs.edit { putBoolean(key, checked) }
                    if (PlayerState.sharing) startService(Intent(this@FaceActivity, PlayerService::class.java)
                        .setAction("faceMarkersChanged"))
                }
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        content.addView(overlays)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { store, key ->
            switches[key]?.isChecked = store.getBoolean(key, false)
        }
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onCreate(owner: androidx.lifecycle.LifecycleOwner) = prefs.registerOnSharedPreferenceChangeListener(listener)
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) = prefs.unregisterOnSharedPreferenceChangeListener(listener)
        })
        val test = Button(this).apply { setText(R.string.face_run) }
        content.addView(test, -1, -2)
        content.addView(results)
        val saved = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(saved)
        val playback = PlaybackSettings(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                PlayerState.facePreviews.collect {
                    saved.removeAllViews()
                    for (id in playback.playerIds) {
                        val preview = getSharedPreferences("player_$id", MODE_PRIVATE)
                            .getString("facePreview", null) ?: continue
                        val bytes = Base64.decode(preview, Base64.NO_WRAP)
                        val row = LinearLayout(this@FaceActivity).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
                        row.addView(ImageView(this@FaceActivity).apply {
                            setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                        }, dp(64), dp(64))
                        row.label(playback.player(id).name).setPadding(dp(12), 0, 0, 0)
                        saved.addView(row)
                    }
                }
            }
        }
        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(scroll)
        val controls = mutableListOf<Button>()
        fun ready() = listOfNotNull(detection.asset, recognition.asset).all { it.file(this).isFile }
        var working = false
        fun updateLive() {
            live.isEnabled = PlayerState.sharing && ready() && !working
        }
        share.setOnClickListener {
            when {
                !android.provider.Settings.canDrawOverlays(this) -> startActivity(Intent(
                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
                PlayerState.sharing -> startService(Intent(this, PlayerService::class.java).setAction("stopProjection"))
                else -> ShareScreenActivity.request(this, manual = true)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                androidx.compose.runtime.snapshotFlow {
                    Triple(PlayerState.sharing, PlayerState.sharingRequested, PlayerState.screenStatus)
                }.collect { (sharing, requested, message) ->
                    share.text = when {
                        !android.provider.Settings.canDrawOverlays(this@FaceActivity) -> "Allow display over other apps"
                        sharing -> "Stop sharing"
                        requested -> "Waiting for permission"
                        else -> "Share TV screen"
                    }
                    share.isEnabled = !requested
                    status.text = message
                    updateLive()
                }
            }
        }
        fun busy(active: Boolean) {
            working = active
            updateLive()
            controls.forEach { it.isEnabled = !active }
            threshold.isEnabled = !active
            confidence.isEnabled = !active
            test.isEnabled = !active && ready()
        }
        fun method(title: String, options: List<String>, initial: Int, bundled: String,
                   asset: () -> FaceModel?, select: (Int) -> Unit) {
            val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            methods.addView(panel, LinearLayout.LayoutParams(0, -2, 1f))
            panel.label(title, 21f).setTextColor(getColor(R.color.brand_blue))
            val selector = Button(this)
            panel.addView(selector, -1, -2)
            val details = panel.label("", 14f)
            val install = Button(this)
            panel.addView(install, -1, -2)
            controls.addAll(listOf(selector, install))
            var index = initial
            fun refresh() {
                val model = asset()
                selector.text = options[index]
                val present = model != null && model.file(this).isFile
                details.text = when {
                    model == null -> bundled
                    present -> getString(R.string.face_installed, model.filename,
                        Formatter.formatFileSize(this, model.file(this).length()))
                    else -> model.filename
                }
                install.visibility = if (model != null && !present) View.VISIBLE else View.GONE
                if (model != null) install.text = getString(R.string.face_download,
                    Formatter.formatFileSize(this, model.bytes.toLong()))
                busy(false)
            }
            selector.setOnClickListener {
                AlertDialog.Builder(this).setSingleChoiceItems(options.toTypedArray(), index) { dialog, choice ->
                    index = choice
                    select(choice)
                    results.removeAllViews()
                    FaceRun(applicationContext).log("Selected detector=$detection recognizer=$recognition")
                    refresh()
                    dialog.dismiss()
                }.show()
            }
            install.setOnClickListener {
                val model = asset()!!
                val run = FaceRun(applicationContext)
                busy(true)
                install.text = getString(R.string.face_progress, 0)
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        run.traceWorker(model.title, "Download")
                        model.install(applicationContext, run) { percent ->
                            install.post { install.text = getString(R.string.face_progress, percent) }
                        }
                    }
                    refresh()
                    modelsChanged()
                    selector.requestFocus()
                }
            }
            refresh()
        }
        method("Face detection", Detection.entries.map { it.title }, detection.ordinal,
            "Version 16.1.7", { detection.asset }) {
            detection = Detection.entries[it]
            prefs.edit { putString("detector", detection.name) }
            showConfidence()
            modelsChanged()
        }
        method("Face recognition", Recognition.entries.map { it.title }, recognition.ordinal,
            "face_recognizer.tflite\nVersion 0.70.0  ${Formatter.formatFileSize(this, 3988392)}", { recognition.asset }) {
            recognition = Recognition.entries[it]
            prefs.edit { putString("encoder", recognition.name) }
            threshold.progress = prefs.getInt(recognition.thresholdKey, recognition.limit)
        }
        share.requestFocus()
        test.setOnClickListener {
            results.removeAllViews()
            val run = FaceRun(applicationContext)
            val limit = threshold.progress / 100.0
            val status = results.label("Running  ${run.id}")
            busy(true)
            val selectedDetector = detection
            val selectedEncoder = recognition
            lifecycleScope.launch {
                val result = withContext(Dispatchers.Default) {
                    run.traceWorker("${selectedDetector.title} / ${selectedEncoder.title}", "Self-test")
                    run.log("Detector=${selectedDetector.title} recognizer=${selectedEncoder.title} threshold=$limit")
                    run.stage("Detector initialization") { selectedDetector.open(applicationContext, run) }.use { detector ->
                        run.stage("Encoder initialization") { selectedEncoder.open(applicationContext, run) }.use { encoder ->
                            FaceTestRun(applicationContext, run, detector, encoder, limit).execute()
                        }
                    }
                }
                val verdict = when {
                    result.scenes.isEmpty() -> "Reference face not detected"
                    result.scenes.all { it.passed } -> "Pass"
                    else -> "Fail"
                }
                status.text = getString(R.string.face_summary, verdict, run.id, run.elapsed)
                run.log("$verdict PSS=${android.os.Debug.getPss()} KB")
                val photos = LinearLayout(this@FaceActivity)
                photos.photo(result.reference, "Reference")
                val captions = LinearLayout(this@FaceActivity)
                captions.label("Reference").layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                result.scenes.forEach { scene ->
                    photos.photo(scene.image, scene.summary)
                    captions.label(scene.summary).layoutParams =
                        LinearLayout.LayoutParams(0, -2, scene.image.width / 320f)
                }
                results.addView(photos)
                results.addView(captions)
                busy(false)
                test.requestFocus()
                scroll.post { scroll.scrollTo(0, content.height - scroll.height) }
            }
        }
    }
}
