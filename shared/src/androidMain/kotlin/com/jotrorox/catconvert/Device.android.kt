package com.jotrorox.catconvert

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.jotrorox.catconvert.resources.Res
import com.jotrorox.catconvert.resources.converting
import com.jotrorox.catconvert.shared.R
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString

@Composable
actual fun rememberDevice(): Device {
    val context = LocalContext.current.applicationContext
    return remember(context) { AndroidDevice(context) }
}

@Composable
actual fun ProgressPermission() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    // The conversion goes on either way. Without it, only the notification is missing.
    val launcher = rememberLauncherForActivityResult(RequestPermission()) {}
    LaunchedEffect(Unit) {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        // Android stops asking after the user has said no twice.
        if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
            launcher.launch(permission)
        }
    }
}

internal class AndroidDevice(private val context: Context) : Device {
    override suspend fun encodeVideo(
        path: String,
        info: VideoInfo,
        settings: ConvertSettings,
        output: String,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.Main) { context.writeVideo(path, info, settings, output, onProgress) }

    override suspend fun encodeAnimation(
        path: String,
        info: VideoInfo,
        settings: ConvertSettings,
        onProgress: (Float) -> Unit,
    ): ByteArray = context.writeAnimation(path, info, settings, onProgress)

    override suspend fun saveToLibrary(files: List<OutputFile>): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && attempt { context.saveToGallery(files) } != null

    override suspend fun startWork(): Work {
        val title = getString(Res.string.converting)
        return withContext(Dispatchers.Main) { ConversionService.begin(context, title) }
    }
}

/**
 * Android may stop an app, or pause it with the screen off, once the user has left it. This keeps it running, and shows
 * a notification with the progress meanwhile. It does no work of its own. Everything here runs on the main thread.
 */
class ConversionService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastStartId = 0

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        running = this
        // Android stops the app if this doesn't happen, even when there is nothing left to do.
        try {
            // Not with ServiceCompat, which drops the type for media.
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM ->
                    startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                else -> startForeground(NOTIFICATION, notification())
            }
        } catch (e: IllegalStateException) {
            Log.w("CatConvert", "Can't keep running in the background", e)
            // The user has already left, or it ran for six hours today. The conversion goes on while Android lets it.
            stop()
            return START_NOT_STICKY
        }
        if (works.isEmpty()) {
            stop()
        } else if (wakeLock == null) {
            wakeLock = getSystemService<PowerManager>()
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "catconvert:convert")
                ?.apply { acquire(LONGEST) }
        }
        return START_NOT_STICKY
    }

    /** Android would stop the whole app if this went on. */
    override fun onTimeout(startId: Int, fgsType: Int) = stop()

    private fun stop() {
        if (running === this) running = null
        // Not if it was started again in the meantime, which onStartCommand has to answer first.
        stopSelf(lastStartId)
    }

    override fun onDestroy() {
        if (running === this) running = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun notification(): Notification {
        val manager = getSystemService<NotificationManager>()
        manager?.createNotificationChannel(NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_LOW))
        val open = packageManager.getLaunchIntentForPackage(packageName)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            // Android waits ten seconds otherwise, but the user may leave right away.
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) })
            .build()
    }

    private class ConversionWork : Work {
        override fun report(progress: Float) {
            percent = (progress * 100).roundToInt()
            val now = SystemClock.elapsedRealtime()
            // Android leaves out some of them when there are too many.
            if (now - lastUpdate < 500) return
            lastUpdate = now
            running?.run { getSystemService<NotificationManager>()?.notify(NOTIFICATION, notification()) }
        }

        override fun end() {
            works -= this
            if (works.isEmpty()) running?.stop()
        }
    }

    companion object {
        private const val CHANNEL = "conversion"
        private const val NOTIFICATION = 1

        /** Android allows six hours a day. */
        private const val LONGEST = 6 * 60 * 60 * 1000L

        /** Several can overlap: an old conversion may still be saved when a new one starts. */
        private val works = mutableSetOf<Work>()

        /** Null until Android has started it. */
        private var running: ConversionService? = null
        private var title = ""
        private var percent = 0
        private var lastUpdate = 0L

        internal fun begin(context: Context, title: String): Work {
            this.title = title
            percent = 0
            val work = ConversionWork()
            works += work
            if (running == null) {
                try {
                    ContextCompat.startForegroundService(context, Intent(context, ConversionService::class.java))
                } catch (e: IllegalStateException) {
                    Log.w("CatConvert", "Can't keep running in the background", e)
                    // Not allowed right now, for example because the user has already left the app.
                }
            }
            return work
        }
    }
}
