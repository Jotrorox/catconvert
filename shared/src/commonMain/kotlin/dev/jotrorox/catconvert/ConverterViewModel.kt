package dev.jotrorox.catconvert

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

enum class Message { OPEN_FAILED, SOME_OPEN_FAILED, CONVERT_FAILED, SOME_CONVERT_FAILED, SAVE_FAILED }

/** Work on several photos: the one being worked on, counted from 1, and how many there are. */
data class Progress(val current: Int, val total: Int)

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
)

class ConverterViewModel(private val storage: Storage) : ViewModel() {
    var tab by mutableStateOf(Tab.HOME)

    private var saved by mutableStateOf(storage.load())
    val history: List<HistoryEntry> get() = saved.history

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

    /** The complete settings for [photo]. */
    var settings by mutableStateOf<ConvertSettings?>(null)
        private set

    /** The size of every photo in a batch, in percent. 0 stands for an empty field. */
    var scale by mutableStateOf(100)
        private set
    var saveTarget by mutableStateOf(saved.saveTarget.takeIf { it in saveTargets } ?: saveTargets.first())

    /** [photo] with its edit applied, or null while it loads. */
    var original by mutableStateOf<Picture?>(null)
        private set

    /** [photo] converted with the current settings, exactly as it will be saved. */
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
        tab = Tab.HOME
        opening = Progress(1, images.size)
        openJob = viewModelScope.launch {
            val opened = mutableListOf<Photo>()
            try {
                val folder = storage.newFolder().also { photoFolder = it }
                images.forEachIndexed { index, image ->
                    opening = Progress(index + 1, images.size)
                    // The name comes from another app, so it is not used as a path.
                    attempt { readPhoto(image, index + 1, "$folder/$index") }?.let { opened += it }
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
                settings = if (old.format in writableFormats) old else old.copy(format = ImageFormat.JPG)
                return@launch load(newThumbnail = old.edit != Edit())
            }
            settings = ConvertSettings(
                format = saved.format.takeIf { it in writableFormats } ?: ImageFormat.JPG,
                compression = saved.compression.coerceIn(0, 100),
                lossless = saved.lossless,
                width = first.width,
                height = first.height,
                scaling = saved.scaling,
                keepMetadata = saved.keepMetadata,
            )
            load()
        }
    }

    private suspend fun readPhoto(image: IncomingImage, number: Int, path: String): Photo {
        val name = image.copyTo(path)
        return withContext(worker) {
            val bytes = readFile(path)
            val source = openImage(bytes)
            Photo(
                id = nextPhotoId++,
                number = number,
                name = name,
                path = path,
                fileSize = bytes.size,
                width = source.width,
                height = source.height,
                hasLocation = source.hasLocation,
                isAnimated = source.isAnimated,
                thumbnail = decodePreview(bytes, maxSize = THUMBNAIL_SIZE),
            )
        }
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
        settings = null
        scale = 100
        source = null
        original = null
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
        settings = settings?.let { if (isBatch) it.forBatch(photo) else it }
        selectedId = photo.id
        load()
    }

    /** Names [photo], or with null gives it back the name it would have without this. */
    fun rename(name: String?) = changePhoto { copy(customName = name) }

    /** Names all photos of a batch that have no name of their own. */
    var namePattern by mutableStateOf(saved.namePattern)

    /** The name to save a photo under, without the extension. */
    fun nameOf(photo: Photo): String = photo.customName ?: when {
        !isBatch || namePattern.isBlank() -> photo.originalName
        else -> fillIn(namePattern) { part ->
            when (part) {
                NamePart.NAME -> photo.originalName
                // Filled up with zeros, which keeps them in order everywhere.
                NamePart.NUMBER -> photo.number.toString().padStart(photos.maxOf { it.number }.toString().length, '0')
                NamePart.DATE -> formatNow("yyyy-MM-dd")
                NamePart.WIDTH -> settings?.forBatch(photo)?.width.toString()
                NamePart.HEIGHT -> settings?.forBatch(photo)?.height.toString()
                NamePart.FORMAT -> settings?.format?.extension.orEmpty()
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

    private fun ConvertSettings.forPhoto(photo: Photo) = if (isBatch) forBatch(photo) else this

    /** Whether every photo can be converted to the size asked for. */
    val hasValidSize: Boolean
        get() = settings?.let { settings -> photos.all { settings.forPhoto(it).hasValidSize(it) } } ?: false

    val hasLocation: Boolean get() = photos.any { it.hasLocation }

    /** Whether the chosen format can only keep the first picture of an open animation. */
    val losesAnimation: Boolean
        get() = settings?.format?.animated == false && photos.any { it.isAnimated }

    val canExport: Boolean
        get() = hasValidSize && !isConverting && exporting == null && export == null &&
            photos.all { nameOf(it).isNotBlank() } && (isBatch || result != null)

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
        val settings = settings ?: return
        if (edit == old.edit) return
        val new = old.copy(edit = edit)
        changePhoto { new }
        this.settings = if (isBatch) {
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

    /** Reads [photo] from its file, then converts it. */
    private fun load(newThumbnail: Boolean = false) {
        val photo = photo ?: return
        loadJob?.cancel()
        conversion?.cancel()
        source = null
        original = null
        result = null
        conversionFailed = false
        isConverting = true
        loadJob = viewModelScope.launch {
            val loaded = attempt {
                withContext(worker) {
                    val image = openImage(readFile(photo.path))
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
        if (new == settings) return
        settings = new
        if (source != null) convert(wait = true) // Otherwise load() is about to do it.
    }

    private fun convert(wait: Boolean = false) {
        val photo = photo ?: return
        val source = source ?: return
        val settings = settings ?: return
        conversion?.cancel()
        conversionFailed = false
        isConverting = settings.hasValidSize(photo)
        if (!isConverting) return
        conversion = viewModelScope.launch {
            if (wait) delay(300) // Until the slider or the typing stops.
            result = attempt {
                withContext(worker) {
                    val bytes = encodeImage(source, settings) { ensureActive() }
                    ensureActive()
                    val isAnimated = source.isAnimated && settings.format.animated
                    Picture(
                        bytes = bytes,
                        edit = Edit(),
                        size = IntSize(settings.width, settings.height),
                        preview = decodePreview(bytes),
                        animation = if (isAnimated) Animation(bytes) else null,
                    )
                }
            }
            conversionFailed = result == null
            isConverting = false
        }
    }

    /** Decodes a part of a picture for a closer look, or returns null when that fails. */
    suspend fun decode(picture: Picture, part: IntRect, maxSize: Int): ImageBitmap? =
        attempt { withContext(worker) { picture.decode(part, maxSize) } }

    /** Converts all photos to files for [export]. Without a target they are shared. */
    fun startExport(target: SaveTarget?) {
        val settings = settings ?: return
        if (!canExport) return
        save {
            copy(
                format = settings.format,
                compression = settings.compression,
                lossless = settings.lossless,
                scaling = settings.scaling,
                keepMetadata = settings.keepMetadata,
                saveTarget = this@ConverterViewModel.saveTarget,
                namePattern = this@ConverterViewModel.namePattern,
            )
        }
        val jobs = photos.map { it to settings.forPhoto(it) }
        val names = uniqueNames(photos.map { outputName(nameOf(it), settings.format) })
        exporting = Progress(1, jobs.size)
        exportJob = viewModelScope.launch {
            var folder: String? = null
            var isHandedOver = false
            try {
                folder = storage.newFolder()
                val files = jobs.mapIndexedNotNull { index, (photo, settings) ->
                    exporting = Progress(index + 1, jobs.size)
                    attempt { writeOutput(photo, settings, names[index], "$folder/${names[index]}") }
                }
                if (files.isEmpty()) {
                    message = Message.CONVERT_FAILED
                } else {
                    export = Export(target, files, folder)
                    isHandedOver = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = Message.SAVE_FAILED
            } finally {
                if (!isHandedOver) folder?.let(::deleteFolder)
            }
            exporting = null
        }
    }

    private suspend fun writeOutput(photo: Photo, settings: ConvertSettings, name: String, path: String): OutputFile {
        val converted = result.takeIf { photo.id == selectedId }
        return withContext(worker) {
            val bytes = converted?.bytes ?: encodeImage(openImage(readFile(photo.path)), settings) { ensureActive() }
            ensureActive()
            writeFile(path, bytes)
            OutputFile(photo.id, name, photo.name, path, bytes.size, settings)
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
                settings = settings?.forBatch(left.first())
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

    /** Moves the result and its original to the history. Without space for them, the entry goes without. */
    private fun HistoryEntry.withFiles(file: OutputFile): HistoryEntry {
        fun move(from: String, name: String): Boolean = try {
            moveFile(from, "${storage.historyFolder}/$savedAt-$id/$name")
            true
        } catch (_: Exception) {
            false
        }
        if (!move(file.path, name)) return this
        // The photo is gone when it was closed in the meantime.
        val original = photos.find { it.id == file.photoId }?.takeIf { move(it.path, ORIGINAL) }
        return copy(folder = "$savedAt-$id", originalSize = original?.fileSize ?: 0, settings = file.settings)
    }

    private fun HistoryEntry.path(name: String): String = "${storage.historyFolder}/$folder/$name"

    /** A small picture of the result, or null when it wasn't kept. */
    suspend fun thumbnail(entry: HistoryEntry): ImageBitmap? {
        if (entry.folder == null) return null
        thumbnails[entry.id]?.let { return it }
        return attempt {
            withContext(worker) { decodePreview(readFile(entry.path(entry.name)), maxSize = THUMBNAIL_SIZE) }
        }?.also { thumbnails[entry.id] = it }
    }

    /** Shows the result next to its original. */
    fun openEntry(entry: HistoryEntry) {
        val settings = entry.settings
        if (entry.folder == null || settings == null) return
        entryJob?.cancel()
        openedEntry = OpenedEntry(entry)
        entryJob = viewModelScope.launch {
            suspend fun picture(name: String, edit: Edit) = attempt {
                withContext(worker) { openImage(readFile(entry.path(name))).toPicture(edit) }
            }
            val result = picture(entry.name, Edit())
            if (result == null) {
                message = Message.OPEN_FAILED
                openedEntry = null
                return@launch
            }
            openedEntry = OpenedEntry(entry, if (entry.hasOriginal) picture(ORIGINAL, settings.edit) else null, result)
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
        val original = IncomingImage { path ->
            withContext(worker) { writeFile(path, readFile(entry.path(ORIGINAL))) }
            entry.sourceName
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

private fun SourceImage.toPicture(edit: Edit) = Picture(
    bytes = bytes,
    edit = edit,
    size = edit.size(width, height),
    preview = decodePreview(bytes, edit),
    animation = if (isAnimated) Animation(bytes, edit) else null,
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
internal fun outputName(name: String, format: ImageFormat): String =
    name.trim().replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_") + "." + format.extension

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
