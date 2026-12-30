package com.jotrorox.catconvert

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.AtomicFile
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ShareCompat
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Before Android 10, saving to the shared pictures folder needs a storage permission.
actual val saveTargets: List<SaveTarget> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) SaveTarget.entries else listOf(SaveTarget.CUSTOM)

actual fun formatTime(pattern: String, epochMillis: Long): String =
    SimpleDateFormat(pattern, Locale.getDefault()).format(Date(epochMillis))

actual fun formatFileSize(bytes: Long): String = when {
    bytes < 1_000 -> "$bytes B"
    bytes < 1_000_000 -> "${bytes / 1_000} kB"
    else -> String.format(Locale.getDefault(), "%.1f MB", bytes / 1_000_000.0)
}

private var hasEmptiedTemporaryFiles = false

private class AndroidStorage(context: Context) : Storage {
    private val stateFile = AtomicFile(File(context.filesDir, "state.json"))
    private val temporaryFiles = File(context.cacheDir, TEMPORARY_FOLDER)
    override val historyFolder: String = File(context.filesDir, HISTORY_FOLDER).path

    init {
        if (!hasEmptiedTemporaryFiles) temporaryFiles.deleteRecursively()
        hasEmptiedTemporaryFiles = true
    }

    override fun readState(): String? = try {
        stateFile.readFully().decodeToString()
    } catch (_: FileNotFoundException) {
        null
    }

    override fun writeState(text: String) {
        val stream = stateFile.startWrite()
        try {
            stream.write(text.encodeToByteArray())
            stateFile.finishWrite(stream)
        } catch (e: IOException) {
            stateFile.failWrite(stream)
            throw e
        }
    }

    override fun newFolder(): String {
        val folder = File(temporaryFiles, UUID.randomUUID().toString())
        if (!folder.mkdirs()) throw IOException("Can't create $folder")
        return folder.path
    }
}

// Keep these in sync with androidApp/src/main/res/xml/shared_files.xml.
private const val TEMPORARY_FOLDER = "photos"
private const val HISTORY_FOLDER = "history"

@Composable
actual fun rememberStorage(): Storage {
    val context = LocalContext.current.applicationContext
    return remember(context) { AndroidStorage(context) }
}

actual fun readFile(path: String): ByteArray = File(path).readBytes()

actual fun writeFile(path: String, bytes: ByteArray) = File(path).writeBytes(bytes)

actual fun fileSize(path: String): Long =
    File(path).length().also { if (it == 0L) throw IOException("Can't read $path") }

actual fun copyFile(from: String, to: String) {
    File(from).copyTo(File(to))
}

actual fun moveFile(from: String, to: String) {
    val target = File(to)
    target.parentFile?.mkdirs()
    if (!File(from).renameTo(target)) throw IOException("Can't move $from to $to")
}

actual fun deleteFolder(path: String) {
    File(path).deleteRecursively()
}

actual fun listFolder(path: String): List<String> = File(path).list().orEmpty().toList()

private class UriImage(private val context: Context, private val uri: Uri) : IncomingImage {
    override val isVideo: Boolean = context.contentResolver.getType(uri).orEmpty().startsWith("video/")

    override suspend fun copyTo(path: String): String = withContext(Dispatchers.IO) {
        // Another app could otherwise make this one open its own private files.
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw IOException("Not a shared file: $uri")
        val resolver = context.contentResolver
        val input = resolver.openInputStream(uri) ?: throw IOException("No data in $uri")
        input.use { from -> File(path).outputStream().use { from.copyTo(it) } }
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "image"
    }
}

/** Opens the photos and videos of a share from another app. Other intents are ignored. */
fun Inbox.receive(context: Context, intent: Intent) {
    val uris = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java),
        )
        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> return
    }
    images.trySend(uris.map { UriImage(context.applicationContext, it) })
}

@Composable
actual fun rememberImagePicker(onPicked: (List<IncomingImage>) -> Unit): () -> Unit {
    val context = LocalContext.current.applicationContext
    val currentOnPicked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(PickMultipleVisualMedia()) { uris ->
        currentOnPicked(uris.map { UriImage(context, it) })
    }
    return { launcher.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) }
}

@Composable
actual fun rememberImageSaver(
    files: List<OutputFile>,
    onResult: (SaveResult) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentFiles by rememberUpdatedState(files)
    val currentOnResult by rememberUpdatedState(onResult)

    fun save(write: (List<OutputFile>) -> Unit) {
        val currentFiles = currentFiles
        // Empty when Android closed the app while its file dialog was open.
        if (currentFiles.isEmpty()) return currentOnResult(SaveResult.FAILED)
        scope.launch {
            val saved = attempt { write(currentFiles) } != null
            currentOnResult(if (saved) SaveResult.SAVED else SaveResult.FAILED)
        }
    }

    // The file name already has its extension, so any image type will do here.
    val type = if (files.singleOrNull()?.settings?.writesVideo == true) "video/mp4" else "image/*"
    val fileLauncher = rememberLauncherForActivityResult(CreateDocument(type)) { uri ->
        if (uri == null) currentOnResult(SaveResult.CANCELLED) else save { context.write(uri, it.single()) }
    }
    val folderLauncher = rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
        if (uri == null) currentOnResult(SaveResult.CANCELLED) else save { context.saveToFolder(uri, it) }
    }
    return {
        val name = currentFiles.singleOrNull()?.name
        if (name != null) fileLauncher.launch(name) else folderLauncher.launch(null)
    }
}

@Composable
actual fun rememberImageSharer(): (List<OutputFile>) -> Unit {
    val context = LocalContext.current
    return { files ->
        val uris = files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", File(it.path)) }
        val type = files.map { it.settings.mimeType }.distinct().singleOrNull() ?: "image/*"
        val intent = ShareCompat.IntentBuilder(context).setType(type)
        for (uri in uris) intent.addStream(uri)
        intent.startChooser()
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
internal suspend fun <T : Any> attempt(block: () -> T): T? = withContext(Dispatchers.IO) {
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

private fun Context.write(uri: Uri, file: OutputFile) {
    val stream = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Can't write to $uri")
    stream.use { to -> File(file.path).inputStream().use { it.copyTo(to) } }
}

/** Runs [save] for all files. If one fails, removes the ones it already added to [created]. */
private fun saveAll(
    files: List<OutputFile>,
    remove: (Uri) -> Unit,
    save: (file: OutputFile, created: MutableList<Uri>) -> Unit,
) {
    val created = mutableListOf<Uri>()
    try {
        for (file in files) save(file, created)
    } catch (e: Exception) {
        for (uri in created) runCatching { remove(uri) }
        throw e
    }
}

private fun Context.saveToFolder(tree: Uri, files: List<OutputFile>) {
    val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    saveAll(files, remove = { DocumentsContract.deleteDocument(contentResolver, it) }) { file, created ->
        val uri = DocumentsContract.createDocument(contentResolver, folder, file.settings.mimeType, file.name)
            ?: throw IOException("Can't create ${file.name}")
        created += uri
        write(uri, file)
    }
}

@RequiresApi(Build.VERSION_CODES.Q)
internal fun Context.saveToGallery(files: List<OutputFile>) {
    saveAll(files, remove = { contentResolver.delete(it, null, null) }) { file, created ->
        val isVideo = file.settings.writesVideo
        val collection = when {
            isVideo -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val folder = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, file.settings.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/CatConvert")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(collection, values) ?: throw IOException("Can't create ${file.name}")
        created += uri
        write(uri, file)
        contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }
}
