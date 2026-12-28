package dev.jotrorox.catconvert

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

@Suppress("FunctionName", "unused") // Called from iosApp/iosApp/ContentView.swift
fun MainViewController(): UIViewController = ComposeUIViewController { App() }
