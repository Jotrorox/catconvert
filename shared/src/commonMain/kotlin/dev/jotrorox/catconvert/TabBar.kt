package dev.jotrorox.catconvert

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.ic_history
import dev.jotrorox.catconvert.resources.ic_history_filled
import dev.jotrorox.catconvert.resources.ic_home
import dev.jotrorox.catconvert.resources.ic_home_filled
import dev.jotrorox.catconvert.resources.ic_settings
import dev.jotrorox.catconvert.resources.ic_settings_filled
import dev.jotrorox.catconvert.resources.nav_history
import dev.jotrorox.catconvert.resources.nav_home
import dev.jotrorox.catconvert.resources.nav_settings
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The room the tab bar takes at the bottom of the screen. Pages scroll behind it. */
val LocalTabBarInsets = compositionLocalOf { WindowInsets() }

/** Keeps content out from behind the tab bar, unless the keyboard is already in between. */
@Composable
fun Modifier.aboveTabBar(): Modifier = windowInsetsPadding(LocalTabBarInsets.current)

private val BarShape = RoundedCornerShape(22.dp)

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
                    Shadow(radius = 20.dp, color = Color(0xFF5A1E2D).copy(alpha = 0.18f), offset = DpOffset(0.dp, 6.dp)),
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

/** The selected tab is filled in and in the accent color. */
@Composable
private fun TabItem(tab: Tab, isSelected: Boolean, onSelect: () -> Unit) {
    val (icon, label) = when (tab) {
        Tab.SETTINGS -> (if (isSelected) Res.drawable.ic_settings_filled else Res.drawable.ic_settings) to Res.string.nav_settings
        Tab.HOME -> (if (isSelected) Res.drawable.ic_home_filled else Res.drawable.ic_home) to Res.string.nav_home
        Tab.HISTORY -> (if (isSelected) Res.drawable.ic_history_filled else Res.drawable.ic_history) to Res.string.nav_history
    }
    val color by animateColorAsState(
        MaterialTheme.colorScheme.run { if (isSelected) primary else onSurfaceVariant },
    )
    Column(
        modifier = Modifier
            .width(88.dp)
            .clip(BarShape)
            .selectable(isSelected, role = Role.Tab, onClick = onSelect)
            .heightIn(min = 44.dp)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(icon), null, Modifier.size(20.dp), tint = color)
        Text(
            text = stringResource(label),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}
