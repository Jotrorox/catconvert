package com.jotrorox.catconvert

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import com.jotrorox.catconvert.resources.Res
import com.jotrorox.catconvert.resources.channel_mean
import com.jotrorox.catconvert.resources.histogram
import com.jotrorox.catconvert.resources.histogram_hint
import com.jotrorox.catconvert.resources.luma
import com.jotrorox.catconvert.resources.original
import com.jotrorox.catconvert.resources.result
import kotlin.math.ln
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

internal enum class HistogramChannel { LUMA, R, G, B }

internal class Histogram {
    private val bins = HistogramChannel.entries.associateWith { IntArray(256) }
    operator fun get(channel: HistogramChannel) = bins.getValue(channel)

    fun add(row: IntArray) {
        val luma = this[HistogramChannel.LUMA]
        val red = this[HistogramChannel.R]
        val green = this[HistogramChannel.G]
        val blue = this[HistogramChannel.B]
        for (pixel in row) {
            if (pixel ushr 24 == 0) continue
            val r = pixel shr 16 and 255
            val g = pixel shr 8 and 255
            val b = pixel and 255
            red[r]++
            green[g]++
            blue[b]++
            // Rec. 709 luma, rounded to the nearest 8-bit value.
            luma[(2126 * r + 7152 * g + 722 * b + 5000) / 10000]++
        }
    }
}

@Composable
internal fun HistogramControls(original: Picture?, result: Picture?) {
    var open by rememberSaveable { mutableStateOf(false) }
    var before by rememberSaveable { mutableStateOf(false) }
    var channel by rememberSaveable { mutableStateOf(HistogramChannel.LUMA) }
    Expandable(stringResource(Res.string.histogram), open, { open = it }) {
        SegmentedChoice(
            listOf(true, false), before,
            { stringResource(if (it) Res.string.original else Res.string.result) },
            { before = it },
        )
        SegmentedChoice(
            HistogramChannel.entries, channel,
            { if (it == HistogramChannel.LUMA) stringResource(Res.string.luma) else it.name },
            { channel = it },
        )
        val preview = (if (before) original else result)?.preview
        key(preview) {
            if (preview == null) Spinner() else HistogramPlot(preview, channel)
        }
        Text(
            text = stringResource(Res.string.histogram_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun HistogramPlot(preview: ImageBitmap, channel: HistogramChannel) {
    val histogram by produceState<Histogram?>(null, preview) {
        value = withContext(Dispatchers.Default) {
            val histogram = Histogram()
            val row = IntArray(preview.width)
            for (y in 0 until preview.height) {
                ensureActive()
                preview.readPixels(row, 0, y, preview.width, 1)
                histogram.add(row)
            }
            histogram
        }
    }
    val bins = histogram?.get(channel) ?: return Spinner()
    val total = bins.sum()
    val peak = ln(1.0 + bins.max().coerceAtLeast(1))
    val color = MaterialTheme.colorScheme.primary
    Canvas(
        Modifier.fillMaxWidth().height(116.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(14.dp)).padding(10.dp),
    ) {
        val width = size.width / bins.size
        for ((i, count) in bins.withIndex()) {
            val height = size.height * (ln(1.0 + count) / peak).toFloat()
            drawRect(color, Offset(i * width, size.height - height), Size(width, height))
        }
    }
    val mean = if (total == 0) "–" else hundredths(bins.indices.sumOf { it.toDouble() * bins[it] } / total)
    InfoRow(stringResource(Res.string.channel_mean), mean)
    InfoRow("0 / 255", "${bins.first()} / ${bins.last()}")
}
