package dev.jotrorox.catconvert

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.opengl.GLES20
import android.os.Build
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.Clock
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.MdtaMetadataEntry
import androidx.media3.container.Mp4LocationData
import androidx.media3.container.XmpData
import androidx.media3.effect.Crop
import androidx.media3.effect.GlEffect
import androidx.media3.effect.PassthroughShaderProgram
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.transformer.AssetLoader
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExperimentalAnalyzerModeFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import dev.jotrorox.catconvert.codecs.AnimationEncoder
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

actual val writableCodecs: Set<VideoCodec> by lazy {
    val types = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .filter { it.isEncoder }
        .flatMap { it.supportedTypes.toList() }
    VideoCodec.entries.filter { codec -> types.any { it.equals(codec.mimeType, ignoreCase = true) } }.toSet()
}

actual val videoEncoderName: String = "Android"

private fun <T> withRetriever(path: String, block: MediaMetadataRetriever.() -> T): T {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(path)
        return retriever.block()
    } finally {
        retriever.release()
    }
}

/** The tracks of a video. */
private fun readTracks(path: String): List<MediaFormat> {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(path)
        return List(extractor.trackCount) { extractor.getTrackFormat(it) }
    } finally {
        extractor.release()
    }
}

private fun MediaFormat.isA(type: String): Boolean = getString(MediaFormat.KEY_MIME).orEmpty().startsWith(type)

private fun MediaFormat.integer(key: String): Int? = if (containsKey(key)) getInteger(key) else null

actual fun openVideo(path: String): VideoInfo {
    val tracks = readTracks(path)
    val track = tracks.find { it.isA("video/") } ?: throw IOException("Not a video")
    val sound = tracks.find { it.isA("audio/") }
    return withRetriever(path) {
        fun number(key: Int): Long = extractMetadata(key)?.toLongOrNull() ?: 0
        val width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
        val height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
        val duration = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
        if (width <= 0 || height <= 0 || duration <= 0) throw IOException("Empty video")
        val isTurned = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0L
        val pictures = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.P -> 0
            else -> number(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
        }
        val frameRate = if (pictures > 0) pictures * 1000f / duration else track.integer(MediaFormat.KEY_FRAME_RATE)?.toFloat()
        val transfer = track.integer(MediaFormat.KEY_COLOR_TRANSFER)
        // This is for the whole file.
        val bitrate = number(MediaMetadataRetriever.METADATA_KEY_BITRATE) - (sound?.integer(MediaFormat.KEY_BIT_RATE) ?: 0)
        VideoInfo(
            width = if (isTurned) height else width,
            height = if (isTurned) width else height,
            duration = duration,
            frameRate = frameRate?.takeIf { it > 0 } ?: 30f,
            bitrate = max(0, bitrate),
            hasSound = sound != null,
            hasLocation = extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION) != null,
            isHdr = transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG,
        )
    }
}

actual fun readVideoPicture(path: String, time: Long): ByteArray =
    readBitmap(path, time).toSrgb().compress(Bitmap.CompressFormat.PNG, 100)

actual fun decodeVideoPicture(path: String, time: Long, edit: Edit, maxSize: Int): ImageBitmap {
    val size = openVideo(path).run { IntSize(width, height) }
    val editedSize = edit.size(size.width, size.height)
    val scale = min(1.0, maxSize.toDouble() / max(editedSize.width, editedSize.height))
    val longest = (max(size.width, size.height) * scale).roundToInt().coerceAtLeast(1)
    return readBitmap(path, time, longest).toSrgb().preview(size, edit)
}

/** The upright picture shown at [time], shrunk to [maxSize] where Android can do that right away. */
private fun readBitmap(path: String, time: Long, maxSize: Int? = null): Bitmap = withRetriever(path) {
    fun read(option: Int): Bitmap? = when {
        maxSize == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1 -> getFrameAtTime(time * 1000, option)
        else -> getScaledFrameAtTime(time * 1000, option, maxSize, maxSize)
    }
    // Close to the end, some devices only find the pictures that don't depend on others.
    read(MediaMetadataRetriever.OPTION_CLOSEST)
        ?: read(MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        ?: throw IOException("Can't read the picture")
}

/** See [Device.encodeVideo]. */
@OptIn(UnstableApi::class)
internal suspend fun Context.writeVideo(
    path: String,
    info: VideoInfo,
    settings: ConvertSettings,
    output: String,
    onProgress: (Float) -> Unit,
) = withDecoders { decoders ->
    val video = checkNotNull(settings.video)
    val bitrate = VideoEncoderSettings.Builder().setBitrate(videoBitrate(settings, info)).build()
    // Reserving space at the start for the index would add hundreds of kilobytes to every file.
    val muxer = InAppMp4Muxer.Factory { it.retainAll { entry -> settings.keeps(entry) } }
        .setAttemptStreamableOutputEnabled(false)
    val transformer = Transformer.Builder(this)
        .setLooper(mainLooper)
        .setAssetLoaderFactory(decoders)
        .setVideoMimeType(video.codec.mimeType)
        .setAudioMimeType("audio/mp4a-latm")
        .setEncoderFactory(DefaultEncoderFactory.Builder(this).setRequestedVideoEncoderSettings(bitrate).build())
        .setMuxerFactory(muxer)
        .build()
    val hasSound = info.hasSound && !video.mute
    transformer.run(composition(path, info, video, hasSound, edits(settings, info, settings.videoSize)), output, onProgress)
}

/**
 * Tries again with the decoders that are part of Android when the one of the device's hardware fails. That one can be in
 * use by another app, or not cope with a video.
 */
@OptIn(UnstableApi::class)
private suspend fun <T> Context.withDecoders(block: suspend (AssetLoader.Factory) -> T): T {
    fun decoders(selector: MediaCodecSelector): AssetLoader.Factory {
        val factory = DefaultDecoderFactory.Builder(this).setEnableDecoderFallback(true).setMediaCodecSelector(selector).build()
        return DefaultAssetLoaderFactory(this, factory, Clock.DEFAULT, null)
    }
    return try {
        block(decoders(MediaCodecSelector.DEFAULT))
    } catch (e: ExportException) {
        val isDecoder = e.errorCode == ExportException.ERROR_CODE_DECODING_FAILED ||
            e.errorCode == ExportException.ERROR_CODE_DECODER_INIT_FAILED
        if (!isDecoder) throw e
        block(decoders(MediaCodecSelector.PREFER_SOFTWARE))
    }
}

/** Media3 copies everything it knows from the original, also the location. The rotation is not part of this. */
@OptIn(UnstableApi::class)
private fun ConvertSettings.keeps(entry: Metadata.Entry): Boolean = keepMetadata && (keepLocation || !entry.isLocation)

@OptIn(UnstableApi::class)
private val Metadata.Entry.isLocation: Boolean
    get() = when (this) {
        is Mp4LocationData -> true
        is MdtaMetadataEntry -> "location" in key.lowercase()
        // It can say anything.
        is XmpData -> true
        else -> false
    }

@OptIn(UnstableApi::class)
private fun composition(
    path: String,
    info: VideoInfo,
    part: VideoSettings,
    hasSound: Boolean,
    effects: List<Effect>,
): Composition {
    val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(part.start)
    // Up to the end, the sound can be longer than the pictures.
    if (part.end < info.duration) clip.setEndPositionMs(part.end)
    val media = MediaItem.Builder().setUri(android.net.Uri.fromFile(File(path))).setClippingConfiguration(clip.build()).build()
    val items = listOf(EditedMediaItem.Builder(media).setRemoveAudio(!hasSound).setEffects(Effects(emptyList(), effects)).build())
    val sequence = when {
        hasSound -> EditedMediaItemSequence.withAudioAndVideoFrom(items)
        else -> EditedMediaItemSequence.withVideoFrom(items)
    }
    return Composition.Builder(sequence).apply {
        if (info.isHdr) {
            setHdrMode(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
                } else {
                    Composition.HDR_MODE_EXPERIMENTAL_FORCE_INTERPRET_HDR_AS_SDR
                },
            )
        }
    }.build()
}

/** Turns, mirrors, crops and scales the upright pictures to [size]. */
@OptIn(UnstableApi::class)
private fun edits(settings: ConvertSettings, info: VideoInfo, size: IntSize): List<Effect> = buildList {
    val edit = settings.edit
    // Media3 turns the other way round.
    if (edit.turns != 0) add(ScaleAndRotateTransformation.Builder().setRotationDegrees(360f - 90 * edit.turns).build())
    if (edit.mirrored) add(ScaleAndRotateTransformation.Builder().setScale(-1f, 1f).build())
    val turned = edit.turnedSize(info.width, info.height)
    edit.crop?.let {
        // From -1 at the left and the bottom to 1.
        fun x(pixels: Int) = 2f * pixels / turned.width - 1
        fun y(pixels: Int) = 1 - 2f * pixels / turned.height
        add(Crop(x(it.left), x(it.right), y(it.bottom), y(it.top)))
    }
    val edited = edit.size(info.width, info.height)
    val presentation = Presentation.createForWidthAndHeight(size.width, size.height, Presentation.LAYOUT_STRETCH_TO_FIT)
    // Without this, thin lines flicker in small pictures.
    val isMuchSmaller = size.width * 2 <= edited.width || size.height * 2 <= edited.height
    add(if (isMuchSmaller) presentation.copyWithTextureMinFilter(C.TEXTURE_MIN_FILTER_LINEAR_MIPMAP_LINEAR) else presentation)
}

/** Runs until everything is done. Throws when that fails. */
@OptIn(UnstableApi::class)
private suspend fun Transformer.run(composition: Composition, output: String, onProgress: (Float) -> Unit) =
    withContext(Dispatchers.Main) {
        val end = CompletableDeferred<Unit>()
        addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                end.complete(Unit)
            }

            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                end.completeExceptionally(exportException)
            }
        })
        val watcher = launch {
            val holder = ProgressHolder()
            while (true) {
                delay(200)
                if (getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
            }
        }
        try {
            start(composition, output)
            end.await()
        } finally {
            watcher.cancel()
            cancel() // Does nothing after the end.
        }
    }

/** See [Device.encodeAnimation]. */
@OptIn(UnstableApi::class)
internal suspend fun Context.writeAnimation(
    path: String,
    info: VideoInfo,
    settings: ConvertSettings,
    onProgress: (Float) -> Unit,
): ByteArray = withDecoders { decoders ->
    val part = checkNotNull(settings.video)
    val size = IntSize(settings.width, settings.height)
    withContext(Dispatchers.Default) {
        AnimationWriter(newAnimationEncoder(settings, plays = 0, animationExif(settings)), size, part).use { writer ->
            // OpenGL hands over the lowest row first.
            val flip = ScaleAndRotateTransformation.Builder().setScale(1f, -1f).build()
            val effects = edits(settings, info, size) + flip + GlEffect { _, _ -> writer.shader() }
            val analyzer = ExperimentalAnalyzerModeFactory.buildAnalyzer(
                this@writeAnimation,
                Transformer.Builder(this@writeAnimation).setLooper(mainLooper).setAssetLoaderFactory(decoders).build(),
            )
            // Nothing is written here, but it wants a name.
            val nothing = File.createTempFile("animation", null, cacheDir)
            try {
                analyzer.run(composition(path, info, part, hasSound = false, effects), nothing.path, onProgress)
            } finally {
                nothing.delete()
            }
            ensureActive()
            writer.finish()
        }
    }
}

/**
 * Takes the pictures of a video that an animation needs. They come on a thread of Media3, which can still be busy when
 * the conversion is cancelled.
 */
@OptIn(UnstableApi::class)
private class AnimationWriter(
    private val encoder: AnimationEncoder,
    private val size: IntSize,
    private val part: VideoSettings,
) : AutoCloseable {
    private val buffer = ByteBuffer.allocateDirect(size.width * size.height * 4).order(ByteOrder.nativeOrder())
    private var isClosed = false

    /** The last picture. How long it is shown depends on the next one. */
    private var bitmap = newBitmap()
    private var spare = newBitmap()
    private var bitmapIndex = -1

    private fun newBitmap() =
        Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888).apply { setHasAlpha(false) }

    fun shader() = object : PassthroughShaderProgram() {
        override fun queueInputFrame(glObjectsProvider: GlObjectsProvider, inputTexture: GlTextureInfo, presentationTimeUs: Long) {
            try {
                add(inputTexture, presentationTimeUs)
            } catch (e: Exception) {
                onError(VideoFrameProcessingException(e))
            }
            super.queueInputFrame(glObjectsProvider, inputTexture, presentationTimeUs)
        }
    }

    @Synchronized
    private fun add(texture: GlTextureInfo, time: Long) {
        if (isClosed) return
        // The first picture of the video in each step of the animation, give or take a rounded millisecond.
        val index = ((time.coerceAtLeast(0) + 1000) * part.frameRate / 1_000_000).toInt()
        if (index <= bitmapIndex) return
        val target = spare
        read(texture, target)
        writeLast(until = index)
        spare = bitmap
        bitmap = target
        // An animation can't start with nothing.
        bitmapIndex = if (bitmapIndex < 0) 0 else index
    }

    private fun read(texture: GlTextureInfo, bitmap: Bitmap) {
        if (texture.width != size.width || texture.height != size.height) throw IOException("Unexpected size")
        val isUnset = texture.fboId == C.INDEX_UNSET
        val frameBuffer = if (isUnset) GlUtil.createFboForTexture(texture.texId) else texture.fboId
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frameBuffer)
        buffer.rewind()
        GLES20.glReadPixels(0, 0, size.width, size.height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
        GlUtil.checkGlError()
        if (isUnset) GlUtil.deleteFbo(frameBuffer)
        buffer.rewind()
        bitmap.copyPixelsFromBuffer(buffer)
    }

    private fun writeLast(until: Int) {
        if (bitmapIndex < 0) return
        encoder.write(bitmap, animationTime(until, part.frameRate) - animationTime(bitmapIndex, part.frameRate))
    }

    @Synchronized
    fun finish(): ByteArray {
        if (bitmapIndex < 0) throw IOException("There are no pictures in this part of the video")
        writeLast(until = max(bitmapIndex + 1, (part.duration * part.frameRate / 1000).toInt()))
        return encoder.finish()
    }

    @Synchronized
    override fun close() {
        isClosed = true
        encoder.close()
    }
}
