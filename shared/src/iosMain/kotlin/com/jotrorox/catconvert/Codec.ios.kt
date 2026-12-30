@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.jotrorox.catconvert

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import cnames.structs.cat_reader
import cnames.structs.cat_writer
import com.jotrorox.catconvert.codecs.CAT_AVIF
import com.jotrorox.catconvert.codecs.CAT_BGRA
import com.jotrorox.catconvert.codecs.CAT_FAST
import com.jotrorox.catconvert.codecs.CAT_GIF
import com.jotrorox.catconvert.codecs.CAT_JXL
import com.jotrorox.catconvert.codecs.CAT_MAXIMUM
import com.jotrorox.catconvert.codecs.CAT_NORMAL
import com.jotrorox.catconvert.codecs.CAT_THOROUGH
import com.jotrorox.catconvert.codecs.CAT_WEBP
import com.jotrorox.catconvert.codecs.cat_animation
import com.jotrorox.catconvert.codecs.cat_bitmap
import com.jotrorox.catconvert.codecs.cat_close_reader
import com.jotrorox.catconvert.codecs.cat_close_writer
import com.jotrorox.catconvert.codecs.cat_decode
import com.jotrorox.catconvert.codecs.cat_encode
import com.jotrorox.catconvert.codecs.cat_finish_writer
import com.jotrorox.catconvert.codecs.cat_format
import com.jotrorox.catconvert.codecs.cat_free
import com.jotrorox.catconvert.codecs.cat_free_info
import com.jotrorox.catconvert.codecs.cat_info
import com.jotrorox.catconvert.codecs.cat_open_reader
import com.jotrorox.catconvert.codecs.cat_open_writer
import com.jotrorox.catconvert.codecs.cat_options
import com.jotrorox.catconvert.codecs.cat_read_frame
import com.jotrorox.catconvert.codecs.cat_read_info
import com.jotrorox.catconvert.codecs.cat_write_frame
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFMutableDataRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFStringRef
import platform.CoreGraphics.CGAffineTransformMake
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGBitmapContextGetBytesPerRow
import platform.CoreGraphics.CGBitmapContextGetData
import platform.CoreGraphics.CGBitmapContextGetHeight
import platform.CoreGraphics.CGBitmapContextGetWidth
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGContextConcatCTM
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextRef
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageCreateWithImageInRect
import platform.CoreGraphics.CGImageGetAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.kCGInterpolationHigh
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSMutableData
import platform.Foundation.create
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCopyTypeIdentifiers
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.CGImageSourceCopyTypeIdentifiers
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithData
import platform.ImageIO.CGImageSourceRef
import platform.ImageIO.kCGImageDestinationLossyCompressionQuality
import platform.ImageIO.kCGImagePropertyExifDateTimeOriginal
import platform.ImageIO.kCGImagePropertyExifDictionary
import platform.ImageIO.kCGImagePropertyExifLensModel
import platform.ImageIO.kCGImagePropertyExifPixelXDimension
import platform.ImageIO.kCGImagePropertyExifPixelYDimension
import platform.ImageIO.kCGImagePropertyExifUserComment
import platform.ImageIO.kCGImagePropertyGPSDictionary
import platform.ImageIO.kCGImagePropertyGPSLatitude
import platform.ImageIO.kCGImagePropertyIPTCCity
import platform.ImageIO.kCGImagePropertyIPTCContentLocationCode
import platform.ImageIO.kCGImagePropertyIPTCContentLocationName
import platform.ImageIO.kCGImagePropertyIPTCCountryPrimaryLocationCode
import platform.ImageIO.kCGImagePropertyIPTCCountryPrimaryLocationName
import platform.ImageIO.kCGImagePropertyIPTCDictionary
import platform.ImageIO.kCGImagePropertyIPTCExtLocationCreated
import platform.ImageIO.kCGImagePropertyIPTCExtLocationShown
import platform.ImageIO.kCGImagePropertyIPTCProvinceState
import platform.ImageIO.kCGImagePropertyIPTCSubLocation
import platform.ImageIO.kCGImagePropertyOrientation
import platform.ImageIO.kCGImagePropertyPixelHeight
import platform.ImageIO.kCGImagePropertyPixelWidth
import platform.ImageIO.kCGImagePropertyTIFFDateTime
import platform.ImageIO.kCGImagePropertyTIFFDictionary
import platform.ImageIO.kCGImagePropertyTIFFImageDescription
import platform.ImageIO.kCGImagePropertyTIFFOrientation
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform
import platform.ImageIO.kCGImageSourceThumbnailMaxPixelSize
import platform.posix.memcpy
import platform.posix.size_tVar
import platform.zlib.crc32

class ImageException(message: String) : Exception(message)

actual val writableFormats: Set<ImageFormat> by lazy {
    val identifiers = CFBridgingRelease(CGImageDestinationCopyTypeIdentifiers()) as List<*>
    ImageFormat.entries.filter { it.codec != null || it.typeIdentifier in identifiers }.toSet()
}

actual val losslessFormats: Set<ImageFormat> = setOf(ImageFormat.WEBP, ImageFormat.AVIF, ImageFormat.JXL)

actual fun encoderName(format: ImageFormat): String = when (format) {
    ImageFormat.JPG, ImageFormat.PNG, ImageFormat.HEIC -> "Image I/O"
    ImageFormat.GIF -> "CatConvert"
    ImageFormat.WEBP -> "libwebp"
    ImageFormat.AVIF -> "libaom"
    ImageFormat.JXL -> "libjxl"
}

actual fun hasEffort(format: ImageFormat, lossless: Boolean, animated: Boolean): Boolean =
    format == ImageFormat.WEBP || format == ImageFormat.AVIF || format == ImageFormat.JXL

/** The built-in codec that writes this format, or null when Image I/O does. */
private val ImageFormat.codec: cat_format?
    get() = when (this) {
        ImageFormat.JPG, ImageFormat.PNG, ImageFormat.HEIC -> null
        ImageFormat.GIF -> CAT_GIF
        ImageFormat.WEBP -> CAT_WEBP
        ImageFormat.AVIF -> CAT_AVIF // Not every device can write it with Image I/O.
        ImageFormat.JXL -> CAT_JXL
    }

actual fun openImage(bytes: ByteArray): SourceImage = withImageSource(bytes) { source ->
    val decoder = openDecoder(bytes)
    val size = decoder?.use { it.size } ?: source.size()
    SourceImage(bytes, size.width, size.height, source.hasLocation(), isAnimated = decoder != null && decoder.frames > 1)
}

actual fun decodePreview(bytes: ByteArray, edit: Edit, maxSize: Int): ImageBitmap = withImageSource(bytes) { source ->
    val size = source.size()
    val editedSize = edit.size(size.width, size.height)
    val scale = min(1.0, maxSize.toDouble() / max(editedSize.width, editedSize.height))
    source.withImage(bytes, max(1, ceil(max(size.width, size.height) * scale).toInt())) { image ->
        image.withEdit(edit, size, image.isOpaque) { context, width, height ->
            context.toImageBitmap(width, height, image.isOpaque)
        }
    }
}

actual fun readAnimation(bytes: ByteArray, edit: Edit, maxSize: Int): AnimationReader {
    val decoder = AnimationDecoder(bytes)
    val size = edit.size(decoder.size.width, decoder.size.height)
    val shrink = max(1, ceil(max(size.width, size.height).toDouble() / maxSize).toInt())
    return object : AnimationReader, AutoCloseable by decoder {
        override fun next(): AnimationFrame? = decoder.next(shrink) { image, duration ->
            image.withEdit(edit, decoder.size, opaque = false) { context, width, height ->
                AnimationFrame(context.toImageBitmap(width, height, opaque = false), duration)
            }
        }
    }
}

actual fun encodeImage(source: SourceImage, settings: ConvertSettings, checkCancelled: () -> Unit): ByteArray =
    withImageSource(source.bytes) { imageSource ->
        val metadata = if (settings.format.hasMetadata) imageSource.outputMetadata(settings) else emptyMap()
        if (source.isAnimated && settings.format.animated) {
            return encodeAnimation(source.bytes, settings, metadata, checkCancelled)
        }
        imageSource.withImage(source.bytes, max(source.width, source.height)) { image ->
            checkCancelled()
            val opaque = settings.format == ImageFormat.JPG || image.isOpaque
            image.convert(settings, IntSize(source.width, source.height), opaque, checkCancelled) {
                it.encode(settings, metadata, opaque)
            }
        }
    }

private fun encodeAnimation(
    bytes: ByteArray,
    settings: ConvertSettings,
    metadata: Map<String, Any?>,
    checkCancelled: () -> Unit,
): ByteArray = AnimationDecoder(bytes).use { decoder ->
    AnimationEncoder(settings, decoder.plays, metadata).use { encoder ->
        do {
            checkCancelled()
            val written = decoder.next(shrink = 1) { image, duration ->
                image.convert(settings, decoder.size, opaque = false, checkCancelled) { encoder.write(it, duration) }
            }
        } while (written != null)
        encoder.finish()
    }
}

/** Turns, mirrors, crops and scales an image of size [original]. */
private inline fun <T> CGImageRef.convert(
    settings: ConvertSettings,
    original: IntSize,
    opaque: Boolean,
    noinline checkCancelled: () -> Unit,
    block: (CGContextRef) -> T,
): T = withEdit(settings.edit, original, opaque) { edited, width, height ->
    checkCancelled()
    if (width == settings.width && height == settings.height) {
        block(edited)
    } else {
        withContext(settings.width, settings.height, opaque) { scaled ->
            scale(edited, scaled, IntSize(width, height), settings, opaque, checkCancelled)
            block(scaled)
        }
    }
}

private fun scale(
    from: CGContextRef,
    to: CGContextRef,
    size: IntSize,
    settings: ConvertSettings,
    opaque: Boolean,
    checkCancelled: () -> Unit,
) {
    val input = from.pixels()
    val output = to.pixels()
    val inputStride = CGBitmapContextGetBytesPerRow(from).toLong() / 4
    val outputStride = CGBitmapContextGetBytesPerRow(to).toLong() / 4
    // Opaque contexts leave the alpha byte undefined.
    val alpha = if (opaque) 0xFF000000.toInt() else 0
    resample(
        sourceWidth = size.width,
        sourceHeight = size.height,
        targetWidth = settings.width,
        targetHeight = settings.height,
        scaling = settings.scaling,
        readRow = { y, row ->
            checkCancelled()
            for (x in row.indices) row[x] = input[y * inputStride + x] or alpha
        },
        writeRow = { y, row -> for (x in row.indices) output[y * outputStride + x] = row[x] },
    )
}

private inline fun <T> withImageSource(bytes: ByteArray, block: (CGImageSourceRef) -> T): T {
    if (bytes.isEmpty()) throw ImageException("Empty file")
    val readable = if (!readsJxl && bytes.isJxl()) jxlToPng(bytes) else bytes
    val data = CFBridgingRetain(readable.toNSData())
    @Suppress("UNCHECKED_CAST")
    val source = CGImageSourceCreateWithData(data as CFDataRef, null)
    CFRelease(data)
    source ?: throw ImageException("Not an image")
    try {
        return block(source)
    } finally {
        CFRelease(source)
    }
}

/** Decodes the image in the file [bytes] upright, with its longest side at most [maxSize] pixels. */
private inline fun <T : Any> CGImageSourceRef.withImage(bytes: ByteArray, maxSize: Int, block: (CGImageRef) -> T): T {
    openDecoder(bytes)?.use { decoder ->
        val shrink = max(1, ceil(max(decoder.size.width, decoder.size.height).toDouble() / maxSize).toInt())
        return decoder.next(shrink) { image, _ -> block(image) } ?: throw ImageException("Can't decode")
    }
    val image = withDictionary(
        mapOf(
            kCGImageSourceCreateThumbnailFromImageAlways.string to true,
            kCGImageSourceCreateThumbnailWithTransform.string to true,
            kCGImageSourceThumbnailMaxPixelSize.string to maxSize,
        ),
    ) { CGImageSourceCreateThumbnailAtIndex(this, 0u, it) } ?: throw ImageException("Can't decode")
    try {
        return block(image)
    } finally {
        CGImageRelease(image)
    }
}

private fun CGImageSourceRef.properties(): Map<*, *> =
    CFBridgingRelease(CGImageSourceCopyPropertiesAtIndex(this, 0u, null)) as? Map<*, *>
        ?: throw ImageException("Not an image")

/** Width and height after applying the Exif rotation. */
private fun CGImageSourceRef.size(): IntSize {
    val properties = properties()
    fun number(key: CFStringRef?) = (properties[key.string] as? Number)?.toInt()
    val width = number(kCGImagePropertyPixelWidth) ?: throw ImageException("No width")
    val height = number(kCGImagePropertyPixelHeight) ?: throw ImageException("No height")
    val rotated = (number(kCGImagePropertyOrientation) ?: 1) >= 5
    return if (rotated) IntSize(height, width) else IntSize(width, height)
}

private fun CGImageSourceRef.hasLocation(): Boolean {
    val properties = properties()
    val gps = properties[kCGImagePropertyGPSDictionary.string] as? Map<*, *>
    val iptc = properties[kCGImagePropertyIPTCDictionary.string] as? Map<*, *>
    return gps?.containsKey(kCGImagePropertyGPSLatitude.string) == true ||
        iptc?.keys?.any { it in iptcLocationKeys } == true
}

/** Besides coordinates, metadata can name the place in words. */
private val iptcLocationKeys: Set<String> by lazy {
    listOf(
        kCGImagePropertyIPTCCity,
        kCGImagePropertyIPTCSubLocation,
        kCGImagePropertyIPTCProvinceState,
        kCGImagePropertyIPTCCountryPrimaryLocationCode,
        kCGImagePropertyIPTCCountryPrimaryLocationName,
        kCGImagePropertyIPTCContentLocationCode,
        kCGImagePropertyIPTCContentLocationName,
        kCGImagePropertyIPTCExtLocationCreated,
        kCGImagePropertyIPTCExtLocationShown,
    ).map { it.string }.toSet()
}

internal fun CGContextRef.toImageBitmap(width: Int, height: Int, opaque: Boolean): ImageBitmap {
    val rowBytes = CGBitmapContextGetBytesPerRow(this).toInt()
    val alpha = if (opaque) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL
    return Image.makeRaster(
        ImageInfo(width, height, ColorType.BGRA_8888, alpha),
        CGBitmapContextGetData(this)!!.readBytes(rowBytes * height),
        rowBytes,
    ).toComposeImageBitmap()
}

/** Draws the image with [edit], which is meant for an image of size [original], into a bitmap of the new size. */
internal inline fun <T> CGImageRef.withEdit(
    edit: Edit,
    original: IntSize,
    opaque: Boolean,
    block: (context: CGContextRef, width: Int, height: Int) -> T,
): T {
    val size = IntSize(CGImageGetWidth(this).toInt(), CGImageGetHeight(this).toInt())
    val scaledEdit = edit.scaled(original, size)
    val (width, height) = scaledEdit.size(size.width, size.height)
    val rect = scaledEdit.sourceRect(size.width, size.height)
    val part = CGImageCreateWithImageInRect(
        this,
        CGRectMake(rect.left.toDouble(), rect.top.toDouble(), rect.width.toDouble(), rect.height.toDouble()),
    ) ?: throw ImageException("Can't crop")
    try {
        return withContext(width, height, opaque) { context ->
            // Exact matrices: rotating by an angle would blur the pixels a little.
            val right = width.toDouble()
            val top = height.toDouble()
            // The last matrix added is the first one applied, so mirroring happens after turning.
            if (edit.mirrored) CGContextConcatCTM(context, CGAffineTransformMake(-1.0, 0.0, 0.0, 1.0, right, 0.0))
            when (edit.turns) {
                1 -> CGContextConcatCTM(context, CGAffineTransformMake(0.0, -1.0, 1.0, 0.0, 0.0, top))
                2 -> CGContextConcatCTM(context, CGAffineTransformMake(-1.0, 0.0, 0.0, -1.0, right, top))
                3 -> CGContextConcatCTM(context, CGAffineTransformMake(0.0, 1.0, -1.0, 0.0, right, 0.0))
            }
            context.draw(part, rect.width, rect.height)
            block(context, width, height)
        }
    } finally {
        CGImageRelease(part)
    }
}

/** The metadata of the new file, as Image I/O expects it. A picture from a video has no source to keep any of. */
internal fun CGImageSourceRef?.outputMetadata(settings: ConvertSettings): Map<String, Any?> {
    val exif = mutableMapOf<Any?, Any?>()
    val tiff = mutableMapOf<Any?, Any?>()
    val result = mutableMapOf<String, Any?>()
    if (settings.keepMetadata && this != null) {
        val original = properties()
        (original[kCGImagePropertyExifDictionary.string] as? Map<*, *>)?.let { exif.putAll(it) }
        (original[kCGImagePropertyTIFFDictionary.string] as? Map<*, *>)?.let { tiff.putAll(it) }
        val iptc = original[kCGImagePropertyIPTCDictionary.string] as? Map<*, *>
        if (settings.keepLocation) {
            original[kCGImagePropertyGPSDictionary.string]?.let { result[kCGImagePropertyGPSDictionary.string] = it }
        }
        iptc?.filterKeys { settings.keepLocation || it !in iptcLocationKeys }?.takeIf { it.isNotEmpty() }?.let {
            result[kCGImagePropertyIPTCDictionary.string] = it
        }
        // The new image is already upright and may have another size.
        tiff.remove(kCGImagePropertyTIFFOrientation.string)
        exif.remove(kCGImagePropertyExifPixelXDimension.string)
        exif.remove(kCGImagePropertyExifPixelYDimension.string)
    }
    for ((tag, value) in settings.metadata) {
        if (value.isBlank()) continue
        when (tag) {
            MetadataTag.FILENAME -> tiff[kCGImagePropertyTIFFImageDescription.string] = value
            MetadataTag.CONVERT_TIME -> tiff[kCGImagePropertyTIFFDateTime.string] = value
            MetadataTag.LENS -> exif[kCGImagePropertyExifLensModel.string] = value
            MetadataTag.DATE_TIME -> exif[kCGImagePropertyExifDateTimeOriginal.string] = value
            MetadataTag.CUSTOM -> exif[kCGImagePropertyExifUserComment.string] = value
        }
    }
    if (exif.isNotEmpty()) result[kCGImagePropertyExifDictionary.string] = exif
    if (tiff.isNotEmpty()) result[kCGImagePropertyTIFFDictionary.string] = tiff
    return result
}

/** An sRGB bitmap with 8 bits per channel. Its pixels are premultiplied ARGB integers. */
internal inline fun <T> withContext(width: Int, height: Int, opaque: Boolean, block: (CGContextRef) -> T): T {
    val alpha = if (opaque) CGImageAlphaInfo.kCGImageAlphaNoneSkipFirst else CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst
    val colorSpace = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
    val context = CGBitmapContextCreate(
        data = null,
        width = width.toULong(),
        height = height.toULong(),
        bitsPerComponent = 8u,
        bytesPerRow = 0u,
        space = colorSpace,
        bitmapInfo = alpha.value or kCGBitmapByteOrder32Little,
    )
    CGColorSpaceRelease(colorSpace)
    context ?: throw ImageException("Not enough memory")
    try {
        if (opaque) {
            // Clear areas turn white, not black, in formats without transparency.
            CGContextSetRGBFillColor(context, 1.0, 1.0, 1.0, 1.0)
            CGContextFillRect(context, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()))
        }
        return block(context)
    } finally {
        CGContextRelease(context)
    }
}

internal fun CGContextRef.draw(image: CGImageRef, width: Int, height: Int) {
    CGContextSetInterpolationQuality(this, kCGInterpolationHigh)
    CGContextDrawImage(this, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), image)
}

private fun CGContextRef.pixels() = CGBitmapContextGetData(this)!!.reinterpret<IntVar>()

private fun CGContextRef.encode(settings: ConvertSettings, metadata: Map<String, Any?>, opaque: Boolean): ByteArray {
    val codec = settings.format.codec
    return if (codec == null) {
        val quality = kCGImageDestinationLossyCompressionQuality.string to settings.quality / 100.0
        encode(settings.format, metadata + quality)
    } else {
        encode(codec, settings, metadata, opaque)
    }
}

/** Encodes with a codec from codecs.h. */
private fun CGContextRef.encode(
    codec: cat_format,
    settings: ConvertSettings,
    metadata: Map<String, Any?>,
    opaque: Boolean,
): ByteArray = memScoped {
    val options = codecOptions(settings, metadata)
    receiveFile { file, size -> cat_encode(codec, bitmap(this@encode, opaque), options, file, size) }
}

private fun MemScope.codecOptions(settings: ConvertSettings, metadata: Map<String, Any?>): CPointer<cat_options> {
    val jpeg = if (metadata.isEmpty()) null else withContext(1, 1, opaque = true) { it.encode(ImageFormat.JPG, metadata) }
    val exif = jpeg?.jpegMetadata(EXIF_HEADER)
    val xmp = jpeg?.jpegMetadata(XMP_HEADER)
    val options = alloc<cat_options>()
    options.quality = settings.quality
    options.lossless = settings.lossless
    options.effort = when (settings.effort) {
        Effort.FAST -> CAT_FAST
        Effort.NORMAL -> CAT_NORMAL
        Effort.THOROUGH -> CAT_THOROUGH
        Effort.MAXIMUM -> CAT_MAXIMUM
    }
    options.exif = exif?.let { allocArrayOf(it).reinterpret() }
    options.exif_size = exif?.size.orZero()
    options.xmp = xmp?.let { allocArrayOf(it).reinterpret() }
    options.xmp_size = xmp?.size.orZero()
    return options.ptr
}

/** The file that [write] returns through its parameters. */
private inline fun MemScope.receiveFile(
    write: (file: CPointer<CPointerVar<UByteVar>>, size: CPointer<size_tVar>) -> CPointer<ByteVar>?,
): ByteArray {
    val file = alloc<CPointerVar<UByteVar>>()
    val size = alloc<size_tVar>()
    checkCodec(write(file.ptr, size.ptr))
    try {
        return file.value!!.readBytes(size.value.toInt())
    } finally {
        cat_free(file.value)
    }
}

/** Opens files that Image I/O should not decode: animations, and GIFs, whose clear areas it turns black. */
private fun openDecoder(bytes: ByteArray): AnimationDecoder? {
    if (!bytes.canBeAnimated()) return null
    val decoder = try {
        AnimationDecoder(bytes)
    } catch (_: ImageException) {
        return null // Maybe the system can read it.
    }
    if (decoder.frames > 1 || bytes.isGif()) return decoder
    decoder.close()
    return null
}

/** Reads a GIF, WebP or JPEG XL file picture by picture. */
private class AnimationDecoder(bytes: ByteArray) : AutoCloseable {
    private val reader: CPointer<cat_reader>
    val size: IntSize

    /** 1 when the file is not an animation. */
    val frames: Int

    /** How often the animation is shown. 0 means endlessly. */
    val plays: Int

    init {
        memScoped {
            val opened = alloc<CPointerVar<cat_reader>>()
            val info = alloc<cat_animation>()
            bytes.usePinned {
                checkCodec(cat_open_reader(it.addressOf(0).reinterpret(), bytes.size.convert(), opened.ptr, info.ptr))
            }
            reader = opened.value!!
            size = IntSize(info.width, info.height)
            frames = info.frames
            plays = info.plays
        }
    }

    /** Decodes the next picture, shrunk to 1/[shrink] of its size. Returns null after the last one. */
    inline fun <T : Any> next(shrink: Int, block: (image: CGImageRef, duration: Int) -> T): T? =
        withContext((size.width + shrink - 1) / shrink, (size.height + shrink - 1) / shrink, opaque = false) { context ->
            val duration = read(shrink, context)
            if (duration == 0) return null
            val image = CGBitmapContextCreateImage(context) ?: throw ImageException("Not enough memory")
            try {
                block(image, duration)
            } finally {
                CGImageRelease(image)
            }
        }

    private fun read(shrink: Int, context: CGContextRef): Int = memScoped {
        val duration = alloc<IntVar>()
        checkCodec(cat_read_frame(reader, shrink, bitmap(context, isOpaque = false), duration.ptr))
        duration.value
    }

    override fun close() = cat_close_reader(reader)
}

/** Writes an animation with one of the codecs in codecs.h. */
internal class AnimationEncoder(settings: ConvertSettings, plays: Int, metadata: Map<String, Any?>) : AutoCloseable {
    private val writer: CPointer<cat_writer>
    private val width = settings.width
    private val height = settings.height

    init {
        memScoped {
            val codec = settings.format.codec ?: throw ImageException("${settings.format} has no animations")
            val info = alloc<cat_animation>()
            info.width = settings.width
            info.height = settings.height
            info.plays = plays
            val options = codecOptions(settings, metadata)
            val opened = alloc<CPointerVar<cat_writer>>()
            checkCodec(cat_open_writer(codec, info.ptr, options, opened.ptr))
            writer = opened.value!!
        }
    }

    fun write(context: CGContextRef, duration: Int) = memScoped {
        checkCodec(cat_write_frame(writer, bitmap(context, isOpaque = false), duration))
    }

    /** Adds an opaque BGRA picture with the size of the animation. */
    fun write(pixels: CPointer<UByteVar>, rowBytes: ULong, duration: Int) = memScoped {
        val bitmap = alloc<cat_bitmap>()
        bitmap.pixels = pixels
        bitmap.width = width
        bitmap.height = height
        bitmap.row_bytes = rowBytes
        bitmap.order = CAT_BGRA
        bitmap.opaque = true
        checkCodec(cat_write_frame(writer, bitmap.ptr, duration))
    }

    fun finish(): ByteArray = memScoped { receiveFile { file, size -> cat_finish_writer(writer, file, size) } }

    override fun close() = cat_close_writer(writer)
}

private fun Int?.orZero() = (this ?: 0).toULong()

/** Lets the built-in codecs read or write the pixels of [context]. */
private fun MemScope.bitmap(context: CGContextRef, isOpaque: Boolean): CPointer<cat_bitmap> = alloc<cat_bitmap>().apply {
    pixels = CGBitmapContextGetData(context)!!.reinterpret()
    width = CGBitmapContextGetWidth(context).toInt()
    height = CGBitmapContextGetHeight(context).toInt()
    row_bytes = CGBitmapContextGetBytesPerRow(context)
    order = CAT_BGRA
    opaque = isOpaque
}.ptr

private fun checkCodec(error: CPointer<ByteVar>?) {
    if (error != null) throw ImageException(error.toKString())
}

/** False before iOS 17. */
private val readsJxl: Boolean by lazy {
    ImageFormat.JXL.typeIdentifier in CFBridgingRelease(CGImageSourceCopyTypeIdentifiers()) as List<*>
}

/** The same image, with its Exif data, for an Image I/O that can't read JPEG XL. */
internal fun jxlToPng(bytes: ByteArray): ByteArray = memScoped {
    bytes.usePinned { pinned ->
        val file = pinned.addressOf(0).reinterpret<UByteVar>()
        val info = alloc<cat_info>()
        checkCodec(cat_read_info(file, bytes.size.convert(), info.ptr))
        val exif = info.exif?.readBytes(info.exif_size.toInt())
        val width = info.width
        val height = info.height
        val opaque = info.opaque
        cat_free_info(info.ptr)
        val png = withContext(width, height, opaque) { context ->
            checkCodec(cat_decode(file, bytes.size.convert(), 1, bitmap(context, opaque)))
            context.encode(ImageFormat.PNG, emptyMap())
        }
        // After the signature and the header, which always comes first.
        if (exif == null) png else png.copyOf(33) + pngChunk("eXIf", exif) + png.copyOfRange(33, png.size)
    }
}

private fun pngChunk(type: String, content: ByteArray): ByteArray {
    fun bytes(value: Int) = ByteArray(4) { (value shr (24 - it * 8)).toByte() }
    val body = type.encodeToByteArray() + content
    val checksum = body.usePinned { crc32(0u, it.addressOf(0).reinterpret(), body.size.convert()) }
    return bytes(content.size) + body + bytes(checksum.toInt())
}

internal fun CGContextRef.encode(format: ImageFormat, properties: Map<String, Any?>): ByteArray {
    val output = NSMutableData()
    val data = CFBridgingRetain(output)
    val type = CFBridgingRetain(format.typeIdentifier)
    @Suppress("UNCHECKED_CAST")
    val destination = CGImageDestinationCreateWithData(data as CFMutableDataRef, type as CFStringRef, 1u, null)
    CFRelease(data)
    CFRelease(type)
    destination ?: throw ImageException("Can't write $format")
    val image = CGBitmapContextCreateImage(this)
    try {
        withDictionary(properties) { CGImageDestinationAddImage(destination, image, it) }
        if (!CGImageDestinationFinalize(destination)) throw ImageException("Can't encode $format")
    } finally {
        CGImageRelease(image)
        CFRelease(destination)
    }
    return output.toByteArray()
}

private val CGImageRef.isOpaque: Boolean
    get() = when (CGImageGetAlphaInfo(this)) {
        CGImageAlphaInfo.kCGImageAlphaNone,
        CGImageAlphaInfo.kCGImageAlphaNoneSkipFirst,
        CGImageAlphaInfo.kCGImageAlphaNoneSkipLast,
        -> true
        else -> false
    }

private inline fun <T> withDictionary(map: Map<String, Any?>, block: (CFDictionaryRef) -> T): T {
    val dictionary = CFBridgingRetain(map)
    try {
        @Suppress("UNCHECKED_CAST")
        return block(dictionary as CFDictionaryRef)
    } finally {
        CFRelease(dictionary)
    }
}

private val CFStringRef?.string: String get() = CFBridgingRelease(CFRetain(this)) as String

internal fun ByteArray.toNSData(): NSData = usePinned {
    NSData.create(bytes = if (isEmpty()) null else it.addressOf(0), length = size.toULong())
}

internal fun NSData.toByteArray(): ByteArray {
    val result = ByteArray(length.toInt())
    if (result.isNotEmpty()) result.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return result
}
