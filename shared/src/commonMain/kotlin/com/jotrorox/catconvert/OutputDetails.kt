package com.jotrorox.catconvert

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import com.jotrorox.catconvert.resources.Res
import com.jotrorox.catconvert.resources.allow_resize
import com.jotrorox.catconvert.resources.aspect_ratio
import com.jotrorox.catconvert.resources.bits_pixel
import com.jotrorox.catconvert.resources.converting
import com.jotrorox.catconvert.resources.file_change
import com.jotrorox.catconvert.resources.fit_apply
import com.jotrorox.catconvert.resources.fit_hint
import com.jotrorox.catconvert.resources.fit_title
import com.jotrorox.catconvert.resources.input_fps
import com.jotrorox.catconvert.resources.insights
import com.jotrorox.catconvert.resources.insights_selected
import com.jotrorox.catconvert.resources.max_file_size
import com.jotrorox.catconvert.resources.min_quality
import com.jotrorox.catconvert.resources.output_bytes
import com.jotrorox.catconvert.resources.pixel_count
import com.jotrorox.catconvert.resources.pixel_size
import com.jotrorox.catconvert.resources.resolution
import com.jotrorox.catconvert.resources.video_bitrate
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import org.jetbrains.compose.resources.stringResource

private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

internal fun hundredths(value: Double): String {
    val scaled = (value * 100).roundToLong()
    return "${scaled / 100}.${(scaled % 100).toString().padStart(2, '0')}"
}

@Composable
internal fun OutputDetails(model: ConverterViewModel, photo: Photo, settings: ConvertSettings) {
    val result = model.result.takeIf { !model.isConverting && settings.hasValidSize(photo) }
    val title = if (model.isBatch) Res.string.insights_selected else Res.string.insights
    Panel(stringResource(title)) {
        val size = if (settings.writesVideo) settings.videoSize else IntSize(settings.width, settings.height)
        if (size.width > 0 && size.height > 0) {
            val divisor = gcd(size.width, size.height)
            val pixels = size.width.toLong() * size.height
            InfoRow(stringResource(Res.string.resolution), stringResource(Res.string.pixel_size, size.width, size.height))
            InfoRow(stringResource(Res.string.aspect_ratio), "${size.width / divisor}:${size.height / divisor}")
            InfoRow(stringResource(Res.string.pixel_count), pixels.toString())
            if (photo.video != null) {
                InfoRow(stringResource(Res.string.input_fps), "${hundredths(photo.video.frameRate.toDouble())} fps")
                if (settings.writesVideo) {
                    InfoRow(stringResource(Res.string.video_bitrate), "${videoBitrate(settings, photo.video) / 1000} kb/s")
                }
            }
            if (!settings.writesVideo && settings.video?.output != VideoOutput.ANIMATION && !photo.isAnimated) {
                InfoRow(stringResource(Res.string.bits_pixel), result?.let { hundredths(it.fileSize * 8.0 / pixels) } ?: "–")
            }
        }
        val estimate = if (result?.isEstimate == true) "≈ " else ""
        val change = if (result != null && photo.fileSize > 0) {
            val percent = (100.0 * result.fileSize / photo.fileSize - 100).roundToInt()
            estimate + (if (percent > 0) "+" else "") + "$percent %"
        } else "–"
        InfoRow(stringResource(Res.string.output_bytes), result?.let { estimate + it.fileSize } ?: "–")
        InfoRow(stringResource(Res.string.file_change), change)
        if (!model.isBatch && photo.video == null) FitControls(model, settings)
        HistogramControls(model.original, result)
    }
}

@Composable
private fun FitControls(model: ConverterViewModel, settings: ConvertSettings) {
    var open by rememberSaveable { mutableStateOf(false) }
    var limit by rememberSaveable { mutableStateOf("1000") }
    var minimum by rememberSaveable { mutableStateOf(60) }
    var resize by rememberSaveable { mutableStateOf(true) }
    Expandable(stringResource(Res.string.fit_title), open, { open = it }) {
        Text(
            text = stringResource(Res.string.fit_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        InputField(
            label = stringResource(Res.string.max_file_size),
            value = limit,
            onValueChange = { limit = it.filter { char -> char in '0'..'9' }.take(6) },
            suffix = "kB",
            keyboardType = KeyboardType.Number,
            isError = (limit.toIntOrNull() ?: 0) <= 0,
        )
        val quality = minOf(minimum, settings.quality)
        if (!settings.isLossless && settings.quality > 1) {
            Column {
                val label = stringResource(Res.string.min_quality)
                InfoRow(label, "$quality %")
                ValueSlider(
                    value = quality.toFloat(),
                    onValueChange = { minimum = it.roundToInt() },
                    range = 1f..settings.quality.toFloat(),
                    modifier = Modifier.semantics { contentDescription = label },
                )
            }
        }
        ToggleRow(stringResource(Res.string.allow_resize), resize, { resize = it })
        ActionButton(
            text = stringResource(if (model.isConverting) Res.string.converting else Res.string.fit_apply),
            onClick = { model.fitToSize(limit.toInt(), quality, resize) },
            modifier = Modifier.fillMaxWidth(),
            enabled = (limit.toIntOrNull() ?: 0) > 0 && model.canExport,
        )
    }
}
