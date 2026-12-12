package app.pippyplayer.tv

import android.app.Application
import android.content.ComponentName
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LauncherTest {
    @Test fun installerAndTvLauncherOpenMainActivity() {
        val app = RuntimeEnvironment.getApplication()
        val manager = app.packageManager
        val main = ComponentName(app, MainActivity::class.java)
        assertEquals(main, manager.getLaunchIntentForPackage(app.packageName)?.component)
        assertEquals(main, manager.getLeanbackLaunchIntentForPackage(app.packageName)?.component)
    }
}
