@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.jotrorox.catconvert

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.AVPlayerTimeControlStatusPaused
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.muted
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.setForwardPlaybackEndTime
import platform.AVFoundation.setMuted
import platform.AVFoundation.setVideoComposition
import platform.AVFoundation.timeControlStatus
import platform.CoreGraphics.CGRectZero
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.kCMTimeZero
import platform.Foundation.NSURL
import platform.QuartzCore.CATransaction
import platform.UIKit.UIView

@Composable
actual fun rememberVideoPlayer(clip: VideoClip): VideoPlayer {
    val player = remember(clip) { AppleVideoPlayer(clip) }
    DisposableEffect(player) { onDispose(player::release) }
    return player
}

@Composable
actual fun VideoSurface(player: VideoPlayer, modifier: Modifier) {
    player as AppleVideoPlayer
    UIKitView(
        factory = ::PlayerSurface,
        modifier = modifier,
        update = { it.playerLayer.player = player.player },
        onRelease = { it.playerLayer.player = null },
    )
}

/** A view that is filled by the player's layer. */
private class PlayerSurface : UIView(CGRectZero.readValue()) {
    val playerLayer = AVPlayerLayer()

    init {
        layer.addSublayer(playerLayer)
        // The buttons on top of it are part of Compose.
        userInteractionEnabled = false
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        // Otherwise the layer follows with an animation.
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        playerLayer.setFrame(bounds)
        CATransaction.commit()
    }
}

internal class AppleVideoPlayer(private val clip: VideoClip) : VideoPlayer {
    val player = AVPlayer()

    /** Where it jumps to, until it is there. */
    private var target: Long? = null
    private var seeks = 0

    init {
        val asset = AVURLAsset(uRL = NSURL.fileURLWithPath(clip.path), options = null)
        val item = AVPlayerItem(asset)
        if (clip.edit != Edit()) item.setVideoComposition(playedComposition(clip))
        item.setForwardPlaybackEndTime(milliseconds(clip.end))
        player.setMuted(clip.isMuted)
        player.replaceCurrentItemWithPlayerItem(item)
        if (clip.start > 0) seekTo(0)
    }

    override val position: Long
        get() = target ?: ((CMTimeGetSeconds(player.currentTime()) * 1000).toLong() - clip.start)

    // A player whose video can't be played would wait for it forever.
    override val isPlaying: Boolean
        get() = player.timeControlStatus != AVPlayerTimeControlStatusPaused &&
            player.currentItem?.status != AVPlayerItemStatusFailed

    override fun play() {
        if (!player.muted) {
            // Without this, the switch for silent mode would make it seem as if the video had lost its sound.
            AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryPlayback, error = null)
            AVAudioSession.sharedInstance().setActive(true, error = null)
        }
        player.play()
    }

    override fun pause() = player.pause()

    override fun seekTo(position: Long) {
        target = position
        val seek = ++seeks
        val zero = kCMTimeZero.readValue()
        player.seekToTime(milliseconds(clip.start + position), toleranceBefore = zero, toleranceAfter = zero) {
            if (seek == seeks) target = null
        }
    }

    fun release() {
        player.pause()
        player.replaceCurrentItemWithPlayerItem(null)
        if (player.muted) return
        // Lets the music of other apps go on.
        AVAudioSession.sharedInstance()
            .setActive(false, withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, error = null)
    }
}
