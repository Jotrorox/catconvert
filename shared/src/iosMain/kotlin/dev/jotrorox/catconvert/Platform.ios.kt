@file:OptIn(ExperimentalForeignApi::class)

package dev.jotrorox.catconvert

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSByteCountFormatter
import platform.Foundation.NSByteCountFormatterCountStyleFile
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.writeToURL
import platform.Photos.PHAccessLevelAddOnly
import platform.Photos.PHAssetCreationRequest
import platform.Photos.PHAssetResourceCreationOptions
import platform.Photos.PHAssetResourceTypePhoto
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHPhotoLibrary
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCurrent
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIUserInterfaceStyle
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

actual val saveTargets: List<SaveTarget> = SaveTarget.entries

actual fun formatNow(pattern: String): String =
    NSDateFormatter().apply { dateFormat = pattern }.stringFromDate(NSDate())

actual fun formatFileSize(bytes: Int): String =
    NSByteCountFormatter.stringFromByteCount(bytes.toLong(), NSByteCountFormatterCountStyleFile)

@Composable
actual fun rememberImagePicker(onPicked: (PickedFile?) -> Unit): () -> Unit {
    val controller = LocalUIViewController.current
    val currentOnPicked = rememberUpdatedState(onPicked)
    // UIKit only keeps a weak reference to delegates, so the composition holds this one.
    val delegate = remember { PickerDelegate { currentOnPicked.value(it) } }
    return {
        val configuration = PHPickerConfiguration().apply {
            filter = PHPickerFilter.imagesFilter
            // Hand over the original file instead of a JPG copy.
            preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCurrent
        }
        val picker = PHPickerViewController(configuration)
        picker.delegate = delegate
        controller.presentViewController(picker, animated = true, completion = null)
    }
}

private class PickerDelegate(private val onPicked: (PickedFile?) -> Unit) :
    NSObject(), PHPickerViewControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val provider = (didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider ?: return
        provider.loadDataRepresentationForTypeIdentifier("public.image") { data, _ ->
            val file = data?.let { PickedFile(provider.suggestedName ?: "image", it.toByteArray()) }
            dispatch_async(dispatch_get_main_queue()) { onPicked(file) }
        }
    }
}

@Composable
actual fun rememberImageSaver(
    image: ConvertedImage?,
    onResult: (SaveResult) -> Unit,
): (SaveTarget, String) -> Unit {
    val controller = LocalUIViewController.current
    val currentOnResult = rememberUpdatedState(onResult)
    val delegate = remember { ExportDelegate { currentOnResult.value(it) } }
    return { target, name ->
        when {
            image == null -> onResult(SaveResult.FAILED)
            target == SaveTarget.LIBRARY -> saveToPhotos(image, name) { currentOnResult.value(it) }
            else -> {
                val file = NSURL.fileURLWithPath(NSTemporaryDirectory() + name)
                if (image.bytes.toNSData().writeToURL(file, atomically = true)) {
                    delegate.file = file
                    val picker = UIDocumentPickerViewController(forExportingURLs = listOf(file), asCopy = true)
                    picker.delegate = delegate
                    controller.presentViewController(picker, animated = true, completion = null)
                } else {
                    onResult(SaveResult.FAILED)
                }
            }
        }
    }
}

private class ExportDelegate(private val onResult: (SaveResult) -> Unit) :
    NSObject(), UIDocumentPickerDelegateProtocol {
    var file: NSURL? = null

    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) =
        finish(SaveResult.SAVED)

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = finish(SaveResult.CANCELLED)

    private fun finish(result: SaveResult) {
        file?.let { NSFileManager.defaultManager.removeItemAtURL(it, error = null) }
        file = null
        onResult(result)
    }
}

private fun saveToPhotos(image: ConvertedImage, name: String, onResult: (SaveResult) -> Unit) {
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
                PHAssetCreationRequest.creationRequestForAsset().addResourceWithType(
                    PHAssetResourceTypePhoto,
                    data = image.bytes.toNSData(),
                    options = PHAssetResourceCreationOptions().apply { originalFilename = name },
                )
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
