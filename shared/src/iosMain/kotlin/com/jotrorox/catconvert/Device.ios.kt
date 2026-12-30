package com.jotrorox.catconvert

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.jotrorox.catconvert.resources.Res
import com.jotrorox.catconvert.resources.app_name
import com.jotrorox.catconvert.resources.converting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIBackgroundTaskInvalid

/**
 * Asks iOS 26 and newer for more than the half a minute an app usually gets after the user leaves it. Written in
 * Swift (iosApp/iosApp/LongWork.swift), as older versions don't have the classes for it.
 */
interface LongWork {
    fun start(title: String, subtitle: String)

    /** From 0 to 1. */
    fun report(progress: Double)

    fun end()
}

internal var longWork: LongWork? = null

@Composable
actual fun rememberDevice(): Device = remember { AppleDevice() }

@Composable
actual fun ProgressPermission() = Unit

internal class AppleDevice : Device {
    private val isInForeground = MutableStateFlow(true)

    /** How often the user has left the app. */
    private var leaves = 0

    init {
        // This lives as long as the app, so nothing has to remove the observers.
        val center = NSNotificationCenter.defaultCenter
        val queue = NSOperationQueue.mainQueue
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, queue) {
            leaves++
            isInForeground.value = false
        }
        center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, queue) { isInForeground.value = true }
    }

    override suspend fun encodeVideo(
        path: String,
        info: VideoInfo,
        settings: ConvertSettings,
        output: String,
        onProgress: (Float) -> Unit,
    ) = repeatWhenInterrupted {
        withContext(Dispatchers.Default) { writeVideo(path, info, settings, output, onProgress) { ensureActive() } }
    }

    override suspend fun encodeAnimation(
        path: String,
        info: VideoInfo,
        settings: ConvertSettings,
        onProgress: (Float) -> Unit,
    ): ByteArray = repeatWhenInterrupted {
        withContext(Dispatchers.Default) { writeAnimation(path, settings, onProgress) { ensureActive() } }
    }

    /** iOS can take the video hardware away from an app in the background. Then only starting again helps. */
    private suspend fun <T> repeatWhenInterrupted(work: suspend () -> T): T {
        while (true) {
            val leavesBefore = leaves
            try {
                return work()
            } catch (e: VideoException) {
                if (isInForeground.value && leaves == leavesBefore) throw e
                isInForeground.first { it }
            }
        }
    }

    override suspend fun saveToLibrary(files: List<OutputFile>): Boolean = saveToPhotos(files)

    override suspend fun startWork(): Work {
        val title = getString(Res.string.converting)
        val subtitle = getString(Res.string.app_name)
        return withContext(Dispatchers.Main) { AppleWork(title, subtitle) }
    }
}

private class AppleWork(title: String, subtitle: String) : Work {
    private val application = UIApplication.sharedApplication
    private var task = UIBackgroundTaskInvalid

    init {
        // Without an end, iOS would stop the app instead of only pausing it.
        task = application.beginBackgroundTaskWithName("convert") { endTask() }
        longWork?.start(title, subtitle)
    }

    override fun report(progress: Float) {
        longWork?.report(progress.toDouble())
    }

    override fun end() {
        longWork?.end()
        endTask()
    }

    private fun endTask() {
        if (task == UIBackgroundTaskInvalid) return
        application.endBackgroundTask(task)
        task = UIBackgroundTaskInvalid
    }
}
