package dev.jotrorox.catconvert

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.compare
import dev.jotrorox.catconvert.resources.converting
import dev.jotrorox.catconvert.resources.ic_pause
import dev.jotrorox.catconvert.resources.ic_play
import dev.jotrorox.catconvert.resources.original
import dev.jotrorox.catconvert.resources.pause
import dev.jotrorox.catconvert.resources.play
import dev.jotrorox.catconvert.resources.result
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The original on the left and the result on the right of a line that can be dragged. Animations play together. */
@Composable
fun ComparePreview(
    original: ImageBitmap,
    animation: Animation?,
    fileSize: Int,
    result: ConvertedImage?,
    isConverting: Boolean,
) {
    var split by rememberSaveable { mutableFloatStateOf(0.5f) }
    var isPlaying by rememberSaveable { mutableStateOf(true) }
    val animations = remember(animation, result?.animation) {
        if (animation == null) emptyList() else listOfNotNull(animation, result?.animation)
    }
    val played = playedImages(animations, isPlaying)
    val shownOriginal = played?.first() ?: original
    val shownResult = when {
        result == null -> shownOriginal
        result.animation == null -> result.preview
        else -> played?.getOrNull(1) ?: result.preview
    }
    var width by remember { mutableIntStateOf(1) }
    val handleColor = MaterialTheme.colorScheme.primary
    val description = stringResource(Res.string.compare)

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
                    // The line ends in a handle that hangs below the picture.
                    val radius = 12.dp.toPx()
                    val x = (size.width * split).coerceIn(radius, size.width - radius)
                    drawLine(handleColor, Offset(x, 0f), Offset(x, size.height - radius), 4.dp.toPx())
                    drawCircle(handleColor, radius, Offset(x, size.height - radius))
                },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Half(shownOriginal) { 0f to split }
                Half(shownResult) { split to 1f }
            }
            if (animation != null) PlayButton(isPlaying, Modifier.align(Alignment.TopEnd)) { isPlaying = !isPlaying }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SizeLabel(stringResource(Res.string.original), formatFileSize(fileSize), TextAlign.Start)
            Box(Modifier.size(24.dp)) {
                if (isConverting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            val size = when {
                isConverting -> stringResource(Res.string.converting)
                result != null -> formatFileSize(result.bytes.size)
                else -> "–"
            }
            SizeLabel(stringResource(Res.string.result), size, TextAlign.End)
        }
    }
}

@Composable
private fun PlayButton(isPlaying: Boolean, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalIconButton(onClick, modifier.padding(8.dp)) {
        val (icon, label) = when {
            isPlaying -> Res.drawable.ic_pause to Res.string.pause
            else -> Res.drawable.ic_play to Res.string.play
        }
        Icon(painterResource(icon), stringResource(label), Modifier.size(20.dp))
    }
}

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
