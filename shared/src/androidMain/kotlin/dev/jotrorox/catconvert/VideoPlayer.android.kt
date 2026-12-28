package dev.jotrorox.catconvert

import android.content.Context
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.io.File

@Composable
actual fun rememberVideoPlayer(clip: VideoClip): VideoPlayer {
    val context = LocalContext.current.applicationContext
    val player = remember(clip) { AndroidVideoPlayer(context, clip) }
    DisposableEffect(player) { onDispose(player::release) }
    return player
}

@Composable
actual fun VideoSurface(player: VideoPlayer, modifier: Modifier) {
    player as AndroidVideoPlayer
    AndroidView(
        // Unlike a SurfaceView, this fades together with the rest of the screen.
        factory = ::TextureView,
        modifier = modifier,
        update = { view ->
            player.player.setVideoTextureView(view)
            view.keepScreenOn = player.isActive
        },
    )
}

@OptIn(UnstableApi::class)
internal class AndroidVideoPlayer(private val context: Context, private val clip: VideoClip) : VideoPlayer {
    var player by mutableStateOf(newPlayer(MediaCodecSelector.DEFAULT))
        private set
    var isActive by mutableStateOf(false)
        private set
    private var isReplaced = false

    override val position: Long get() = player.currentPosition
    override val isPlaying: Boolean get() = player.playWhenReady && player.playbackState != Player.STATE_ENDED

    override fun play() = player.play()

    override fun pause() = player.pause()

    override fun seekTo(position: Long) = player.seekTo(position)

    fun release() = player.release()

    private fun newPlayer(decoders: MediaCodecSelector): ExoPlayer {
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true).setMediaCodecSelector(decoders)
        return ExoPlayer.Builder(context, renderers).build().apply {
            val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            // Other apps stop playing meanwhile, unless this makes no sound.
            setAudioAttributes(attributes.build(), !clip.isMuted)
            setHandleAudioBecomingNoisy(true)
            if (clip.isMuted) volume = 0f
            setSeekParameters(SeekParameters.EXACT)
            if (clip.edit != Edit()) setVideoEffects(edits(clip.edit, openVideo(clip.path).size, clip.size))
            val part = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(clip.start).setEndPositionMs(clip.end)
            setMediaItem(MediaItem.Builder().setUri(Uri.fromFile(File(clip.path))).setClippingConfiguration(part.build()).build())
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    isActive = isPlaying
                }

                override fun onPlayerError(error: PlaybackException) = replace(error)
            })
            prepare()
        }
    }

    /** Uses the decoders that are part of Android when the one of the device's hardware fails, like for conversions. */
    private fun replace(error: PlaybackException) {
        val isDecoder = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
        if (!isDecoder || isReplaced) return player.pause()
        isReplaced = true
        val old = player
        player = newPlayer(MediaCodecSelector.PREFER_SOFTWARE).apply {
            seekTo(old.currentPosition)
            playWhenReady = old.playWhenReady
        }
        old.release()
    }
}
