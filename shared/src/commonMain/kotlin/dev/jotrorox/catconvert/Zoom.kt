package dev.jotrorox.catconvert

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** What part of a picture is shown, and how large. */
internal data class Zoom(
    /** Screen pixels per pixel of the picture, or null to show all of it. */
    val scale: Float? = null,
    /** The point in the middle of the screen, in fractions of the picture's size. */
    val center: Offset = Offset(0.5f, 0.5f),
)

private const val MAX_SCALE = 8f

/** Where a [picture] is on a screen of size [area]. It never leaves a gap that it could fill. */
internal class Viewport(private val picture: Size, private val area: Size, zoom: Zoom) {
    /** The scale at which all of the picture is visible. */
    val fit: Float = min(area.width / picture.width, area.height / picture.height)
    private val maxScale = max(MAX_SCALE, fit * 4)
    val scale: Float = limit(zoom.scale ?: fit)
    val isZoomed: Boolean get() = scale > fit

    /** All of the picture, in pixels of the screen. */
    val rect: Rect = run {
        val size = picture * scale
        fun start(area: Float, size: Float, center: Float) =
            if (size <= area) (area - size) / 2 else (area / 2 - center * size).coerceIn(area - size, 0f)
        Rect(Offset(start(area.width, size.width, zoom.center.x), start(area.height, size.height, zoom.center.y)), size)
    }

    /** The part on the screen, in fractions of the picture's size. */
    val visible: Rect = Rect(
        left = (-rect.left / rect.width).coerceIn(0f, 1f),
        top = (-rect.top / rect.height).coerceIn(0f, 1f),
        right = ((area.width - rect.left) / rect.width).coerceIn(0f, 1f),
        bottom = ((area.height - rect.top) / rect.height).coerceIn(0f, 1f),
    )

    private fun limit(scale: Float) = scale.coerceIn(fit, maxScale)

    /** Zooms by [factor] so that the point at [around] stays there, or moves [by] a distance. */
    fun moved(by: Offset = Offset.Zero, factor: Float = 1f, around: Offset = Offset.Zero): Zoom {
        val newScale = limit(scale * factor)
        if (newScale <= fit) return Zoom()
        val topLeft = around + by - (around - rect.topLeft) * (newScale / scale)
        val center = Offset(area.width / 2, area.height / 2) - topLeft
        return Zoom(newScale, Offset(center.x / picture.width / newScale, center.y / picture.height / newScale))
    }

    /** The same middle at another scale. */
    fun scaledTo(scale: Float): Zoom = Zoom(limit(scale), visible.center)
}

/** The smallest group of whole pixels that covers this part, given in fractions, of an image of size [image]. */
internal fun Rect.pixelsIn(image: IntSize): IntRect {
    val left = floor(left * image.width).toInt().coerceIn(0, image.width - 1)
    val top = floor(top * image.height).toInt().coerceIn(0, image.height - 1)
    return IntRect(
        left = left,
        top = top,
        right = ceil(right * image.width).toInt().coerceIn(left + 1, image.width),
        bottom = ceil(bottom * image.height).toInt().coerceIn(top + 1, image.height),
    )
}
