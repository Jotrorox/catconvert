package com.jotrorox.catconvert

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.toSize
import com.jotrorox.catconvert.resources.Res
import com.jotrorox.catconvert.resources.close
import com.jotrorox.catconvert.resources.compare
import com.jotrorox.catconvert.resources.convert_again
import com.jotrorox.catconvert.resources.ic_close
import com.jotrorox.catconvert.resources.ic_share
import com.jotrorox.catconvert.resources.share
import com.jotrorox.catconvert.resources.zoom_fit
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** The open photo and its result, with the slider that decides how good it looks. */
@Composable
fun CompareScreen(model: ConverterViewModel) {
    val photo = model.photo ?: return
    val settings = model.settings ?: return
    CompareColumn(
        title = photo.name,
        original = model.original,
        originalSize = photo.fileSize,
        result = model.result,
        isConverting = model.isConverting,
        clip = model.clip,
        decode = model::decode,
        onClose = { model.isComparing = false },
    ) {
        if (!model.isBeginner) CompressionSlider(settings, model::update)
    }
}

/** An entry of the history. */
@Composable
fun EntryScreen(model: ConverterViewModel, opened: OpenedEntry) {
    val entry = opened.entry
    CompareColumn(
        title = entry.name,
        original = opened.original,
        originalSize = entry.originalSize.takeIf { entry.hasOriginal },
        result = opened.result,
        isConverting = false,
        clip = opened.clip,
        startsPlaying = true,
        decode = model::decode,
        onClose = model::closeEntry,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionButton(
                text = stringResource(Res.string.share),
                onClick = { model.shareEntry(entry) },
                modifier = if (entry.hasOriginal) Modifier else Modifier.weight(1f),
                icon = Res.drawable.ic_share,
            )
            if (entry.hasOriginal) {
                ActionButton(
                    text = stringResource(Res.string.convert_again),
                    onClick = { model.convertAgain(entry) },
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }
}

private typealias Decode = suspend (picture: Picture, part: IntRect, maxSize: Int) -> ImageBitmap?

/** Doesn't scroll, so drags only move the pictures. */
@Composable
private fun CompareColumn(
    title: String,
    original: Picture?,
    originalSize: Long?,
    result: Picture?,
    isConverting: Boolean,
    /** What can be played instead of comparing the pictures. */
    clip: VideoClip?,
    decode: Decode,
    onClose: () -> Unit,
    startsPlaying: Boolean = false,
    controls: @Composable ColumnScope.() -> Unit,
) {
    var isWatching by rememberSaveable(clip) { mutableStateOf(startsPlaying) }
    var zoom by rememberSaveable(stateSaver = ZoomSaver) { mutableStateOf(Zoom()) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    // 100 % is one pixel of the file that is saved for each pixel of the screen.
    val size = (result ?: original)?.size
    val viewport = if (size == null || area == IntSize.Zero) null else Viewport(size.toSize(), area.toSize(), zoom)
    val isWatched = clip != null && isWatching
    var isLow by remember { mutableStateOf(false) }
    val density = LocalDensity.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { isLow = it.height < with(density) { 480.dp.toPx() } }
            .aboveTabBar()
            .padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            IconAction(Res.drawable.ic_close, stringResource(Res.string.close), onClose)
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().padding(bottom = HANDLE_RADIUS).onSizeChanged { area = it })
            if (clip != null && isWatching) {
                val compare = { isWatching = false }
                PlayerView(clip, Modifier.fillMaxSize(), onCompare = compare.takeIf { original != null })
            } else if (viewport == null) {
                Spinner()
            } else {
                ZoomedPictures(original, result, viewport, decode, onZoom = { zoom = it })
                if (clip != null) {
                    Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { PlayButton(isPlaying = false) { isWatching = true } }
                }
            }
        }
        // On a phone on its side, a video needs all of the height.
        if (isWatched && isLow) return@Column
        Column(
            modifier = Modifier.widthIn(max = 520.dp).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FileSizes(originalSize, result, isConverting)
            if (viewport != null && !isWatched) ZoomChips(viewport, onZoom = { zoom = it })
            controls()
        }
    }
}

private val ZoomSaver = listSaver<Zoom, Float>(
    save = { listOf(it.scale ?: 0f, it.center.x, it.center.y) },
    restore = { (scale, x, y) -> Zoom(scale.takeIf { it > 0 }, Offset(x, y)) },
)

@Composable
private fun ZoomChips(viewport: Viewport, onZoom: (Zoom) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        Chip(stringResource(Res.string.zoom_fit), onClick = { onZoom(Zoom()) }, selected = !viewport.isZoomed)
        for (scale in listOf(1, 2, 4)) {
            Chip(
                text = "${scale * 100} %",
                selected = viewport.isZoomed && abs(viewport.scale - scale) < 0.01f,
                onClick = { onZoom(viewport.scaledTo(scale.toFloat())) },
                // Small pictures are already larger than this.
                enabled = scale > viewport.fit,
            )
        }
    }
}

/** Both pictures in the same place, with a line between them. Without one of them, the other fills the area. */
@Composable
private fun ZoomedPictures(
    original: Picture?,
    result: Picture?,
    viewport: Viewport,
    decode: Decode,
    onZoom: (Zoom) -> Unit,
) {
    var split by rememberSaveable { mutableFloatStateOf(0.5f) }
    var isPlaying by rememberSaveable { mutableStateOf(true) }
    val (shownOriginal, shownResult) = shownImages(original, result, isPlaying)
    val originalDetail = rememberDetail(original, viewport, decode)
    val resultDetail = rememberDetail(result, viewport, decode)
    val hasBoth = shownOriginal != null && shownResult != null

    val currentViewport by rememberUpdatedState(viewport)
    val currentOnZoom by rememberUpdatedState(onZoom)
    val currentHasBoth by rememberUpdatedState(hasBoth)
    val handleColor = MaterialTheme.colorScheme.primary
    val description = stringResource(Res.string.compare)

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .semantics {
                    contentDescription = description
                    if (hasBoth) {
                        progressBarRangeInfo = ProgressBarRangeInfo(split, 0f..1f)
                        setProgress {
                            split = it.coerceIn(0f, 1f)
                            true
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { point ->
                            val viewport = currentViewport
                            val target = maxOf(2f, viewport.fit * 2)
                            val zoomed = viewport.moved(factor = target / viewport.scale, around = point)
                            currentOnZoom(if (viewport.isZoomed) Zoom() else zoomed)
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectMoves(
                        // All of the picture is visible, so there is nothing else to drag.
                        movesSplit = { x ->
                            currentHasBoth && (!currentViewport.isZoomed || abs(x - split * size.width) < 28.dp.toPx())
                        },
                        onSplit = { split = (split + it / size.width).coerceIn(0f, 1f) },
                        onMove = { by, factor, around -> currentOnZoom(currentViewport.moved(by, factor, around)) },
                    )
                },
        ) {
            val middle = when {
                hasBoth -> size.width * split
                shownOriginal != null -> size.width
                else -> 0f
            }
            val bottom = size.height - HANDLE_RADIUS.toPx()
            if (shownOriginal != null) {
                clipRect(right = middle, bottom = bottom) { drawPicture(shownOriginal, originalDetail, viewport) }
            }
            if (shownResult != null) {
                clipRect(left = middle, bottom = bottom) { drawPicture(shownResult, resultDetail, viewport) }
            }
            if (hasBoth) drawHandle(handleColor, split)
        }
        if (original?.animation != null || (original == null && result?.animation != null)) {
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { PlayButton(isPlaying) { isPlaying = !isPlaying } }
        }
    }
}

/** One finger moves the line or the picture, depending on where it starts. Two move and zoom the picture. */
private suspend fun PointerInputScope.detectMoves(
    movesSplit: (x: Float) -> Boolean,
    onSplit: (Float) -> Unit,
    onMove: (by: Offset, factor: Float, around: Offset) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    var isSplit = movesSplit(down.position.x)
    var isMoving = false
    var distance = Offset.Zero
    while (true) {
        val event = awaitPointerEvent()
        val fingers = event.changes.count { it.pressed }
        if (fingers == 0) break
        val pan = event.calculatePan()
        distance += pan
        if (fingers > 1) isSplit = false
        // Before that, it could still be a tap.
        if (fingers > 1 || distance.getDistance() > viewConfiguration.touchSlop) isMoving = true
        if (!isMoving) continue
        if (isSplit) {
            onSplit(pan.x)
        } else {
            val around = event.calculateCentroid(useCurrent = false)
            if (around != Offset.Unspecified) onMove(pan, event.calculateZoom(), around)
        }
        for (change in event.changes) if (change.positionChanged()) change.consume()
    }
}

/** A part of a picture with all the pixels the screen can show. */
private class Detail(
    val picture: Picture,
    val image: ImageBitmap,
    /** In fractions of the picture. */
    val area: Rect,
    val scale: Float,
)

/**
 * The visible part of the [picture], once the fingers rest, or null when its preview is good enough. While
 * another one loads, it is the last one.
 */
@Composable
private fun rememberDetail(picture: Picture?, viewport: Viewport, decode: Decode): Detail? {
    var detail by remember { mutableStateOf<Detail?>(null) }
    // Animations are only decoded in the size they are played in.
    val isNeeded = picture != null && picture.animation == null &&
        picture.preview.width < minOf(picture.size.width.toFloat(), viewport.rect.width)
    LaunchedEffect(picture, isNeeded, viewport.visible, viewport.scale) {
        if (picture == null || !isNeeded) {
            detail = null
            return@LaunchedEffect
        }
        val visible = viewport.visible
        val last = detail
        if (last != null && last.picture === picture && last.scale == viewport.scale && last.area.contains(visible)) {
            return@LaunchedEffect
        }
        delay(150)
        // A bit more than needed, for small moves.
        val margin = Offset(visible.width, visible.height) * 0.1f
        val part = Rect(visible.topLeft - margin, visible.bottomRight + margin).pixelsIn(picture.size)
        val area = Rect(
            left = part.left.toFloat() / picture.size.width,
            top = part.top.toFloat() / picture.size.height,
            right = part.right.toFloat() / picture.size.width,
            bottom = part.bottom.toFloat() / picture.size.height,
        )
        // Images shrink by powers of two on Android, which should leave no fewer pixels than the screen has here.
        val onScreen = maxOf(area.width * viewport.rect.width, area.height * viewport.rect.height)
        detail = decode(picture, part, ceil(onScreen * 2).toInt())?.let { Detail(picture, it, area, viewport.scale) }
    }
    return detail
}

private fun Rect.contains(other: Rect) =
    left <= other.left && top <= other.top && right >= other.right && bottom >= other.bottom

private fun DrawScope.drawPicture(image: ImageBitmap, detail: Detail?, viewport: Viewport) {
    if (detail == null) return draw(image, viewport.rect)
    val rect = viewport.rect
    val area = Rect(
        rect.topLeft + Offset(detail.area.left * rect.width, detail.area.top * rect.height),
        Size(detail.area.width * rect.width, detail.area.height * rect.height),
    )
    // Not below the detail, as both would show through each other where the picture is translucent.
    clipRect(area.left, area.top, area.right, area.bottom, ClipOp.Difference) { draw(image, rect) }
    draw(detail.image, area)
}

private fun DrawScope.draw(image: ImageBitmap, area: Rect) {
    val target = area.roundToIntRect()
    drawImage(
        image = image,
        dstOffset = target.topLeft,
        dstSize = target.size,
        // Far zoomed in, smooth pixels would hide what the compression did to them.
        filterQuality = if (area.width >= image.width * 2) FilterQuality.None else FilterQuality.Medium,
    )
}
