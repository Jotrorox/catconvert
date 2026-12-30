package com.jotrorox.catconvert

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ZoomTest {
    private val picture = Size(4000f, 2000f)
    private val area = Size(1000f, 1000f)

    private fun assertClose(expected: Rect, actual: Rect) = assertTrue(
        listOf(
            expected.left - actual.left,
            expected.top - actual.top,
            expected.right - actual.right,
            expected.bottom - actual.bottom,
        ).all { abs(it) < 0.01f },
        "$actual instead of $expected",
    )

    @Test
    fun firstShowsAllOfThePicture() {
        val viewport = Viewport(picture, area, Zoom())
        assertTrue(!viewport.isZoomed)
        assertClose(Rect(0f, 250f, 1000f, 750f), viewport.rect)
        assertClose(Rect(0f, 0f, 1f, 1f), viewport.visible)
    }

    @Test
    fun zoomingKeepsThePointBetweenTheFingers() {
        val finger = Offset(600f, 500f)
        val start = Viewport(picture, area, Zoom(1f))
        val zoomed = Viewport(picture, area, start.moved(factor = 2f, around = finger))
        assertEquals(2f, zoomed.scale)
        val before = (finger - start.rect.topLeft) / start.scale
        val after = (finger - zoomed.rect.topLeft) / zoomed.scale
        assertTrue((before - after).getDistance() < 0.5f, "$before moved to $after")
    }

    @Test
    fun thePictureCanNotBeLost() {
        val zoomed = Viewport(picture, area, Zoom(1f))
        val moved = Viewport(picture, area, zoomed.moved(by = Offset(9999f, 9999f)))
        assertClose(Rect(0f, 0f, 4000f, 2000f), moved.rect)
        // Back at once, without first undoing what went too far.
        assertClose(Rect(-10f, 0f, 3990f, 2000f), Viewport(picture, area, moved.moved(by = Offset(-10f, 0f))).rect)
        assertEquals(Zoom(), zoomed.moved(factor = 0.01f))
        assertEquals(8f, Viewport(picture, area, zoomed.moved(factor = 100f)).scale)
    }

    @Test
    fun tinyPicturesFillTheScreen() {
        val viewport = Viewport(Size(10f, 10f), area, Zoom())
        assertEquals(100f, viewport.scale)
        assertEquals(400f, Viewport(Size(10f, 10f), area, viewport.moved(factor = 100f)).scale)
    }

    @Test
    fun partsCoverWhatIsVisible() {
        assertEquals(IntRect(10, 0, 31, 50), Rect(0.105f, -0.1f, 0.302f, 1.2f).pixelsIn(IntSize(100, 50)))
        assertEquals(IntRect(0, 0, 1, 1), Rect(0f, 0f, 1f, 1f).pixelsIn(IntSize(1, 1)))
    }
}
