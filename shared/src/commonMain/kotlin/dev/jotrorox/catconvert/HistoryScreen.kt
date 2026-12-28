package dev.jotrorox.catconvert

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.clear_history
import dev.jotrorox.catconvert.resources.convert_again
import dev.jotrorox.catconvert.resources.delete
import dev.jotrorox.catconvert.resources.from_file
import dev.jotrorox.catconvert.resources.history
import dev.jotrorox.catconvert.resources.history_empty
import dev.jotrorox.catconvert.resources.history_hint
import dev.jotrorox.catconvert.resources.ic_image
import dev.jotrorox.catconvert.resources.ic_more
import dev.jotrorox.catconvert.resources.more_options
import dev.jotrorox.catconvert.resources.open
import dev.jotrorox.catconvert.resources.share
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun HistoryScreen(model: ConverterViewModel) = LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = LocalTabBarInsets.current
        .add(WindowInsets(left = 20.dp, top = 16.dp, right = 20.dp, bottom = 16.dp))
        .asPaddingValues(),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    item {
        Column(Modifier.widthIn(max = PAGE_WIDTH).fillMaxWidth()) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                PageTitle(stringResource(Res.string.history), Modifier.weight(1f))
                if (model.history.isNotEmpty()) {
                    TextAction(stringResource(Res.string.clear_history), model::clearHistory)
                }
            }
            val size = model.history.sumOf { it.keptSize }
            val hint = when {
                model.history.isEmpty() -> stringResource(Res.string.history_empty)
                size > 0 -> stringResource(Res.string.history_hint, formatFileSize(size.toInt()))
                else -> null
            }
            if (hint != null) {
                Text(
                    text = hint,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
    items(model.history, key = { it.id }) { HistoryRow(model, it, Modifier.animateItem()) }
}

@Composable
private fun HistoryRow(model: ConverterViewModel, entry: HistoryEntry, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    var menuOpen by remember { mutableStateOf(false) }
    val thumbnail by produceState<ImageBitmap?>(null, entry.folder) { value = model.thumbnail(entry) }
    val isKept = entry.folder != null
    Row(
        modifier = modifier
            .widthIn(max = PAGE_WIDTH)
            .fillMaxWidth()
            .sinks(source, to = 0.98f)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(source, PressIndication, enabled = isKept, role = Role.Button) { model.openEntry(entry) }
            .padding(start = 10.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            contentAlignment = Alignment.Center,
        ) {
            when (val image = thumbnail) {
                null -> Icon(painterResource(Res.drawable.ic_image), null, Modifier.size(30.dp))
                else -> Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.name,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                style = MaterialTheme.typography.titleSmall,
            )
            val details = "${formatTime("dd.MM.yy, HH:mm", entry.savedAt)} · ${formatFileSize(entry.size)}"
            for (line in listOf(details, stringResource(Res.string.from_file, entry.sourceName))) {
                Text(
                    text = line,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Box {
            val label = stringResource(Res.string.more_options, entry.name)
            IconAction(Res.drawable.ic_more, label, onClick = { menuOpen = true })
            Menu(menuOpen, onClose = { menuOpen = false }) {
                @Composable
                fun Item(label: StringResource, action: (HistoryEntry) -> Unit) = MenuItem(
                    text = stringResource(label),
                    onClick = {
                        menuOpen = false
                        action(entry)
                    },
                )
                if (isKept) Item(Res.string.open, model::openEntry)
                if (isKept) Item(Res.string.share, model::shareEntry)
                if (entry.hasOriginal) Item(Res.string.convert_again, model::convertAgain)
                Item(Res.string.delete, model::removeFromHistory)
            }
        }
    }
}
