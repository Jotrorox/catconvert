package com.jotrorox.catconvert

import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class Level { BEGINNER, PROFESSIONAL }

enum class VideoPreset(val videoEdge: Int, val videoCompression: Int) {
    SMALL(854, 65),
    MEDIUM(1280, 45),
    LARGE(1920, 25),
}

internal val Photo.automaticFormat: ImageFormat
    get() = if (!isAnimated && name.substringAfterLast('.').lowercase() in listOf("jpg", "jpeg")) {
        ImageFormat.JPG
    } else {
        ImageFormat.WEBP
    }

internal fun Photo.quickSettings(preset: VideoPreset, mute: Boolean, format: ImageFormat?): ConvertSettings {
    val size = if (video == null) editedSize else editedSize.fitInto(preset.videoEdge)
    return ConvertSettings(
        format = format ?: automaticFormat,
        compression = if (video == null) 14 else preset.videoCompression,
        width = size.width,
        height = size.height,
        edit = edit,
        video = video?.let { VideoSettings(end = it.duration, mute = mute) },
    )
}

internal val ConvertSettings.isLossless: Boolean
    get() = !writesVideo && (!format.lossy || (lossless && format in losslessFormats))

internal data class EncodedImage(val settings: ConvertSettings, val bytes: ByteArray)

internal data class SizeLimit(
    val bytes: Long,
    val allowResize: Boolean = true,
    val minimumQuality: Int = 65,
    /** In Beginner mode also try to beat the original, even when it already fits. */
    val originalBytes: Long? = null,
)

internal fun Photo.sizeLimit(kilobytes: Int) = SizeLimit(kilobytes * 1000L, originalBytes = fileSize)

/**
 * Always encode from the original. Try a lower quality before sacrificing pixels. After that, estimate
 * the next area from the measured file size. Header and metadata overhead can make a limit impossible.
 */
internal fun fitImage(
    initial: ConvertSettings,
    limit: SizeLimit?,
    encode: (ConvertSettings) -> ByteArray,
): EncodedImage {
    var settings = initial
    var bytes = encode(settings)
    if (limit == null) return EncodedImage(settings, bytes)
    val goal = minOf(limit.bytes, limit.originalBytes?.minus(1) ?: Long.MAX_VALUE)
    if (bytes.size <= goal) return EncodedImage(settings, bytes)

    if (!settings.isLossless && settings.quality > limit.minimumQuality) {
        settings = settings.copy(compression = 100 - limit.minimumQuality)
        bytes = encode(settings)
        if (bytes.size <= goal) {
            // Refine a custom fit without assuming that every quality step changes the file size.
            if (limit.originalBytes == null) {
                var upper = initial.quality
                repeat(4) {
                    if (upper - settings.quality <= 1) return EncodedImage(settings, bytes)
                    val quality = (upper + settings.quality) / 2
                    val trial = initial.copy(compression = 100 - quality)
                    val candidate = encode(trial)
                    if (candidate.size <= goal) {
                        settings = trial
                        bytes = candidate
                    } else {
                        upper = quality
                    }
                }
            }
            return EncodedImage(settings, bytes)
        }
    }
    if (!limit.allowResize) error("Cannot fit at this resolution")
    val original = IntSize(initial.width, initial.height)
    repeat(6) {
        val edge = maxOf(settings.width, settings.height)
        // Avoid reducing a tiny image to a handful of pixels just to beat its original size.
        val floor = if (bytes.size <= limit.bytes) 640 else 1
        if (edge <= floor && bytes.size <= limit.bytes) return EncodedImage(settings, bytes)
        if (edge <= 1) error("File overhead exceeds limit")
        val scale = sqrt(goal.toDouble() / bytes.size) * 0.94
        val size = original.fitInto((edge * scale).roundToInt().coerceIn(floor, edge - 1))
        settings = settings.copy(width = size.width, height = size.height)
        bytes = encode(settings)
        if (bytes.size <= goal) return EncodedImage(settings, bytes)
    }
    if (bytes.size <= limit.bytes) return EncodedImage(settings, bytes)
    error("Could not reach file size")
}
