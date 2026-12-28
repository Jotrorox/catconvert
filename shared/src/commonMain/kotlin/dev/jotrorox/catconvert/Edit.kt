package dev.jotrorox.catconvert

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.roundToIntRect
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.IntArraySerializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** How a photo is turned, then mirrored and then cropped. */
@Serializable
data class Edit(
    /** Clockwise quarter turns, 0 to 3. */
    val turns: Int = 0,
    /** In pixels of the turned and mirrored image. Null keeps all of it. */
    @Serializable(IntRectSerializer::class)
    val crop: IntRect? = null,
    /** Whether left and right are swapped after turning. */
    val mirrored: Boolean = false,
) {
    /** The size of an image after turning it, before cropping. */
    fun turnedSize(width: Int, height: Int): IntSize =
        if (turns % 2 == 0) IntSize(width, height) else IntSize(height, width)

    fun size(width: Int, height: Int): IntSize = crop?.size ?: turnedSize(width, height)

    /** This edit, but keeping only [area] of its result. */
    fun part(area: IntRect): Edit = copy(crop = area.translate(crop?.topLeft ?: IntOffset.Zero))

    /** The part of the image that is kept, in pixels of the image before turning and mirroring it. */
    fun sourceRect(width: Int, height: Int): IntRect {
        var size = turnedSize(width, height)
        var rect = crop ?: IntRect(0, 0, size.width, size.height)
        if (mirrored) rect = IntRect(size.width - rect.right, rect.top, size.width - rect.left, rect.bottom)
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

private object IntRectSerializer : KSerializer<IntRect> {
    private val numbers = IntArraySerializer()
    override val descriptor = numbers.descriptor

    override fun serialize(encoder: Encoder, value: IntRect) =
        numbers.serialize(encoder, intArrayOf(value.left, value.top, value.right, value.bottom))

    override fun deserialize(decoder: Decoder): IntRect {
        val (left, top, right, bottom) = numbers.deserialize(decoder)
        return IntRect(left, top, right, bottom)
    }
}

/** The shapes a crop frame can be held to. */
internal enum class CropShape(val width: Int, val height: Int) {
    FREE(0, 0),
    SQUARE(1, 1),
    PORTRAIT(9, 16),
    LANDSCAPE(16, 9);

    /** Width divided by height, or null for any shape. */
    val ratio: Float? get() = if (this == FREE) null else width.toFloat() / height

    /** The same shape after a quarter turn. */
    fun turned(): CropShape = when (this) {
        PORTRAIT -> LANDSCAPE
        LANDSCAPE -> PORTRAIT
        else -> this
    }

    /** The largest frame of this shape in the middle of an image, or all of the image for any shape. */
    fun largestIn(image: Size): Rect {
        val ratio = ratio ?: return Rect(Offset.Zero, image)
        val width = min(image.width, image.height * ratio)
        val height = min(image.height, image.width / ratio)
        return Rect(Offset((image.width - width) / 2, (image.height - height) / 2), Size(width, height))
    }

    companion object {
        /** The shape a crop has, give or take the rounding to whole pixels. */
        fun of(crop: IntRect?): CropShape = entries.firstOrNull {
            it != FREE && crop != null &&
                abs(crop.width * it.height - crop.height * it.width) <= maxOf(it.width, it.height)
        } ?: FREE
    }
}

/** The whole pixels in this frame. With a [ratio], rounding doesn't make a square 100 x 101. */
internal fun Rect.toPixels(image: IntSize, ratio: Float?): IntRect {
    if (ratio == null) return roundToIntRect()
    val width = width.roundToInt().coerceIn(1, image.width)
    val height = (width / ratio).roundToInt().coerceIn(1, image.height)
    val x = left.roundToInt().coerceIn(0, image.width - width)
    val y = top.roundToInt().coerceIn(0, image.height - height)
    return IntRect(x, y, x + width, y + height)
}

/** Where this part of an image of the given width ends up after mirroring it. */
internal fun Rect.mirrored(imageWidth: Float) = Rect(imageWidth - right, top, imageWidth - left, bottom)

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

/**
 * Drags the frame inside an image of size [bounds] without making a side shorter than [minSize].
 * With a [ratio] of width to height, the frame keeps that shape.
 */
internal fun Rect.dragged(grip: Grip, by: Offset, bounds: Size, minSize: Float, ratio: Float? = null): Rect {
    if (grip.x == 0 && grip.y == 0) {
        return translate(
            translateX = by.x.coerceIn(-left, maxOf(-left, bounds.width - right)),
            translateY = by.y.coerceIn(-top, maxOf(-top, bounds.height - bottom)),
        )
    }
    if (ratio != null) return resized(grip, by, bounds, minSize, ratio)
    val minWidth = min(minSize, width)
    val minHeight = min(minSize, height)
    return Rect(
        left = if (grip.x < 0) (left + by.x).coerceIn(0f, right - minWidth) else left,
        top = if (grip.y < 0) (top + by.y).coerceIn(0f, bottom - minHeight) else top,
        right = if (grip.x > 0) (right + by.x).coerceIn(left + minWidth, bounds.width) else right,
        bottom = if (grip.y > 0) (bottom + by.y).coerceIn(top + minHeight, bounds.height) else bottom,
    )
}

/** Follows the side pulled further. The opposite corner stays put, or the middle when dragging a side. */
private fun Rect.resized(grip: Grip, by: Offset, bounds: Size, minSize: Float, ratio: Float): Rect {
    val acrossWidth = width + by.x * grip.x
    val downWidth = (height + by.y * grip.y) * ratio
    val wanted = if (grip.y == 0) acrossWidth else if (grip.x == 0) downWidth else maxOf(acrossWidth, downWidth)
    fun room(grip: Int, start: Float, end: Float, total: Float) = if (grip > 0) total - start else if (grip < 0) end else total
    val maxWidth = min(room(grip.x, left, right, bounds.width), room(grip.y, top, bottom, bounds.height) * ratio)
    val minWidth = minOf(minSize * maxOf(1f, ratio), width, maxWidth)
    val size = wanted.coerceIn(minWidth, maxWidth).let { Size(it, it / ratio) }
    fun place(grip: Int, start: Float, end: Float, length: Float, total: Float) = when {
        grip > 0 -> start
        grip < 0 -> end - length
        else -> ((start + end - length) / 2).coerceIn(0f, maxOf(0f, total - length))
    }
    return Rect(
        Offset(
            place(grip.x, left, right, size.width, bounds.width),
            place(grip.y, top, bottom, size.height, bounds.height),
        ),
        size,
    )
}
