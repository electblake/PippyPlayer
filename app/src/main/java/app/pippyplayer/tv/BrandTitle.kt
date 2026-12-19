package app.pippyplayer.tv

import android.widget.LinearLayout
import android.widget.TextView

internal fun LinearLayout.brandTitle(title: String) {
    val size = (52 * resources.displayMetrics.density).toInt()
    val logo = context.getDrawable(R.drawable.pippyplayer_launcher)!!.apply {
        setBounds(0, 0, size, size)
    }
    addView(TextView(context).apply {
        text = title
        textSize = 24f
        setTextColor(context.getColor(R.color.home_text))
        setCompoundDrawablesRelative(logo, null, null, null)
        compoundDrawablePadding = size / 6
        setPadding(0, 0, 0, size / 5)
    })
}
