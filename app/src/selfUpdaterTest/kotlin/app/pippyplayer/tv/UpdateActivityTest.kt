package app.pippyplayer.tv

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.ScrollView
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
        val history = listOf(
            ReleaseNotes("v99.0.0", "## [99.0.0] - 2026-12-19\n\n### Added\n\n- **New features**"),
            ReleaseNotes("v98.0.1", "### Fixed\n\n- Last change")
        )
        val scroll = views.filterIsInstance<ScrollView>().single()
        screen.showRelease(AppRelease("v99.0.0", history, "https://example.org/update.apk", 100))
        assertTrue(labels.any { it.text == "Update available: v99.0.0" })
        assertEquals(View.VISIBLE, scroll.visibility)
        assertEquals(0, scroll.scrollY)
        assertEquals("v99.0.0\n\nAdded\n\n- New features\n\nv98.0.1\nFixed\n\n- Last change",
            (scroll.getChildAt(0) as TextView).text.toString())
        assertEquals(1, labels.count { it.text == "Download and install update" })
        screen.showProgress(61)
        assertEquals(61, progress.progress)
        assertEquals(View.VISIBLE, progress.visibility)
        assertEquals(screen.getColor(R.color.brand_blue), progress.progressTintList!!.defaultColor)
        assertTrue(labels.any { it.text == "Downloading update: 61%" })
        screen.showCompleted()
        assertEquals(View.GONE, progress.visibility)
        assertTrue(labels.any { it.text == "Download complete" })
        screen.showRelease(AppRelease("v0.1.0", emptyList(), "", 0))
        assertTrue(labels.any { it.text == "Up to date" })
        assertEquals(View.GONE, scroll.visibility)
        assertTrue((scroll.getChildAt(0) as TextView).text.isEmpty())
        assertEquals(View.GONE, labels.single { it.text == "Download and install update" }.visibility)
    }
}
