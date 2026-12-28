@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.jotrorox.catconvert

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.get
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned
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

class ImageException(message: String) : Exception(message)

actual val writableFormats: Set<ImageFormat> by lazy {
    val identifiers = CFBridgingRelease(CGImageDestinationCopyTypeIdentifiers()) as List<*>
    ImageFormat.entries.filter { it.typeIdentifier in identifiers }.toSet()
}

actual val losslessFormats: Set<ImageFormat> = emptySet()

actual val encoderName: String = "Image I/O"

actual fun openImage(bytes: ByteArray): SourceImage = withImageSource(bytes) { source ->
    val size = source.size()
    SourceImage(bytes, size.width, size.height, source.hasLocation())
}

actual fun decodePreview(bytes: ByteArray, edit: Edit, maxSize: Int): ImageBitmap = withImageSource(bytes) { source ->
    val size = source.size()
    val editedSize = edit.size(size.width, size.height)
    val scale = min(1.0, maxSize.toDouble() / max(editedSize.width, editedSize.height))
    source.withImage(max(1, ceil(max(size.width, size.height) * scale).toInt())) { image ->
        image.withEdit(edit, size, image.isOpaque) { context, width, height ->
            context.toImageBitmap(width, height, image.isOpaque)
        }
    }
}

actual fun encodeImage(source: SourceImage, settings: ConvertSettings, checkCancelled: () -> Unit): ByteArray =
    withImageSource(source.bytes) { imageSource ->
        imageSource.withImage(max(source.width, source.height)) { image ->
            checkCancelled()
            val opaque = settings.format == ImageFormat.JPG || image.isOpaque
            image.withEdit(settings.edit, IntSize(source.width, source.height), opaque) { original, width, height ->
                checkCancelled()
                val properties = imageSource.outputProperties(settings)
                if (width == settings.width && height == settings.height) {
                    original.encode(settings.format, properties)
                } else {
                    withContext(settings.width, settings.height, opaque) { scaled ->
                        scale(original, scaled, IntSize(width, height), settings, opaque, checkCancelled)
                        scaled.encode(settings.format, properties)
                    }
                }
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
    val data = CFBridgingRetain(bytes.toNSData())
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

/** Decodes the image upright, with its longest side at most [maxSize] pixels. */
private inline fun <T> CGImageSourceRef.withImage(maxSize: Int, block: (CGImageRef) -> T): T {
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

private fun CGContextRef.toImageBitmap(width: Int, height: Int, opaque: Boolean): ImageBitmap {
    val rowBytes = CGBitmapContextGetBytesPerRow(this).toInt()
    val alpha = if (opaque) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL
    return Image.makeRaster(
        ImageInfo(width, height, ColorType.BGRA_8888, alpha),
        CGBitmapContextGetData(this)!!.readBytes(rowBytes * height),
        rowBytes,
    ).toComposeImageBitmap()
}

/** Draws the image with [edit], which is meant for an image of size [original], into a bitmap of the new size. */
private inline fun <T> CGImageRef.withEdit(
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

/** Quality and metadata for the new file. */
private fun CGImageSourceRef.outputProperties(settings: ConvertSettings): Map<String, Any?> {
    val exif = mutableMapOf<Any?, Any?>()
    val tiff = mutableMapOf<Any?, Any?>()
    val result = mutableMapOf<String, Any?>(
        kCGImageDestinationLossyCompressionQuality.string to settings.quality / 100.0,
    )
    if (settings.keepMetadata) {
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
private inline fun <T> withContext(width: Int, height: Int, opaque: Boolean, block: (CGContextRef) -> T): T {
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

private fun CGContextRef.draw(image: CGImageRef, width: Int, height: Int) {
    CGContextSetInterpolationQuality(this, kCGInterpolationHigh)
    CGContextDrawImage(this, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), image)
}

private fun CGContextRef.pixels() = CGBitmapContextGetData(this)!!.reinterpret<IntVar>()

private fun CGContextRef.encode(format: ImageFormat, properties: Map<String, Any?>): ByteArray {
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
