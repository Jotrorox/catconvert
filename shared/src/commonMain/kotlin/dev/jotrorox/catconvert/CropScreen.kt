package dev.jotrorox.catconvert

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toRect
import androidx.compose.ui.unit.toSize
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.apply
import dev.jotrorox.catconvert.resources.cancel
import dev.jotrorox.catconvert.resources.crop_frame
import dev.jotrorox.catconvert.resources.crop_free
import dev.jotrorox.catconvert.resources.ic_mirror
import dev.jotrorox.catconvert.resources.ic_rotate
import dev.jotrorox.catconvert.resources.mirror
import dev.jotrorox.catconvert.resources.pixel_size
import dev.jotrorox.catconvert.resources.reset
import dev.jotrorox.catconvert.resources.rotate
import kotlin.math.min
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val RectSaver = listSaver<Rect, Float>(
    save = { listOf(it.left, it.top, it.right, it.bottom) },
    restore = { (left, top, right, bottom) -> Rect(left, top, right, bottom) },
)

/** Turns and mirrors the photo and drags a frame around the part to keep. Doesn't scroll, so drags only move the frame. */
@Composable
fun CropScreen(model: ConverterViewModel) {
    val photo = model.photo ?: return
    var turns by rememberSaveable { mutableIntStateOf(photo.edit.turns) }
    var mirrored by rememberSaveable { mutableStateOf(photo.edit.mirrored) }
    val size = Edit(turns).turnedSize(photo.width, photo.height)
    // In pixels of the turned and mirrored photo.
    var frame by rememberSaveable(stateSaver = RectSaver) {
        mutableStateOf(photo.edit.crop?.toRect() ?: size.toSize().toRect())
    }
    var shape by rememberSaveable { mutableStateOf(CropShape.of(photo.edit.crop)) }
    val crop = frame.toPixels(size, shape.ratio)

    Column(
        modifier = Modifier.fillMaxSize().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (val image = model.cropImage) {
                null -> CircularProgressIndicator()
                else -> CropFrame(image, turns, mirrored, size.toSize(), frame, shape.ratio, onChange = { frame = it })
            }
        }
        Text(
            text = stringResource(Res.string.pixel_size, crop.width, crop.height),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            for (option in CropShape.entries) {
                FilterChip(
                    selected = option == shape,
                    onClick = {
                        shape = option
                        if (option != CropShape.FREE) frame = option.largestIn(size.toSize())
                    },
                    label = {
                        Text(
                            if (option == CropShape.FREE) stringResource(Res.string.crop_free)
                            else "${option.width}:${option.height}",
                        )
                    },
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
            TextButton(
                onClick = {
                    frame = frame.turned(size.height.toFloat())
                    shape = shape.turned()
                    // Mirroring comes after turning, which makes a turn go the other way.
                    turns = (turns + if (mirrored) 3 else 1) % 4
                },
            ) {
                Icon(painterResource(Res.drawable.ic_rotate), null, Modifier.size(20.dp))
                Text(stringResource(Res.string.rotate), Modifier.padding(start = 8.dp))
            }
            TextButton(
                onClick = {
                    frame = frame.mirrored(size.width.toFloat())
                    mirrored = !mirrored
                },
            ) {
                Icon(painterResource(Res.drawable.ic_mirror), null, Modifier.size(20.dp))
                Text(stringResource(Res.string.mirror), Modifier.padding(start = 8.dp))
            }
            TextButton(
                onClick = {
                    turns = 0
                    mirrored = false
                    shape = CropShape.FREE
                    frame = Rect(0f, 0f, photo.width.toFloat(), photo.height.toFloat())
                },
                enabled = turns != 0 || mirrored || shape != CropShape.FREE || crop.size != size,
            ) { Text(stringResource(Res.string.reset)) }
        }
        Row(
            modifier = Modifier.widthIn(max = 520.dp).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val modifier = Modifier.weight(1f).heightIn(min = 56.dp)
            val buttonShape = RoundedCornerShape(16.dp)
            OutlinedButton(onClick = model::cancelCrop, modifier = modifier, shape = buttonShape) {
                Text(stringResource(Res.string.cancel))
            }
            Button(
                onClick = { model.applyEdit(Edit(turns, crop.takeIf { it.size != size }, mirrored)) },
                modifier = modifier,
                shape = buttonShape,
            ) { Text(stringResource(Res.string.apply)) }
        }
    }
}

/** Where a photo of a given size is on the screen. */
private class Placement(photo: Size, area: Size, margin: Float) {
    val scale = min((area.width - 2 * margin) / photo.width, (area.height - 2 * margin) / photo.height)
        .coerceAtLeast(0.0001f)
    val offset = Offset((area.width - photo.width * scale) / 2, (area.height - photo.height * scale) / 2)

    fun toScreen(rect: Rect) = Rect(offset + rect.topLeft * scale, rect.size * scale)
}

@Composable
private fun CropFrame(
    image: ImageBitmap,
    turns: Int,
    mirrored: Boolean,
    photo: Size,
    frame: Rect,
    ratio: Float?,
    onChange: (Rect) -> Unit,
) {
    var area by remember { mutableStateOf(IntSize.Zero) }
    // Room to grab the frame from outside, away from the screen edges, where a drag would mean "back".
    val margin = with(LocalDensity.current) { 32.dp.toPx() }
    val placement = Placement(photo, area.toSize(), margin)
    val currentPlacement by rememberUpdatedState(placement)
    val currentPhoto by rememberUpdatedState(photo)
    val currentFrame by rememberUpdatedState(frame)
    val currentRatio by rememberUpdatedState(ratio)
    val currentOnChange by rememberUpdatedState(onChange)
    val description = stringResource(Res.string.crop_frame)
    val pixels = stringResource(Res.string.pixel_size, frame.width.toInt(), frame.height.toInt())

    Canvas(
        Modifier
            .fillMaxSize()
            .onSizeChanged { area = it }
            .semantics {
                contentDescription = description
                stateDescription = pixels
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = currentFrame
                    val scale = currentPlacement.scale
                    val grip = currentPlacement.toScreen(start).gripAt(down.position, reach = 28.dp.toPx())
                        ?: return@awaitEachGesture
                    down.consume()
                    drag(down.id) { change ->
                        val by = (change.position - down.position) / scale
                        val minSize = 48.dp.toPx() / scale
                        currentOnChange(start.dragged(grip, by, currentPhoto, minSize, currentRatio))
                        change.consume()
                    }
                }
            },
    ) {
        if (area == IntSize.Zero) return@Canvas
        val photoOnScreen = placement.toScreen(photo.toRect())
        scale(scaleX = if (mirrored) -1f else 1f, scaleY = 1f, pivot = photoOnScreen.center) {
            drawTurned(image, turns, photoOnScreen)
        }
        val frameOnScreen = placement.toScreen(frame)
        clipRect(
            left = frameOnScreen.left,
            top = frameOnScreen.top,
            right = frameOnScreen.right,
            bottom = frameOnScreen.bottom,
            clipOp = ClipOp.Difference,
        ) { drawRect(Color.Black.copy(alpha = 0.55f), photoOnScreen.topLeft, photoOnScreen.size) }
        drawFrame(frameOnScreen)
    }
}

private fun DrawScope.drawTurned(image: ImageBitmap, turns: Int, target: Rect) {
    val size = if (turns % 2 == 0) target.size else Size(target.height, target.width)
    val topLeft = target.center - Offset(size.width / 2, size.height / 2)
    rotate(turns * 90f, pivot = target.center) {
        drawImage(
            image = image,
            dstOffset = IntOffset(topLeft.x.toInt(), topLeft.y.toInt()),
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
        )
    }
}

/** A thin frame with thick corners and sides to grab. The dark edge keeps it visible on light photos. */
private fun DrawScope.drawFrame(frame: Rect) {
    drawFrame(frame, Color.Black.copy(alpha = 0.6f), extraWidth = 2.dp)
    drawFrame(frame, Color.White, extraWidth = 0.dp)
}

private fun DrawScope.drawFrame(frame: Rect, color: Color, extraWidth: Dp) {
    drawRect(color, frame.topLeft, frame.size, style = Stroke((1.5.dp + extraWidth).toPx()))
    val length = min(24.dp.toPx(), min(frame.width, frame.height) / 3)
    fun line(from: Offset, to: Offset) = drawLine(color, from, to, (4.dp + extraWidth).toPx(), StrokeCap.Round)
    for ((corner, x, y) in listOf(
        Triple(frame.topLeft, 1, 1),
        Triple(frame.topRight, -1, 1),
        Triple(frame.bottomLeft, 1, -1),
        Triple(frame.bottomRight, -1, -1),
    )) {
        line(corner, corner + Offset(x * length, 0f))
        line(corner, corner + Offset(0f, y * length))
    }
    val along = Offset(length / 2, 0f)
    val down = Offset(0f, length / 2)
    line(frame.topCenter - along, frame.topCenter + along)
    line(frame.bottomCenter - along, frame.bottomCenter + along)
    line(frame.centerLeft - down, frame.centerLeft + down)
    line(frame.centerRight - down, frame.centerRight + down)
}
