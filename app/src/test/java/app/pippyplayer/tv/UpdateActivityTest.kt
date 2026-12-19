package app.pippyplayer.tv

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.descendants
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UpdateActivityTest {
    @Test fun promptProgressAndCompletionUseTheTvPalette() {
        val screen = Robolectric.buildActivity(UpdateActivity::class.java).get()
        screen.createContent()
        val views = (screen.window.decorView as ViewGroup).descendants.toList()
        val labels = views.filterIsInstance<TextView>()
        val progress = views.filterIsInstance<ProgressBar>().single()
        val check = views.filterIsInstance<Button>().single { it.text == "Check for updates" }
        val focused = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_focused)
        assertEquals(screen.getColor(R.color.home_background), check.textColors.getColorForState(focused, 0))
        screen.showRelease(AppRelease("v99.0.0", "## [99.0.0] - 2026-12-19\n**New features**", "https://example.org/update.apk", 100))
        assertTrue(labels.any { it.text == "Update available: v99.0.0" })
        assertTrue(labels.any { it.text == "New features" && it.visibility == View.VISIBLE })
        screen.showProgress(61)
        assertEquals(61, progress.progress)
        assertEquals(View.VISIBLE, progress.visibility)
        assertEquals(screen.getColor(R.color.brand_blue), progress.progressTintList!!.defaultColor)
        assertTrue(labels.any { it.text == "Downloading update: 61%" })
        screen.showCompleted()
        assertEquals(View.GONE, progress.visibility)
        assertTrue(labels.any { it.text == "Download complete" })
        screen.showRelease(AppRelease("v0.1.0", "Older changes", "", 0))
        assertTrue(labels.any { it.text == "Up to date" })
        assertTrue(labels.any { it.text == "Older changes" && it.visibility == View.GONE })
    }
}
