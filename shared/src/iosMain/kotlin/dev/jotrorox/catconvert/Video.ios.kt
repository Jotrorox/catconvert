@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.jotrorox.catconvert

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.readValue
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
import platform.AVFAudio.AVEncoderBitRateKey
import platform.AVFAudio.AVFormatIDKey
import platform.AVFAudio.AVLinearPCMBitDepthKey
import platform.AVFAudio.AVLinearPCMIsBigEndianKey
import platform.AVFAudio.AVLinearPCMIsFloatKey
import platform.AVFAudio.AVLinearPCMIsNonInterleaved
import platform.AVFAudio.AVNumberOfChannelsKey
import platform.AVFAudio.AVSampleRateKey
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVAssetReader
import platform.AVFoundation.AVAssetReaderAudioMixOutput
import platform.AVFoundation.AVAssetReaderOutput
import platform.AVFoundation.AVAssetReaderStatusFailed
import platform.AVFoundation.AVAssetReaderVideoCompositionOutput
import platform.AVFoundation.AVAssetTrack
import platform.AVFoundation.AVAssetWriter
import platform.AVFoundation.AVAssetWriterInput
import platform.AVFoundation.AVAssetWriterStatusCompleted
import platform.AVFoundation.AVAssetWriterStatusFailed
import platform.AVFoundation.AVFileTypeMPEG4
import platform.AVFoundation.AVMediaCharacteristicContainsHDRVideo
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVMetadataItem
import platform.AVFoundation.AVMutableVideoComposition
import platform.AVFoundation.AVMutableVideoCompositionInstruction
import platform.AVFoundation.AVMutableVideoCompositionLayerInstruction
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.AVURLAssetPreferPreciseDurationAndTimingKey
import platform.AVFoundation.AVVideoAverageBitRateKey
import platform.AVFoundation.AVVideoCodecKey
import platform.AVFoundation.AVVideoCodecTypeH264
import platform.AVFoundation.AVVideoCodecTypeHEVC
import platform.AVFoundation.AVVideoColorPrimariesKey
import platform.AVFoundation.AVVideoColorPrimaries_ITU_R_709_2
import platform.AVFoundation.AVVideoColorPropertiesKey
import platform.AVFoundation.AVVideoComposition
import platform.AVFoundation.AVVideoCompressionPropertiesKey
import platform.AVFoundation.AVVideoExpectedSourceFrameRateKey
import platform.AVFoundation.AVVideoHeightKey
import platform.AVFoundation.AVVideoProfileLevelH264HighAutoLevel
import platform.AVFoundation.AVVideoProfileLevelKey
import platform.AVFoundation.AVVideoTransferFunctionKey
import platform.AVFoundation.AVVideoTransferFunction_ITU_R_709_2
import platform.AVFoundation.AVVideoWidthKey
import platform.AVFoundation.AVVideoYCbCrMatrixKey
import platform.AVFoundation.AVVideoYCbCrMatrix_ITU_R_709_2
import platform.AVFoundation.addMutableTrackWithMediaType
import platform.AVFoundation.commonKey
import platform.AVFoundation.duration
import platform.AVFoundation.estimatedDataRate
import platform.AVFoundation.hasMediaCharacteristic
import platform.AVFoundation.metadata
import platform.AVFoundation.naturalSize
import platform.AVFoundation.nominalFrameRate
import platform.AVFoundation.preferredTransform
import platform.AVFoundation.setColorPrimaries
import platform.AVFoundation.setColorTransferFunction
import platform.AVFoundation.setColorYCbCrMatrix
import platform.AVFoundation.tracksWithMediaType
import platform.CoreAudioTypes.kAudioFormatLinearPCM
import platform.CoreAudioTypes.kAudioFormatMPEG4AAC
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGAffineTransform
import platform.CoreGraphics.CGAffineTransformConcat
import platform.CoreGraphics.CGAffineTransformMake
import platform.CoreGraphics.CGAffineTransformMakeScale
import platform.CoreGraphics.CGAffineTransformMakeTranslation
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectApplyAffineTransform
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMSampleBufferGetImageBuffer
import platform.CoreMedia.CMSampleBufferGetPresentationTimeStamp
import platform.CoreMedia.CMSampleBufferRef
import platform.CoreMedia.CMTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.CoreMedia.CMTimeRangeMake
import platform.CoreMedia.kCMTimePositiveInfinity
import platform.CoreMedia.kCMTimeZero
import platform.CoreVideo.CVPixelBufferGetBaseAddress
import platform.CoreVideo.CVPixelBufferGetBytesPerRow
import platform.CoreVideo.CVPixelBufferLockBaseAddress
import platform.CoreVideo.CVPixelBufferUnlockBaseAddress
import platform.CoreVideo.kCVPixelBufferLock_ReadOnly
import platform.CoreVideo.kCVPixelBufferPixelFormatTypeKey
import platform.CoreVideo.kCVPixelFormatType_32BGRA
import platform.CoreVideo.kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
import platform.Foundation.CFBridgingRelease
import platform.CoreFoundation.CFRetain
import platform.Foundation.NSURL
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.posix.usleep

class VideoException(message: String) : Exception(message)

// Every device with iOS 16 can write both.
actual val writableCodecs: Set<VideoCodec> = VideoCodec.entries.toSet()

actual val videoEncoderName: String = "AVFoundation"

/** A video file and the track with its pictures. */
private class Video(path: String) {
    val asset = AVURLAsset(
        uRL = NSURL.fileURLWithPath(path),
        options = mapOf(AVURLAssetPreferPreciseDurationAndTimingKey to true),
    )
    val track = asset.tracksWithMediaType(AVMediaTypeVideo).firstOrNull() as? AVAssetTrack
        ?: throw VideoException("Not a video")
    val soundTrack = asset.tracksWithMediaType(AVMediaTypeAudio).firstOrNull() as? AVAssetTrack

    /** Turns the pictures upright, with their top left corner at zero. */
    val upright: CValue<CGAffineTransform>
    val size: IntSize

    init {
        val (width, height) = track.naturalSize.useContents { width to height }
        val transform = track.preferredTransform
        CGRectApplyAffineTransform(CGRectMake(0.0, 0.0, width, height), transform).useContents {
            upright = CGAffineTransformConcat(transform, CGAffineTransformMakeTranslation(-origin.x, -origin.y))
            this@Video.size = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt())
        }
        if (size.width <= 0 || size.height <= 0) throw VideoException("Empty pictures")
    }
}

actual fun openVideo(path: String): VideoInfo = autoreleasepool {
    val video = Video(path)
    val duration = (CMTimeGetSeconds(video.asset.duration) * 1000).toLong()
    if (duration <= 0) throw VideoException("Empty video")
    VideoInfo(
        width = video.size.width,
        height = video.size.height,
        duration = duration,
        frameRate = video.track.nominalFrameRate.takeIf { it > 0 } ?: 30f,
        bitrate = video.track.estimatedDataRate.toLong(),
        hasSound = video.soundTrack != null,
        hasLocation = video.asset.metadata.any { (it as AVMetadataItem).isLocation },
        isHdr = video.track.hasMediaCharacteristic(AVMediaCharacteristicContainsHDRVideo),
    )
}

/** There are several places for it, named "location", "loci" and, with a © in front, "xyz". */
private val AVMetadataItem.isLocation: Boolean
    get() {
        val name = "${identifier ?: ""} ${commonKey ?: ""}".lowercase()
        return listOf("location", "loci", "xyz", "gps").any { it in name }
    }

actual fun readVideoPicture(path: String, time: Long): ByteArray = withPicture(path, time, maxSize = null) { image ->
    val size = image.size
    withContext(size.width, size.height, opaque = true) { context ->
        context.draw(image, size.width, size.height)
        context.encode(ImageFormat.PNG, emptyMap())
    }
}

actual fun decodeVideoPicture(path: String, time: Long, edit: Edit, maxSize: Int): ImageBitmap {
    val size = Video(path).size
    val editedSize = edit.size(size.width, size.height)
    val scale = min(1.0, maxSize.toDouble() / max(editedSize.width, editedSize.height))
    return withPicture(path, time, maxSize = ceil(max(size.width, size.height) * scale).toInt()) { image ->
        image.withEdit(edit, size, opaque = true) { context, width, height -> context.toImageBitmap(width, height, opaque = true) }
    }
}

private val CGImageRef.size get() = IntSize(CGImageGetWidth(this).toInt(), CGImageGetHeight(this).toInt())

private fun <T> withPicture(path: String, time: Long, maxSize: Int?, block: (CGImageRef) -> T): T = autoreleasepool {
    val generator = AVAssetImageGenerator(Video(path).asset)
    generator.appliesPreferredTrackTransform = true
    if (maxSize != null) generator.maximumSize = CGSizeMake(maxSize.toDouble(), maxSize.toDouble())
    generator.requestedTimeToleranceBefore = kCMTimeZero.readValue()
    generator.requestedTimeToleranceAfter = kCMTimeZero.readValue()
    var image = generator.copyCGImageAtTime(milliseconds(time), actualTime = null, error = null)
    if (image == null) {
        // The sound can go on after the last picture.
        generator.requestedTimeToleranceBefore = kCMTimePositiveInfinity.readValue()
        image = generator.copyCGImageAtTime(milliseconds(time), actualTime = null, error = null)
    }
    image ?: throw VideoException("Can't read the picture")
    try {
        block(image)
    } finally {
        CGImageRelease(image)
    }
}

internal fun milliseconds(time: Long): CValue<CMTime> = CMTimeMake(time, 1000)

/** Shows a clip with its edit. */
internal fun playedComposition(clip: VideoClip): AVVideoComposition {
    val video = Video(clip.path)
    val frameRate = video.track.nominalFrameRate.takeIf { it > 0 } ?: 30f
    return composition(video, clip.edit, clip.size, frameRate, keepTimes = true)
}

/** Turns, mirrors, crops and scales the pictures of [video] to [size], with the colours of normal videos. */
private fun composition(video: Video, edit: Edit, size: IntSize, frameRate: Float, keepTimes: Boolean): AVVideoComposition {
    var transform = video.upright
    fun add(next: CValue<CGAffineTransform>) {
        transform = CGAffineTransformConcat(transform, next)
    }
    val width = video.size.width.toDouble()
    val height = video.size.height.toDouble()
    // The origin is at the top left here.
    when (edit.turns) {
        1 -> add(CGAffineTransformMake(0.0, 1.0, -1.0, 0.0, height, 0.0))
        2 -> add(CGAffineTransformMake(-1.0, 0.0, 0.0, -1.0, width, height))
        3 -> add(CGAffineTransformMake(0.0, -1.0, 1.0, 0.0, 0.0, width))
    }
    val turned = edit.turnedSize(video.size.width, video.size.height)
    if (edit.mirrored) add(CGAffineTransformMake(-1.0, 0.0, 0.0, 1.0, turned.width.toDouble(), 0.0))
    edit.crop?.let { add(CGAffineTransformMakeTranslation(-it.left.toDouble(), -it.top.toDouble())) }
    val edited = edit.size(video.size.width, video.size.height)
    add(CGAffineTransformMakeScale(size.width.toDouble() / edited.width, size.height.toDouble() / edited.height))

    val layer = AVMutableVideoCompositionLayerInstruction.videoCompositionLayerInstructionWithAssetTrack(video.track)
    layer.setTransform(transform, atTime = kCMTimeZero.readValue())
    val instruction = AVMutableVideoCompositionInstruction()
    instruction.setTimeRange(CMTimeRangeMake(kCMTimeZero.readValue(), video.asset.duration))
    instruction.setLayerInstructions(listOf(layer))
    return AVMutableVideoComposition().apply {
        setInstructions(listOf(instruction))
        setRenderSize(CGSizeMake(size.width.toDouble(), size.height.toDouble()))
        setFrameDuration(CMTimeMakeWithSeconds(1.0 / frameRate, 600_000))
        if (keepTimes) setSourceTrackIDForFrameTiming(video.track.trackID)
        setColorPrimaries(AVVideoColorPrimaries_ITU_R_709_2)
        setColorTransferFunction(AVVideoTransferFunction_ITU_R_709_2)
        setColorYCbCrMatrix(AVVideoYCbCrMatrix_ITU_R_709_2)
    }
}

private fun pictureOutput(video: Video, composition: AVVideoComposition, pixelFormat: UInt): AVAssetReaderVideoCompositionOutput {
    val key = CFBridgingRelease(CFRetain(kCVPixelBufferPixelFormatTypeKey)) as String
    return AVAssetReaderVideoCompositionOutput(listOf(video.track), mapOf(key to pixelFormat)).apply {
        setVideoComposition(composition)
        alwaysCopiesSampleData = false
    }
}

private fun reader(video: Video, part: VideoSettings, outputs: List<AVAssetReaderOutput>): AVAssetReader {
    val reader = AVAssetReader(video.asset, error = null)
    reader.timeRange = CMTimeRangeMake(milliseconds(part.start), milliseconds(part.duration))
    for (output in outputs) {
        if (!reader.canAddOutput(output)) throw VideoException("Can't read the video")
        reader.addOutput(output)
    }
    if (!reader.startReading()) throw VideoException("Can't read the video: ${reader.error}")
    return reader
}

/** What one track of the original goes through on its way to the new file. */
private class Pipe(val output: AVAssetReaderOutput, val input: AVAssetWriterInput) {
    var isDone = false

    /** Moves the next sample and returns its time in seconds, or null after the last one. */
    fun moveNext(): Double? {
        val sample = output.copyNextSampleBuffer()
        if (sample == null) {
            input.markAsFinished()
            isDone = true
            return null
        }
        try {
            if (!input.appendSampleBuffer(sample)) throw VideoException("Can't write the video")
            return CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sample))
        } finally {
            CFRelease(sample)
        }
    }
}

/** Blocks. See [Device.encodeVideo]. */
internal fun writeVideo(
    path: String,
    info: VideoInfo,
    settings: ConvertSettings,
    output: String,
    onProgress: (Float) -> Unit,
    checkCancelled: () -> Unit,
) = autoreleasepool {
    val part = checkNotNull(settings.video)
    val video = Video(path)
    val size = settings.videoSize
    val pictures = Pipe(
        pictureOutput(
            video,
            composition(video, settings.edit, size, info.frameRate, keepTimes = true),
            kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange,
        ),
        AVAssetWriterInput(AVMediaTypeVideo, videoFormat(size, settings, info)),
    )
    val sound = video.soundTrack?.takeIf { !part.mute }?.let {
        Pipe(
            AVAssetReaderAudioMixOutput(listOf(it), rawSoundFormat),
            AVAssetWriterInput(AVMediaTypeAudio, soundFormat),
        )
    }
    val pipes = listOfNotNull(pictures, sound)

    files.removeItemAtPath(output, error = null) // From a try that was interrupted.
    val writer = AVAssetWriter(NSURL.fileURLWithPath(output), AVFileTypeMPEG4, error = null)
    writer.shouldOptimizeForNetworkUse = true
    if (settings.keepMetadata) {
        writer.metadata = video.asset.metadata.filter { settings.keepLocation || !(it as AVMetadataItem).isLocation }
    }
    for (pipe in pipes) {
        pipe.input.expectsMediaDataInRealTime = false
        if (!writer.canAddInput(pipe.input)) throw VideoException("Can't write a video like this")
        writer.addInput(pipe.input)
    }
    val reader = reader(video, part, pipes.map { it.output })
    var isComplete = false
    try {
        if (!writer.startWriting()) throw VideoException("Can't write the video: ${writer.error}")
        writer.startSessionAtSourceTime(milliseconds(part.start))
        var lastPercent = 0
        while (pipes.any { !it.isDone }) {
            checkCancelled()
            // Each input only takes a few samples more than the other ones have.
            val ready = pipes.filter { !it.isDone && it.input.readyForMoreMediaData }
            if (ready.isEmpty()) {
                if (writer.status == AVAssetWriterStatusFailed) throw VideoException("Can't write the video: ${writer.error}")
                usleep(2_000u)
            }
            for (pipe in ready) {
                val time = autoreleasepool { pipe.moveNext() }
                if (pipe !== pictures || time == null) continue
                val percent = ((time * 1000 - part.start) * 100 / part.duration).toInt().coerceIn(0, 100)
                if (percent > lastPercent) onProgress(percent / 100f)
                lastPercent = max(percent, lastPercent)
            }
        }
        if (reader.status == AVAssetReaderStatusFailed) throw VideoException("Can't read the video: ${reader.error}")
        val finished = dispatch_semaphore_create(0)
        writer.finishWritingWithCompletionHandler { dispatch_semaphore_signal(finished) }
        dispatch_semaphore_wait(finished, DISPATCH_TIME_FOREVER)
        if (writer.status != AVAssetWriterStatusCompleted) throw VideoException("Can't write the video: ${writer.error}")
        isComplete = true
    } finally {
        reader.cancelReading()
        if (!isComplete) writer.cancelWriting()
    }
}

private fun videoFormat(size: IntSize, settings: ConvertSettings, info: VideoInfo): Map<Any?, Any?> {
    val isHevc = settings.video?.codec == VideoCodec.HEVC
    return mapOf(
        AVVideoCodecKey to if (isHevc) AVVideoCodecTypeHEVC else AVVideoCodecTypeH264,
        AVVideoWidthKey to size.width,
        AVVideoHeightKey to size.height,
        AVVideoColorPropertiesKey to mapOf<Any?, Any?>(
            AVVideoColorPrimariesKey to AVVideoColorPrimaries_ITU_R_709_2,
            AVVideoTransferFunctionKey to AVVideoTransferFunction_ITU_R_709_2,
            AVVideoYCbCrMatrixKey to AVVideoYCbCrMatrix_ITU_R_709_2,
        ),
        AVVideoCompressionPropertiesKey to buildMap<Any?, Any?> {
            put(AVVideoAverageBitRateKey, videoBitrate(settings, info))
            put(AVVideoExpectedSourceFrameRateKey, info.frameRate.roundToInt().coerceAtLeast(1))
            if (!isHevc) put(AVVideoProfileLevelKey, AVVideoProfileLevelH264HighAutoLevel)
        },
    )
}

private val rawSoundFormat: Map<Any?, *> = mapOf(
    AVFormatIDKey to kAudioFormatLinearPCM,
    AVSampleRateKey to 44_100,
    AVNumberOfChannelsKey to 2,
    AVLinearPCMBitDepthKey to 16,
    AVLinearPCMIsFloatKey to false,
    AVLinearPCMIsBigEndianKey to false,
    AVLinearPCMIsNonInterleaved to false,
)

private val soundFormat: Map<Any?, *> = mapOf(
    AVFormatIDKey to kAudioFormatMPEG4AAC,
    AVSampleRateKey to 44_100,
    AVNumberOfChannelsKey to 2,
    AVEncoderBitRateKey to AUDIO_BITRATE,
)

/** Blocks. See [Device.encodeAnimation]. */
internal fun writeAnimation(
    path: String,
    settings: ConvertSettings,
    onProgress: (Float) -> Unit,
    checkCancelled: () -> Unit,
): ByteArray = autoreleasepool {
    val part = checkNotNull(settings.video)
    val video = Video(path)
    val size = IntSize(settings.width, settings.height)
    val pictures = pictureOutput(
        video,
        composition(video, settings.edit, size, part.frameRate.toFloat(), keepTimes = false),
        kCVPixelFormatType_32BGRA,
    )
    val metadata = if (settings.format.hasMetadata) null.outputMetadata(settings) else emptyMap()
    val total = max(1, (part.duration * part.frameRate / 1000).toInt())
    AnimationEncoder(settings, plays = 0, metadata).use { encoder ->
        val reader = reader(video, part, listOf(pictures))
        try {
            // A picture only comes when the video has a new one, so each is shown until the time of the next.
            var last: CMSampleBufferRef? = null
            var lastIndex = 0
            fun writeLast(until: Int) = last?.let {
                val duration = animationTime(until, part.frameRate) - animationTime(lastIndex, part.frameRate)
                autoreleasepool { encoder.write(it, duration) }
            }
            try {
                while (true) {
                    checkCancelled()
                    val sample = pictures.copyNextSampleBuffer() ?: break
                    val time = CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sample)) - part.start / 1000.0
                    // An animation can't start with nothing.
                    val index = if (last == null) 0 else (time * part.frameRate).roundToInt()
                    if (last != null && index <= lastIndex) {
                        CFRelease(sample)
                        continue
                    }
                    writeLast(until = index)
                    last?.let { CFRelease(it) }
                    last = sample
                    lastIndex = index
                    onProgress(min(1f, index.toFloat() / total))
                }
                if (last == null) throw VideoException("There are no pictures in this part of the video")
                writeLast(until = max(lastIndex + 1, total))
            } finally {
                last?.let { CFRelease(it) }
            }
            if (reader.status == AVAssetReaderStatusFailed) throw VideoException("Can't read the video: ${reader.error}")
        } finally {
            reader.cancelReading()
        }
        encoder.finish()
    }
}

private fun AnimationEncoder.write(sample: CMSampleBufferRef, duration: Int) {
    val pixels = CMSampleBufferGetImageBuffer(sample) ?: return
    CVPixelBufferLockBaseAddress(pixels, kCVPixelBufferLock_ReadOnly)
    try {
        val address: CPointer<UByteVar> = CVPixelBufferGetBaseAddress(pixels)?.reinterpret()
            ?: throw VideoException("Can't read the picture")
        write(address, CVPixelBufferGetBytesPerRow(pixels), duration)
    } finally {
        CVPixelBufferUnlockBaseAddress(pixels, kCVPixelBufferLock_ReadOnly)
    }
}
