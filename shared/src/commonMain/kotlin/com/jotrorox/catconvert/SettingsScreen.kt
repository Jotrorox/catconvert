package com.jotrorox.catconvert

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.jotrorox.catconvert.resources.Res
import com.jotrorox.catconvert.resources.appearance
import com.jotrorox.catconvert.resources.appearance_dark
import com.jotrorox.catconvert.resources.appearance_light
import com.jotrorox.catconvert.resources.appearance_system
import com.jotrorox.catconvert.resources.level
import com.jotrorox.catconvert.resources.level_busy
import com.jotrorox.catconvert.resources.nav_settings
import com.jotrorox.catconvert.resources.settings_global
import com.jotrorox.catconvert.resources.version
import org.jetbrains.compose.resources.stringResource

/** Keep in sync with androidApp/build.gradle.kts and the Xcode project. */
private const val VERSION = "0.1.0"

@Composable
fun SettingsScreen(model: ConverterViewModel) = Page {
    var appearanceOpen by rememberSaveable { mutableStateOf(false) }
    PageTitle(stringResource(Res.string.nav_settings))
    val level = model.level ?: return@Page
    Panel(stringResource(Res.string.level)) {
        val busy = model.exporting != null || model.export != null
        if (!busy) SegmentedChoice(Level.entries, level, { it.label() }, model::chooseLevel)
        Text(
            text = if (busy) stringResource(Res.string.level_busy) else level.hint(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Panel(stringResource(Res.string.settings_global)) {
        SelectField(
            label = stringResource(Res.string.appearance),
            value = appearanceName(model.darkMode),
            options = listOf(null, false, true).map { dark -> Option(appearanceName(dark)) { model.setDarkMode(dark) } },
            expanded = appearanceOpen,
            onExpandedChange = { appearanceOpen = it },
            modifier = Modifier.fillMaxWidth(),
        )
        InfoRow(stringResource(Res.string.version), VERSION)
    }
    LicensesPanel()
}

@Composable
private fun appearanceName(darkMode: Boolean?): String = stringResource(
    when (darkMode) {
        null -> Res.string.appearance_system
        false -> Res.string.appearance_light
        true -> Res.string.appearance_dark
    },
)
