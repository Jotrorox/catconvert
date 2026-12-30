package dev.jotrorox.catconvert

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.trim_end
import dev.jotrorox.catconvert.resources.trim_start
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// The desktop app's controls. They are drawn here instead of taken from Material, which would look like Android on iOS.

private const val DISABLED = 0.45f

/** Shades whatever is pressed or has the keyboard's focus. Takes the place of Material's ripple. */
val PressIndication: IndicationNodeFactory = ShadeIndication(presses = true)

/** Shades only the keyboard's focus, for controls that show a press in their own way. */
val FocusIndication: IndicationNodeFactory = ShadeIndication(presses = false)

private data class ShadeIndication(private val presses: Boolean) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = ShadeNode(interactionSource, presses)
}

private class ShadeNode(
    private val source: InteractionSource,
    private val presses: Boolean,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val shade = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            val active = mutableSetOf<Interaction>()
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> if (presses) active += interaction
                    is PressInteraction.Release -> active -= interaction.press
                    is PressInteraction.Cancel -> active -= interaction.press
                    is FocusInteraction.Focus -> active += interaction
                    is FocusInteraction.Unfocus -> active -= interaction.focus
                }
                val isActive = active.isNotEmpty()
                val wasTapped = interaction is PressInteraction.Release && presses
                launch {
                    // A quick tap ends before it can be seen, so it is shown to the end.
                    if (isActive || wasTapped) shade.animateTo(0.1f, tween(60))
                    if (!isActive) shade.animateTo(0f, tween(260))
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (shade.value > 0f) drawRect(currentValueOf(LocalContentColor), alpha = shade.value)
    }
}

/** Gives way [to] a smaller size under the finger and springs back, also after a tap too quick to see. */
@Composable
fun Modifier.sinks(source: InteractionSource, to: Float = 0.95f): Modifier {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(source, to) {
        source.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> launch { scale.animateTo(to, tween(80)) }
                is PressInteraction.Release -> launch {
                    scale.animateTo(to, tween(60))
                    scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f))
                }
                is PressInteraction.Cancel -> launch { scale.animateTo(1f, tween(160)) }
            }
        }
    }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** Calls [onSelect] with the tick phones give when a choice changes. */
@Composable
fun withTick(onSelect: () -> Unit): () -> Unit {
    val haptics = LocalHapticFeedback.current
    return {
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        onSelect()
    }
}

/** A large button. Only the main one of a screen should be [primary]. */
@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    icon: DrawableResource? = null,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    val color = if (primary) colors.onPrimary else colors.onSurface
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else DISABLED)
            .sinks(source)
            .clip(shape)
            .background(if (primary) colors.primary else colors.surfaceContainer)
            .border(1.5.dp, if (primary) Color.Transparent else colors.surfaceContainerHighest, shape)
            .clickable(source, PressIndication, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(20.dp), tint = color)
        val style = MaterialTheme.typography.run { if (primary) titleMedium else titleSmall }
        Text(text, color = color, textAlign = TextAlign.Center, style = style)
    }
}

/** A button without a background, for everything that isn't the point of the screen. */
@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: DrawableResource? = null,
    enabled: Boolean = true,
) {
    val color = MaterialTheme.colorScheme.primary
    val source = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else DISABLED)
            .sinks(source)
            .clip(RoundedCornerShape(12.dp))
            .clickable(source, PressIndication, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(20.dp), tint = color)
        Text(text, color = color, style = MaterialTheme.typography.titleSmall)
    }
}

/** An icon to tap. [floating] ones stay readable on top of a picture. */
@Composable
fun IconAction(
    icon: DrawableResource,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    floating: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(48.dp)
            .alpha(if (enabled) 1f else DISABLED)
            .sinks(source, to = 0.86f)
            .padding(if (floating) 4.dp else 0.dp)
            .clip(CircleShape)
            .background(if (floating) colors.surfaceContainer.copy(alpha = 0.92f) else Color.Transparent)
            .clickable(source, PressIndication, enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val color = if (floating) colors.onSurface else colors.onSurfaceVariant
        Icon(painterResource(icon), label, Modifier.size(20.dp), tint = color)
    }
}

/** One of several choices, or something to tap when [selected] is null. */
@Composable
fun Chip(
    text: String,
    onClick: () -> Unit,
    selected: Boolean? = null,
    icon: DrawableResource? = null,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val background by animateColorAsState(if (selected == true) colors.primary else colors.primaryContainer)
    val color by animateColorAsState(if (selected == true) colors.onPrimary else colors.onPrimaryContainer)
    val action = when (selected) {
        null -> Modifier.clickable(source, PressIndication, enabled, role = Role.Button, onClick = onClick)
        else -> Modifier.selectable(selected, source, PressIndication, enabled, Role.RadioButton, withTick(onClick))
    }
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .alpha(if (enabled) 1f else DISABLED)
            .sinks(source)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .then(action)
            .heightIn(min = 36.dp)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(14.dp), tint = color)
        Text(text, color = color, style = MaterialTheme.typography.titleSmall)
    }
}

/** Draws the [color] behind the selected one of [count] equally wide items. It slides over when that changes. */
@Composable
fun Modifier.slidingHighlight(selected: Int, count: Int, color: Color, radius: Dp): Modifier {
    val position by animateFloatAsState(selected.toFloat(), spring(dampingRatio = 0.75f, stiffness = 500f))
    return drawBehind {
        val index = if (layoutDirection == LayoutDirection.Ltr) position else count - 1 - position
        val item = Size(size.width / count, size.height)
        drawRoundRect(color, Offset(index * item.width, 0f), item, CornerRadius(radius.toPx()))
    }
}

/** Two or three choices side by side. */
@Composable
fun <T> SegmentedChoice(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceContainerLowest)
            .border(1.5.dp, colors.surfaceContainerHighest, RoundedCornerShape(14.dp))
            .padding(4.dp)
            .slidingHighlight(options.indexOf(selected), options.size, colors.primaryContainer, 10.dp)
            .selectableGroup(),
    ) {
        for (option in options) {
            val isSelected = option == selected
            val source = remember { MutableInteractionSource() }
            val color by animateColorAsState(if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .selectable(isSelected, source, FocusIndication, role = Role.RadioButton, onClick = withTick { onSelect(option) })
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 8.dp)
                    .sinks(source),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label(option),
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
    }
}

/** A label with a switch that is tapped anywhere in the row. */
@Composable
fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .toggleable(checked, source, FocusIndication, role = Role.Switch) {
                haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                onChange(it)
            }
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Toggle(checked, source)
    }
}

/** The knob stretches towards the other side while it is pressed. */
@Composable
private fun Toggle(checked: Boolean, source: InteractionSource) {
    val colors = MaterialTheme.colorScheme
    val isPressed by source.collectIsPressedAsState()
    val position by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 600f))
    val stretch by animateFloatAsState(if (isPressed) 1f else 0f, spring(stiffness = 900f))
    val track by animateColorAsState(if (checked) colors.primary else colors.outlineVariant)
    val knob = colors.inverseOnSurface
    Canvas(Modifier.size(width = 52.dp, height = 32.dp)) {
        drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
        val margin = 3.dp.toPx()
        val height = size.height - 2 * margin
        val width = height + 5.dp.toPx() * stretch
        val x = margin + (size.width - 2 * margin - width) * position
        val start = Offset(if (layoutDirection == LayoutDirection.Ltr) x else size.width - x - width, margin)
        val radius = CornerRadius(height / 2)
        drawRoundRect(Color.Black.copy(alpha = 0.12f), start + Offset(0f, 1.dp.toPx()), Size(width, height), radius)
        drawRoundRect(knob, start, Size(width, height), radius)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ValueSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** How many places it snaps to between the ends. 0 lets it move freely. */
    steps: Int = 0,
    /** Visual marks independent of the slider's steps. */
    marks: List<Float> = emptyList(),
    source: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val colors = MaterialTheme.colorScheme
    val state = remember(range, steps) { SliderState(value, steps, trackRange = range) }
    state.value = value
    Slider(
        state = state,
        onValueChange = onValueChange,
        modifier = modifier.alpha(if (enabled) 1f else DISABLED),
        enabled = enabled,
        interactionSource = source,
        thumb = { Thumb(source) },
        track = {
            Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                drawTrack(colors.outlineVariant, 0f, 1f)
                val progress = range.fractionOf(state.value)
                drawTrack(colors.primary, 0f, progress)
                for (mark in marks) {
                    val x = if (layoutDirection == LayoutDirection.Ltr) mark else 1 - mark
                    val color = if (mark <= progress) colors.onPrimary else colors.primary
                    drawCircle(color, 2.5.dp.toPx(), Offset(size.width * x, center.y))
                }
            }
        },
    )
}

/** A slider with two ends, for a part of the [range]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RangeSlider(
    value: ClosedFloatingPointRange<Float>,
    onValueChange: (ClosedFloatingPointRange<Float>) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val state = remember(range) { RangeSliderState(value.start, value.endInclusive, trackRange = range) }
    // Neither end can pass the other one, so the start may have to wait until the end has moved.
    state.startValue = value.start
    state.endValue = value.endInclusive
    state.startValue = value.start
    val startSource = remember { MutableInteractionSource() }
    val endSource = remember { MutableInteractionSource() }
    val startLabel = stringResource(Res.string.trim_start)
    val endLabel = stringResource(Res.string.trim_end)
    androidx.compose.material3.RangeSlider(
        state = state,
        onValueChange = onValueChange,
        modifier = modifier,
        startThumbInteractionSource = startSource,
        endThumbInteractionSource = endSource,
        startThumb = { Thumb(startSource, Modifier.semantics { contentDescription = startLabel }) },
        endThumb = { Thumb(endSource, Modifier.semantics { contentDescription = endLabel }) },
        track = {
            Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                drawTrack(colors.outlineVariant, 0f, 1f)
                drawTrack(colors.primary, range.fractionOf(state.startValue), range.fractionOf(state.endValue))
            }
        },
    )
}

private fun ClosedFloatingPointRange<Float>.fractionOf(value: Float): Float = (value - start) / (endInclusive - start)

@Composable
private fun Thumb(source: InteractionSource, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val isPressed by source.collectIsPressedAsState()
    val isDragged by source.collectIsDraggedAsState()
    val scale by animateFloatAsState(if (isPressed || isDragged) 1.18f else 1f, spring(0.55f, 600f))
    Box(
        modifier
            .size(THUMB_SIZE)
            .scale(scale)
            .background(colors.primary, CircleShape)
            .padding(1.dp)
            .border(3.dp, colors.surfaceContainer, CircleShape),
    )
}

/** Fills the track between two fractions of it. It ends where the thumbs do, not at their centers. */
private fun DrawScope.drawTrack(color: Color, from: Float, to: Float) {
    val edge = THUMB_SIZE.toPx() / 2
    val left = size.width * if (layoutDirection == LayoutDirection.Ltr) from else 1 - to
    val width = size.width * (to - from) + 2 * edge
    drawRoundRect(color, Offset(left - edge, 0f), Size(width, size.height), CornerRadius(size.height / 2))
}

internal val THUMB_SIZE = 26.dp

@Composable
fun Menu(open: Boolean, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = DropdownMenu(
    expanded = open,
    onDismissRequest = onClose,
    shape = RoundedCornerShape(16.dp),
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    tonalElevation = 0.dp,
    shadowElevation = 8.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceContainerHighest),
    content = content,
)

@Composable
fun MenuItem(text: String, selected: Boolean? = null, onClick: () -> Unit) = Box(
    modifier = Modifier
        .fillMaxWidth()
        .then(
            if (selected == null) Modifier.clickable(role = Role.Button, onClick = onClick)
            else Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
        )
        .heightIn(min = 46.dp)
        .padding(horizontal = 18.dp),
    contentAlignment = Alignment.CenterStart,
) {
    val colors = MaterialTheme.colorScheme
    if (selected == true) {
        Text(text, color = colors.primary, style = MaterialTheme.typography.titleSmall)
    } else {
        Text(text, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Spinner(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val angle by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)))
    Canvas(modifier.progressSemantics().size(40.dp)) {
        val width = size.minDimension / 9
        val inset = Offset(width / 2, width / 2)
        val area = Size(size.width - width, size.height - width)
        drawArc(color.copy(alpha = 0.2f), 0f, 360f, false, inset, area, style = Stroke(width))
        drawArc(color, angle, 90f, false, inset, area, style = Stroke(width, cap = StrokeCap.Round))
    }
}

@Composable
fun ProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val shown by animateFloatAsState(progress)
    Canvas(modifier.progressSemantics(progress).height(10.dp)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(colors.outlineVariant, cornerRadius = radius)
        val width = maxOf(size.width * shown, size.height)
        val start = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - width
        drawRoundRect(colors.primary, Offset(start, 0f), Size(width, size.height), radius)
    }
}

/** A short message above the tab bar. */
@Composable
fun Toast(text: String) = Text(
    text = text,
    modifier = Modifier
        .padding(horizontal = 20.dp, vertical = 12.dp)
        .fillMaxWidth()
        .clip(RoundedCornerShape(16.dp))
        .background(MaterialTheme.colorScheme.inverseSurface)
        .padding(horizontal = 16.dp, vertical = 14.dp),
    color = MaterialTheme.colorScheme.inverseOnSurface,
    style = MaterialTheme.typography.bodyMedium,
)
