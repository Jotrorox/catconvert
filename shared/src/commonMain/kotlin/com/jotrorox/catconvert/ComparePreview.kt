package com.jotrorox.catconvert

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jotrorox.catconvert.resources.Res
import com.jotrorox.catconvert.resources.compare
import com.jotrorox.catconvert.resources.converting
import com.jotrorox.catconvert.resources.ic_pause
import com.jotrorox.catconvert.resources.ic_play
import com.jotrorox.catconvert.resources.ic_zoom
import com.jotrorox.catconvert.resources.original
import com.jotrorox.catconvert.resources.pause
import com.jotrorox.catconvert.resources.play
import com.jotrorox.catconvert.resources.result
import com.jotrorox.catconvert.resources.zoom
import org.jetbrains.compose.resources.stringResource

/**
 * The original on the left and the result on the right of a line that can be dragged. Animations play together.
 * A tap calls [onZoom] for a closer look. A video can be played as [clip].
 */
@Composable
fun ComparePreview(
    original: Picture?,
    /** Shown until the [original] is there. */
    placeholder: ImageBitmap,
    fileSize: Long,
    result: Picture?,
    isConverting: Boolean,
    clip: VideoClip?,
    onZoom: () -> Unit,
) {
    // Other settings stop the video, so that their result can be seen.
    var isWatching by remember(clip) { mutableStateOf(false) }
    if (clip != null && isWatching) {
        Column {
            PlayerView(clip, Modifier.fillMaxWidth().height(272.dp), onCompare = { isWatching = false })
            FileSizes(fileSize, result, isConverting, Modifier.padding(top = 4.dp))
        }
        return
    }
    var split by rememberSaveable { mutableFloatStateOf(0.5f) }
    var isPlaying by rememberSaveable { mutableStateOf(true) }
    val shown = shownImages(original, result, isPlaying)
    val shownOriginal = shown.first ?: placeholder
    val shownResult = shown.second ?: shownOriginal
    var width by remember { mutableIntStateOf(1) }
    val handleColor = MaterialTheme.colorScheme.primary
    val description = stringResource(Res.string.compare)
    val currentOnZoom by rememberUpdatedState(onZoom)

    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .height(272.dp)
                .onSizeChanged { width = it.width.coerceAtLeast(1) }
                .draggable(
                    state = rememberDraggableState { split = (split + it / width).coerceIn(0f, 1f) },
                    orientation = Orientation.Horizontal,
                )
                .pointerInput(Unit) { detectTapGestures { currentOnZoom() } }
                .semantics {
                    contentDescription = description
                    progressBarRangeInfo = ProgressBarRangeInfo(split, 0f..1f)
                    setProgress {
                        split = it.coerceIn(0f, 1f)
                        true
                    }
                }
                .drawWithContent {
                    drawContent()
                    drawHandle(handleColor, split)
                },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = HANDLE_RADIUS)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Half(shownOriginal) { 0f to split }
                Half(shownResult) { split to 1f }
            }
            Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (original?.animation != null) PlayButton(isPlaying) { isPlaying = !isPlaying }
                if (clip != null) PlayButton(isPlaying = false) { isWatching = true }
                val label = stringResource(Res.string.zoom)
                IconAction(Res.drawable.ic_zoom, label, onZoom, floating = true, enabled = original != null)
            }
        }
        FileSizes(fileSize, result, isConverting, Modifier.padding(top = 4.dp))
    }
}

/** What to show of both pictures now. Animations play together, and stand still when only one of them moves. */
@Composable
internal fun shownImages(original: Picture?, result: Picture?, isPlaying: Boolean): Pair<ImageBitmap?, ImageBitmap?> {
    // Without the original, for example in the history, the result plays alone.
    val animations = remember(original?.animation, result?.animation, original == null) {
        if (original != null && original.animation == null) emptyList() else listOfNotNull(original?.animation, result?.animation)
    }
    val played = playedImages(animations, isPlaying)
    fun shown(picture: Picture?): ImageBitmap? {
        val index = picture?.animation?.let(animations::indexOf) ?: -1
        return played?.getOrNull(index) ?: picture?.preview
    }
    return shown(original) to shown(result)
}

/** How large both files are. */
@Composable
internal fun FileSizes(original: Long?, result: Picture?, isConverting: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SizeLabel(stringResource(Res.string.original), original?.let(::formatFileSize) ?: "–", TextAlign.Start)
        Box(Modifier.size(24.dp)) {
            if (isConverting) Spinner(Modifier.size(20.dp))
        }
        val size = when {
            isConverting -> stringResource(Res.string.converting)
            result != null -> (if (result.isEstimate) "≈ " else "") + formatFileSize(result.fileSize)
            else -> "–"
        }
        SizeLabel(stringResource(Res.string.result), size, TextAlign.End)
    }
}

@Composable
internal fun PlayButton(isPlaying: Boolean, onClick: () -> Unit) {
    val (icon, label) = when {
        isPlaying -> Res.drawable.ic_pause to Res.string.pause
        else -> Res.drawable.ic_play to Res.string.play
    }
    IconAction(icon, stringResource(label), onClick, floating = true)
}

/** The line between the two pictures. It ends in a handle that hangs below them. */
internal fun DrawScope.drawHandle(color: Color, split: Float) {
    val radius = HANDLE_RADIUS.toPx()
    val x = (size.width * split).coerceIn(radius, size.width - radius)
    drawLine(color, Offset(x, 0f), Offset(x, size.height - radius), 4.dp.toPx())
    drawCircle(color, radius, Offset(x, size.height - radius))
}

internal val HANDLE_RADIUS = 12.dp

/** Draws only the part of the image between the two fractions of its width. */
@Composable
private fun Half(image: ImageBitmap, range: () -> Pair<Float, Float>) {
    Image(
        bitmap = image,
        contentDescription = null,
        modifier = Modifier.fillMaxSize().drawWithContent {
            val (start, end) = range()
            clipRect(left = size.width * start, right = size.width * end) { this@drawWithContent.drawContent() }
        },
    )
}

@Composable
private fun RowScope.SizeLabel(label: String, size: String, align: TextAlign) {
    Column(Modifier.weight(1f)) {
        Text(
            text = label,
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = align,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(size, Modifier.fillMaxWidth(), textAlign = align, style = MaterialTheme.typography.titleSmall)
    }
}
