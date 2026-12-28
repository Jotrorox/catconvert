package dev.jotrorox.catconvert

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.clear_history
import dev.jotrorox.catconvert.resources.delete
import dev.jotrorox.catconvert.resources.from_file
import dev.jotrorox.catconvert.resources.history
import dev.jotrorox.catconvert.resources.history_empty
import dev.jotrorox.catconvert.resources.ic_image
import dev.jotrorox.catconvert.resources.ic_more
import dev.jotrorox.catconvert.resources.more_options
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun HistoryScreen(model: ConverterViewModel) = Page {
    Panel(
        title = stringResource(Res.string.history),
        action = {
            if (model.history.isNotEmpty()) {
                TextButton(onClick = model::clearHistory) { Text(stringResource(Res.string.clear_history)) }
            }
        },
    ) {
        if (model.history.isEmpty()) {
            Text(
                text = stringResource(Res.string.history_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        for (entry in model.history) {
            key(entry.id) { HistoryRow(entry, onDelete = { model.removeFromHistory(entry) }) }
        }
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry, onDelete: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(Res.drawable.ic_image), null, Modifier.size(30.dp))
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
            IconButton(onClick = { menuOpen = true }) {
                val label = stringResource(Res.string.more_options, entry.name)
                Icon(painterResource(Res.drawable.ic_more), label, Modifier.size(20.dp))
            }
            DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text(stringResource(Res.string.delete)) }, onClick = onDelete)
            }
        }
    }
}
