package app.pippyplayer.tv

import android.app.Application
import android.graphics.RectF
import java.nio.FloatBuffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PersonInputTest {
    @Test fun eachGraphGetsAnIndependentDirectCopyOfItsModel() {
        val assets = RuntimeEnvironment.getApplication().assets
        for (aspect in listOf(1f, 16f / 9)) {
            val input = PersonInput(aspect, 0)
            val expected = assets.open(input.asset).use { it.readBytes() }
            val first = input.modelBuffer(assets)
            val second = input.modelBuffer(assets)
            assertTrue(first.isDirect)
            assertArrayEquals(expected, ByteArray(first.remaining()).also { first.get(it) })
            first.put(0, (expected.first() + 1).toByte())
            assertArrayEquals(expected, ByteArray(second.remaining()).also { second.get(it) })
        }
    }

    @Test fun selectsUprightModelAndPadsPortrait() {
        assertEquals(144, PersonInput(16f/9, 0).height)
        assertEquals(144, PersonInput(9f/16, 90).height)
        assertEquals(256, PersonInput(16f/9, -90).height)
        assertEquals(256, PersonInput(4f/3, 0).height)
        val rect = RectF(0f, 0f, 1f, 1f)
        PersonInput(9f/16, 0).transform.mapRect(rect)
        assertEquals(RectF(56f, 0f, 200f, 256f), rect)
    }

    @Test fun excludesPaddingAndNoiseAndCombinesSmallSubjects() {
        val input = PersonInput(9f/16, 0)
        val mask = FloatBuffer.allocate(256*256)
        fun block(x: Int, y: Int) {
            for (i in x..x+2) for (j in y..y+2) mask.put(j*256+i, .9f)
        }
        block(10, 12)
        mask.put(120, 1f)
        assertNull(input.bounds(mask))
        block(56, 32)
        block(197, 221)
        val box = input.bounds(mask)!!
        assertEquals(0f, box.left, .0001f)
        assertEquals(1f, box.right, .0001f)
        assertEquals(.125f, box.top, .0001f)
        assertEquals(.875f, box.bottom, .0001f)
    }

    @Test fun mapsRotatedEdgesBackToSource() {
        val input = PersonInput(1f, 90)
        val mask = FloatBuffer.allocate(256*256)
        for (i in 0 until 256*64) mask.put(i, 1f)
        assertEquals(RectF(0f, 0f, .25f, 1f), input.bounds(mask))
    }
}
