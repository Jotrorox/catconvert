package com.jotrorox.catconvert

import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

@Suppress("FunctionName", "unused") // Called from iosApp/iosApp/ContentView.swift
fun MainViewController(inbox: Inbox, longWork: LongWork): UIViewController {
    com.jotrorox.catconvert.longWork = longWork
    return ComposeUIViewController(
        // The screens make room for the keyboard themselves.
        configure = { onFocusBehavior = OnFocusBehavior.DoNothing },
    ) { App(inbox) }
}
