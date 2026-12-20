package app.pippyplayer.tv

import android.view.Gravity
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID

enum class Position(vertical: Int, val column: Int) {
    TOP_LEFT(Gravity.TOP, 0), TOP_CENTER_LEFT(Gravity.TOP, 1), TOP_CENTER(Gravity.TOP, 2),
    TOP_CENTER_RIGHT(Gravity.TOP, 3), TOP_RIGHT(Gravity.TOP, 4),
    MIDDLE_LEFT(Gravity.CENTER_VERTICAL, 0), MIDDLE_CENTER_LEFT(Gravity.CENTER_VERTICAL, 1),
    MIDDLE_CENTER(Gravity.CENTER_VERTICAL, 2), MIDDLE_CENTER_RIGHT(Gravity.CENTER_VERTICAL, 3),
    MIDDLE_RIGHT(Gravity.CENTER_VERTICAL, 4),
    BOTTOM_LEFT(Gravity.BOTTOM, 0), BOTTOM_CENTER_LEFT(Gravity.BOTTOM, 1), BOTTOM_CENTER(Gravity.BOTTOM, 2),
    BOTTOM_CENTER_RIGHT(Gravity.BOTTOM, 3), BOTTOM_RIGHT(Gravity.BOTTOM, 4);

    // Intermediate columns use a physical left anchor plus a fraction of the available travel.
    val gravity = vertical or Gravity.getAbsoluteGravity(when (column) {
        2 -> Gravity.CENTER_HORIZONTAL
        4 -> Gravity.END
        else -> Gravity.START
    }, View.LAYOUT_DIRECTION_LTR)

    companion object {
        // Fill the original, more widely spaced anchors first.
        val placementOrder = entries.reversed().sortedBy { it.column % 2 }
    }
}
object PlayerState {
    val facePreviews = kotlinx.coroutines.flow.MutableStateFlow(0L)
    var running by mutableStateOf(false)
    var debugEnabled by mutableStateOf(false)
    var controllerPort by mutableStateOf(0)
    var token by mutableStateOf(UUID.randomUUID().toString())
}
