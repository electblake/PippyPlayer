package app.pippyplayer.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.core.graphics.createBitmap
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerWindowTest {
    private val context = RuntimeEnvironment.getApplication()
    private val window = PlayerWindow(context).apply {
        addView(View(context).apply { setBackgroundColor(Color.RED) })
    }

    private fun render(edge: Int, radius: Int, curve: Int, w: Int = 100): Bitmap {
        window.setShape(edge, radius, curve)
        window.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY))
        window.layout(0, 0, w, 100)
        return createBitmap(w, 100).also { window.draw(Canvas(it)) }
    }

    @Test fun crispCircleAndCapsuleFollowWindowBounds() {
        val circle = render(0, 100, 0)
        assertEquals(0, circle.getPixel(8, 8))
        assertEquals(Color.RED, circle.getPixel(50, 1))
        val capsule = render(0, 100, 100, 175)
        assertEquals(0, capsule.getPixel(167, 8))
        assertEquals(Color.RED, capsule.getPixel(130, 2))
        assertEquals(Color.RED, render(0, 0, 100).getPixel(0, 0))
    }

    @Test fun falloffPreservesFadeWidthAndFollowsTheRoundedOutline() {
        for (radius in listOf(0, 100)) {
            val samples = listOf(0, 50, 100).map { curve ->
                val image = render(60, radius, curve)
                assertEquals(Color.RED, image.getPixel(50, 31))
                Color.alpha(image.getPixel(50, 15))
            }
            assertTrue(samples[0] > samples[1] && samples[1] > samples[2])
            assertTrue(samples[1] in 125..138)
        }
        val spot = render(100, 100, 50)
        assertEquals(Color.alpha(spot.getPixel(50, 25)).toDouble(),
            Color.alpha(spot.getPixel(32, 32)).toDouble(), 4.0)
    }
}
