package dev.jotrorox.catconvert

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.app_name
import dev.jotrorox.catconvert.resources.ic_info
import dev.jotrorox.catconvert.resources.ic_upload
import dev.jotrorox.catconvert.resources.logo
import dev.jotrorox.catconvert.resources.logo_dark
import dev.jotrorox.catconvert.resources.opening
import dev.jotrorox.catconvert.resources.pick_image
import dev.jotrorox.catconvert.resources.tagline
import dev.jotrorox.catconvert.resources.tip_text
import dev.jotrorox.catconvert.resources.tip_title
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun HomeScreen(model: ConverterViewModel, dark: Boolean) = Page {
    val pickImage = rememberImagePicker(model::open)

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Image(painterResource(if (dark) Res.drawable.logo_dark else Res.drawable.logo), null, Modifier.size(112.dp))
        Text(
            text = stringResource(Res.string.app_name),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
        )
        Text(
            text = stringResource(Res.string.tagline),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
    }

    val opening = model.opening
    val source = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .sinks(source, to = 0.98f)
            .clip(RoundedCornerShape(25.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(source, PressIndication, enabled = opening == null, role = Role.Button, onClick = pickImage)
            .heightIn(min = 180.dp)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        val color = MaterialTheme.colorScheme.onPrimaryContainer
        if (opening != null) {
            Spinner(Modifier.size(48.dp), color)
        } else {
            Icon(painterResource(Res.drawable.ic_upload), null, Modifier.size(48.dp), tint = color)
        }
        val text = when {
            opening == null || opening.total == 1 -> stringResource(Res.string.pick_image)
            else -> stringResource(Res.string.opening, opening.current, opening.total)
        }
        Text(text, color = color, style = MaterialTheme.typography.titleMedium)
    }

    Spacer(Modifier.height(8.dp))
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(Res.drawable.ic_info), null, Modifier.size(36.dp))
            Column {
                Text(stringResource(Res.string.tip_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(Res.string.tip_text), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
