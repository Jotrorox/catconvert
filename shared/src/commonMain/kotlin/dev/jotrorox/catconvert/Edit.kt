package dev.jotrorox.catconvert

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/** How a photo is turned and then cropped. */
data class Edit(
    /** Clockwise quarter turns, 0 to 3. */
    val turns: Int = 0,
    /** In pixels of the turned image. Null keeps all of it. */
    val crop: IntRect? = null,
) {
    /** The size of an image after turning it, before cropping. */
    fun turnedSize(width: Int, height: Int): IntSize =
        if (turns % 2 == 0) IntSize(width, height) else IntSize(height, width)

    fun size(width: Int, height: Int): IntSize = crop?.size ?: turnedSize(width, height)

    /** The part of the image that is kept, in pixels of the image before turning it. */
    fun sourceRect(width: Int, height: Int): IntRect {
        var size = turnedSize(width, height)
        var rect = crop ?: IntRect(0, 0, size.width, size.height)
        repeat((4 - turns) % 4) {
            rect = IntRect(size.height - rect.bottom, rect.left, size.height - rect.top, rect.right)
            size = IntSize(size.height, size.width)
        }
        return rect
    }

    /** The same edit for a copy of the image that was scaled from one size to another. */
    fun scaled(from: IntSize, to: IntSize): Edit {
        if (crop == null || from == to) return this
        val turnedFrom = turnedSize(from.width, from.height)
        val turnedTo = turnedSize(to.width, to.height)
        val x = turnedTo.width.toDouble() / turnedFrom.width
        val y = turnedTo.height.toDouble() / turnedFrom.height
        val left = floor(crop.left * x).toInt().coerceIn(0, turnedTo.width - 1)
        val top = floor(crop.top * y).toInt().coerceIn(0, turnedTo.height - 1)
        return copy(
            crop = IntRect(
                left = left,
                top = top,
                right = ceil(crop.right * x).toInt().coerceIn(left + 1, turnedTo.width),
                bottom = ceil(crop.bottom * y).toInt().coerceIn(top + 1, turnedTo.height),
            ),
        )
    }
}

/** Where this part of an image of the given height ends up after one clockwise quarter turn. */
internal fun Rect.turned(imageHeight: Float) = Rect(imageHeight - bottom, left, imageHeight - top, right)

/** The part of a crop frame being dragged: -1 is the left or top side, 1 the right or bottom one, 0 neither. */
internal data class Grip(val x: Int, val y: Int)

/** What a touch at [point] grabs: a corner or side within [reach], the whole frame from inside, or nothing. */
internal fun Rect.gripAt(point: Offset, reach: Float): Grip? {
    if (!inflate(reach).contains(point)) return null
    fun side(start: Float, end: Float, at: Float): Int {
        val toStart = abs(at - start)
        val toEnd = abs(at - end)
        return if (min(toStart, toEnd) > reach) 0 else if (toStart < toEnd) -1 else 1
    }
    return Grip(side(left, right, point.x), side(top, bottom, point.y))
}

/** Drags the frame inside an image of size [bounds] without making a side shorter than [minSize]. */
internal fun Rect.dragged(grip: Grip, by: Offset, bounds: Size, minSize: Float): Rect {
    if (grip.x == 0 && grip.y == 0) {
        return translate(
            translateX = by.x.coerceIn(-left, maxOf(-left, bounds.width - right)),
            translateY = by.y.coerceIn(-top, maxOf(-top, bounds.height - bottom)),
        )
    }
    val minWidth = min(minSize, width)
    val minHeight = min(minSize, height)
    return Rect(
        left = if (grip.x < 0) (left + by.x).coerceIn(0f, right - minWidth) else left,
        top = if (grip.y < 0) (top + by.y).coerceIn(0f, bottom - minHeight) else top,
        right = if (grip.x > 0) (right + by.x).coerceIn(left + minWidth, bounds.width) else right,
        bottom = if (grip.y > 0) (bottom + by.y).coerceIn(top + minHeight, bounds.height) else bottom,
    )
}
