package dev.jotrorox.catconvert

import androidx.compose.ui.graphics.ImageBitmap

enum class ImageFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    /** Apple's type identifier, used by Image I/O. */
    val typeIdentifier: String,
    /** False when the format never loses quality, so compression does not apply. */
    val lossy: Boolean = true,
) {
    JPG("JPG", "jpg", "image/jpeg", "public.jpeg"),
    PNG("PNG", "png", "image/png", "public.png", lossy = false),
    WEBP("WEBP", "webp", "image/webp", "org.webmproject.webp"),
    AVIF("AVIF", "avif", "image/avif", "public.avif"),
    HEIC("HEIC", "heic", "image/heic", "public.heic"),
}

enum class Scaling(val label: String) {
    BICUBIC("bicubic"),
    BILINEAR("bilinear"),
    LANCZOS("lanczos"),
    NEAREST("nearest"),
}

/** Metadata the user can add by hand. Each entry is written to one Exif field. */
enum class MetadataTag { FILENAME, CONVERT_TIME, LENS, DATE_TIME, CUSTOM }

enum class SaveTarget { LIBRARY, CUSTOM }

enum class SaveResult { SAVED, CANCELLED, FAILED }

class PickedFile(val name: String, val bytes: ByteArray)

/** An opened image. Its size and preview already have the Exif rotation applied. */
class SourceImage(
    val name: String,
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    val preview: ImageBitmap,
)

class ConvertedImage(val bytes: ByteArray, val format: ImageFormat, val preview: ImageBitmap)

data class ConvertSettings(
    val format: ImageFormat,
    /** 0 keeps the best quality, 100 gives the smallest file. */
    val compression: Int = 25,
    val lossless: Boolean = false,
    /** Target size in pixels. 0 stands for an empty field. */
    val width: Int,
    val height: Int,
    val scaling: Scaling = Scaling.BICUBIC,
    /** Lets width and height change independently, which distorts the image. */
    val stretch: Boolean = false,
    val keepMetadata: Boolean = false,
    val metadata: Map<MetadataTag, String> = emptyMap(),
) {
    val quality: Int get() = 100 - compression
}

data class HistoryEntry(val id: Int, val name: String, val sourceName: String, val date: String, val size: String)

private const val MAX_PIXELS = 64_000_000L

/** Whether the target size can be converted. The original size always can. */
fun ConvertSettings.hasValidSize(source: SourceImage): Boolean =
    (width == source.width && height == source.height) ||
        (width > 0 && height > 0 && width.toLong() * height <= MAX_PIXELS)
