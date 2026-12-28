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
import dev.jotrorox.catconvert.resources.error_convert
import dev.jotrorox.catconvert.resources.error_convert_some
import dev.jotrorox.catconvert.resources.error_open
import dev.jotrorox.catconvert.resources.error_open_some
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
fun App(inbox: Inbox = remember { Inbox() }) {
    val storage = rememberStorage()
    val model = viewModel { ConverterViewModel(storage) }
    LaunchedEffect(inbox) { for (images in inbox.images) model.open(images) }
    SendExports(model)

    val dark = model.darkMode ?: isSystemInDarkTheme()
    SystemTheme(model.darkMode)
    CatConvertTheme(dark) {
        val snackbars = remember { SnackbarHostState() }
        LaunchedEffect(model.message) {
            val text = when (model.message ?: return@LaunchedEffect) {
                Message.OPEN_FAILED -> Res.string.error_open
                Message.SOME_OPEN_FAILED -> Res.string.error_open_some
                Message.CONVERT_FAILED -> Res.string.error_convert
                Message.SOME_CONVERT_FAILED -> Res.string.error_convert_some
                Message.SAVE_FAILED -> Res.string.error_save
            }
            snackbars.showSnackbar(getString(text))
            model.message = null
        }

        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            isBackEnabled = model.canGoBack,
            onBackCompleted = model::goBack,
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
                    Tab.SETTINGS -> SettingsScreen(model)
                    Tab.HOME -> when {
                        model.photos.isEmpty() -> HomeScreen(model, dark)
                        model.isCropping -> CropScreen(model)
                        model.isComparing -> CompareScreen(model)
                        else -> ConverterScreen(model)
                    }
                    Tab.HISTORY -> when (val opened = model.openedEntry) {
                        null -> HistoryScreen(model)
                        else -> EntryScreen(model, opened)
                    }
                }
            }
        }
    }
}

/** Hands converted files to the system. It outlives the converter screen, which may close before they are saved. */
@Composable
private fun SendExports(model: ConverterViewModel) {
    val export = model.export
    val save = rememberImageSaver(export?.files.orEmpty(), model::onSaved)
    val share = rememberImageSharer()
    LaunchedEffect(export) {
        if (export == null || !model.claim(export)) return@LaunchedEffect
        if (export.target == null) {
            share(export.files)
            model.onShared()
        } else {
            save(export.target)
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
                    // A second tap leaves the open image.
                    when {
                        tab != model.tab -> model.tab = tab
                        tab == Tab.HOME -> model.goBack()
                        tab == Tab.HISTORY -> model.closeEntry()
                    }
                },
                icon = { Icon(painterResource(icon), stringResource(label), Modifier.size(28.dp)) },
            )
        }
    }
}
