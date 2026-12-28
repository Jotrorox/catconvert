package dev.jotrorox.catconvert

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the app remembers when it is closed. Every field needs a default, for files of older versions. */
@Serializable
data class SavedState(
    /** Null follows the system. */
    val darkMode: Boolean? = null,
    // The choices last used, for the next photo. Keeping the location is left out on purpose:
    // it has to be asked for every time.
    val format: ImageFormat = ImageFormat.JPG,
    val compression: Int = 25,
    val lossless: Boolean = false,
    val scaling: Scaling = Scaling.BICUBIC,
    val keepMetadata: Boolean = false,
    val saveTarget: SaveTarget = SaveTarget.LIBRARY,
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
    val size: Int,
)

internal const val MAX_HISTORY = 100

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
