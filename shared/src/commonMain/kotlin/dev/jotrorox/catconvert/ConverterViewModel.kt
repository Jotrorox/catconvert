package dev.jotrorox.catconvert

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab { SETTINGS, HOME, HISTORY }

enum class Message { OPEN_FAILED, SAVE_FAILED }

class ConverterViewModel : ViewModel() {
    var tab by mutableStateOf(Tab.HOME)

    /** Null follows the system. */
    var darkMode by mutableStateOf<Boolean?>(null)

    var message by mutableStateOf<Message?>(null)

    var source by mutableStateOf<SourceImage?>(null)
        private set
    var isOpening by mutableStateOf(false)
        private set
    var settings by mutableStateOf<ConvertSettings?>(null)
        private set
    var fileName by mutableStateOf("")
    var saveTarget by mutableStateOf(saveTargets.first())

    /** The image converted with the current settings, exactly as it will be saved. */
    var result by mutableStateOf<ConvertedImage?>(null)
        private set
    var isConverting by mutableStateOf(false)
        private set
    var conversionFailed by mutableStateOf(false)
        private set

    val history = mutableStateListOf<HistoryEntry>()
    private var nextHistoryId = 0

    // One conversion at a time: a cancelled one may still hold a full-size bitmap.
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private var conversion: Job? = null

    fun open(file: PickedFile?) {
        if (file == null) {
            message = Message.OPEN_FAILED
            return
        }
        close()
        isOpening = true
        viewModelScope.launch {
            try {
                val image = withContext(worker) { openImage(file) }
                source = image
                fileName = file.name.substringBeforeLast('.')
                update(ConvertSettings(ImageFormat.JPG, width = image.width, height = image.height))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) { // Also an OutOfMemoryError from a huge photo.
                message = Message.OPEN_FAILED
            } finally {
                isOpening = false
            }
        }
    }

    fun close() {
        conversion?.cancel()
        source = null
        settings = null
        result = null
        isConverting = false
        conversionFailed = false
    }

    fun setWidth(width: Int) = resize { source ->
        copy(width = width, height = if (stretch || width == 0) height else scaled(width, source.height, source.width))
    }

    fun setHeight(height: Int) = resize { source ->
        copy(height = height, width = if (stretch || height == 0) width else scaled(height, source.width, source.height))
    }

    fun setScale(percent: Int) = resize { source ->
        copy(width = scaled(source.width, percent, 100), height = scaled(source.height, percent, 100))
    }

    /** Turning stretching off restores the original proportions. */
    fun setStretch(stretch: Boolean) = resize { source ->
        copy(
            stretch = stretch,
            height = if (stretch || width == 0) height else scaled(width, source.height, source.width),
        )
    }

    private fun resize(change: ConvertSettings.(SourceImage) -> ConvertSettings) {
        update(settings?.change(source ?: return) ?: return)
    }

    private fun scaled(value: Int, numerator: Int, denominator: Int): Int =
        (value.toDouble() * numerator / denominator).roundToInt().coerceAtLeast(1)

    fun update(new: ConvertSettings) {
        val source = source ?: return
        if (new == settings) return
        settings = new
        conversion?.cancel()
        conversionFailed = false
        isConverting = new.hasValidSize(source)
        if (!isConverting) return
        conversion = viewModelScope.launch {
            delay(300) // Wait until the slider or the typing stops.
            try {
                result = withContext(worker) {
                    val bytes = encodeImage(source, new) { ensureActive() }
                    ensureActive()
                    ConvertedImage(bytes, new.format, decodePreview(bytes))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                result = null
                conversionFailed = true
            }
            isConverting = false
        }
    }

    fun onSaved(saveResult: SaveResult) {
        when (saveResult) {
            SaveResult.CANCELLED -> Unit
            SaveResult.FAILED -> message = Message.SAVE_FAILED
            SaveResult.SAVED -> {
                val source = source ?: return
                val image = result ?: return
                history.add(
                    0,
                    HistoryEntry(
                        id = nextHistoryId++,
                        name = outputName(fileName, image.format),
                        sourceName = source.name,
                        date = formatNow("dd.MM.yy, HH:mm"),
                        size = formatFileSize(image.bytes.size),
                    ),
                )
                close()
                tab = Tab.HISTORY
            }
        }
    }
}

/** The file name with its extension, without characters that file systems reject. */
internal fun outputName(name: String, format: ImageFormat): String =
    name.trim().replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_") + "." + format.extension
