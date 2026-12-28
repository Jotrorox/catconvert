package dev.jotrorox.catconvert

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EditTest {
    @Test
    fun findsThePartToKeepInTheOriginal() {
        // The top left corner of the turned image, 10 wide and 20 high, of a photo of 300 x 200.
        val crop = IntRect(0, 0, 10, 20)
        assertEquals(IntRect(0, 0, 10, 20), Edit(0, crop).sourceRect(300, 200))
        assertEquals(IntRect(0, 190, 20, 200), Edit(1, crop).sourceRect(300, 200)) // Was the bottom left.
        assertEquals(IntRect(290, 180, 300, 200), Edit(2, crop).sourceRect(300, 200)) // Was the bottom right.
        assertEquals(IntRect(280, 0, 300, 10), Edit(3, crop).sourceRect(300, 200)) // Was the top right.
        for (turns in 0..3) assertEquals(IntRect(0, 0, 300, 200), Edit(turns).sourceRect(300, 200))
    }

    @Test
    fun findsThePartToKeepOfAMirroredImage() {
        val crop = IntRect(0, 0, 10, 20)
        assertEquals(IntRect(290, 0, 300, 20), Edit(0, crop, mirrored = true).sourceRect(300, 200))
        assertEquals(IntRect(0, 0, 20, 10), Edit(1, crop, mirrored = true).sourceRect(300, 200))
        assertEquals(Rect(240f, 20f, 290f, 100f), Rect(10f, 20f, 60f, 100f).mirrored(300f))
    }

    @Test
    fun shapesStartAsLargeAsPossibleAndAreRecognized() {
        val image = IntSize(1921, 1080)
        for (shape in CropShape.entries.drop(1)) {
            val crop = shape.largestIn(Size(1921f, 1080f)).toPixels(image, shape.ratio)
            assertEquals(shape, CropShape.of(crop))
        }
        assertEquals(CropShape.FREE, CropShape.of(null))
        assertEquals(CropShape.FREE, CropShape.of(IntRect(0, 0, 100, 130)))
        assertEquals(CropShape.FREE, CropShape.of(IntRect(0, 0, 1900, 1080))) // As high as the image.
        // Rounding each side on its own would give 10 x 11.
        assertEquals(IntSize(10, 10), Rect(0.6f, 0.4f, 10.9f, 10.7f).toPixels(image, 1f).size)
    }

    @Test
    fun draggingKeepsAFixedShape() {
        val bounds = Size(300f, 200f)
        val frame = Rect(50f, 50f, 150f, 150f)
        fun drag(x: Int, y: Int, by: Offset) = frame.dragged(Grip(x, y), by, bounds, 20f, ratio = 1f)
        assertEquals(Rect(50f, 50f, 180f, 180f), drag(1, 1, Offset(30f, 10f)))
        assertEquals(Rect(50f, 50f, 200f, 200f), drag(1, 1, Offset(900f, 900f)))
        assertEquals(Rect(130f, 130f, 150f, 150f), drag(-1, -1, Offset(900f, 900f)))
        assertEquals(Rect(50f, 40f, 170f, 160f), drag(1, 0, Offset(20f, 0f)))
        // Next to an edge, the frame moves away from it to grow.
        assertEquals(Rect(50f, 0f, 250f, 200f), drag(1, 0, Offset(900f, 0f)))
        assertEquals(Rect(200f, 100f, 300f, 200f), drag(0, 0, Offset(900f, 900f)))
    }

    @Test
    fun scaledCropsStayInsideTheImage() {
        val edit = Edit(1, IntRect(199, 299, 200, 300))
        assertEquals(IntRect(19, 29, 20, 30), edit.scaled(IntSize(300, 200), IntSize(30, 20)).crop)
        assertEquals(IntRect(0, 0, 1, 1), edit.scaled(IntSize(300, 200), IntSize(1, 1)).crop)
    }

    @Test
    fun turningTheFrameFourTimesChangesNothing() {
        val frame = Rect(10f, 20f, 60f, 100f)
        var turned = frame
        for (height in listOf(200f, 300f, 200f, 300f)) turned = turned.turned(height)
        assertEquals(frame, turned)
        assertEquals(Rect(100f, 10f, 180f, 60f), frame.turned(200f))
    }

    @Test
    fun touchesGrabTheNearestPart() {
        val frame = Rect(100f, 100f, 300f, 300f)
        assertEquals(Grip(-1, -1), frame.gripAt(Offset(90f, 110f), reach = 28f))
        assertEquals(Grip(1, 0), frame.gripAt(Offset(310f, 200f), reach = 28f))
        assertEquals(Grip(0, 0), frame.gripAt(Offset(200f, 200f), reach = 28f))
        assertNull(frame.gripAt(Offset(50f, 200f), reach = 28f))
        // Both sides are in reach of a tiny frame.
        assertEquals(Grip(1, 1), Rect(0f, 0f, 10f, 10f).gripAt(Offset(9f, 9f), reach = 28f))
    }

    @Test
    fun draggingStaysInsideTheImageAndKeepsAMinimumSize() {
        val bounds = Size(300f, 200f)
        val frame = Rect(50f, 50f, 150f, 150f)
        assertEquals(Rect(200f, 0f, 300f, 100f), frame.dragged(Grip(0, 0), Offset(900f, -900f), bounds, 20f))
        assertEquals(Rect(130f, 50f, 150f, 150f), frame.dragged(Grip(-1, 0), Offset(900f, 900f), bounds, 20f))
        assertEquals(Rect(50f, 50f, 300f, 200f), frame.dragged(Grip(1, 1), Offset(900f, 900f), bounds, 20f))
        // A frame that is already smaller than the minimum can still be dragged.
        val tiny = Rect(0f, 0f, 5f, 5f)
        assertEquals(tiny, tiny.dragged(Grip(-1, 1), Offset(9f, -9f), Size(5f, 5f), 20f))
    }
}
