package com.jotrorox.catconvert

import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoTest {
    private val info = VideoInfo(
        width = 1920,
        height = 1080,
        duration = 60_000,
        frameRate = 30f,
        bitrate = 20_000_000,
        hasSound = true,
        hasLocation = false,
        isHdr = false,
    )
    private val video = VideoSettings(end = 60_000)
    private val settings = ConvertSettings(ImageFormat.JPG, width = 1920, height = 1080, video = video)

    @Test
    fun samplesStayInsideThePartThatIsKept() {
        val part = video.copy(start = 10_000, end = 20_000)
        fun sample(position: Long) = part.copy(position = position).sample().run { start to end }
        assertEquals(14_500L to 15_500L, sample(15_000))
        assertEquals(10_000L to 11_000L, sample(10_000))
        assertEquals(19_000L to 20_000L, sample(20_000))
        assertEquals(10_000L to 10_300L, part.copy(end = 10_300, position = 10_300).sample().run { start to end })
        for (position in 10_000L..20_000L step 37) {
            val sample = part.copy(position = position, frameRate = 15).sample()
            assertTrue(sample.start in 10_000..position && sample.end in position..20_000, "$position: $sample")
            assertEquals(0, (position - sample.start) % (1000 / 15))
        }
    }

    @Test
    fun theBitrateFollowsTheSettings() {
        fun bitrate(change: ConvertSettings.() -> ConvertSettings) = videoBitrate(settings.change(), info)
        val normal = bitrate { this }
        assertTrue(normal in 3_000_000..10_000_000, "$normal")
        assertTrue(bitrate { copy(compression = 80) } < normal / 3)
        assertTrue(bitrate { copy(width = 960, height = 540) } < normal / 3)
        assertTrue(bitrate { copy(video = this@VideoTest.video.copy(codec = VideoCodec.HEVC)) } < normal)
        assertEquals(1_000_000, videoBitrate(settings, info.copy(bitrate = 1_000_000)))
        assertEquals(normal, videoBitrate(settings, info.copy(bitrate = 0)))
    }

    @Test
    fun estimatesTheWholeFile() {
        val sample = video.copy(position = 30_000).sample()
        assertEquals(6_000_000, estimateSize(settings, info, sample, 100_000))
        // The sample can start with an expensive picture, which doesn't come sixty times.
        val most = (videoBitrate(settings, info) + AUDIO_BITRATE) * 60L / 8
        assertEquals(most, estimateSize(settings, info, sample, 50_000_000))
        val animation = settings.copy(video = video.copy(output = VideoOutput.ANIMATION))
        assertEquals(3_000_000_000, estimateSize(animation, info, sample, 50_000_000))
    }

    @Test
    fun sizesSuitTheirUse() {
        assertEquals(IntSize(100, 50), settings.copy(width = 101, height = 51).videoSize)
        assertEquals(IntSize(2, 2), settings.copy(width = 1, height = 1).videoSize)
        assertEquals(IntSize(480, 270), IntSize(1920, 1080).fitInto(480))
        assertEquals(IntSize(1, 480), IntSize(2, 4000).fitInto(480))
        assertEquals(IntSize(90, 160), IntSize(90, 160).fitInto(480))
    }

    @Test
    fun picturesOfAnAnimationKeepTheTime() {
        val durations = List(30) { animationTime(it + 1, 15) - animationTime(it, 15) }
        assertEquals(2000, durations.sum())
        assertEquals(setOf(66, 67), durations.toSet())
    }

    @Test
    fun readsTheTimesItWrites() {
        for (time in listOf(0L, 90L, 1_500L, 62_500L, 3_599_990L, 3_600_000L, 36_061_010L)) {
            assertEquals(time, parsePosition(formatPosition(time)))
        }
        assertEquals("1:02.50", formatPosition(62_500))
        assertEquals("1:00:00.00", formatPosition(3_600_000))
        assertEquals(90_000, parsePosition("90"))
        assertEquals(1_500, parsePosition(" 1,5 "))
        for (text in listOf("", "a", "1:", "-1", "1:2:3:4", "1.2.3")) assertNull(parsePosition(text), text)
    }

    @Test
    fun theLastPictureIsBeforeTheEnd() {
        assertEquals(59_967, info.pictureAt(60_000))
        assertEquals(1_000, info.pictureAt(1_000))
        assertEquals(0, info.copy(duration = 10).pictureAt(10))
    }
}
