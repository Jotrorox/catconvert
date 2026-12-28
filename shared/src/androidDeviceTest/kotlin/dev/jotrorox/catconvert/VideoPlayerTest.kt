package dev.jotrorox.catconvert

import android.graphics.SurfaceTexture
import android.view.Surface
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

class VideoPlayerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val folder = testFolder()
    private val path = "$folder/original$VIDEO_EXTENSION".also { writeFile(it, testVideo) }

    @AfterTest
    fun tearDown() = deleteFolder(folder)

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.nanoTime() + 15_000_000_000
        while (!onMain(condition)) {
            check(System.nanoTime() < end) { "Nothing happens" }
            Thread.sleep(20)
        }
    }

    private fun play(clip: VideoClip) {
        val texture = SurfaceTexture(false).apply { setDefaultBufferSize(clip.size.width, clip.size.height) }
        val surface = Surface(texture)
        val player = onMain { AndroidVideoPlayer(instrumentation.targetContext, clip) }
        try {
            onMain {
                player.player.setVideoSurface(surface)
                assertTrue(!player.isPlaying)
                player.seekTo(300)
                assertTrue(player.position == 300L)
                player.play()
                assertTrue(player.isPlaying)
            }
            // The first one fails on emulators whose hardware decoder doesn't work.
            waitUntil { player.position in 400..clip.duration }
            onMain { player.player.setVideoSurface(surface) }
            waitUntil { !player.isPlaying }
            assertTrue(onMain { player.position } in clip.duration - 100..clip.duration + 50, "${onMain { player.position }}")
            assertTrue(onMain { player.player.playerError } == null)
        } finally {
            onMain { player.release() }
            surface.release()
        }
    }

    @Test
    fun playsAPartToItsEnd() = play(VideoClip(path, IntSize(90, 160), start = 500, end = 1500))

    @Test
    fun playsWithAnEdit() {
        val edit = Edit(turns = 1, mirrored = true, crop = IntRect(60, 0, 120, 90))
        play(VideoClip(path, IntSize(60, 90), start = 0, end = 1000, edit, isMuted = true))
    }
}
