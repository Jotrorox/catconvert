package dev.jotrorox.catconvert

import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.dark_mode
import dev.jotrorox.catconvert.resources.settings_global
import dev.jotrorox.catconvert.resources.version
import org.jetbrains.compose.resources.stringResource

/** Keep in sync with androidApp/build.gradle.kts and the Xcode project. */
private const val VERSION = "0.1.0"

@Composable
fun SettingsScreen(model: ConverterViewModel, dark: Boolean) = Page {
    Panel(stringResource(Res.string.settings_global)) {
        ControlRow(
            label = stringResource(Res.string.dark_mode),
            modifier = Modifier.toggleable(dark, role = Role.Switch) { model.darkMode = it },
        ) { Switch(dark, onCheckedChange = null) }
        InfoRow(stringResource(Res.string.version), VERSION)
    }
}
