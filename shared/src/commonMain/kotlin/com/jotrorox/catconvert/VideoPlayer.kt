package com.jotrorox.catconvert

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.jotrorox.catconvert.resources.Res
import com.jotrorox.catconvert.resources.compare
import com.jotrorox.catconvert.resources.ic_image
import com.jotrorox.catconvert.resources.ic_pause
import com.jotrorox.catconvert.resources.ic_play
import com.jotrorox.catconvert.resources.pause
import com.jotrorox.catconvert.resources.play
import com.jotrorox.catconvert.resources.position
import org.jetbrains.compose.resources.stringResource

/** A part of the video at [path] to play. Times are in milliseconds. */
data class VideoClip(
    val path: String,
    /** With the [edit] applied. */
    val size: IntSize,
    val start: Long,
    val end: Long,
    val edit: Edit = Edit(),
    val isMuted: Boolean = false,
) {
    val duration: Long get() = end - start
}

/** Plays a [VideoClip] once and then stays at its end. */
interface VideoPlayer {
    /** From 0 to the duration of the clip. After [seekTo], this is the new position right away. */
    val position: Long

    /** Whether it plays, or will as soon as it has loaded. */
    val isPlaying: Boolean

    fun play()

    fun pause()

    fun seekTo(position: Long)
}

/** A paused player, for as long as this is on screen. */
@Composable
expect fun rememberVideoPlayer(clip: VideoClip): VideoPlayer

/** Shows what the [player] plays, in all of the space. */
@Composable
expect fun VideoSurface(player: VideoPlayer, modifier: Modifier = Modifier)

/** Plays [clip] right away, with the controls below it. With [onCompare], a button goes back to the pictures. */
@Composable
internal fun PlayerView(clip: VideoClip, modifier: Modifier = Modifier, onCompare: (() -> Unit)? = null) {
    val player = rememberVideoPlayer(clip)
    // Android starts the screen again when the phone is turned, which shouldn't start the video again.
    var position by rememberSaveable(clip.path, clip.start, clip.end) { mutableStateOf(0L) }
    var isPlaying by rememberSaveable(clip.path, clip.start, clip.end) { mutableStateOf(true) }
    LaunchedEffect(player) {
        if (position > 0) player.seekTo(position)
        if (isPlaying) player.play()
        while (true) {
            withFrameNanos {}
            position = player.position.coerceIn(0, clip.duration)
            isPlaying = player.isPlaying
        }
    }
    // Nobody can see it any more, or stop its sound.
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }

    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            VideoSurface(player, Modifier.aspectRatio(clip.size.width.toFloat() / clip.size.height))
            if (onCompare != null) {
                Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                    IconAction(Res.drawable.ic_image, stringResource(Res.string.compare), onCompare, floating = true)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isPlaying) {
                IconAction(Res.drawable.ic_pause, stringResource(Res.string.pause), player::pause)
            } else {
                IconAction(
                    icon = Res.drawable.ic_play,
                    label = stringResource(Res.string.play),
                    onClick = {
                        // The last picture can start a little before the end.
                        if (player.position >= clip.duration - 100) player.seekTo(0)
                        player.play()
                    },
                )
            }
            val label = stringResource(Res.string.position)
            ValueSlider(
                value = position.toFloat(),
                onValueChange = {
                    position = it.toLong()
                    player.seekTo(position)
                },
                range = 0f..clip.duration.toFloat(),
                modifier = Modifier.weight(1f).semantics { contentDescription = label },
            )
            Text(
                // Hundredths would only flicker here.
                text = "${formatPosition(position).dropLast(3)} / ${formatPosition(clip.duration).dropLast(3)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
