package dev.jotrorox.catconvert

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

/** The formats this device can write. */
expect val writableFormats: Set<ImageFormat>

/** The lossy formats this device can also write without loss. */
expect val losslessFormats: Set<ImageFormat>

expect val encoderName: String

/** The current local time. The pattern letters are the ones Java and Apple share. */
expect fun formatNow(pattern: String): String

expect fun formatFileSize(bytes: Int): String

/** Longest side of a preview, in pixels. */
internal const val PREVIEW_SIZE = 1600

// These three block and throw when the image can't be read or written.

expect fun openImage(file: PickedFile): SourceImage

/** Converts [source]. Calls [checkCancelled] now and then, which may throw to stop early. */
expect fun encodeImage(source: SourceImage, settings: ConvertSettings, checkCancelled: () -> Unit = {}): ByteArray

expect fun decodePreview(bytes: ByteArray): ImageBitmap

/** Opens the system photo picker. [onPicked] gets null when the photo can't be read. */
@Composable
expect fun rememberImagePicker(onPicked: (PickedFile?) -> Unit): () -> Unit

/** Where images can be saved on this device. */
expect val saveTargets: List<SaveTarget>

/** Saves [image], the latest one passed in, under the file name given to the returned function. */
@Composable
expect fun rememberImageSaver(image: ConvertedImage?, onResult: (SaveResult) -> Unit): (SaveTarget, String) -> Unit

/** Applies the app's dark mode to the system bars and dialogs. Null follows the system. */
@Composable
expect fun SystemTheme(darkMode: Boolean?)
