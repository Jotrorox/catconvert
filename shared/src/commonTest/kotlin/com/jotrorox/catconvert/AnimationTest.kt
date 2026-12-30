package com.jotrorox.catconvert

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest

class AnimationTest {
    /**
     * 8 × 4 pixels, shown twice: a red square on the left for 50 ms, a green one on the right for 120 ms,
     * and a blue one on the left for 200 ms. The rest is clear.
     */
    private val gif = openImage(
        byteArrayOf('G', 'I', 'F', '8', '9', 'a') + bytes(8, 0, 4, 0, 0x91, 0, 0) +
            bytes(255, 0, 0, 0, 255, 0, 0, 0, 255, 0, 0, 0) +
            bytes(0x21, 0xFF, 11) + "NETSCAPE2.0".encodeToByteArray() + bytes(3, 1, 1, 0, 0) +
            square(color = 0, left = 0, delay = 5) +
            square(color = 1, left = 4, delay = 12) +
            square(color = 2, left = 0, delay = 20) +
            bytes(0x3B),
    )

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun byteArrayOf(vararg values: Char) = ByteArray(values.size) { values[it].code.toByte() }

    /** A picture that is removed again before the next one. */
    private fun square(color: Int, left: Int, delay: Int): ByteArray {
        // Without real compression: the code that starts over after every second pixel keeps all codes 3 bits long.
        val codes = (0 until 16).flatMap { if (it % 2 == 0) listOf(4, color) else listOf(color) } + 5
        val data = ByteArray((codes.size * 3 + 7) / 8)
        codes.forEachIndexed { index, code ->
            for (bit in 0 until 3) {
                val at = index * 3 + bit
                if (code shr bit and 1 == 1) data[at / 8] = (data[at / 8].toInt() or (1 shl at % 8)).toByte()
            }
        }
        return bytes(0x21, 0xF9, 4, 2 shl 2, delay, 0, 0, 0) + bytes(0x2C, left, 0, 0, 0, 4, 0, 4, 0, 0) +
            bytes(2, data.size) + data + bytes(0)
    }

    private val settings = ConvertSettings(ImageFormat.GIF, compression = 0, width = 8, height = 4)
    private val animatedFormats = writableFormats.filter { it.animated }

    /** The pixels and duration of every picture. */
    private fun ByteArray.frames(edit: Edit = Edit()): List<Pair<List<Int>, Int>> = readAnimation(this, edit).use { reader ->
        generateSequence { reader.next() }.map { frame ->
            val size = frame.image.width * frame.image.height
            IntArray(size).also { frame.image.readPixels(it) }.toList() to frame.duration
        }.toList()
    }

    private fun picture(color: Long, isLeft: Boolean) = List(32) { if ((it % 8 < 4) == isLeft) color.toInt() else 0 }

    private val expected = listOf(
        picture(0xFFFF0000, true) to 50,
        picture(0xFF00FF00, false) to 120,
        picture(0xFF0000FF, true) to 200,
    )

    @Test
    fun readsAnimations() {
        assertTrue(gif.isAnimated)
        assertEquals(8 to 4, gif.width to gif.height)
        assertEquals(expected, gif.bytes.frames())
        val first = IntArray(32).also { decodePreview(gif.bytes).readPixels(it) }
        assertEquals(expected[0].first, first.toList())
    }

    @Test
    fun keepsAnimationsInEveryFormatThatCan() {
        assertEquals(listOf(ImageFormat.GIF, ImageFormat.WEBP, ImageFormat.JXL), animatedFormats)
        for (format in animatedFormats) {
            val lossless = format in losslessFormats
            val result = openImage(encodeImage(gif, settings.copy(format = format, lossless = lossless)))
            assertTrue(result.isAnimated, "$format")
            val frames = result.bytes.frames()
            if (lossless || format == ImageFormat.GIF) assertEquals(expected, frames, "$format")
            assertEquals(expected.map { it.second }, frames.map { it.second }, "$format")
            // Back again, which also shows that the number of repetitions is the same.
            if (lossless) assertEquals(openedAgain(gif), openedAgain(result), "$format")
        }
    }

    private fun openedAgain(image: SourceImage) = Base64.encode(encodeImage(image, settings))

    @Test
    fun otherFormatsKeepTheFirstPicture() {
        for (format in writableFormats - animatedFormats.toSet()) {
            val result = openImage(encodeImage(gif, settings.copy(format = format)))
            assertTrue(!result.isAnimated && result.width == 8 && result.height == 4, "$format")
            val pixel = IntArray(1).also { decodePreview(result.bytes).readPixels(it, 1, 1, 1, 1) }[0]
            assertTrue((pixel shr 16 and 0xFF) > 200 && (pixel and 0xFF) < 60, "$format: ${pixel.toUInt().toString(16)}")
        }
    }

    @Test
    fun cropsTurnsAndScalesEveryPicture() {
        // The left half, turned: only the first and last picture have something there.
        val edit = Edit(turns = 1, crop = IntRect(0, 0, 4, 4))
        val large = settings.copy(width = 12, height = 12, edit = edit, scaling = Scaling.NEAREST)
        for (format in animatedFormats.filter { it == ImageFormat.GIF || it in losslessFormats }) {
            val result = openImage(encodeImage(gif, large.copy(format = format, lossless = true)))
            assertEquals(12 to 12, result.width to result.height)
            val colors = result.bytes.frames().map { (pixels, duration) -> pixels.distinct().single() to duration }
            assertEquals(listOf(0xFFFF0000.toInt() to 50, 0 to 120, 0xFF0000FF.toInt() to 200), colors, "$format")
        }
        assertEquals(listOf(16, 16, 16), gif.bytes.frames(edit).map { it.first.size })
    }

    @Test
    fun aSinglePictureIsNoAnimation() {
        for (format in animatedFormats) {
            val still = openImage(encodeImage(gif, settings.copy(format = ImageFormat.PNG)))
            assertTrue(!openImage(encodeImage(still, settings.copy(format = format))).isAnimated, "$format")
        }
    }

    @Test
    fun conversionsCanBeCancelled() {
        var calls = 0
        assertFails { encodeImage(gif, settings) { if (++calls == 2) throw CancellationException("Stop") } }
        assertEquals(2, calls)
    }

    @Test
    fun readsFilesThatWereCutOff() {
        val cut = openImage(gif.bytes.copyOf(gif.bytes.size - 5))
        assertEquals(expected.take(2), cut.bytes.frames())
    }

    private class FakeReader(private val pictures: List<Pair<ImageBitmap, Int>>) : AnimationReader {
        private var next = 0
        override fun next() = pictures.getOrNull(next++)?.let { (image, duration) -> AnimationFrame(image, duration) }
        override fun close() = Unit
    }

    @Test
    fun showsTheFirstPictureWhilePaused() = runTest {
        val images = List(2) { decodePreview(gif.bytes) }
        val shown = mutableListOf<ImageBitmap>()
        try {
            playTogether(
                listOf { FakeReader(images.map { it to 1_000 }) },
                awaitTurn = { throw CancellationException("Still paused") },
            ) { shown += it }
        } catch (_: CancellationException) {
        }
        assertEquals(images.take(1), shown)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun playsBothAtTheirOwnTimes() = runTest {
        val (a, b, c, d) = List(4) { decodePreview(gif.bytes) }
        val names = mapOf(a to "a", b to "b", c to "c", d to "d")
        val shown = mutableListOf<String>()
        try {
            playTogether(
                listOf(
                    { FakeReader(listOf(a to 5_000, b to 5_000)) },
                    { FakeReader(listOf(c to 8_000, d to 1_000)) },
                ),
            ) { images ->
                // Decoding takes a little real time.
                shown += "${(currentTime + 500) / 1000} ${images.joinToString("") { names.getValue(it) }}"
                if (shown.size == 6) throw CancellationException("Enough")
            }
        } catch (_: CancellationException) {
        }
        assertEquals(listOf("0 ac", "5 bc", "8 bd", "9 bd", "10 ac", "15 bc"), shown)
    }
}
