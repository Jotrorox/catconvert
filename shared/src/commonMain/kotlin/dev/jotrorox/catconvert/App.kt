package dev.jotrorox.catconvert

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.error_open
import dev.jotrorox.catconvert.resources.error_save
import dev.jotrorox.catconvert.resources.ic_history
import dev.jotrorox.catconvert.resources.ic_home
import dev.jotrorox.catconvert.resources.ic_settings
import dev.jotrorox.catconvert.resources.nav_history
import dev.jotrorox.catconvert.resources.nav_home
import dev.jotrorox.catconvert.resources.nav_settings
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
@Preview
fun App(model: ConverterViewModel = viewModel { ConverterViewModel() }) {
    val dark = model.darkMode ?: isSystemInDarkTheme()
    SystemTheme(model.darkMode)
    CatConvertTheme(dark) {
        val snackbars = remember { SnackbarHostState() }
        LaunchedEffect(model.message) {
            val text = when (model.message ?: return@LaunchedEffect) {
                Message.OPEN_FAILED -> Res.string.error_open
                Message.SAVE_FAILED -> Res.string.error_save
            }
            snackbars.showSnackbar(getString(text))
            model.message = null
        }

        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            isBackEnabled = model.tab != Tab.HOME || model.source != null,
            onBackCompleted = { if (model.tab != Tab.HOME) model.tab = Tab.HOME else model.close() },
        )

        Scaffold(
            bottomBar = { BottomBar(model) },
            snackbarHost = { SnackbarHost(snackbars) },
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding(),
            ) {
                when (model.tab) {
                    Tab.SETTINGS -> SettingsScreen(model, dark)
                    Tab.HOME -> if (model.source == null) HomeScreen(model, dark) else ConverterScreen(model)
                    Tab.HISTORY -> HistoryScreen(model)
                }
            }
        }
    }
}

@Composable
private fun BottomBar(model: ConverterViewModel) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        for (tab in Tab.entries) {
            val (icon, label) = when (tab) {
                Tab.SETTINGS -> Res.drawable.ic_settings to Res.string.nav_settings
                Tab.HOME -> Res.drawable.ic_home to Res.string.nav_home
                Tab.HISTORY -> Res.drawable.ic_history to Res.string.nav_history
            }
            NavigationBarItem(
                selected = model.tab == tab,
                onClick = {
                    // A second tap on Home leaves the open image.
                    if (tab == Tab.HOME && model.tab == Tab.HOME) model.close()
                    model.tab = tab
                },
                icon = { Icon(painterResource(icon), stringResource(label), Modifier.size(28.dp)) },
            )
        }
    }
}
