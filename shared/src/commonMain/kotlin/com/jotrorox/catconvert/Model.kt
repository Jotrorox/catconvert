package com.jotrorox.catconvert

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

enum class ImageFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    /** Apple's type identifier, used by Image I/O. */
    val typeIdentifier: String,
    /** False when the format never loses quality, so compression does not apply. */
    val lossy: Boolean = true,
    /** Whether the app can write animations in this format. */
    val animated: Boolean = false,
    val hasMetadata: Boolean = true,
) {
    JPG("JPG", "jpg", "image/jpeg", "public.jpeg"),
    PNG("PNG", "png", "image/png", "public.png", lossy = false),
    GIF("GIF", "gif", "image/gif", "com.compuserve.gif", animated = true, hasMetadata = false),
    WEBP("WEBP", "webp", "image/webp", "org.webmproject.webp", animated = true),
    AVIF("AVIF", "avif", "image/avif", "public.avif"),
    HEIC("HEIC", "heic", "image/heic", "public.heic"),
    JXL("JPEG XL", "jxl", "image/jxl", "public.jpeg-xl", animated = true),
}

enum class Scaling(val label: String) {
    BICUBIC("bicubic"),
    BILINEAR("bilinear"),
    LANCZOS("lanczos"),
    NEAREST("nearest"),
}

/** How long an encoder looks for a smaller file or a more exact picture. Keep the order in sync with cat_effort in codecs.h. */
enum class Effort { FAST, NORMAL, THOROUGH, MAXIMUM }

/** Metadata the user can add by hand. Each entry is written to one Exif field. */
enum class MetadataTag { FILENAME, CONVERT_TIME, LENS, DATE_TIME, CUSTOM }

enum class SaveTarget { LIBRARY, CUSTOM }

enum class SaveResult { SAVED, CANCELLED, FAILED }

/** A photo or video from the system picker or another app. */
fun interface IncomingImage {
    /** Copies it to the file [path] and returns its name. Throws when it can't be read. */
    suspend fun copyTo(path: String): String

    val isVideo: Boolean get() = false
}

/** An image in memory. Its size already has the Exif rotation applied. */
class SourceImage(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    /** Whether the metadata says where the photo was taken. */
    val hasLocation: Boolean,
    /** Whether this has several pictures that [encodeImage] can keep. */
    val isAnimated: Boolean,
)

/** An opened photo or video. The file itself stays at [path], so many can be open at once. */
data class Photo(
    val id: Int,
    /** Its place among the photos opened together, starting with 1. */
    val number: Int,
    val name: String,
    val path: String,
    val fileSize: Long,
    val width: Int,
    val height: Int,
    val hasLocation: Boolean,
    val isAnimated: Boolean,
    val thumbnail: ImageBitmap,
    /** Null for a photo. */
    val video: VideoInfo? = null,
    /** The name the user gave it, without the extension. */
    val customName: String? = null,
    val edit: Edit = Edit(),
) {
    /** The size after turning and cropping. */
    val editedSize: IntSize get() = edit.size(width, height)
    val originalName: String get() = name.substringBeforeLast('.')
}

/** One side of a comparison: the image file [bytes], shown with [edit] applied. For a video, it is one of its pictures. */
class Picture(
    val bytes: ByteArray,
    val edit: Edit,
    /** With the edit applied. */
    val size: IntSize,
    val preview: ImageBitmap,
    /** Null for a single image. */
    val animation: Animation?,
    /** The size of the file that is saved, which is more than [bytes] when they are only a part of it. */
    val fileSize: Long = bytes.size.toLong(),
    val isEstimate: Boolean = false,
) {
    /** Decodes a part of it, shrunk like by [decodePreview]. Blocks, and throws when that fails. */
    fun decode(part: IntRect, maxSize: Int): ImageBitmap = decodePreview(bytes, edit.part(part), maxSize)
}

/** A converted photo or video in the file [path], ready to be saved or shared as [name]. */
class OutputFile(
    val photoId: Int,
    val name: String,
    val sourceName: String,
    val path: String,
    val size: Long,
    val settings: ConvertSettings,
)

@Serializable
data class ConvertSettings(
    /** Of the image. A video that stays one is saved as MP4 instead. */
    val format: ImageFormat,
    /** 0 keeps the best quality, 100 gives the smallest file. */
    val compression: Int = 25,
    val lossless: Boolean = false,
    /** Only counts where [hasEffort] says so. */
    val effort: Effort = Effort.NORMAL,
    /** Target size in pixels. 0 stands for an empty field. */
    val width: Int,
    val height: Int,
    val scaling: Scaling = Scaling.BICUBIC,
    /** Lets width and height change independently, which distorts the image. */
    val stretch: Boolean = false,
    val keepMetadata: Boolean = false,
    /**
     * Also keeps where the photo was taken. Only counts together with [keepMetadata]. Never stored, as it
     * has to be asked for every time.
     */
    @Transient
    val keepLocation: Boolean = false,
    val metadata: Map<MetadataTag, String> = emptyMap(),
    val edit: Edit = Edit(),
    /** Null for a photo. */
    val video: VideoSettings? = null,
) {
    val quality: Int get() = 100 - compression

    /** Whether the result is a video, and not an image in the [format]. */
    val writesVideo: Boolean get() = video?.output == VideoOutput.VIDEO
    val extension: String get() = if (writesVideo) "mp4" else format.extension
    val mimeType: String get() = if (writesVideo) "video/mp4" else format.mimeType
}

private const val MAX_PIXELS = 64_000_000L

/** Whether the target size can be converted. The size of [photo] itself always can. */
fun ConvertSettings.hasValidSize(photo: Photo): Boolean =
    IntSize(width, height) == photo.editedSize ||
        (width > 0 && height > 0 && width.toLong() * height <= MAX_PIXELS)
