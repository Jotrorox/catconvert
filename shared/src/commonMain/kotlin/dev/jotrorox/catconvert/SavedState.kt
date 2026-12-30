package dev.jotrorox.catconvert

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the app remembers when it is closed. Every field needs a default, for files of older versions. */
@Serializable
data class SavedState(
    /** Null until the first launch, including after an upgrade. */
    val level: Level? = null,
    /** Null follows the system. */
    val darkMode: Boolean? = null,
    // The choices last used, for the next photo. Keeping the location is left out on purpose:
    // it has to be asked for every time.
    val format: ImageFormat = ImageFormat.JPG,
    val compression: Int = 25,
    val lossless: Boolean = false,
    val effort: Effort = Effort.NORMAL,
    val scaling: Scaling = Scaling.BICUBIC,
    val keepMetadata: Boolean = false,
    val videoOutput: VideoOutput = VideoOutput.VIDEO,
    val videoCodec: VideoCodec = VideoCodec.H264,
    /** Used instead of [format] for animations made from videos. */
    val animationFormat: ImageFormat = ImageFormat.GIF,
    val animationFrameRate: Int = 10,
    val saveTarget: SaveTarget = SaveTarget.LIBRARY,
    /** Names the photos of a batch. */
    val namePattern: String = DEFAULT_NAME_PATTERN,
    /** Newest first. */
    val history: List<HistoryEntry> = emptyList(),
)

@Serializable
data class HistoryEntry(
    val id: Int,
    val name: String,
    val sourceName: String,
    /** Milliseconds since 1970. */
    val savedAt: Long,
    val size: Long,
    /**
     * The folder in [Storage.historyFolder] with the result, called [name], and maybe the [originalFile]. Null when
     * they were deleted to save space or too large to keep, and for entries of versions that didn't keep them.
     */
    val folder: String? = null,
    /** The size of the original, or 0 when it wasn't kept. */
    val originalSize: Long = 0,
    /** How it was converted. Always there together with [folder]. */
    val settings: ConvertSettings? = null,
) {
    val hasOriginal: Boolean get() = folder != null && originalSize > 0

    /** How much space its files take. */
    val keptSize: Long get() = if (folder == null) 0 else size + originalSize

    /** What the original is called in the [folder]. */
    val originalFile: String get() = if (settings?.video == null) ORIGINAL else ORIGINAL + VIDEO_EXTENSION
}

/** Results always have an extension, so none of them can be called this. */
internal const val ORIGINAL = "original"

/**
 * Has to be at the end of the paths of all videos the app keeps, as iOS doesn't open them without one. This one is
 * fine for MP4 files too. It is never the one of a result.
 */
internal const val VIDEO_EXTENSION = ".mov"

private const val MAX_HISTORY = 100
private const val MAX_KEPT_SIZE = 500_000_000L

/** Larger files are not kept, so that a single video doesn't push out all of the photos. */
internal const val MAX_KEPT_FILE = 100_000_000L

/** Leaves out the oldest entries, and the files of more of them, when they take too much space. */
internal fun List<HistoryEntry>.limited(maxSize: Long = MAX_KEPT_SIZE): List<HistoryEntry> {
    var total = 0L
    return take(MAX_HISTORY).map { entry ->
        total += entry.keptSize
        if (total > maxSize) entry.copy(folder = null) else entry
    }
}

private val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

internal fun Storage.load(): SavedState = try {
    readState()?.let { json.decodeFromString<SavedState>(it) }
} catch (_: Exception) {
    null // A damaged file must not keep the app from starting.
} ?: SavedState()

internal fun Storage.save(state: SavedState) = try {
    writeState(json.encodeToString(state))
} catch (_: Exception) {
    // For example a full disk. The app still works, it just won't remember this.
}
