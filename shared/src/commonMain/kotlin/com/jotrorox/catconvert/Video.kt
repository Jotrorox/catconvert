package com.jotrorox.catconvert

import androidx.compose.ui.unit.IntSize
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable

/** What a video is turned into. */
enum class VideoOutput { VIDEO, ANIMATION, PHOTO }

enum class VideoCodec(val label: String, val mimeType: String) {
    H264("H.264", "video/avc"),
    HEVC("H.265", "video/hevc"),
}

/** What the app has to know about a video. Its times are in milliseconds. */
data class VideoInfo(
    /** The size of the upright pictures. */
    val width: Int,
    val height: Int,
    val duration: Long,
    /** Pictures per second. */
    val frameRate: Float,
    /** Bits per second without the sound, or 0 when that is unknown. */
    val bitrate: Long,
    val hasSound: Boolean,
    val hasLocation: Boolean,
    /** Whether it has brighter colours than the app can write. */
    val isHdr: Boolean,
) {
    val size: IntSize get() = IntSize(width, height)

    /** The time of a picture. The last one starts a little before the end of the video. */
    fun pictureAt(time: Long): Long = time.coerceAtMost(duration - (1000 / frameRate).roundToLong()).coerceAtLeast(0)
}

/** The choices that only exist for videos. Times are in milliseconds of the original. */
@Serializable
data class VideoSettings(
    val output: VideoOutput = VideoOutput.VIDEO,
    val codec: VideoCodec = VideoCodec.H264,
    val start: Long = 0,
    val end: Long,
    /** The picture that is saved as a photo, and otherwise the one in the preview. */
    val position: Long = 0,
    /** Pictures per second of an animation. */
    val frameRate: Int = 10,
    val mute: Boolean = false,
) {
    val duration: Long get() = end - start
}

/** Above this, an animation may not fit into memory. */
internal const val MAX_ANIMATION_SIZE = 200_000_000L

/** Longest side of a new animation, in pixels. Anything larger makes huge files. */
internal const val ANIMATION_SIZE = 480

/** The shortest part of a video to keep, in milliseconds. */
internal const val MIN_DURATION = 200L

internal const val AUDIO_BITRATE = 128_000

/** How much of a video is converted for the preview, in milliseconds. */
private const val SAMPLE_DURATION = 1000L

/** The same for only a moment, with [VideoSettings.position] in the middle or as close to it as possible. */
internal fun VideoSettings.sample(): VideoSettings {
    val length = minOf(SAMPLE_DURATION, duration)
    val earliest = (position - length / 2).coerceIn(start, end - length)
    // Exactly one of the pictures of an animation should be the one at the position.
    val step = 1000 / frameRate
    val from = position - (position - earliest).coerceAtLeast(0) / step * step
    return copy(start = from, end = minOf(from + length, end))
}

/** Video encoders need an even width and height. */
internal val ConvertSettings.videoSize: IntSize
    get() = IntSize((width and 1.inv()).coerceAtLeast(2), (height and 1.inv()).coerceAtLeast(2))

/** Bits per second for the pictures. */
internal fun videoBitrate(settings: ConvertSettings, info: VideoInfo): Int {
    val size = settings.videoSize
    // From a quarter of a bit for each pixel, which looks like the original, down to a twentieth of that.
    val perPixel = 0.25 * 0.05.pow(settings.compression / 100.0) * if (settings.video?.codec == VideoCodec.HEVC) 0.6 else 1.0
    val wanted = size.width.toDouble() * size.height * info.frameRate.coerceIn(1f, 60f) * perPixel
    // More than the original has would only make the file larger.
    val limit = if (info.bitrate > 0) info.bitrate.toDouble() else Double.MAX_VALUE
    return minOf(wanted, limit).coerceIn(50_000.0, 150_000_000.0).roundToInt()
}

/** About how large the whole file will be when its [sample] has [sampleSize] bytes. */
internal fun estimateSize(settings: ConvertSettings, info: VideoInfo, sample: VideoSettings, sampleSize: Long): Long {
    val video = settings.video ?: return sampleSize
    val fromSample = sampleSize * video.duration / sample.duration.coerceAtLeast(1)
    if (video.output != VideoOutput.VIDEO) return fromSample
    // Encoders may stay below the bitrate, for example when nothing moves, but not above it for long.
    val bitrate = videoBitrate(settings, info) + if (info.hasSound && !video.mute) AUDIO_BITRATE else 0
    return minOf(fromSample, bitrate * video.duration / 8000)
}

/** When a picture of an animation is shown, in milliseconds. Rounded like this, errors don't add up. */
internal fun animationTime(picture: Int, frameRate: Int): Int = (picture * 1000L / frameRate).toInt()

/** The size with its longest side at most [longest] pixels. */
internal fun IntSize.fitInto(longest: Int): IntSize {
    val scale = longest.toDouble() / maxOf(width, height)
    if (scale >= 1) return this
    return IntSize((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
}

/** Minutes, seconds and hundredths, such as "1:02.50", with hours before them if there are any. */
internal fun formatPosition(time: Long): String {
    val hundredths = (time / 10 % 100).toString().padStart(2, '0')
    val seconds = (time / 1000 % 60).toString().padStart(2, '0')
    val minutes = time / 60_000 % 60
    val hours = time / 3_600_000
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$seconds.$hundredths" else "$minutes:$seconds.$hundredths"
}

private val positionRegex = Regex("""(?:(?:(\d{1,3}):)?(\d{1,3}):)?(\d{1,5})(?:[.,](\d{0,3}))?""")

/** Reads what [formatPosition] writes, and also just seconds. Returns null when it is something else. */
internal fun parsePosition(text: String): Long? {
    val (hours, minutes, seconds, fraction) = positionRegex.matchEntire(text.trim())?.destructured ?: return null
    fun number(digits: String) = digits.toLongOrNull() ?: 0
    return ((number(hours) * 60 + number(minutes)) * 60 + number(seconds)) * 1000 + number(fraction.padEnd(3, '0'))
}
