package dev.jotrorox.catconvert

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.close
import dev.jotrorox.catconvert.resources.licenses
import dev.jotrorox.catconvert.resources.licenses_hint
import org.jetbrains.compose.resources.stringResource

/** The libraries in codecs/CMakeLists.txt, and the fonts and icons in composeResources, whose licenses have to come with the app, in files/licenses. */
private val libraries = mapOf(
    "Brotli" to "MIT",
    "Grandstander" to "OFL 1.1",
    "Highway" to "Apache 2.0",
    "libaom" to "BSD",
    "libheif" to "LGPL 3",
    "libjxl" to "BSD",
    "libwebp" to "BSD",
    "Mali" to "OFL 1.1",
    "Phosphor" to "MIT",
    "skcms" to "BSD",
)

@Composable
fun LicensesPanel() {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    Panel(stringResource(Res.string.licenses)) {
        Text(
            text = stringResource(Res.string.licenses_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Column {
            for ((name, license) in libraries) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { opened = name }
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InfoRow(name, license)
                }
            }
        }
    }
    opened?.let { LicenseDialog(it) { opened = null } }
}

@Composable
private fun LicenseDialog(name: String, onClose: () -> Unit) = Dialog(onClose) {
    // Whole paragraphs at once are drawn faster than one long text.
    val paragraphs by produceState(emptyList<String>(), name) {
        value = Res.readBytes("files/licenses/${name.lowercase()}.txt").decodeToString().split("\n\n")
    }
    Column(
        Modifier
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Text(
            text = name,
            modifier = Modifier.padding(start = 20.dp, top = 20.dp, end = 20.dp).semantics { heading() },
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium,
        )
        LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(20.dp)) {
            items(paragraphs) {
                Text(
                    text = it,
                    modifier = Modifier.padding(bottom = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        TextAction(stringResource(Res.string.close), onClose, Modifier.align(Alignment.End).padding(8.dp))
    }
}
