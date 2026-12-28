package dev.jotrorox.catconvert

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

// Bitmap has no HEIC or AVIF encoder.
actual val writableFormats: Set<ImageFormat> = setOf(ImageFormat.JPG, ImageFormat.PNG, ImageFormat.WEBP)

actual val losslessFormats: Set<ImageFormat> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setOf(ImageFormat.WEBP) else emptySet()

actual val encoderName: String = "Android"

actual fun openImage(bytes: ByteArray): SourceImage {
    val exif = readExif(bytes)
    val size = readUprightSize(bytes, exif)
    return SourceImage(bytes, size.width, size.height, hasLocation = exif.latLong != null)
}

actual fun decodePreview(bytes: ByteArray, edit: Edit, maxSize: Int): ImageBitmap {
    val size = readUprightSize(bytes, readExif(bytes))
    val editedSize = edit.size(size.width, size.height)
    var sample = 1
    while (maxOf(editedSize.width, editedSize.height) / sample > maxSize) sample *= 2
    val bitmap = decode(bytes, sample)
    return bitmap.edited(edit.scaled(size, IntSize(bitmap.width, bitmap.height))).asImageBitmap()
}

actual fun encodeImage(source: SourceImage, settings: ConvertSettings, checkCancelled: () -> Unit): ByteArray {
    var bitmap = decode(source.bytes).edited(settings.edit)
    checkCancelled()
    if (bitmap.width != settings.width || bitmap.height != settings.height) {
        bitmap = scale(bitmap, settings, checkCancelled)
    }
    // JPG has no transparency; without this, clear areas turn black.
    if (settings.format == ImageFormat.JPG && bitmap.hasAlpha()) {
        val opaque = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(opaque).apply {
            drawColor(Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        bitmap = opaque
    }
    checkCancelled()

    val lossless = settings.lossless && settings.format in losslessFormats
    val output = ByteArrayOutputStream()
    // For lossless WEBP this number is the effort. More takes many seconds and saves little.
    if (!bitmap.compress(settings.compressFormat(lossless), if (lossless) 30 else settings.quality, output)) {
        throw IOException("Can't encode ${settings.format}")
    }
    return withMetadata(output.toByteArray(), source, settings)
}

private fun ConvertSettings.compressFormat(lossless: Boolean): Bitmap.CompressFormat = when (format) {
    ImageFormat.JPG -> Bitmap.CompressFormat.JPEG
    ImageFormat.PNG -> Bitmap.CompressFormat.PNG
    ImageFormat.WEBP -> when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        lossless -> Bitmap.CompressFormat.WEBP_LOSSLESS
        else -> Bitmap.CompressFormat.WEBP_LOSSY
    }
    ImageFormat.AVIF, ImageFormat.HEIC -> throw IOException("$format isn't supported")
}

/** Width and height after applying the Exif rotation. */
private fun readUprightSize(bytes: ByteArray, exif: ExifInterface): IntSize {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Not an image")
    return if (exif.rotationDegrees % 180 == 0) {
        IntSize(options.outWidth, options.outHeight)
    } else {
        IntSize(options.outHeight, options.outWidth)
    }
}

/** Reads the bitmap, shrunk by [sample], and applies the Exif rotation. */
private fun decode(bytes: ByteArray, sample: Int = 1): Bitmap {
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: throw IOException("Can't decode")
    val exif = readExif(bytes)
    if (exif.rotationDegrees == 0 && !exif.isFlipped) return bitmap
    val matrix = Matrix().apply {
        if (exif.isFlipped) postScale(-1f, 1f)
        postRotate(exif.rotationDegrees.toFloat())
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, false)
}

private fun Bitmap.edited(edit: Edit): Bitmap {
    if (edit == Edit()) return this
    val rect = edit.sourceRect(width, height)
    val matrix = Matrix().apply { postRotate(edit.turns * 90f) }
    return Bitmap.createBitmap(this, rect.left, rect.top, rect.width, rect.height, matrix, false)
}

private fun scale(bitmap: Bitmap, settings: ConvertSettings, checkCancelled: () -> Unit): Bitmap {
    val target = Bitmap.createBitmap(settings.width, settings.height, Bitmap.Config.ARGB_8888)
    target.setHasAlpha(bitmap.hasAlpha())
    resample(
        sourceWidth = bitmap.width,
        sourceHeight = bitmap.height,
        targetWidth = target.width,
        targetHeight = target.height,
        scaling = settings.scaling,
        readRow = { y, row ->
            checkCancelled()
            bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
            if (bitmap.hasAlpha()) for (x in row.indices) row[x] = premultiply(row[x])
        },
        writeRow = { y, row ->
            if (bitmap.hasAlpha()) for (x in row.indices) row[x] = unpremultiply(row[x])
            target.setPixels(row, 0, row.size, 0, y, row.size, 1)
        },
    )
    return target
}

private inline fun mapColors(pixel: Int, change: (Int) -> Int): Int =
    (pixel and 0xFF000000.toInt()) or
        (change(pixel shr 16 and 0xFF) shl 16) or
        (change(pixel shr 8 and 0xFF) shl 8) or
        change(pixel and 0xFF)

private fun premultiply(pixel: Int): Int {
    val alpha = pixel ushr 24
    return if (alpha == 255) pixel else mapColors(pixel) { (it * alpha + 127) / 255 }
}

private fun unpremultiply(pixel: Int): Int {
    val alpha = pixel ushr 24
    return if (alpha == 0 || alpha == 255) pixel else mapColors(pixel) { (it * 255 + alpha / 2) / alpha }
}

private fun readExif(bytes: ByteArray) = ExifInterface(ByteArrayInputStream(bytes))

private fun withMetadata(bytes: ByteArray, source: SourceImage, settings: ConvertSettings): ByteArray {
    val tags = buildMap {
        if (settings.keepMetadata) {
            val exif = readExif(source.bytes)
            val kept = if (settings.keepLocation) KEPT_TAGS + LOCATION_TAGS else KEPT_TAGS
            for (tag in kept) exif.getAttribute(tag)?.let { put(tag, it) }
        }
        for ((tag, value) in settings.metadata) if (value.isNotBlank()) put(tag.exifTag, value)
    }
    if (tags.isEmpty()) return bytes

    // ExifInterface can only edit files.
    val file = File.createTempFile("convert", "." + settings.format.extension)
    try {
        file.writeBytes(bytes)
        ExifInterface(file).apply {
            for ((tag, value) in tags) setAttribute(tag, value)
            saveAttributes()
        }
        return file.readBytes()
    } finally {
        file.delete()
    }
}

private val MetadataTag.exifTag: String
    get() = when (this) {
        MetadataTag.FILENAME -> ExifInterface.TAG_IMAGE_DESCRIPTION
        MetadataTag.CONVERT_TIME -> ExifInterface.TAG_DATETIME
        MetadataTag.LENS -> ExifInterface.TAG_LENS_MODEL
        MetadataTag.DATE_TIME -> ExifInterface.TAG_DATETIME_ORIGINAL
        MetadataTag.CUSTOM -> ExifInterface.TAG_USER_COMMENT
    }

/** What "keep metadata" copies. Leaves out the size and rotation, which the conversion changes, and the location. */
private val KEPT_TAGS = listOf(
    ExifInterface.TAG_ARTIST,
    ExifInterface.TAG_COPYRIGHT,
    ExifInterface.TAG_IMAGE_DESCRIPTION,
    ExifInterface.TAG_MAKE,
    ExifInterface.TAG_MODEL,
    ExifInterface.TAG_SOFTWARE,
    ExifInterface.TAG_USER_COMMENT,
    ExifInterface.TAG_DATETIME,
    ExifInterface.TAG_DATETIME_ORIGINAL,
    ExifInterface.TAG_DATETIME_DIGITIZED,
    ExifInterface.TAG_OFFSET_TIME,
    ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
    ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
    ExifInterface.TAG_SUBSEC_TIME,
    ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
    ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
    ExifInterface.TAG_LENS_MAKE,
    ExifInterface.TAG_LENS_MODEL,
    ExifInterface.TAG_LENS_SPECIFICATION,
    ExifInterface.TAG_F_NUMBER,
    ExifInterface.TAG_EXPOSURE_TIME,
    ExifInterface.TAG_EXPOSURE_PROGRAM,
    ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
    ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
    ExifInterface.TAG_FOCAL_LENGTH,
    ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
    ExifInterface.TAG_METERING_MODE,
    ExifInterface.TAG_WHITE_BALANCE,
    ExifInterface.TAG_FLASH,
)

private val LOCATION_TAGS = listOf(
    ExifInterface.TAG_GPS_LATITUDE,
    ExifInterface.TAG_GPS_LATITUDE_REF,
    ExifInterface.TAG_GPS_LONGITUDE,
    ExifInterface.TAG_GPS_LONGITUDE_REF,
    ExifInterface.TAG_GPS_ALTITUDE,
    ExifInterface.TAG_GPS_ALTITUDE_REF,
    ExifInterface.TAG_GPS_DATESTAMP,
    ExifInterface.TAG_GPS_TIMESTAMP,
    ExifInterface.TAG_GPS_IMG_DIRECTION,
    ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
)
