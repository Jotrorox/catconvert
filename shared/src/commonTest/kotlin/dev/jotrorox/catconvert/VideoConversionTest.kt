package dev.jotrorox.catconvert

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

class VideoConversionTest {
    private val folder = testFolder()
    private val path = "$folder/original$VIDEO_EXTENSION".also { writeFile(it, testVideo) }
    private val info = openVideo(path)
    private val device = testDevice()
    private val video = VideoSettings(start = 500, end = 1500)
    private val settings = ConvertSettings(ImageFormat.GIF, width = 90, height = 160, video = video)

    @AfterTest
    fun tearDown() = deleteFolder(folder)

    private suspend fun convert(settings: ConvertSettings): String {
        val file = "$folder/result.mp4"
        device.encodeVideo(path, info, settings, file)
        return file
    }

    /** The strongest colour of a pixel: R, G or B. */
    private fun ImageBitmap.color(x: Int, y: Int): Char {
        val pixel = IntArray(1).also { readPixels(it, x, y, 1, 1) }.single()
        val colors = listOf('R' to (pixel shr 16 and 0xFF), 'G' to (pixel shr 8 and 0xFF), 'B' to (pixel and 0xFF))
        val (strongest, next) = colors.sortedByDescending { it.second }
        assertTrue(strongest.second > next.second + 60, "Unclear colour: ${pixel.toUInt().toString(16)}")
        return strongest.first
    }

    private fun ImageBitmap.topAndBottom() = "${color(width / 2, height / 4)}${color(width / 2, height * 3 / 4)}"

    private fun picture(path: String, time: Long): ImageBitmap = decodePreview(readVideoPicture(path, time))

    private fun assertClose(expected: Long, actual: Long, tolerance: Long) =
        assertTrue(abs(expected - actual) <= tolerance, "$actual instead of $expected")

    @Test
    fun opensAVideoUpright() {
        assertEquals(IntSize(90, 160), IntSize(info.width, info.height))
        assertClose(2000, info.duration, 100)
        assertTrue(info.frameRate in 28f..32f, "$info")
        assertTrue(info.hasSound && info.hasLocation && !info.isHdr && info.bitrate > 0, "$info")
        assertEquals("RG", picture(path, 300).topAndBottom())
        assertEquals("BG", picture(path, 1700).topAndBottom())
        assertEquals("BG", picture(path, info.pictureAt(info.duration)).topAndBottom())
        assertEquals(IntSize(90, 160), picture(path, 0).run { IntSize(width, height) })
    }

    @Test
    fun previewsHaveTheEdit() {
        val small = decodeVideoPicture(path, 300, maxSize = 80)
        assertTrue(small.height in 70..90, "${small.height}")
        assertEquals("RG", small.topAndBottom())
        // Red is on the right after turning, and on the left after mirroring it.
        val edited = decodeVideoPicture(path, 300, Edit(turns = 1, mirrored = true, crop = IntRect(60, 0, 120, 90)))
        assertEquals("RG", "${edited.color(edited.width / 6, 40)}${edited.color(edited.width * 2 / 3, 40)}")
    }

    @Test
    fun rejectsOtherFiles() {
        val file = "$folder/broken$VIDEO_EXTENSION"
        writeFile(file, ByteArray(5000) { it.toByte() })
        assertFails { openVideo(file) }
        assertFails { readVideoPicture(file, 0) }
    }

    @Test
    fun writesThePartWithEveryCodec() = runTest {
        assertTrue(VideoCodec.H264 in writableCodecs)
        for (codec in writableCodecs) {
            val file = convert(settings.copy(video = video.copy(codec = codec)))
            val result = openVideo(file)
            assertEquals(IntSize(90, 160), IntSize(result.width, result.height), codec.label)
            assertClose(1000, result.duration, 120)
            assertTrue(result.hasSound, codec.label)
            assertClose(30, (result.frameRate * result.duration / 1000).toLong(), 3)
            assertEquals("RG", picture(file, 100).topAndBottom(), codec.label)
            assertEquals("BG", picture(file, 850).topAndBottom(), codec.label)
        }
    }

    @Test
    fun resizesAndMutes() = runTest {
        val file = convert(settings.copy(width = 301, height = 100, video = VideoSettings(end = info.duration, mute = true)))
        val result = openVideo(file)
        assertEquals(IntSize(300, 100), IntSize(result.width, result.height))
        assertTrue(!result.hasSound)
        assertClose(2000, result.duration, 100)
    }

    @Test
    fun turnsMirrorsAndCrops() = runTest {
        val turned = convert(
            settings.copy(edit = Edit(turns = 1, mirrored = true, crop = IntRect(60, 0, 120, 90)), width = 120, height = 180),
        )
        val picture = picture(turned, 100)
        assertEquals(IntSize(120, 180), IntSize(picture.width, picture.height))
        // The border between the colours is at a third.
        assertEquals("RRGG", listOf(10, 30, 50, 110).map { picture.color(it, 90) }.joinToString(""))
        val cropped = picture(convert(settings.copy(edit = Edit(crop = IntRect(0, 60, 90, 120)), width = 180, height = 120)), 100)
        assertEquals("RRGG", listOf(10, 30, 50, 110).map { cropped.color(90, it) }.joinToString(""))
        val back = picture(convert(settings.copy(edit = Edit(turns = 3), width = 160, height = 90)), 100)
        assertEquals("RG", "${back.color(40, 45)}${back.color(120, 45)}")
    }

    @Test
    fun forgetsTheLocationUnlessAsked() = runTest {
        fun hasCoordinates(file: String) = "+48.2" in readFile(file).decodeToString() || openVideo(file).hasLocation
        assertTrue(hasCoordinates(path))
        assertTrue(!hasCoordinates(convert(settings)))
        assertTrue(!hasCoordinates(convert(settings.copy(keepLocation = true))))
        assertTrue(!hasCoordinates(convert(settings.copy(keepMetadata = true))))
        assertTrue(hasCoordinates(convert(settings.copy(keepMetadata = true, keepLocation = true))))
    }

    @Test
    fun makesAnimationsInEveryFormat() = runTest {
        for (format in writableFormats.filter { it.animated }) {
            val bytes = device.encodeAnimation(path, info, settings.copy(format = format, width = 45, height = 80, compression = 0))
            val frames = readAnimation(bytes).use { reader -> generateSequence { reader.next() }.toList() }
            assertEquals(IntSize(45, 80), frames.first().image.run { IntSize(width, height) })
            // Equal pictures after each other can become a single one, so only their time counts.
            val times = frames.map { it.image.topAndBottom() to it.duration }
            assertEquals(1000, times.sumOf { it.second }, "${format.label}: $times")
            assertTrue(times.filter { it.first == "RG" }.sumOf { it.second } in 400..600, "${format.label}: $times")
            assertEquals(listOf("RG", "BG"), times.map { it.first }.distinct(), format.label)
        }
    }

    @Test
    fun animationsHaveTheEditAndCanBeFasterThanTheVideo() = runTest {
        val edit = Edit(turns = 1, mirrored = true, crop = IntRect(60, 0, 120, 90))
        val part = VideoSettings(start = 0, end = 500, frameRate = 50)
        val bytes = device.encodeAnimation(path, info, settings.copy(edit = edit, width = 60, height = 90, video = part))
        val frames = readAnimation(bytes).use { reader -> generateSequence { reader.next() }.toList() }
        assertClose(500, frames.sumOf { it.duration }.toLong(), 40)
        assertEquals("RG", frames.first().image.run { "${color(10, 45)}${color(40, 45)}" })
    }

    @Test
    fun stopsWhenItIsCancelled() = runTest {
        withContext(Dispatchers.Default) {
            repeat(3) { round ->
                val large = settings.copy(width = 1080, height = 1920, video = VideoSettings(end = info.duration, frameRate = 30))
                val job = launch {
                    if (round == 1) device.encodeAnimation(path, info, large) else device.encodeVideo(path, info, large, "$folder/x.mp4")
                }
                delay(50L + 100 * round)
                job.cancelAndJoin()
            }
        }
        // Everything still works afterwards.
        assertEquals("RG", picture(convert(settings), 100).topAndBottom())
    }
}
