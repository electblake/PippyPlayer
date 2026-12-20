package app.pippyplayer.tv

import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FaceActivity : ComponentActivity() {
    private fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()

    private fun LinearLayout.label(value: String, size: Float = 16f) = TextView(context).apply {
        text = value
        textSize = size
        setPadding(0, dp(6), 0, dp(4))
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
        val prefs = getSharedPreferences("face", MODE_PRIVATE)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(16))
            brandTitle(getString(R.string.face_title))
        }
        val methods = LinearLayout(this)
        content.addView(methods)
        fun method(title: String, details: String) {
            methods.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                label(title, 21f).setTextColor(getColor(R.color.brand_blue))
                label(details)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        method("Face detection", "Built-in ML Kit 16.1.7\nLandmarks")
        method("Face recognition", "Built-in MobileFaceNet 0.70.0\nface_recognizer.tflite  3,988,392 bytes")
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val distance = content.label("")
        val threshold = SeekBar(this).apply {
            min = 1
            max = 200
            keyProgressIncrement = 1
            progress = prefs.getInt("cosineDistance", 55)
            contentDescription = "Maximum cosine distance"
            fun update(value: Int) { distance.text = getString(R.string.face_distance, value / 100.0) }
            update(progress)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                    update(value)
                    if (user) {
                        results.removeAllViews()
                        prefs.edit { putInt("cosineDistance", value) }
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        content.addView(threshold, -1, dp(48))
        val test = Button(this).apply { setText(R.string.face_run) }
        content.addView(test, -1, -2)
        content.addView(results)
        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(scroll)
        test.requestFocus()
        test.setOnClickListener {
            results.removeAllViews()
            val run = FaceRun(applicationContext)
            val limit = threshold.progress / 100.0
            val status = results.label("Running  ${run.id}")
            test.isEnabled = false
            threshold.isEnabled = false
            lifecycleScope.launch {
                val result = withContext(Dispatchers.Default) {
                    run.log("ML Kit 16.1.7 bundled, MobileFaceNet built-in, threshold=$limit")
                    run.stage("ML Kit initialization") { BundledDetector() }.use { detector ->
                        run.stage("LiteRT initialization") { MobileFaceNet(applicationContext, run) }.use { encoder ->
                            FaceTestRun(applicationContext, run, detector, encoder, limit).execute()
                        }
                    }
                }
                val verdict = if (result.scenes.all { it.passed }) "Pass" else "Fail"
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
                threshold.isEnabled = true
                test.isEnabled = true
                test.requestFocus()
                scroll.post { scroll.scrollTo(0, content.height - scroll.height) }
            }.invokeOnCompletion { failure ->
                if (failure != null) run.log(failure.stackTraceToString())
            }
        }
    }
}
