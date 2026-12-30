package dev.jotrorox.catconvert

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.error_convert
import dev.jotrorox.catconvert.resources.error_convert_some
import dev.jotrorox.catconvert.resources.error_fit
import dev.jotrorox.catconvert.resources.error_open
import dev.jotrorox.catconvert.resources.error_open_some
import dev.jotrorox.catconvert.resources.error_save
import dev.jotrorox.catconvert.resources.videos_left_out
import org.jetbrains.compose.resources.getString

@Composable
@Preview
fun App(inbox: Inbox = remember { Inbox() }) {
    val storage = rememberStorage()
    val device = rememberDevice()
    val model = viewModel { ConverterViewModel(storage, device) }

    val dark = model.darkMode ?: isSystemInDarkTheme()
    SystemTheme(model.darkMode)
    CatConvertTheme(dark) {
        // Leave shares in the inbox until the user has chosen how to open them.
        if (model.level == null) {
            LevelScreen(dark, model::chooseLevel)
            return@CatConvertTheme
        }
        LaunchedEffect(inbox) { for (images in inbox.images) model.open(images) }
        SendExports(model)
        val snackbars = remember { SnackbarHostState() }
        LaunchedEffect(model.message) {
            val text = when (model.message ?: return@LaunchedEffect) {
                Message.FIT_FAILED -> Res.string.error_fit
                Message.OPEN_FAILED -> Res.string.error_open
                Message.SOME_OPEN_FAILED -> Res.string.error_open_some
                Message.VIDEOS_LEFT_OUT -> Res.string.videos_left_out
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
            bottomBar = {
                TabBar(model.tab) { tab ->
                    // A second tap leaves the open image.
                    when {
                        tab != model.tab -> model.tab = tab
                        tab == Tab.HOME -> model.goBack()
                        tab == Tab.HISTORY -> model.closeEntry()
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbars) { Toast(it.visuals.message) } },
        ) { padding ->
            val direction = LocalLayoutDirection.current
            val besideTabBar = PaddingValues(
                start = padding.calculateStartPadding(direction),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(direction),
            )
            val tabBar = WindowInsets(bottom = padding.calculateBottomPadding())
            CompositionLocalProvider(LocalTabBarInsets provides tabBar) {
                Box(Modifier.fillMaxSize().padding(besideTabBar).consumeWindowInsets(besideTabBar).imePadding()) {
                    Screens(model, dark)
                }
            }
        }
    }
}

private enum class Screen { SETTINGS, HOME, CROP, COMPARE, CONVERTER, HISTORY, ENTRY }

/** The [opened] entry stays here while its screen fades out. */
private data class Shown(val screen: Screen, val opened: OpenedEntry? = null)

/** What is on screen. The next one fades in and comes a little closer. */
@Composable
private fun Screens(model: ConverterViewModel, dark: Boolean) {
    val opened = model.openedEntry
    val shown = when (model.tab) {
        Tab.SETTINGS -> Shown(Screen.SETTINGS)
        Tab.HOME -> when {
            model.photos.isEmpty() -> Shown(Screen.HOME)
            model.isCropping -> Shown(Screen.CROP)
            model.isComparing -> Shown(Screen.COMPARE)
            else -> Shown(Screen.CONVERTER)
        }
        Tab.HISTORY -> if (opened == null) Shown(Screen.HISTORY) else Shown(Screen.ENTRY, opened)
    }
    AnimatedContent(
        targetState = shown,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            val enter = fadeIn(tween(200, delayMillis = 50)) + scaleIn(tween(250), initialScale = 0.98f)
            ContentTransform(enter, fadeOut(tween(90)), sizeTransform = null)
        },
        contentKey = { it.screen },
    ) { (screen, entry) ->
        when (screen) {
            Screen.SETTINGS -> SettingsScreen(model)
            Screen.HOME -> HomeScreen(model, dark)
            Screen.CROP -> CropScreen(model)
            Screen.COMPARE -> CompareScreen(model)
            Screen.CONVERTER -> ConverterScreen(model)
            Screen.HISTORY -> HistoryScreen(model)
            Screen.ENTRY -> if (entry != null) EntryScreen(model, entry)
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
        when (export.target) {
            null -> {
                share(export.files)
                model.onShared()
            }
            SaveTarget.CUSTOM -> save()
            SaveTarget.LIBRARY -> Unit // The model does it, as the user may have left the app.
        }
    }
}
