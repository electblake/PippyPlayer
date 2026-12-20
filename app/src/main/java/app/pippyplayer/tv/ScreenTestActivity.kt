package app.pippyplayer.tv

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

// Only the public sample photos belong in this capturable window.
class ScreenTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val status = TextView(this).apply { gravity = Gravity.CENTER; textSize = 20f }
        content.addView(status, -1, -2)
        val photos = LinearLayout(this)
        content.addView(photos, LinearLayout.LayoutParams(-1, 0, 1f))
        fun photo(name: String) = ImageView(this).apply {
            setImageBitmap(assets.open("faces/$name.jpg").use { BitmapFactory.decodeStream(it) })
            contentDescription = name
            photos.addView(this, LinearLayout.LayoutParams(0, -1, 1f))
        }
        val match = photo("match")
        photo("right")
        PlayerState.matchLeft = true
        val swap = Button(this).apply {
            setText(R.string.swap_left)
            setOnClickListener {
                PlayerState.matchLeft = !PlayerState.matchLeft
                photos.removeView(match)
                photos.addView(match, if (PlayerState.matchLeft) 0 else 1)
                setText(if (PlayerState.matchLeft) R.string.swap_left else R.string.swap_right)
                status.setText(R.string.wait_frame)
            }
        }
        content.addView(swap, -1, -2)
        setContentView(content)
        swap.requestFocus()
        lifecycleScope.launch {
            snapshotFlow { PlayerState.screenStatus }.collect { status.text = it }
        }
    }

    private fun test(active: Boolean) {
        if (PlayerState.sharing) startService(Intent(this, PlayerService::class.java)
            .setAction("screenTest").putExtra("active", active))
    }

    override fun onResume() {
        super.onResume()
        test(true)
    }

    override fun onPause() {
        test(false)
        super.onPause()
    }
}
