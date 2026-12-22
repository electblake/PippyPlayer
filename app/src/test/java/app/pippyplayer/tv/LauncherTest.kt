package app.pippyplayer.tv

import android.app.Application
import android.content.ComponentName
import android.view.ViewGroup
import android.widget.Button
import androidx.core.view.descendants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LauncherTest {
    @Test fun homeActionsMatchTheDistribution() {
        val enabled = System.getProperty("selfUpdater")!!.toBooleanStrict()
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val content = activity.findViewById<ViewGroup>(android.R.id.content)
            val buttons = content.descendants.filterIsInstance<Button>().toList()
            assertTrue(buttons.any { it.text == "Settings" })
            val updates = buttons.filter { it.text == "App updates" }
            assertEquals(if (enabled) 1 else 0, updates.size)
            if (enabled) {
                updates.single().performClick()
                assertEquals("app.pippyplayer.tv.UpdateActivity", shadowOf(activity).nextStartedActivity.component!!.className)
            }
        }
    }

    @Test fun installerAndTvLauncherOpenMainActivity() {
        val app = RuntimeEnvironment.getApplication()
        val manager = app.packageManager
        val main = ComponentName(app, MainActivity::class.java)
        assertEquals(main, manager.getLaunchIntentForPackage(app.packageName)?.component)
        assertEquals(main, manager.getLeanbackLaunchIntentForPackage(app.packageName)?.component)
    }
}
