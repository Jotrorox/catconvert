package dev.jotrorox.catconvert

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.app_name
import dev.jotrorox.catconvert.resources.beginner
import dev.jotrorox.catconvert.resources.beginner_hint
import dev.jotrorox.catconvert.resources.change_level
import dev.jotrorox.catconvert.resources.choose_level
import dev.jotrorox.catconvert.resources.ic_expand
import dev.jotrorox.catconvert.resources.ic_image
import dev.jotrorox.catconvert.resources.ic_sliders
import dev.jotrorox.catconvert.resources.logo
import dev.jotrorox.catconvert.resources.logo_dark
import dev.jotrorox.catconvert.resources.professional
import dev.jotrorox.catconvert.resources.professional_hint
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun Level.label() = stringResource(if (this == Level.BEGINNER) Res.string.beginner else Res.string.professional)

@Composable
internal fun Level.hint() = stringResource(
    if (this == Level.BEGINNER) Res.string.beginner_hint else Res.string.professional_hint,
)

@Composable
internal fun LevelScreen(dark: Boolean, onChoose: (Level) -> Unit) = Surface {
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Image(painterResource(if (dark) Res.drawable.logo_dark else Res.drawable.logo), null, Modifier.size(112.dp))
        Text(stringResource(Res.string.app_name), style = MaterialTheme.typography.headlineLarge)
        Text(
            text = stringResource(Res.string.choose_level),
            modifier = Modifier.semantics { heading() }.padding(bottom = 8.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
        for (level in Level.entries) {
            val source = remember { MutableInteractionSource() }
            val shape = RoundedCornerShape(22.dp)
            val colors = MaterialTheme.colorScheme
            Row(
                modifier = Modifier.widthIn(max = PAGE_WIDTH).fillMaxWidth()
                    .sinks(source, to = 0.98f)
                    .clip(shape).background(colors.surfaceContainer)
                    .border(1.dp, colors.surfaceContainerHighest, shape)
                    .clickable(source, PressIndication, role = Role.Button, onClick = withTick { onChoose(level) })
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val icon = if (level == Level.BEGINNER) Res.drawable.ic_image else Res.drawable.ic_sliders
                Icon(
                    painterResource(icon), null,
                    Modifier.size(48.dp).background(colors.primaryContainer, RoundedCornerShape(15.dp)).padding(11.dp),
                    tint = colors.onPrimaryContainer,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(level.label(), style = MaterialTheme.typography.titleMedium)
                    Text(level.hint(), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                Icon(painterResource(Res.drawable.ic_expand), null, Modifier.size(20.dp).rotate(-90f), tint = colors.primary)
            }
        }
        Text(
            text = stringResource(Res.string.change_level),
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
