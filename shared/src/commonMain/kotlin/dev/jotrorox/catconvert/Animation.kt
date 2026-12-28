package dev.jotrorox.catconvert

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** An animated file, to be shown with [edit] applied. */
class Animation(val bytes: ByteArray, val edit: Edit = Edit())

/** One picture of an animation, shown for [duration] milliseconds. */
class AnimationFrame(val image: ImageBitmap, val duration: Int)

/** Reads an animation picture by picture, as all of them together may not fit into memory. */
interface AnimationReader : AutoCloseable {
    /** The next picture, or null after the last one. Blocks, and throws when it can't be read. */
    fun next(): AnimationFrame?
}

/** Longest side of a playing preview, in pixels. */
private const val PLAYBACK_SIZE = 800

/** Whether this is a file of a type that can hold an animation, going by how it starts. */
internal fun ByteArray.canBeAnimated(): Boolean = isGif() || isWebp() || isJxl()

internal fun ByteArray.isGif(): Boolean = startsWith("GIF8")

private fun ByteArray.isWebp(): Boolean = startsWith("RIFF") && size >= 12 && startsWith("WEBP", offset = 8)

internal fun ByteArray.isJxl(): Boolean =
    startsWith("\u000A", offset = 1) && this[0] == 0xFF.toByte() || startsWith("\u0000\u0000\u0000\u000CJXL ")

private fun ByteArray.startsWith(text: String, offset: Int = 0): Boolean =
    size >= offset + text.length && text.indices.all { this[offset + it] == text[it].code.toByte() }

/**
 * Plays [animations] together, over and over, however often the files say. Returns what each of them shows,
 * or null until that is known. It stays while [animations] change, unless the first one does.
 */
@Composable
internal fun playedImages(animations: List<Animation>, isPlaying: Boolean): List<ImageBitmap>? {
    var images by remember(animations.firstOrNull()) { mutableStateOf<List<ImageBitmap>?>(null) }
    val currentIsPlaying by rememberUpdatedState(isPlaying)
    LaunchedEffect(animations) {
        if (animations.isEmpty()) return@LaunchedEffect
        try {
            playTogether(
                animations.map { { readAnimation(it.bytes, it.edit, PLAYBACK_SIZE) } },
                awaitTurn = {
                    snapshotFlow { currentIsPlaying }.first { it }
                    withFrameNanos {} // Waits while the app is in the background.
                },
                show = { images = it },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Then the preview stands still.
        }
    }
    return images
}

/**
 * Shows the pictures of all animations at their times, and starts again when the longest has ended.
 * They don't need to have the same pictures: some formats join or leave out a few.
 */
internal suspend fun playTogether(
    animations: List<() -> AnimationReader>,
    awaitTurn: suspend () -> Unit = {},
    show: (List<ImageBitmap>) -> Unit,
) {
    while (true) {
        val tracks = mutableListOf<Track>()
        try {
            withContext(Dispatchers.Default) { animations.mapTo(tracks) { Track(it()) } }
            var time = 0L
            var wait = Duration.ZERO
            while (true) {
                val decoding = TimeSource.Monotonic.markNow()
                val images = withContext(Dispatchers.Default) { tracks.map { it.imageAt(time) } }
                // The previous pictures were on screen in the meantime.
                delay(wait - decoding.elapsedNow())
                if (time > 0) awaitTurn() // A new result also shows up while paused.
                if (tracks.all { it.hasEnded }) break
                show(images)
                val next = tracks.filter { !it.hasEnded }.minOf { it.imageEnd }
                wait = (next - time).milliseconds
                time = next
            }
        } finally {
            for (track in tracks) track.close()
        }
    }
}

private class Track(private val reader: AnimationReader) : AutoCloseable by reader {
    private var image: ImageBitmap? = null

    /** When the current picture is replaced, in milliseconds since the start. */
    var imageEnd = 0L
        private set
    var hasEnded = false
        private set

    fun imageAt(time: Long): ImageBitmap {
        while (!hasEnded && imageEnd <= time) {
            val frame = reader.next()
            if (frame == null) {
                hasEnded = true
            } else {
                image = frame.image
                imageEnd += frame.duration
            }
        }
        return checkNotNull(image) { "The animation is empty" }
    }
}
