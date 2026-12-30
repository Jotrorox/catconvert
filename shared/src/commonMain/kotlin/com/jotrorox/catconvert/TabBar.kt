package com.jotrorox.catconvert

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.jotrorox.catconvert.resources.Res
import com.jotrorox.catconvert.resources.ic_history
import com.jotrorox.catconvert.resources.ic_history_filled
import com.jotrorox.catconvert.resources.ic_home
import com.jotrorox.catconvert.resources.ic_home_filled
import com.jotrorox.catconvert.resources.ic_settings
import com.jotrorox.catconvert.resources.ic_settings_filled
import com.jotrorox.catconvert.resources.nav_history
import com.jotrorox.catconvert.resources.nav_home
import com.jotrorox.catconvert.resources.nav_settings
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The room the tab bar takes at the bottom of the screen. Pages scroll behind it. */
val LocalTabBarInsets = compositionLocalOf { WindowInsets() }

/** Keeps content out from behind the tab bar, unless the keyboard is already in between. */
@Composable
fun Modifier.aboveTabBar(): Modifier = windowInsetsPadding(LocalTabBarInsets.current)

private val BarShape = RoundedCornerShape(26.dp)

/** Floats above the page, as low as the home indicator allows and above the buttons some Android phones have there. */
@Composable
fun TabBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val buttons = WindowInsets.tappableElement.only(WindowInsetsSides.Bottom).add(WindowInsets(bottom = 8.dp))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(colors.background.copy(alpha = 0f), colors.background)))
            .windowInsetsPadding(buttons.union(WindowInsets(bottom = 20.dp))),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .dropShadow(
                    BarShape,
                    Shadow(radius = 20.dp, color = Color.Black.copy(alpha = 0.14f), offset = DpOffset(0.dp, 6.dp)),
                )
                .clip(BarShape)
                .background(colors.surfaceContainer.copy(alpha = 0.94f))
                .border(1.dp, colors.surfaceContainerHighest, BarShape)
                .padding(horizontal = 6.dp)
                .selectableGroup(),
        ) {
            for (tab in Tab.entries) TabItem(tab, tab == selected) { onSelect(tab) }
        }
    }
}

/** The selected tab is filled in, in the accent color and a little larger. */
@Composable
private fun TabItem(tab: Tab, isSelected: Boolean, onSelect: () -> Unit) {
    val (icon, filledIcon, name) = when (tab) {
        Tab.SETTINGS -> Triple(Res.drawable.ic_settings, Res.drawable.ic_settings_filled, Res.string.nav_settings)
        Tab.HOME -> Triple(Res.drawable.ic_home, Res.drawable.ic_home_filled, Res.string.nav_home)
        Tab.HISTORY -> Triple(Res.drawable.ic_history, Res.drawable.ic_history_filled, Res.string.nav_history)
    }
    val label = stringResource(name)
    val source = remember { MutableInteractionSource() }
    val color by animateColorAsState(
        MaterialTheme.colorScheme.run { if (isSelected) primary else onSurfaceVariant },
        tween(180),
    )
    val filled by animateFloatAsState(if (isSelected) 1f else 0f, tween(180))
    val scale by animateFloatAsState(if (isSelected) 1.1f else 1f, spring(dampingRatio = 0.5f, stiffness = 500f))
    Box(
        modifier = Modifier
            .size(width = 84.dp, height = 52.dp)
            .clip(BarShape)
            .selectable(isSelected, source, FocusIndication, role = Role.Tab, onClick = withTick(onSelect))
            .semantics { contentDescription = label }
            .sinks(source, to = 0.8f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), null, Modifier.size(27.dp).graphicsLayer { alpha = 1 - filled }, tint = color)
        Icon(painterResource(filledIcon), null, Modifier.size(27.dp).graphicsLayer { alpha = filled }, tint = color)
    }
}
