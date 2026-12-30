package com.jotrorox.catconvert

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import androidx.exifinterface.media.ExifInterface
import com.jotrorox.catconvert.codecs.AnimationDecoder
import com.jotrorox.catconvert.codecs.AnimationEncoder
import com.jotrorox.catconvert.codecs.Codecs
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

actual val writableFormats: Set<ImageFormat> by lazy {
    ImageFormat.entries.filter { it != ImageFormat.HEIC || heicEncoder != null }.toSet()
}

actual val losslessFormats: Set<ImageFormat> = buildSet {
    add(ImageFormat.AVIF)
    add(ImageFormat.JXL)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) add(ImageFormat.WEBP)
}

actual fun encoderName(format: ImageFormat): String = when (format) {
    ImageFormat.JPG, ImageFormat.PNG, ImageFormat.WEBP, ImageFormat.HEIC -> "Android"
    ImageFormat.GIF -> "CatConvert"
    ImageFormat.AVIF -> "libaom"
    ImageFormat.JXL -> "libjxl"
}

actual fun hasEffort(format: ImageFormat, lossless: Boolean, animated: Boolean): Boolean = when (format) {
    ImageFormat.AVIF, ImageFormat.JXL -> true
    // Android's own encoder, which writes single images, has none for lossy ones.
    ImageFormat.WEBP -> animated || (lossless && format in losslessFormats)
    else -> false
}

actual fun openImage(bytes: ByteArray): SourceImage {
    val size = readUprightSize(bytes)
    val isAnimated = openAnimation(bytes)?.use { true } ?: false
    return SourceImage(bytes, size.width, size.height, readExif(bytes).latLong != null, isAnimated)
}

actual fun decodePreview(bytes: ByteArray, edit: Edit, maxSize: Int): ImageBitmap {
    val size = readUprightSize(bytes)
    return decode(bytes, sampleSize(size, edit, maxSize)).preview(size, edit)
}

actual fun readAnimation(bytes: ByteArray, edit: Edit, maxSize: Int): AnimationReader {
    val decoder = AnimationDecoder(bytes)
    val size = IntSize(decoder.width, decoder.height)
    val sample = sampleSize(size, edit, maxSize)
    return object : AnimationReader, AutoCloseable by decoder {
        override fun next(): AnimationFrame? {
            val bitmap = decoder.newBitmap(sample)
            val duration = decoder.read(sample, bitmap)
            return if (duration == 0) null else AnimationFrame(bitmap.preview(size, edit), duration)
        }
    }
}

private fun sampleSize(size: IntSize, edit: Edit, maxSize: Int): Int {
    val editedSize = edit.size(size.width, size.height)
    var sample = 1
    while (maxOf(editedSize.width, editedSize.height) / sample > maxSize) sample *= 2
    return sample
}

/** This shrunk copy of an image of size [original] with [edit] applied. */
internal fun Bitmap.preview(original: IntSize, edit: Edit): ImageBitmap =
    edited(edit.scaled(original, IntSize(width, height))).asImageBitmap()

/** Opens a file that has several pictures. Returns null for all others. */
private fun openAnimation(bytes: ByteArray): AnimationDecoder? {
    if (!bytes.canBeAnimated()) return null
    val decoder = try {
        AnimationDecoder(bytes)
    } catch (_: IOException) {
        return null // Maybe the system can read it.
    }
    if (decoder.frames > 1) return decoder
    decoder.close()
    return null
}

private fun AnimationDecoder.newBitmap(sample: Int): Bitmap =
    Bitmap.createBitmap((width + sample - 1) / sample, (height + sample - 1) / sample, Bitmap.Config.ARGB_8888)

actual fun encodeImage(source: SourceImage, settings: ConvertSettings, checkCancelled: () -> Unit): ByteArray {
    if (source.isAnimated && settings.format.animated) return encodeAnimation(source, settings, checkCancelled)
    val original = decode(source.bytes)
    checkCancelled()
    var bitmap = original.convert(settings, checkCancelled)
    // JPG has no transparency, and Android writes none to HEIC; without this, clear areas turn black.
    if (settings.format in setOf(ImageFormat.JPG, ImageFormat.HEIC) && bitmap.hasAlpha()) {
        val opaque = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(opaque).apply {
            drawColor(Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        bitmap = opaque
    }
    checkCancelled()

    val lossless = settings.lossless && settings.format in losslessFormats
    val tags = metadata(source, settings)
    return when (settings.format) {
        ImageFormat.GIF -> bitmap.encode(Codecs.GIF, settings, lossless, emptyMap())
        ImageFormat.JPG -> bitmap.compress(Bitmap.CompressFormat.JPEG, settings.quality).withTags(tags)
        ImageFormat.PNG -> bitmap.compress(Bitmap.CompressFormat.PNG, settings.quality).withTags(tags)
        ImageFormat.WEBP -> {
            val quality = if (lossless) settings.effort.webpQuality else settings.quality
            bitmap.compress(webpFormat(lossless), quality).withTags(tags)
        }
        ImageFormat.AVIF -> bitmap.encode(Codecs.AVIF, settings, lossless, tags)
        ImageFormat.HEIC -> bitmap.encodeHeic(settings.quality, tags, checkCancelled)
        ImageFormat.JXL -> bitmap.encode(Codecs.JXL, settings, lossless, tags)
    }
}

private fun encodeAnimation(source: SourceImage, settings: ConvertSettings, checkCancelled: () -> Unit): ByteArray =
    AnimationDecoder(source.bytes).use { decoder ->
        newAnimationEncoder(settings, decoder.plays, animationExif(settings, source)).use { encoder ->
            val bitmap = decoder.newBitmap(1)
            while (true) {
                checkCancelled()
                val duration = decoder.read(1, bitmap)
                if (duration == 0) break
                encoder.write(bitmap.convert(settings, checkCancelled), duration)
            }
            encoder.finish()
        }
    }

/** With the size and format of [settings]. No [plays] means that it never stops. */
internal fun newAnimationEncoder(settings: ConvertSettings, plays: Int, exif: ByteArray?) = AnimationEncoder(
    format = when (settings.format) {
        ImageFormat.GIF -> Codecs.GIF
        ImageFormat.WEBP -> Codecs.WEBP
        ImageFormat.JXL -> Codecs.JXL
        else -> throw IOException("${settings.format} has no animations")
    },
    width = settings.width,
    height = settings.height,
    plays = plays,
    quality = settings.quality,
    lossless = settings.lossless && settings.format in losslessFormats,
    effort = settings.effort.ordinal,
    exif = exif,
)

/** The metadata of a new animation. One made from a video has no [source] to keep any of. */
internal fun animationExif(settings: ConvertSettings, source: SourceImage? = null): ByteArray? =
    if (settings.format.hasMetadata) exifData(metadata(source, settings)) else null

/** Turns, mirrors, crops and scales the bitmap. */
private fun Bitmap.convert(settings: ConvertSettings, checkCancelled: () -> Unit): Bitmap {
    val edited = edited(settings.edit)
    if (edited.width == settings.width && edited.height == settings.height) return edited
    return scale(edited, settings, checkCancelled)
}

internal fun Bitmap.compress(format: Bitmap.CompressFormat, quality: Int): ByteArray {
    val output = ByteArrayOutputStream()
    if (!compress(format, quality, output)) throw IOException("Can't encode $format")
    return output.toByteArray()
}

/** For lossless WEBP, Android takes the effort in place of the quality. */
private val Effort.webpQuality: Int
    get() = when (this) {
        Effort.FAST -> 0
        Effort.NORMAL -> 30
        Effort.THOROUGH -> 70
        Effort.MAXIMUM -> 100
    }

private fun webpFormat(lossless: Boolean): Bitmap.CompressFormat = when {
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
    lossless -> Bitmap.CompressFormat.WEBP_LOSSLESS
    else -> Bitmap.CompressFormat.WEBP_LOSSY
}

/** Encodes the bitmap with one of the built-in [Codecs]. */
private fun Bitmap.encode(format: Int, settings: ConvertSettings, lossless: Boolean, tags: Map<String, String>): ByteArray =
    Codecs.encode(format, toSrgb(), settings.quality, lossless, settings.effort.ordinal, exifData(tags))

private fun Bitmap.encodeHeic(quality: Int, tags: Map<String, String>, checkCancelled: () -> Unit): ByteArray {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) throw IOException("This version of Android can't write HEIC")
    val file = File.createTempFile("convert", null)
    try {
        toSrgb().writeHeic(file, quality, exifData(tags), checkCancelled)
        return file.readBytes()
    } finally {
        file.delete()
    }
}

/** The tags as a TIFF structure, or null if there are none. */
private fun exifData(tags: Map<String, String>): ByteArray? {
    if (tags.isEmpty()) return null
    return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        .compress(Bitmap.CompressFormat.JPEG, 100)
        .withTags(tags)
        .jpegMetadata(EXIF_HEADER)
}

internal fun Bitmap.toSrgb(): Bitmap {
    if (config == Bitmap.Config.ARGB_8888 && colorSpace?.isSrgb != false) return this
    val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    result.setHasAlpha(hasAlpha())
    Canvas(result).drawBitmap(this, 0f, 0f, null)
    return result
}

/** Whether the built-in [Codecs] should read this file, as the system can't or isn't reliable. */
private fun ByteArray.needsCodecs(): Boolean {
    fun text(start: Int, end: Int) = String(this, start, (minOf(end, size) - start).coerceAtLeast(0), Charsets.ISO_8859_1)
    if (isJxl()) return true
    if (text(4, 8) != "ftyp") return false
    // Before Android 14, AVIF goes through the video decoder, which can't read all of them.
    return "avif" in text(8, this[3].toInt() and 0xFF)
}

/** Width and height after applying the Exif rotation. */
private fun readUprightSize(bytes: ByteArray): IntSize {
    openAnimation(bytes)?.use { return IntSize(it.width, it.height) }
    if (!bytes.needsCodecs()) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth > 0 && options.outHeight > 0) {
            return if (readExif(bytes).rotationDegrees % 180 == 0) {
                IntSize(options.outWidth, options.outHeight)
            } else {
                IntSize(options.outHeight, options.outWidth)
            }
        }
    }
    val info = Codecs.readInfo(bytes)
    return IntSize(info.width, info.height)
}

/** Reads the image upright with one of the built-in [Codecs]. */
private fun decodeWithCodecs(bytes: ByteArray, sample: Int): Bitmap {
    val info = Codecs.readInfo(bytes)
    if (!info.srgb && info.opaque && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // Only the system converts colours, such as those of HDR photos, but it can lose transparency.
        try {
            return decodeToSrgb(bytes, sample)
        } catch (_: IOException) {
            // Slightly wrong colours are better than no image.
        }
    }
    val bitmap = Bitmap.createBitmap(
        (info.width + sample - 1) / sample,
        (info.height + sample - 1) / sample,
        Bitmap.Config.ARGB_8888,
    )
    bitmap.setHasAlpha(!info.opaque)
    Codecs.decode(bytes, sample, bitmap)
    return bitmap
}

@RequiresApi(Build.VERSION_CODES.S)
private fun decodeToSrgb(bytes: ByteArray, sample: Int): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, _, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSampleSize(sample)
        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
    }

/** Reads the bitmap, shrunk by [sample], and applies the Exif rotation. */
private fun decode(bytes: ByteArray, sample: Int = 1): Bitmap {
    // Not every version of Android can read animated WEBP, so none of them is asked.
    openAnimation(bytes)?.use { animation -> return animation.newBitmap(sample).also { animation.read(sample, it) } }
    if (bytes.needsCodecs()) return decodeWithCodecs(bytes, sample)
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return decodeWithCodecs(bytes, sample)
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
    val matrix = Matrix().apply {
        postRotate(edit.turns * 90f)
        if (edit.mirrored) postScale(-1f, 1f)
    }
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

private fun readExif(bytes: ByteArray): ExifInterface {
    if (!bytes.needsCodecs()) return ExifInterface(ByteArrayInputStream(bytes))
    val exif = Codecs.readInfo(bytes).exif ?: return ExifInterface(ByteArrayInputStream(ByteArray(0)))
    return ExifInterface(
        ByteArrayInputStream(EXIF_HEADER.encodeToByteArray() + exif),
        ExifInterface.STREAM_TYPE_EXIF_DATA_ONLY,
    )
}

/** The Exif tags of the new file. */
private fun metadata(source: SourceImage?, settings: ConvertSettings): Map<String, String> = buildMap {
    if (settings.keepMetadata && source != null) {
        val exif = readExif(source.bytes)
        val kept = if (settings.keepLocation) KEPT_TAGS + LOCATION_TAGS else KEPT_TAGS
        for (tag in kept) exif.getAttribute(tag)?.let { put(tag, it) }
    }
    for ((tag, value) in settings.metadata) if (value.isNotBlank()) put(tag.exifTag, value)
}

/** This JPG, PNG or WEBP file with [tags] added. */
private fun ByteArray.withTags(tags: Map<String, String>): ByteArray {
    if (tags.isEmpty()) return this

    // ExifInterface can only edit files.
    val file = File.createTempFile("convert", null)
    try {
        file.writeBytes(this)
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
