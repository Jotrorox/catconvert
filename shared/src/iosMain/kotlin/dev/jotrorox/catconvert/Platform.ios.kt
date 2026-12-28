@file:OptIn(ExperimentalForeignApi::class)

package dev.jotrorox.catconvert

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSByteCountFormatter
import platform.Foundation.NSByteCountFormatterCountStyleFile
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSFileManager
import platform.Foundation.NSItemProvider
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.writeToFile
import platform.Photos.PHAccessLevelAddOnly
import platform.Photos.PHAssetCreationRequest
import platform.Photos.PHAssetResourceCreationOptions
import platform.Photos.PHAssetResourceTypePhoto
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHPhotoLibrary
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCurrent
import platform.PhotosUI.PHPickerConfigurationSelectionOrdered
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.popoverPresentationController
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

actual val saveTargets: List<SaveTarget> = SaveTarget.entries

actual fun formatTime(pattern: String, epochMillis: Long): String =
    NSDateFormatter().apply { dateFormat = pattern }
        .stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMillis / 1000.0))

actual fun formatFileSize(bytes: Int): String =
    NSByteCountFormatter.stringFromByteCount(bytes.toLong(), NSByteCountFormatterCountStyleFile)

private val files get() = NSFileManager.defaultManager

/** Emptied when it is first used after the app starts. */
private val temporaryFolder: String by lazy {
    (NSTemporaryDirectory() + "photos").also { files.removeItemAtPath(it, error = null) }
}

private fun createFolder(path: String) {
    if (!files.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)) {
        throw FileException("Can't create $path")
    }
}

internal class AppleStorage(
    private val stateFolder: String =
        NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String +
            "/CatConvert",
) : Storage {
    private val stateFile get() = "$stateFolder/state.json"
    override val historyFolder: String get() = "$stateFolder/history"

    override fun readState(): String? =
        if (files.fileExistsAtPath(stateFile)) readFile(stateFile).decodeToString() else null

    override fun writeState(text: String) {
        createFolder(stateFolder)
        // Nothing leaves the device, so neither does the history in an iCloud backup.
        NSURL.fileURLWithPath(stateFolder).setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
        writeFile(stateFile, text.encodeToByteArray())
    }

    override fun newFolder(): String = "$temporaryFolder/${NSUUID().UUIDString}".also(::createFolder)
}

@Composable
actual fun rememberStorage(): Storage = remember { AppleStorage() }

class FileException(message: String) : Exception(message)

actual fun readFile(path: String): ByteArray =
    NSData.dataWithContentsOfFile(path)?.toByteArray() ?: throw FileException("Can't read $path")

actual fun writeFile(path: String, bytes: ByteArray) {
    if (!bytes.toNSData().writeToFile(path, atomically = true)) throw FileException("Can't write $path")
}

actual fun moveFile(from: String, to: String) {
    createFolder(to.substringBeforeLast('/'))
    if (!files.moveItemAtPath(from, toPath = to, error = null)) throw FileException("Can't move $from to $to")
}

actual fun deleteFolder(path: String) {
    files.removeItemAtPath(path, error = null)
}

actual fun listFolder(path: String): List<String> =
    files.contentsOfDirectoryAtPath(path, error = null).orEmpty().map { it as String }

/**
 * Takes over the photos the share extension (iosApp/ShareExtension) left in the App Group. Each share is
 * a folder with one numbered folder per photo, which stays empty when the photo could not be read.
 */
@Suppress("unused") // Called from iosApp/iosApp/ContentView.swift
fun Inbox.receiveShared() {
    val group = NSBundle.mainBundle.objectForInfoDictionaryKey("AppGroup") as? String ?: return
    val shares = files.containerURLForSecurityApplicationGroupIdentifier(group)?.path?.plus("/Shared") ?: return
    val photos = files.contentsOfDirectoryAtPath(shares, error = null).orEmpty().flatMap { share ->
        // Moving the folder first makes sure that only one window of the app opens it.
        val folder = "$temporaryFolder/${NSUUID().UUIDString}"
        files.createDirectoryAtPath(temporaryFolder, withIntermediateDirectories = true, attributes = null, error = null)
        if (!files.moveItemAtPath("$shares/$share", toPath = folder, error = null)) return@flatMap emptyList()
        files.contentsOfDirectoryAtPath(folder, error = null).orEmpty()
            .sortedBy { (it as String).toIntOrNull() }
            .map { "$folder/$it" }
    }
    if (photos.isNotEmpty()) images.trySend(photos.map(::SharedImage))
}

private class SharedImage(private val folder: String) : IncomingImage {
    override suspend fun copyTo(path: String): String = withContext(Dispatchers.Default) {
        val name = files.contentsOfDirectoryAtPath(folder, error = null)?.firstOrNull() as? String
            ?: throw FileException("The photo could not be shared")
        if (!files.moveItemAtPath("$folder/$name", toPath = path, error = null)) throw FileException("Can't move $name")
        name
    }
}

private class ProvidedImage(private val provider: NSItemProvider) : IncomingImage {
    override suspend fun copyTo(path: String): String = suspendCancellableCoroutine { continuation ->
        val progress = provider.loadFileRepresentationForTypeIdentifier("public.image") { url, _ ->
            // The file is gone when this block returns.
            val copied = url?.path?.let { files.copyItemAtPath(it, toPath = path, error = null) } ?: false
            if (copied) {
                val name = provider.suggestedName
                val extension = url.pathExtension.orEmpty()
                continuation.resume(if (name == null) url.lastPathComponent ?: "image" else "$name.$extension")
            } else {
                continuation.resumeWithException(FileException("Can't read the photo"))
            }
        }
        continuation.invokeOnCancellation { progress.cancel() }
    }
}

@Composable
actual fun rememberImagePicker(onPicked: (List<IncomingImage>) -> Unit): () -> Unit {
    val controller = LocalUIViewController.current
    val currentOnPicked = rememberUpdatedState(onPicked)
    // UIKit only keeps a weak reference to delegates, so the composition holds this one.
    val delegate = remember { PickerDelegate { currentOnPicked.value(it) } }
    return {
        val configuration = PHPickerConfiguration().apply {
            filter = PHPickerFilter.imagesFilter
            selectionLimit = MAX_PICKED
            selection = PHPickerConfigurationSelectionOrdered
            // Hand over the original file instead of a JPG copy.
            preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCurrent
        }
        val picker = PHPickerViewController(configuration)
        picker.delegate = delegate
        controller.presentViewController(picker, animated = true, completion = null)
    }
}

/** As many as the Android picker allows. */
private const val MAX_PICKED = 100L

private class PickerDelegate(private val onPicked: (List<IncomingImage>) -> Unit) :
    NSObject(), PHPickerViewControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        onPicked(didFinishPicking.map { ProvidedImage((it as PHPickerResult).itemProvider) })
    }
}

@Composable
actual fun rememberImageSaver(
    files: List<OutputFile>,
    onResult: (SaveResult) -> Unit,
): (SaveTarget) -> Unit {
    val controller = LocalUIViewController.current
    val currentOnResult = rememberUpdatedState(onResult)
    val delegate = remember { ExportDelegate { currentOnResult.value(it) } }
    return { target ->
        when (target) {
            SaveTarget.LIBRARY -> saveToPhotos(files) { currentOnResult.value(it) }
            SaveTarget.CUSTOM -> {
                val picker = UIDocumentPickerViewController(forExportingURLs = files.map { it.url }, asCopy = true)
                picker.delegate = delegate
                controller.presentViewController(picker, animated = true, completion = null)
            }
        }
    }
}

private val OutputFile.url: NSURL get() = NSURL.fileURLWithPath(path)

@Composable
actual fun rememberImageSharer(): (List<OutputFile>) -> Unit {
    val controller = LocalUIViewController.current
    return { files ->
        val sheet = UIActivityViewController(files.map { it.url }, applicationActivities = null)
        // An iPad shows it as a popover, which needs to know where to appear.
        sheet.popoverPresentationController?.apply {
            sourceView = controller.view
            permittedArrowDirections = 0u
            sourceRect = controller.view.bounds.useContents {
                CGRectMake(size.width / 2, size.height / 2, 0.0, 0.0)
            }
        }
        controller.presentViewController(sheet, animated = true, completion = null)
    }
}

private class ExportDelegate(private val onResult: (SaveResult) -> Unit) :
    NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) =
        onResult(SaveResult.SAVED)

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = onResult(SaveResult.CANCELLED)
}

private fun saveToPhotos(files: List<OutputFile>, onResult: (SaveResult) -> Unit) {
    fun finish(saved: Boolean) = dispatch_async(dispatch_get_main_queue()) {
        onResult(if (saved) SaveResult.SAVED else SaveResult.FAILED)
    }
    PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelAddOnly) { status ->
        if (status != PHAuthorizationStatusAuthorized && status != PHAuthorizationStatusLimited) {
            finish(false)
            return@requestAuthorizationForAccessLevel
        }
        PHPhotoLibrary.sharedPhotoLibrary().performChanges(
            changeBlock = {
                for (file in files) {
                    PHAssetCreationRequest.creationRequestForAsset().addResourceWithType(
                        PHAssetResourceTypePhoto,
                        fileURL = file.url,
                        options = PHAssetResourceCreationOptions().apply { originalFilename = file.name },
                    )
                }
            },
            completionHandler = { saved, _ -> finish(saved) },
        )
    }
}

@Composable
actual fun SystemTheme(darkMode: Boolean?) {
    val controller = LocalUIViewController.current
    SideEffect {
        controller.overrideUserInterfaceStyle = when (darkMode) {
            null -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
            true -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
            false -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
        }
    }
}
