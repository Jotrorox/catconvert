@file:OptIn(ExperimentalForeignApi::class)
@file:Suppress("UNCHECKED_CAST")

package dev.jotrorox.catconvert

import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFMutableDataRef
import platform.CoreFoundation.CFStringRef
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSMutableData
import platform.ImageIO.CGImageDestinationAddImageFromSource
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.CGImageSourceCreateWithData

internal fun imageProperties(bytes: ByteArray): Map<*, *> {
    val source = CGImageSourceCreateWithData(CFBridgingRetain(bytes.toNSData()) as CFDataRef, null)!!
    return CFBridgingRelease(CGImageSourceCopyPropertiesAtIndex(source, 0u, null)) as Map<*, *>
}

/** The image as a JPG with coordinates, a city and a lens in its metadata. Leaks a little, which is fine in a test. */
internal fun photoWithLocation(bytes: ByteArray): ByteArray {
    val source = CGImageSourceCreateWithData(CFBridgingRetain(bytes.toNSData()) as CFDataRef, null)!!
    val output = NSMutableData()
    val destination = CGImageDestinationCreateWithData(
        CFBridgingRetain(output) as CFMutableDataRef,
        CFBridgingRetain("public.jpeg") as CFStringRef,
        1u,
        null,
    )!!
    val properties = mapOf(
        "{GPS}" to mapOf("Latitude" to 48.2, "LatitudeRef" to "N", "Longitude" to 16.37, "LongitudeRef" to "E"),
        "{IPTC}" to mapOf("City" to "Vienna"),
        "{Exif}" to mapOf("LensModel" to "Lens 50mm"),
    )
    CGImageDestinationAddImageFromSource(destination, source, 0u, CFBridgingRetain(properties) as CFDictionaryRef)
    check(CGImageDestinationFinalize(destination))
    return output.toByteArray()
}
