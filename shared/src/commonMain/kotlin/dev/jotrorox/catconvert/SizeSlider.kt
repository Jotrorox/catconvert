package dev.jotrorox.catconvert

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.size_mb
import dev.jotrorox.catconvert.resources.whatsapp
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

internal const val DEFAULT_KILOBYTES = 1000
internal val IMAGE_SIZE_RANGE = 50..25_000

// WhatsApp's iOS share extension accepts images up to 16 MB.
private const val WHATSAPP_KB = 16_000
internal val sizeStops = listOf(250, DEFAULT_KILOBYTES, 2000, WHATSAPP_KB)
private val marks = sizeStops.indices.map { (it + 0.5f) / sizeStops.size }
private val positions = listOf(0f) + marks + 1f
private val sizes = listOf(IMAGE_SIZE_RANGE.first) + sizeStops + IMAGE_SIZE_RANGE.last

/** Leave room for small files and make each mark line up with the center of its label. */
internal fun sizePosition(kilobytes: Int): Float {
    val size = kilobytes.coerceIn(IMAGE_SIZE_RANGE)
    val i = sizes.indexOfFirst { it >= size }.coerceAtLeast(1)
    val start = sizes[i - 1].toDouble()
    val part = ln(size / start) / ln(sizes[i] / start)
    return positions[i - 1] + (positions[i] - positions[i - 1]) * part.toFloat()
}

/** Hold the thumb briefly at a mark, then let it smoothly catch up to the finger. */
internal fun resistedPosition(position: Float): Float {
    val mark = marks.minBy { abs(it - position) }
    val distance = abs(position - mark)
    val hold = 0.024f
    val reach = 0.075f
    if (distance <= hold) return mark
    if (distance >= reach) return position
    val t = (distance - hold) / (reach - hold)
    return mark + (position - mark) * t * t * (3 - 2 * t)
}

internal fun sizeAt(position: Float): Int {
    val x = position.coerceIn(0f, 1f)
    val i = positions.indexOfFirst { it >= x }.coerceAtLeast(1)
    val part = (x - positions[i - 1]) / (positions[i] - positions[i - 1])
    val start = sizes[i - 1].toDouble()
    val size = start * (sizes[i] / start).pow(part.toDouble())
    val increment = when {
        size < 250 -> 1
        size < 1000 -> 5
        size < 2000 -> 10
        else -> 100
    }
    return (size / increment).roundToInt() * increment
}

@Composable
internal fun sizeLabel(kilobytes: Int): String = when {
    kilobytes % 1000 == 0 -> "${kilobytes / 1000} MB"
    kilobytes < 1000 -> "$kilobytes kB"
    else -> {
        val fraction = (kilobytes % 1000).toString().padStart(3, '0').trimEnd('0')
        stringResource(Res.string.size_mb, kilobytes / 1000, fraction)
    }
}

@Composable
internal fun SizeSlider(label: String, kilobytes: Int, onSize: (Int) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val dragging by source.collectIsDraggedAsState()
    val whatsapp = stringResource(Res.string.whatsapp)
    val value = sizeLabel(kilobytes)
    Column {
        ValueSlider(
            value = sizePosition(kilobytes),
            onValueChange = { raw ->
                // Keyboard and accessibility increments must always be able to leave a mark.
                val size = sizeAt(if (dragging) resistedPosition(raw) else raw)
                if (size != kilobytes) {
                    if (size in sizeStops) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSize(size)
                }
            },
            range = 0f..1f,
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = if (kilobytes == WHATSAPP_KB) "$value, $whatsapp" else value
            },
            marks = marks,
            source = source,
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = THUMB_SIZE / 2)) {
            for (stop in sizeStops) {
                val color = MaterialTheme.colorScheme.run { if (kilobytes == stop) primary else onSurfaceVariant }
                Column(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button, onClick = withTick { onSize(stop) })
                        .heightIn(min = 44.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(sizeLabel(stop), color = color, style = MaterialTheme.typography.titleSmall)
                    if (stop == WHATSAPP_KB) {
                        Text(whatsapp, color = color, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
