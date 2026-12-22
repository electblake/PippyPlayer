package app.pippyplayer.tv

import android.content.Intent
import android.widget.Button
import android.widget.LinearLayout

internal fun LinearLayout.addDistributionActions() {
    addView(Button(context).apply {
        setText(R.string.updates_title)
        setOnClickListener { context.startActivity(Intent(context, UpdateActivity::class.java)) }
    })
}
