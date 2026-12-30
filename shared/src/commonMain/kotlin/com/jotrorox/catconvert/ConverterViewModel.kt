package com.jotrorox.catconvert

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab { SETTINGS, HOME, HISTORY }

enum class Message { FIT_FAILED, OPEN_FAILED, SOME_OPEN_FAILED, VIDEOS_LEFT_OUT, CONVERT_FAILED, SOME_CONVERT_FAILED, SAVE_FAILED }

/** Work on several photos: the one being worked on, counted from 1, and how many there are. */
data class Progress(
    val current: Int,
    val total: Int,
    /** How much of the current one is done, from 0 to 1. Only known for videos. */
    val part: Float = 0f,
) {
    val fraction: Float get() = (current - 1 + part) / total
}

/** Converted files for the system to save, or to share when [target] is null. */
class Export(
    val target: SaveTarget?,
    val files: List<OutputFile>,
    /** What to delete when the system is done, or null for files that stay in the history. */
    val folder: String?,
)

/** An entry of the history on screen. */
class OpenedEntry(
    val entry: HistoryEntry,
    /** Null when it wasn't kept, or still loads. */
    val original: Picture? = null,
    /** Null while it loads. */
    val result: Picture? = null,
    /** The result, if it is a video. */
    val clip: VideoClip? = null,
)

class ConverterViewModel(private val storage: Storage, private val device: Device) : ViewModel() {
    var tab by mutableStateOf(Tab.HOME)

    private var saved by mutableStateOf(storage.load())
    val history: List<HistoryEntry> get() = saved.history
    var level by mutableStateOf(saved.level)
        private set
    val isBeginner: Boolean get() = level == Level.BEGINNER
    var quickKilobytes by mutableStateOf(DEFAULT_KILOBYTES)
        private set
    /** Null picks the format separately for each photo in the current selection. */
    var quickFormat by mutableStateOf<ImageFormat?>(null)
        private set
    var videoPreset by mutableStateOf(VideoPreset.MEDIUM)
        private set
    private var quickMute = false

    fun chooseLevel(new: Level) {
        if (level == new || exporting != null || export != null) return
        level = new
        save { copy(level = new) }
        if (photo != null) load()
    }

    private fun Photo.beginnerSettings() = quickSettings(videoPreset, quickMute, quickFormat)

    fun chooseFormat(format: ImageFormat?) {
        val photo = photo ?: return
        if (!isBeginner || photo.video != null || exporting != null || quickFormat == format) return
        if (format != null && format !in writableFormats) return
        quickFormat = format
        quickSettings = photo.beginnerSettings()
        if (source != null) convert()
    }

    fun chooseSize(kilobytes: Int) {
        val photo = photo ?: return
        if (!isBeginner || photo.video != null || exporting != null) return
        val size = kilobytes.coerceIn(IMAGE_SIZE_RANGE)
        if (quickKilobytes == size) return
        quickKilobytes = size
        // Always start at the original resolution, even after dragging to a smaller limit.
        quickSettings = photo.beginnerSettings()
        if (source != null) convert(wait = true)
    }

    fun chooseVideoPreset(new: VideoPreset) {
        if (videoPreset == new) return
        videoPreset = new
        quickSettings = photo?.beginnerSettings()
        if (source != null) convert()
    }

    /** Apply a custom fit once, leaving the resulting dimensions and compression editable. */
    fun fitToSize(kilobytes: Int, minimumQuality: Int, allowResize: Boolean) {
        if (isBeginner || isBatch || photo?.video != null || isConverting || kilobytes <= 0) return
        convert(limit = SizeLimit(kilobytes * 1000L, allowResize, minimumQuality.coerceIn(1, 100)))
    }

    /** Null follows the system. */
    val darkMode: Boolean? get() = saved.darkMode

    var message by mutableStateOf<Message?>(null)

    var photos by mutableStateOf<List<Photo>>(emptyList())
        private set
    private var selectedId by mutableStateOf(-1)

    /** The photo on screen. Its settings also apply to the others, except for its name and edit. */
    val photo: Photo? get() = photos.find { it.id == selectedId }
    val isBatch: Boolean get() = photos.size > 1

    /** Set while photos are being read. */
    var opening by mutableStateOf<Progress?>(null)
        private set

    // Keep an unfinished professional conversion intact when switching levels.
    private var manualSettings by mutableStateOf<ConvertSettings?>(null)
    private var quickSettings by mutableStateOf<ConvertSettings?>(null)
    val settings: ConvertSettings? get() = if (isBeginner) quickSettings else manualSettings

    /** The size of every photo in a batch, in percent. 0 stands for an empty field. */
    var scale by mutableStateOf(100)
        private set
    var saveTarget by mutableStateOf(saved.saveTarget.takeIf { it in saveTargets } ?: saveTargets.first())

    /** [photo] with its edit applied, or null while it loads. */
    var original by mutableStateOf<Picture?>(null)
        private set

    /** The last known picture of a video, for as long as [original] loads another one. */
    var videoPreview by mutableStateOf<ImageBitmap?>(null)
        private set

    /** What the settings keep of an open video, as it will look and sound. Null for photos. */
    val clip: VideoClip?
        get() {
            val photo = photo?.takeIf { it.video != null } ?: return null
            val video = settings?.video ?: return null
            // A photo can come from anywhere in the video.
            val isPhoto = video.output == VideoOutput.PHOTO
            return VideoClip(
                path = photo.path,
                size = photo.editedSize,
                start = if (isPhoto) 0 else video.start,
                end = if (isPhoto) photo.video!!.duration else video.end,
                edit = photo.edit,
                isMuted = video.mute || video.output == VideoOutput.ANIMATION,
            )
        }

    /** [photo] converted with the current settings, exactly as it will be saved. Of a video, only a moment. */
    var result by mutableStateOf<Picture?>(null)
        private set
    var isConverting by mutableStateOf(false)
        private set
    var conversionFailed by mutableStateOf(false)
        private set

    /** Set while photos are being converted to files. */
    var exporting by mutableStateOf<Progress?>(null)
        private set

    /** Files handed to the system, until it has saved them. */
    var export by mutableStateOf<Export?>(null)
        private set
    private var startedExport: Export? = null

    var isCropping by mutableStateOf(false)
        private set

    /** Whether the comparison of [original] and [result] fills the screen. */
    var isComparing by mutableStateOf(false)

    /** Set while an entry of the history is on screen instead of the list. */
    var openedEntry by mutableStateOf<OpenedEntry?>(null)
        private set
    private var entryJob: Job? = null
    private val thumbnails = mutableMapOf<Int, ImageBitmap>()

    /** [photo] without its edit, for the crop screen. */
    var cropImage by mutableStateOf<ImageBitmap?>(null)
        private set

    // One job at a time: a cancelled one may still hold a full-size bitmap.
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private var openJob: Job? = null
    private var loadJob: Job? = null
    private var conversion: Job? = null
    private var exportJob: Job? = null
    private var cropJob: Job? = null

    private var source: SourceImage? = null
    private var photoFolder: String? = null
    private var sharedFolder: String? = null
    private var nextPhotoId = 0

    init {
        // What is left when the app was stopped while it added to the history.
        val known = history.mapNotNull { it.folder }
        for (folder in listFolder(storage.historyFolder) - known.toSet()) deleteFolder("${storage.historyFolder}/$folder")
    }

    fun open(images: List<IncomingImage>) = open(images, again = null)

    /** Opens the images. With [again], there is only one, which gets the edit, name and settings it had then. */
    private fun open(images: List<IncomingImage>, again: HistoryEntry?) {
        if (images.isEmpty()) return
        close()
        // A video has settings of its own, so it is always the only one.
        val photos = images.filter { !it.isVideo }.ifEmpty { images.take(1) }
        if (photos.size < images.size) message = Message.VIDEOS_LEFT_OUT
        read(photos, again)
    }

    private fun read(images: List<IncomingImage>, again: HistoryEntry?) {
        tab = Tab.HOME
        opening = Progress(1, images.size)
        openJob = viewModelScope.launch {
            val opened = mutableListOf<Photo>()
            try {
                val folder = storage.newFolder().also { photoFolder = it }
                images.forEachIndexed { index, image ->
                    opening = Progress(index + 1, images.size)
                    // The name comes from another app, so it is not used as a path.
                    attempt {
                        readPhoto(image, index + 1, "$folder/$index" + if (image.isVideo) VIDEO_EXTENSION else "")
                    }?.let { opened += it }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No folder, for example on a full disk: nothing was opened.
            }
            opening = null
            if (opened.size < images.size) {
                message = if (opened.isEmpty()) Message.OPEN_FAILED else Message.SOME_OPEN_FAILED
            }
            val first = opened.firstOrNull() ?: return@launch close()
            photos = opened
            selectedId = first.id
            val old = again?.settings
            if (old != null) {
                changePhoto { copy(edit = old.edit, customName = again.name.substringBeforeLast('.')) }
                manualSettings = old.copy(
                    format = if (old.format in writableFormats) old.format else ImageFormat.JPG,
                    video = old.video?.run { copy(codec = codec.orWritable()) },
                )
                return@launch load(newThumbnail = old.edit != Edit())
            }
            val video = first.video?.let {
                VideoSettings(
                    codec = saved.videoCodec.orWritable(),
                    end = it.duration,
                    frameRate = saved.animationFrameRate,
                )
            }
            manualSettings = ConvertSettings(
                format = savedFormat,
                compression = saved.compression.coerceIn(0, 100),
                lossless = saved.lossless,
                effort = saved.effort,
                width = first.width,
                height = first.height,
                scaling = saved.scaling,
                keepMetadata = saved.keepMetadata,
                video = video,
            ).withOutput(saved.videoOutput, IntSize(first.width, first.height))
            load()
        }
    }

    private val savedFormat: ImageFormat get() = saved.format.takeIf { it in writableFormats } ?: ImageFormat.JPG

    private fun VideoCodec.orWritable() = if (this in writableCodecs) this else VideoCodec.H264

    /** These settings for another output, with the size and format that suit it. Does nothing for photos. */
    private fun ConvertSettings.withOutput(output: VideoOutput, original: IntSize): ConvertSettings {
        val video = video ?: return this
        if (video.output == output) return this
        val isAnimation = output == VideoOutput.ANIMATION
        val size = if (isAnimation) original.fitInto(ANIMATION_SIZE) else original
        return copy(
            format = when {
                isAnimation -> saved.animationFormat.takeIf { it.animated } ?: ImageFormat.GIF
                video.output == VideoOutput.ANIMATION -> savedFormat
                else -> format
            },
            width = size.width,
            height = size.height,
            stretch = false,
            video = video.copy(
                output = output,
                // A photo can come from outside of the part that is kept.
                position = if (output == VideoOutput.PHOTO) video.position else video.position.coerceIn(video.start, video.end),
            ),
        )
    }

    fun setOutput(output: VideoOutput) = resize { size -> withOutput(output, size) }

    /** Keeps only this part of the video, in milliseconds, and shows the end of it that has moved. */
    fun trim(start: Long, end: Long) = updateVideo { info ->
        val shortest = minOf(MIN_DURATION, info.duration)
        if (start != this.start) {
            val new = start.coerceIn(0, this.end - shortest)
            copy(start = new, position = new)
        } else {
            val new = end.coerceIn(this.start + shortest, info.duration)
            copy(end = new, position = new)
        }
    }

    fun setPosition(time: Long) = updateVideo { info -> copy(position = time.coerceIn(0, info.duration)) }

    fun setMute(mute: Boolean) {
        if (isBeginner) quickMute = mute
        updateVideo { copy(mute = mute) }
    }

    private fun updateVideo(change: VideoSettings.(VideoInfo) -> VideoSettings) {
        val settings = settings ?: return
        update(settings.copy(video = settings.video?.change(photo?.video ?: return)))
    }

    private suspend fun readPhoto(image: IncomingImage, number: Int, path: String): Photo {
        val name = image.copyTo(path)
        if (image.isVideo) return withContext(worker) { readVideo(name, number, path) }
        return withContext(worker) {
            val bytes = readFile(path)
            val source = openImage(bytes)
            Photo(
                id = nextPhotoId++,
                number = number,
                name = name,
                path = path,
                fileSize = bytes.size.toLong(),
                width = source.width,
                height = source.height,
                hasLocation = source.hasLocation,
                isAnimated = source.isAnimated,
                thumbnail = decodePreview(bytes, maxSize = THUMBNAIL_SIZE),
            )
        }
    }

    private fun readVideo(name: String, number: Int, path: String): Photo {
        val video = openVideo(path)
        return Photo(
            id = nextPhotoId++,
            number = number,
            name = name,
            path = path,
            fileSize = fileSize(path),
            width = video.width,
            height = video.height,
            hasLocation = video.hasLocation,
            isAnimated = false,
            thumbnail = decodeVideoPicture(path, 0, maxSize = THUMBNAIL_SIZE),
            video = video,
        )
    }

    /** Leaves the open photos. An export the system is still saving goes on. */
    fun close() {
        for (job in listOf(openJob, loadJob, conversion)) job?.cancel()
        cancelCrop()
        cancelExport()
        isComparing = false
        opening = null
        photos = emptyList()
        selectedId = -1
        manualSettings = null
        quickSettings = null
        quickMute = false
        quickFormat = null
        quickKilobytes = DEFAULT_KILOBYTES
        videoPreset = VideoPreset.MEDIUM
        scale = 100
        source = null
        original = null
        videoPreview = null
        result = null
        isConverting = false
        conversionFailed = false
        photoFolder?.let(::deleteFolder)
        photoFolder = null
    }

    val canGoBack: Boolean get() = tab != Tab.HOME || photos.isNotEmpty()

    fun goBack() {
        when {
            tab == Tab.HISTORY && openedEntry != null -> closeEntry()
            tab != Tab.HOME -> tab = Tab.HOME
            isComparing -> isComparing = false
            isCropping -> cancelCrop()
            exporting != null -> cancelExport()
            else -> close()
        }
    }

    override fun onCleared() = close()

    fun select(photo: Photo) {
        if (photo.id == selectedId) return
        manualSettings = manualSettings?.let { if (isBatch) it.forBatch(photo) else it }
        selectedId = photo.id
        load()
    }

    /** Names [photo], or with null gives it back the name it would have without this. */
    fun rename(name: String?) = changePhoto { copy(customName = name) }

    /** Names all photos of a batch that have no name of their own. */
    var namePattern by mutableStateOf(saved.namePattern)

    /** The name to save a photo under, without the extension. */
    fun nameOf(photo: Photo): String = when {
        isBeginner -> photo.originalName.ifBlank { "CatConvert" }
        photo.customName != null -> photo.customName
        !isBatch || namePattern.isBlank() -> photo.originalName
        else -> fillIn(namePattern) { part ->
            when (part) {
                NamePart.NAME -> photo.originalName
                // Filled up with zeros, which keeps them in order everywhere.
                NamePart.NUMBER -> photo.number.toString().padStart(photos.maxOf { it.number }.toString().length, '0')
                NamePart.DATE -> formatNow("yyyy-MM-dd")
                NamePart.WIDTH -> settings?.forBatch(photo)?.width.toString()
                NamePart.HEIGHT -> settings?.forBatch(photo)?.height.toString()
                NamePart.FORMAT -> settings?.extension.orEmpty()
            }
        }
    }

    private fun changePhoto(change: Photo.() -> Photo) {
        photos = photos.map { if (it.id == selectedId) it.change() else it }
    }

    fun setWidth(width: Int) = resize { size ->
        copy(width = width, height = if (stretch || width == 0) height else scaled(width, size.height, size.width))
    }

    fun setHeight(height: Int) = resize { size ->
        copy(height = height, width = if (stretch || height == 0) width else scaled(height, size.width, size.height))
    }

    fun changeScale(percent: Int) {
        if (isBatch) {
            scale = percent
            update(settings?.forBatch(photo ?: return) ?: return)
        } else {
            resize { size ->
                copy(width = scaled(size.width, percent, 100), height = scaled(size.height, percent, 100))
            }
        }
    }

    /** Turning stretching off restores the original proportions. */
    fun setStretch(stretch: Boolean) = resize { size ->
        copy(
            stretch = stretch,
            height = if (stretch || width == 0) height else scaled(width, size.height, size.width),
        )
    }

    private fun resize(change: ConvertSettings.(IntSize) -> ConvertSettings) {
        update(settings?.change(photo?.editedSize ?: return) ?: return)
    }

    private fun scaled(value: Int, numerator: Int, denominator: Int): Int =
        (value.toDouble() * numerator / denominator).roundToInt().coerceAtLeast(1)

    /** These settings for another photo of the batch: its own edit, size and name. */
    private fun ConvertSettings.forBatch(photo: Photo): ConvertSettings {
        val size = photo.editedSize
        return copy(
            width = if (scale == 0) 0 else scaled(size.width, scale, 100),
            height = if (scale == 0) 0 else scaled(size.height, scale, 100),
            stretch = false,
            metadata = metadata.mapValues { (tag, value) -> if (tag == MetadataTag.FILENAME) photo.name else value },
            edit = photo.edit,
        )
    }

    private fun ConvertSettings.forPhoto(photo: Photo) = when {
        isBeginner -> photo.beginnerSettings()
        isBatch -> forBatch(photo)
        else -> this
    }

    /** Whether every photo can be converted to the size asked for. */
    val hasValidSize: Boolean
        get() = settings?.let { settings -> photos.all { settings.forPhoto(it).hasValidSize(it) } } ?: false

    val hasLocation: Boolean get() = photos.any { it.hasLocation }

    /** Whether the chosen format can only keep the first picture of an open animation. */
    val losesAnimation: Boolean
        get() = settings?.format?.animated == false && photos.any { it.isAnimated }

    /** Whether the encoder for the chosen format lets the user pick an [Effort]. */
    val hasEffort: Boolean
        get() {
            val settings = settings ?: return false
            val isAnimation = settings.video?.output == VideoOutput.ANIMATION || photo?.isAnimated == true
            return !settings.writesVideo && hasEffort(settings.format, settings.lossless, isAnimation)
        }

    /** Whether an animation made from a video would be too large to convert. */
    val isTooLarge: Boolean
        get() = settings?.video?.output == VideoOutput.ANIMATION && (result?.fileSize ?: 0) > MAX_ANIMATION_SIZE

    val canExport: Boolean
        get() = hasValidSize && !isTooLarge && !isConverting && exporting == null && export == null &&
            photos.all { nameOf(it).isNotBlank() } && (isBatch || result != null)

    /** Whether an export takes long enough to leave the app meanwhile. A single photo is already converted. */
    val isLongExport: Boolean
        get() = isBatch || settings?.video.let { it != null && it.output != VideoOutput.PHOTO }

    fun startCrop() {
        val source = source ?: return
        isCropping = true
        cropImage = original?.preview.takeIf { photo?.edit == Edit() }
        if (cropImage != null) return
        cropJob = viewModelScope.launch { cropImage = attempt { withContext(worker) { decodePreview(source.bytes) } } }
    }

    fun cancelCrop() {
        cropJob?.cancel()
        isCropping = false
        cropImage = null
    }

    fun applyEdit(edit: Edit) {
        cancelCrop()
        val old = photo ?: return
        val settings = manualSettings ?: return
        if (edit == old.edit) return
        val new = old.copy(edit = edit)
        changePhoto { new }
        videoPreview = null
        manualSettings = if (isBatch) {
            settings.forBatch(new)
        } else {
            // The new part of the image keeps the scale that was chosen before.
            fun scale(target: Int, original: Int) = if (target == 0) 1.0 else target.toDouble() / original
            val across = scale(settings.width, old.editedSize.width)
            val down = if (settings.stretch) scale(settings.height, old.editedSize.height) else across
            val swapped = (edit.turns - old.edit.turns) % 2 != 0
            settings.copy(
                edit = edit,
                width = (new.editedSize.width * if (swapped) down else across).roundToInt().coerceAtLeast(1),
                height = (new.editedSize.height * if (swapped) across else down).roundToInt().coerceAtLeast(1),
            )
        }
        load(newThumbnail = true)
    }

    /** Reads [photo] or a picture of the video from its file, then converts it. */
    private fun load(newThumbnail: Boolean = false, wait: Boolean = false) {
        val photo = photo ?: return
        loadJob?.cancel()
        conversion?.cancel()
        if (isBeginner) quickSettings = photo.beginnerSettings()
        val position = settings?.video?.position ?: 0
        source = null
        if (photo.video != null) original?.let { videoPreview = it.preview }
        original = null
        result = null
        conversionFailed = false
        isConverting = true
        loadJob = viewModelScope.launch {
            if (wait && photo.video != null) {
                // A small picture is there quickly enough to follow the finger.
                val time = photo.video.pictureAt(position)
                attempt { withContext(worker) { decodeVideoPicture(photo.path, time, photo.edit, SCRUB_SIZE) } }
                    ?.let { videoPreview = it }
                delay(300)
            }
            val loaded = attempt {
                withContext(worker) {
                    val image = when (photo.video) {
                        null -> openImage(readFile(photo.path))
                        else -> openImage(readVideoPicture(photo.path, photo.video.pictureAt(position)))
                    }
                    ensureActive()
                    image to image.toPicture(photo.edit)
                }
            }
            if (loaded == null) {
                isConverting = false
                conversionFailed = true
                return@launch
            }
            source = loaded.first
            original = loaded.second
            convert()
            if (newThumbnail) {
                val thumbnail = attempt {
                    withContext(worker) { decodePreview(loaded.first.bytes, photo.edit, THUMBNAIL_SIZE) }
                } ?: return@launch
                changePhoto { copy(thumbnail = thumbnail) }
            }
        }
    }

    fun update(new: ConvertSettings) {
        val old = settings
        if (new == old) return
        if (isBeginner) quickSettings = new else manualSettings = new
        if (new.video?.position != old?.video?.position) return load(wait = true)
        if (source != null) convert(wait = true) // Otherwise load() is about to do it.
    }

    private fun convert(wait: Boolean = false, limit: SizeLimit? = null) {
        val photo = photo ?: return
        val source = source ?: return
        val settings = settings ?: return
        conversion?.cancel()
        conversionFailed = false
        isConverting = settings.hasValidSize(photo)
        if (!isConverting) return
        val target = if (isBeginner && photo.video == null) photo.sizeLimit(quickKilobytes) else limit
        conversion = viewModelScope.launch {
            if (wait) delay(300) // Until the slider or the typing stops.
            var applied = settings
            val preview = attempt {
                val video = settings.video
                if (photo.video != null && video != null && video.output != VideoOutput.PHOTO) {
                    return@attempt convertSample(photo, photo.video, settings, video)
                }
                withContext(worker) {
                    val encoded = fitImage(settings, target) { candidate ->
                        ensureActive()
                        encodeImage(source, candidate) { ensureActive() }
                    }
                    applied = encoded.settings
                    val bytes = encoded.bytes
                    ensureActive()
                    val isAnimated = source.isAnimated && settings.format.animated
                    Picture(
                        bytes = bytes,
                        edit = Edit(),
                        size = IntSize(applied.width, applied.height),
                        preview = decodePreview(bytes),
                        animation = if (isAnimated) Animation(bytes) else null,
                    )
                }
            }
            if (limit != null && preview == null) {
                // A failed fit leaves the previous preview and settings usable.
                message = Message.FIT_FAILED
            } else {
                if (isBeginner) quickSettings = applied else manualSettings = applied
                result = preview
                conversionFailed = preview == null
            }
            isConverting = false
        }
    }

    /** Converts only a moment of a video, which shows what it will look like and how large it will be. */
    private suspend fun convertSample(
        photo: Photo,
        info: VideoInfo,
        settings: ConvertSettings,
        video: VideoSettings,
    ): Picture {
        val position = info.pictureAt(video.position)
        val sample = video.copy(position = position).sample()
        val time = position - sample.start
        val sampleSettings = settings.copy(video = sample)
        if (video.output == VideoOutput.ANIMATION) {
            val bytes = device.encodeAnimation(photo.path, info, sampleSettings)
            return withContext(worker) {
                Picture(
                    bytes = bytes,
                    edit = Edit(),
                    size = IntSize(settings.width, settings.height),
                    preview = decodeAnimationPicture(bytes, time),
                    animation = Animation(bytes),
                    fileSize = estimateSize(settings, info, sample, bytes.size.toLong()),
                    isEstimate = true,
                )
            }
        }
        val folder = storage.newFolder()
        try {
            val file = "$folder/sample.mp4"
            device.encodeVideo(photo.path, info, sampleSettings, file)
            return withContext(worker) {
                val bytes = readVideoPicture(file, openVideo(file).pictureAt(time))
                Picture(
                    bytes = bytes,
                    edit = Edit(),
                    size = settings.videoSize,
                    preview = decodePreview(bytes),
                    animation = null,
                    fileSize = estimateSize(settings, info, sample, fileSize(file)),
                    isEstimate = true,
                )
            }
        } finally {
            deleteFolder(folder)
        }
    }

    /** Decodes a part of a picture for a closer look, or returns null when that fails. */
    suspend fun decode(picture: Picture, part: IntRect, maxSize: Int): ImageBitmap? =
        attempt { withContext(worker) { picture.decode(part, maxSize) } }

    /** A second tap can come before the preview finishes. Wait for that exact preview, then export it. */
    fun quickExport(share: Boolean) {
        if (!isBeginner || exporting != null || export != null) return
        val target = if (share) null else saveTargets.first()
        if (!isConverting) return startExport(target)
        exporting = Progress(1, photos.size)
        exportJob = viewModelScope.launch {
            loadJob?.join()
            conversion?.join()
            exporting = null
            if (!conversionFailed) startExport(target)
        }
    }

    /** Converts all photos to files for [export]. Without a target they are shared. */
    fun startExport(target: SaveTarget?) {
        val settings = settings ?: return
        if (!canExport) return
        if (!isBeginner) save {
            val output = settings.video?.output
            copy(
                format = if (output == null || output == VideoOutput.PHOTO) settings.format else format,
                videoOutput = output ?: videoOutput,
                videoCodec = settings.video?.codec ?: videoCodec,
                animationFormat = if (output == VideoOutput.ANIMATION) settings.format else animationFormat,
                animationFrameRate = settings.video?.frameRate ?: animationFrameRate,
                compression = settings.compression,
                lossless = settings.lossless,
                effort = settings.effort,
                scaling = settings.scaling,
                keepMetadata = settings.keepMetadata,
                saveTarget = this@ConverterViewModel.saveTarget,
                namePattern = this@ConverterViewModel.namePattern,
            )
        }
        val jobs = photos.map { it to settings.forPhoto(it) }
        val names = uniqueNames(jobs.map { (photo, options) -> outputName(nameOf(photo), options.extension) })
        val limitKB = quickKilobytes.takeIf { isBeginner && settings.video == null }
        val preview = result
        val previewId = selectedId
        exporting = Progress(1, jobs.size)
        exportJob = viewModelScope.launch {
            val work = if (isLongExport) device.startWork() else null
            var folder: String? = null
            var isHandedOver = false
            try {
                folder = storage.newFolder()
                val files = jobs.mapIndexedNotNull { index, (photo, options) ->
                    fun report(part: Float) {
                        val progress = Progress(index + 1, jobs.size, part)
                        exporting = progress
                        work?.report(progress.fraction)
                    }
                    report(0f)
                    val converted = preview?.takeIf { photo.id == previewId }
                    val actual = if (converted != null) settings else options
                    attempt {
                        writeOutput(photo, actual, names[index], "$folder/${names[index]}", converted, limitKB, ::report)
                    }
                }
                if (files.isEmpty()) {
                    message = Message.CONVERT_FAILED
                } else {
                    val new = Export(target, files, folder)
                    export = new
                    isHandedOver = true
                    if (target == SaveTarget.LIBRARY) saveToLibrary(new, work)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = Message.SAVE_FAILED
            } finally {
                if (!isHandedOver) folder?.let(::deleteFolder)
                if (!isHandedOver || target != SaveTarget.LIBRARY) work?.end()
            }
            exporting = null
        }
    }

    /** Doesn't need the screen, so it also works after the user left the app. Goes on when the photos are closed. */
    private fun saveToLibrary(export: Export, work: Work?) = viewModelScope.launch {
        try {
            val isSaved = device.saveToLibrary(export.files)
            onSaved(if (isSaved) SaveResult.SAVED else SaveResult.FAILED)
        } finally {
            work?.end()
        }
    }

    private suspend fun writeOutput(
        photo: Photo,
        settings: ConvertSettings,
        name: String,
        path: String,
        converted: Picture?,
        limitKB: Int?,
        onProgress: (Float) -> Unit,
    ): OutputFile {
        if (photo.video != null && settings.video?.output != VideoOutput.PHOTO) {
            if (settings.writesVideo) {
                device.encodeVideo(photo.path, photo.video, settings, path, onProgress)
            } else {
                val bytes = device.encodeAnimation(photo.path, photo.video, settings, onProgress)
                withContext(worker) { writeFile(path, bytes) }
            }
            return OutputFile(photo.id, name, photo.name, path, fileSize(path), settings)
        }
        return withContext(worker) {
            val encoded = if (converted != null) {
                EncodedImage(settings, converted.bytes)
            } else {
                val source = openImage(readFile(photo.path))
                fitImage(settings, limitKB?.let(photo::sizeLimit)) { candidate ->
                    ensureActive()
                    encodeImage(source, candidate) { ensureActive() }
                }
            }
            ensureActive()
            writeFile(path, encoded.bytes)
            OutputFile(photo.id, name, photo.name, path, encoded.bytes.size.toLong(), encoded.settings)
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exporting = null
    }

    /** True the first time it is called for an [export], so that a restarted screen doesn't send it twice. */
    fun claim(export: Export): Boolean = (startedExport !== export).also { startedExport = export }

    fun onShared() {
        val export = export ?: return
        this.export = null
        if (export.folder == null) return
        // Other apps may still read these files, so only the ones shared before can go.
        sharedFolder?.let(::deleteFolder)
        sharedFolder = export.folder
    }

    fun onSaved(saveResult: SaveResult) {
        val export = export
        this.export = null
        if (saveResult == SaveResult.SAVED && export != null) addToHistory(export.files)
        export?.folder?.let(::deleteFolder)
        if (saveResult == SaveResult.CANCELLED) return
        if (saveResult == SaveResult.FAILED || export == null) {
            message = Message.SAVE_FAILED
            return
        }
        val savedIds = export.files.map { it.photoId }
        val left = photos.filter { it.id !in savedIds }
        when {
            left.size == photos.size -> Unit // The photos were closed in the meantime.
            left.isEmpty() -> {
                close()
                closeEntry()
                tab = Tab.HISTORY
            }
            else -> {
                message = Message.SOME_CONVERT_FAILED
                manualSettings = manualSettings?.forBatch(left.first())
                // A single photo has no pattern, but should be called as was planned.
                photos = left.singleOrNull()?.let { listOf(it.copy(customName = nameOf(it))) } ?: left
                selectedId = left.first().id
                load()
            }
        }
    }

    private fun addToHistory(files: List<OutputFile>) = save {
        val now = Clock.System.now().toEpochMilliseconds()
        val nextId = (history.maxOfOrNull { it.id } ?: -1) + 1
        val entries = files.mapIndexed { index, file ->
            HistoryEntry(nextId + index, file.name, file.sourceName, now, file.size).withFiles(file)
        }
        copy(history = (entries + history).limited())
    }

    /**
     * Moves the result and its original to the history. Without space for them, or when they are too large, the
     * entry goes without.
     */
    private fun HistoryEntry.withFiles(file: OutputFile): HistoryEntry {
        fun move(from: String, name: String): Boolean = try {
            moveFile(from, "${storage.historyFolder}/$savedAt-$id/$name")
            true
        } catch (_: Exception) {
            false
        }
        if (file.size > MAX_KEPT_FILE || !move(file.path, name)) return this
        val entry = copy(folder = "$savedAt-$id", settings = file.settings)
        // The photo is gone when it was closed in the meantime.
        val original = photos.find { it.id == file.photoId }
            ?.takeIf { it.fileSize <= MAX_KEPT_FILE && move(it.path, entry.originalFile) }
        return entry.copy(originalSize = original?.fileSize ?: 0)
    }

    private fun HistoryEntry.path(name: String): String = "${storage.historyFolder}/$folder/$name"

    /** A small picture of the result, or null when it wasn't kept. */
    suspend fun thumbnail(entry: HistoryEntry): ImageBitmap? {
        if (entry.folder == null) return null
        thumbnails[entry.id]?.let { return it }
        return attempt {
            withContext(worker) {
                val path = entry.path(entry.name)
                when {
                    entry.settings?.writesVideo == true -> decodeVideoPicture(path, 0, maxSize = THUMBNAIL_SIZE)
                    else -> decodePreview(readFile(path), maxSize = THUMBNAIL_SIZE)
                }
            }
        }?.also { thumbnails[entry.id] = it }
    }

    /** Shows the result next to its original. */
    fun openEntry(entry: HistoryEntry) {
        val settings = entry.settings
        if (entry.folder == null || settings == null) return
        entryJob?.cancel()
        openedEntry = OpenedEntry(entry)
        entryJob = viewModelScope.launch {
            /** Of a video, the picture at [time]. */
            suspend fun picture(name: String, edit: Edit, fileSize: Long, time: Long?) = attempt {
                withContext(worker) {
                    val path = entry.path(name)
                    val bytes = if (time == null) readFile(path) else readVideoPicture(path, openVideo(path).pictureAt(time))
                    openImage(bytes).toPicture(edit, fileSize)
                }
            }
            val video = settings.video
            val clip = if (!settings.writesVideo) null else attempt {
                withContext(worker) {
                    val path = entry.path(entry.name)
                    openVideo(path).run { VideoClip(path, size, start = 0, end = duration, isMuted = !hasSound) }
                }
            }
            // It can play already while the pictures to compare are loading.
            if (clip != null) openedEntry = OpenedEntry(entry, clip = clip)
            val result = picture(entry.name, Edit(), entry.size, time = if (settings.writesVideo) 0 else null)
            if (result == null) {
                message = Message.OPEN_FAILED
                openedEntry = null
                return@launch
            }
            // An animation only plays without the still picture of its video.
            if (!entry.hasOriginal || video?.output == VideoOutput.ANIMATION) {
                openedEntry = OpenedEntry(entry, original = null, result, clip)
                return@launch
            }
            val time = if (video?.output == VideoOutput.PHOTO) video.position else video?.start
            val original = picture(entry.originalFile, settings.edit, entry.originalSize, time)
            openedEntry = OpenedEntry(entry, original, result, clip)
        }
    }

    fun closeEntry() {
        entryJob?.cancel()
        openedEntry = null
    }

    fun shareEntry(entry: HistoryEntry) {
        val settings = entry.settings
        if (entry.folder == null || settings == null || export != null || exporting != null) return
        val file = OutputFile(-1, entry.name, entry.sourceName, entry.path(entry.name), entry.size, settings)
        export = Export(target = null, listOf(file), folder = null)
    }

    /** Opens the original again, with the settings used before. */
    fun convertAgain(entry: HistoryEntry) {
        if (!entry.hasOriginal) return
        closeEntry()
        val original = object : IncomingImage {
            override val isVideo = entry.settings?.video != null

            override suspend fun copyTo(path: String): String {
                withContext(worker) { copyFile(entry.path(entry.originalFile), path) }
                return entry.sourceName
            }
        }
        open(listOf(original), again = entry)
    }

    fun setDarkMode(dark: Boolean?) = save { copy(darkMode = dark) }

    fun removeFromHistory(entry: HistoryEntry) = save { copy(history = history.filter { it.id != entry.id }) }

    fun clearHistory() = save { copy(history = emptyList()) }

    private fun save(change: SavedState.() -> SavedState) {
        // On an iPad, another window may have saved something since.
        val old = storage.load()
        saved = old.change()
        storage.save(saved)
        val gone = old.history.mapNotNull { it.folder } - saved.history.mapNotNull { it.folder }.toSet()
        for (folder in gone) deleteFolder("${storage.historyFolder}/$folder")
        thumbnails.keys.retainAll(saved.history.map { it.id }.toSet())
    }
}

/** Longest side of the preview while the user looks for a picture of a video, in pixels. */
private const val SCRUB_SIZE = 800

/** The picture an animation shows after [time] milliseconds. */
private fun decodeAnimationPicture(bytes: ByteArray, time: Long): ImageBitmap = readAnimation(bytes).use { reader ->
    var image: ImageBitmap? = null
    var end = 0L
    while (end <= time) {
        val picture = reader.next() ?: break
        image = picture.image
        end += picture.duration
    }
    checkNotNull(image) { "The animation is empty" }
}

private fun SourceImage.toPicture(edit: Edit, fileSize: Long = bytes.size.toLong()) = Picture(
    bytes = bytes,
    edit = edit,
    size = edit.size(width, height),
    preview = decodePreview(bytes, edit),
    animation = if (isAnimated) Animation(bytes, edit) else null,
    fileSize = fileSize,
)

/** Runs [block] and returns null when it fails, also when a huge photo doesn't fit into memory. */
private suspend fun <T : Any> attempt(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    null
}

/** The file name with its extension, without characters that file systems reject. */
internal fun outputName(name: String, extension: String): String =
    name.trim().replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_") + "." + extension

/** Numbers file names that occur more than once: "cat.jpg", "cat (2).jpg". */
internal fun uniqueNames(names: List<String>): List<String> {
    val used = mutableSetOf<String>()
    return names.map { name ->
        val candidates = sequenceOf(name) + generateSequence(2) { it + 1 }.map {
            "${name.substringBeforeLast('.')} ($it).${name.substringAfterLast('.')}"
        }
        candidates.first { used.add(it.lowercase()) }
    }
}
