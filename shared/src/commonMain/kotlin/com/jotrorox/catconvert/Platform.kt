package com.jotrorox.catconvert

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.time.Clock

/** The formats this device can write. */
expect val writableFormats: Set<ImageFormat>

/** The lossy formats this device can also write without loss. */
expect val losslessFormats: Set<ImageFormat>

/** The library or system part that writes [format]. */
expect fun encoderName(format: ImageFormat): String

/** Whether the encoder for [format] has an [Effort] to choose. */
expect fun hasEffort(format: ImageFormat, lossless: Boolean, animated: Boolean): Boolean

/** A local time. The pattern letters are the ones Java and Apple share. */
expect fun formatTime(pattern: String, epochMillis: Long): String

fun formatNow(pattern: String): String = formatTime(pattern, Clock.System.now().toEpochMilliseconds())

expect fun formatFileSize(bytes: Long): String

/** Longest side of a preview, in pixels. */
internal const val PREVIEW_SIZE = 1600

internal const val THUMBNAIL_SIZE = 200

// These four block and throw when the image can't be read or written.

expect fun openImage(bytes: ByteArray): SourceImage

/**
 * Converts [source], with all its pictures if the format can hold them. Calls [checkCancelled] now and then,
 * which may throw to stop early.
 */
expect fun encodeImage(source: SourceImage, settings: ConvertSettings, checkCancelled: () -> Unit = {}): ByteArray

/** Decodes the image with [edit] applied, shrunk to about [maxSize] pixels on its longest side. */
expect fun decodePreview(bytes: ByteArray, edit: Edit = Edit(), maxSize: Int = PREVIEW_SIZE): ImageBitmap

/** Opens a GIF, WebP or JPEG XL file to decode all its pictures like [decodePreview]. */
expect fun readAnimation(bytes: ByteArray, edit: Edit = Edit(), maxSize: Int = PREVIEW_SIZE): AnimationReader

// These three block and throw when the video can't be read. The path has to end with an extension.

expect fun openVideo(path: String): VideoInfo

/** The picture shown at [time], in milliseconds, as a PNG file. */
expect fun readVideoPicture(path: String, time: Long): ByteArray

/** The picture shown at [time] with [edit] applied, shrunk to about [maxSize] pixels on its longest side. */
expect fun decodeVideoPicture(path: String, time: Long, edit: Edit = Edit(), maxSize: Int = PREVIEW_SIZE): ImageBitmap

/** What this device can compress videos with. */
expect val writableCodecs: Set<VideoCodec>

/** The system part that writes videos. */
expect val videoEncoderName: String

/** What the app needs from the running system to convert. */
interface Device {
    /**
     * Writes the chosen part of a video to the MP4 file [output], without its metadata unless [settings] keep it.
     * Throws when that fails. Reports the progress from 0 to 1.
     */
    suspend fun encodeVideo(
        path: String,
        info: VideoInfo,
        settings: ConvertSettings,
        output: String,
        onProgress: (Float) -> Unit = {},
    )

    /** Makes an animation from the chosen part of a video. Otherwise like [encodeVideo]. */
    suspend fun encodeAnimation(
        path: String,
        info: VideoInfo,
        settings: ConvertSettings,
        onProgress: (Float) -> Unit = {},
    ): ByteArray

    /** Saves [files], all or none of them, to the photo library, also while the app is in the background. */
    suspend fun saveToLibrary(files: List<OutputFile>): Boolean

    /** Asks the system to keep the app running, also when the user leaves it, until the work ends. */
    suspend fun startWork(): Work
}

interface Work {
    /** From 0 to 1. */
    fun report(progress: Float)

    fun end()
}

@Composable
expect fun rememberDevice(): Device

/** Asks for the permission to show the progress of a conversion outside of the app, where one is needed. */
@Composable
expect fun ProgressPermission()

/** The app's own files on this device. */
interface Storage {
    /** The text last given to [writeState], or null. */
    fun readState(): String?

    fun writeState(text: String)

    /** Makes an empty folder for temporary files. Whatever is left in it is gone when the app starts again. */
    fun newFolder(): String

    /** Where the files of the history are, one folder for each entry. It may not exist yet. */
    val historyFolder: String
}

@Composable
expect fun rememberStorage(): Storage

// These five throw when the file can't be read or written.

expect fun readFile(path: String): ByteArray

expect fun writeFile(path: String, bytes: ByteArray)

expect fun fileSize(path: String): Long

expect fun copyFile(from: String, to: String)

/** Also makes the folder that [to] is in. */
expect fun moveFile(from: String, to: String)

expect fun deleteFolder(path: String)

/** The names of what is in a folder, or nothing when it doesn't exist. */
expect fun listFolder(path: String): List<String>

/** Opens the system picker for photos and videos, which allows more than one. */
@Composable
expect fun rememberImagePicker(onPicked: (List<IncomingImage>) -> Unit): () -> Unit

/** Where images can be saved on this device. */
expect val saveTargets: List<SaveTarget>

/** Lets the user choose where to save [files], the latest ones passed in, all or none of them. */
@Composable
expect fun rememberImageSaver(files: List<OutputFile>, onResult: (SaveResult) -> Unit): () -> Unit

/** Opens the system share sheet. The files must stay where they are, as other apps may read them later. */
@Composable
expect fun rememberImageSharer(): (List<OutputFile>) -> Unit

/** Applies the app's dark mode to the system bars and dialogs. Null follows the system. */
@Composable
expect fun SystemTheme(darkMode: Boolean?)
