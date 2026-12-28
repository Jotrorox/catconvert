package dev.jotrorox.catconvert

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Before Android 10, saving to the shared pictures folder needs a storage permission.
actual val saveTargets: List<SaveTarget> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) SaveTarget.entries else listOf(SaveTarget.CUSTOM)

actual fun formatNow(pattern: String): String = SimpleDateFormat(pattern, Locale.getDefault()).format(Date())

actual fun formatFileSize(bytes: Int): String = when {
    bytes < 1_000 -> "$bytes B"
    bytes < 1_000_000 -> "${bytes / 1_000} kB"
    else -> String.format(Locale.getDefault(), "%.1f MB", bytes / 1_000_000.0)
}

@Composable
actual fun rememberImagePicker(onPicked: (PickedFile?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnPicked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            currentOnPicked(attempt { context.readImage(uri) })
        }
    }
    return { launcher.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
}

@Composable
actual fun rememberImageSaver(
    image: ConvertedImage?,
    onResult: (SaveResult) -> Unit,
): (SaveTarget, String) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentImage by rememberUpdatedState(image)
    val currentOnResult by rememberUpdatedState(onResult)

    fun save(write: (ByteArray) -> Unit) {
        val bytes = currentImage?.bytes ?: return currentOnResult(SaveResult.FAILED)
        scope.launch {
            val saved = attempt { write(bytes) } != null
            currentOnResult(if (saved) SaveResult.SAVED else SaveResult.FAILED)
        }
    }

    // The file name already has its extension, so any image type will do here.
    val launcher = rememberLauncherForActivityResult(CreateDocument("image/*")) { uri ->
        if (uri == null) currentOnResult(SaveResult.CANCELLED) else save { context.write(uri, it) }
    }
    return { target, name ->
        if (target == SaveTarget.LIBRARY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val mimeType = currentImage?.format?.mimeType
            save { context.saveToPictures(name, mimeType, it) }
        } else {
            launcher.launch(name)
        }
    }
}

@Composable
actual fun SystemTheme(darkMode: Boolean?) {
    val dark = darkMode ?: isSystemInDarkTheme()
    val window = LocalActivity.current?.window ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

/** Runs [block] in the background and returns null when it fails. */
private suspend fun <T : Any> attempt(block: () -> T): T? = withContext(Dispatchers.IO) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}

private fun Context.readImage(uri: Uri): PickedFile {
    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("No data in $uri")
    val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }
    return PickedFile(name ?: "image", bytes)
}

private fun Context.write(uri: Uri, bytes: ByteArray) {
    val stream = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Can't write to $uri")
    stream.use { it.write(bytes) }
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun Context.saveToPictures(name: String, mimeType: String?, bytes: ByteArray) {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CatConvert")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val uri = contentResolver.insert(collection, values) ?: throw IOException("Can't create $name")
    try {
        write(uri, bytes)
        contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) {
        contentResolver.delete(uri, null, null)
        throw e
    }
}
