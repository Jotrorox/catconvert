package dev.jotrorox.catconvert

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.ic_dropdown
import dev.jotrorox.catconvert.resources.ic_expand
import org.jetbrains.compose.resources.painterResource

private val FieldShape = RoundedCornerShape(14.dp)

internal val PAGE_WIDTH = 520.dp

/** A scrolling page, kept to phone width on tablets. Tapping beside a field closes the keyboard. */
@Composable
fun Page(scrollState: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    val focus = LocalFocusManager.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }
            .verticalScroll(scrollState),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = PAGE_WIDTH)
                .fillMaxWidth()
                .aboveTabBar()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

/** What a tab is called, at the top of its page. */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) = Text(
    text = text,
    modifier = modifier.heightIn(min = 48.dp).wrapContentHeight().semantics { heading() },
    style = MaterialTheme.typography.headlineMedium,
)

@Composable
fun Panel(title: String? = null, action: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                action()
            }
        }
        content()
    }
}

class Option(val label: String, val hint: String? = null, val enabled: Boolean = true, val onSelect: () -> Unit)

/** A field that unfolds its options below itself and moves the rest of the page down. */
@Composable
fun SelectField(
    label: String,
    value: String,
    options: List<Option>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .clip(FieldShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.5.dp, MaterialTheme.colorScheme.surfaceContainerHighest, FieldShape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.DropdownList) { onExpandedChange(!expanded) }
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Text(value, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(painterResource(Res.drawable.ic_dropdown), null, Modifier.size(20.dp).turned(expanded))
        }
        AnimatedVisibility(expanded) {
            Column {
                for (option in options) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHighest)
                    val color = MaterialTheme.colorScheme.run { if (option.enabled) onSurface else onSurfaceVariant }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = option.enabled) {
                                option.onSelect()
                                onExpandedChange(false)
                            }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(option.label, color = color, style = MaterialTheme.typography.titleSmall)
                        if (option.hint != null) {
                            Text(option.hint, color = color, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

/** A bar that shows or hides extra settings. */
@Composable
fun Expandable(
    title: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(FieldShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
                .clickable(role = Role.Button) { onExpandedChange(!expanded) }
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val color = MaterialTheme.colorScheme.onPrimaryContainer
            Text(title, Modifier.weight(1f), color = color, style = MaterialTheme.typography.titleSmall)
            Icon(painterResource(Res.drawable.ic_expand), null, Modifier.size(20.dp).turned(expanded), tint = color)
        }
        AnimatedVisibility(expanded) {
            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun Modifier.turned(expanded: Boolean): Modifier {
    val angle by animateFloatAsState(if (expanded) 180f else 0f)
    return rotate(angle)
}

@Composable
fun InputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    suffix: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    isError: Boolean = false,
    readOnly: Boolean = false,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.semantics { contentDescription = label },
        readOnly = readOnly,
        singleLine = true,
        textStyle = fieldTextStyle(),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
    ) { field -> FieldBox(label.takeIf { showLabel }, suffix, isError) { field() } }
}

@Composable
internal fun fieldTextStyle() = MaterialTheme.typography.titleSmall.copy(color = MaterialTheme.colorScheme.onSurface)

/** What is around the text of a field. */
@Composable
internal fun FieldBox(label: String?, suffix: String?, isError: Boolean, field: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(FieldShape)
            .background(colors.surfaceContainerLowest)
            .border(1.5.dp, if (isError) colors.error else colors.surfaceContainerHighest, FieldShape)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (label != null) Hint(label)
        Box(Modifier.weight(1f)) { field() }
        if (suffix != null) Hint(suffix)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

/** A label with its value at the end of the row, for facts that can't be changed. */
@Composable
fun InfoRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = value,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** A label with a [Toggle] that is tapped from anywhere in the row. */
@Composable
fun ControlRow(label: String, modifier: Modifier, control: @Composable () -> Unit) {
    Row(
        modifier = modifier.heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        control()
    }
}

@Composable
fun ErrorText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}
