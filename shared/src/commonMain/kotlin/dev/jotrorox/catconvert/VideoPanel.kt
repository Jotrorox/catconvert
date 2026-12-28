package dev.jotrorox.catconvert

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.error_too_large
import dev.jotrorox.catconvert.resources.hdr_lost
import dev.jotrorox.catconvert.resources.mute
import dev.jotrorox.catconvert.resources.output_animation
import dev.jotrorox.catconvert.resources.output_photo
import dev.jotrorox.catconvert.resources.output_video
import dev.jotrorox.catconvert.resources.position
import dev.jotrorox.catconvert.resources.trim_duration
import dev.jotrorox.catconvert.resources.trim_end
import dev.jotrorox.catconvert.resources.trim_start
import kotlin.math.roundToLong
import org.jetbrains.compose.resources.stringResource

/** What to make of a video, and which part of it. */
@Composable
internal fun VideoPanel(model: ConverterViewModel, info: VideoInfo, video: VideoSettings) = Panel {
    SegmentedChoice(
        options = VideoOutput.entries,
        selected = video.output,
        label = { output ->
            stringResource(
                when (output) {
                    VideoOutput.VIDEO -> Res.string.output_video
                    VideoOutput.ANIMATION -> Res.string.output_animation
                    VideoOutput.PHOTO -> Res.string.output_photo
                },
            )
        },
        onSelect = model::setOutput,
    )
    if (video.output == VideoOutput.PHOTO) {
        val label = stringResource(Res.string.position)
        TimeField(label, video.position, 0..info.duration, model::setPosition)
        ValueSlider(
            value = video.position.toFloat(),
            onValueChange = { model.setPosition(it.toTime()) },
            range = 0f..info.duration.toFloat(),
            modifier = Modifier.semantics { contentDescription = label },
        )
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TimeField(
                label = stringResource(Res.string.trim_start),
                time = video.start,
                range = 0..video.end - MIN_DURATION,
                onChange = { model.trim(it, video.end) },
                modifier = Modifier.weight(1f),
            )
            TimeField(
                label = stringResource(Res.string.trim_end),
                time = video.end,
                range = video.start + MIN_DURATION..info.duration,
                onChange = { model.trim(video.start, it) },
                modifier = Modifier.weight(1f),
            )
        }
        RangeSlider(
            value = video.start.toFloat()..video.end.toFloat(),
            onValueChange = { new ->
                // The side that isn't dragged keeps its exact time.
                val start = if (new.start == video.start.toFloat()) video.start else new.start.toTime()
                val end = if (new.endInclusive == video.end.toFloat()) video.end else new.endInclusive.toTime()
                model.trim(start, end)
            },
            range = 0f..info.duration.toFloat(),
        )
        InfoRow(stringResource(Res.string.trim_duration), formatPosition(video.duration))
        if (video.output == VideoOutput.VIDEO && info.hasSound) {
            ToggleRow(stringResource(Res.string.mute), video.mute, model::setMute)
        }
    }
    if (model.isTooLarge) ErrorText(stringResource(Res.string.error_too_large))
    if (info.isHdr) {
        Text(
            text = stringResource(Res.string.hdr_lost),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Only as exact as the fields show it. */
private fun Float.toTime(): Long = (this / 10).roundToLong() * 10

@Composable
private fun TimeField(
    label: String,
    time: Long,
    range: LongRange,
    onChange: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    /** Null while nobody types here. */
    var typed by remember { mutableStateOf<String?>(null) }
    val typedTime = typed?.let(::parsePosition)?.takeIf { it in range }
    // A typed time has already been handed over, so another one comes from the slider.
    val wasMoved = typedTime != null && typedTime != time
    InputField(
        label = label,
        value = typed.takeIf { !wasMoved } ?: formatPosition(time),
        onValueChange = { text ->
            typed = text
            parsePosition(text)?.takeIf { it in range }?.let(onChange)
        },
        modifier = modifier.onFocusChanged { if (!it.isFocused) typed = null },
        isError = typed != null && typedTime == null,
    )
}
