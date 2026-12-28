package dev.jotrorox.catconvert

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate

class VideoPlayerTest {
    private val folder = testFolder()
    private val path = "$folder/original$VIDEO_EXTENSION".also { writeFile(it, testVideo) }

    @AfterTest
    fun tearDown() = deleteFolder(folder)

    /** The player needs the main thread meanwhile. */
    private fun waitUntil(condition: () -> Boolean) {
        val start = TimeSource.Monotonic.markNow()
        while (!condition()) {
            check(start.elapsedNow() < 15.seconds) { "Nothing happens" }
            NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.02))
        }
    }

    // Without sound, as the tests may run where nothing can play it.
    private fun play(clip: VideoClip) {
        val player = AppleVideoPlayer(clip)
        assertTrue(!player.isPlaying)
        player.seekTo(300)
        assertEquals(300, player.position)
        player.play()
        assertTrue(player.isPlaying)
        waitUntil { player.position in 400..clip.duration }
        waitUntil { !player.isPlaying }
        assertTrue(player.position in clip.duration - 100..clip.duration + 50, "${player.position}")
        player.release()
    }

    @Test
    fun playsAPartToItsEnd() = play(VideoClip(path, IntSize(90, 160), start = 500, end = 1500, isMuted = true))

    @Test
    fun playsWithAnEdit() {
        val edit = Edit(turns = 1, mirrored = true, crop = IntRect(60, 0, 120, 90))
        play(VideoClip(path, IntSize(60, 90), start = 0, end = 1000, edit, isMuted = true))
    }
}
