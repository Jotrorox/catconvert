package dev.jotrorox.catconvert

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class CompressionTest {
    private val jpg = ConvertSettings(ImageFormat.JPG, width = 1000, height = 500, compression = 10)

    @Test
    fun histogramSkipsTransparentPixelsAndCountsLumaAndChannels() {
        val histogram = Histogram()
        histogram.add(intArrayOf(0x0000ff00, 0xffff0000.toInt(), 0xffffffff.toInt(), 0xff000000.toInt()))
        assertEquals(3, histogram[HistogramChannel.LUMA].sum())
        assertEquals(1, histogram[HistogramChannel.LUMA][54])
        assertEquals(1, histogram[HistogramChannel.LUMA][255])
        assertEquals(2, histogram[HistogramChannel.R][255])
        assertEquals(1, histogram[HistogramChannel.G][255])
        assertEquals(2, histogram[HistogramChannel.B][0])
    }

    @Test
    fun sizeSliderHoldsEachMarkAndReleasesInBothDirections() {
        assertEquals(listOf(250, 1000, 2000, 16000), sizeStops)
        for (size in sizeStops) {
            val center = sizePosition(size)
            for (direction in listOf(-1f, 1f)) {
                assertEquals(size, sizeAt(resistedPosition(center + direction * 0.02f)))
                val past = center + direction * 0.05f
                val resisted = resistedPosition(past)
                assertTrue(abs(resisted - center) < abs(past - center))
                assertTrue((sizeAt(resisted) - size) * direction > 0)
                val free = center + direction * 0.08f
                assertEquals(free, resistedPosition(free))
            }
        }
    }

    @Test
    fun sizeSliderMovesForwardAndEveryDisplayedValueRoundTrips() {
        assertEquals(50, sizeAt(0f))
        assertEquals(25_000, sizeAt(1f))
        var previous = 0
        for (step in 0..10_000) {
            val size = sizeAt(resistedPosition(step / 10_000f))
            assertTrue(size >= previous)
            assertEquals(size, sizeAt(sizePosition(size)))
            previous = size
        }
    }

    @Test
    fun acceptsExactLimitsWithoutChangingTheImage() {
        var attempts = 0
        val image = fitImage(jpg, SizeLimit(250_000)) {
            attempts++
            ByteArray(250_000)
        }
        assertEquals(1, attempts)
        assertEquals(jpg, image.settings)
    }

    @Test
    fun findsAQualityWithinTheLimitWithoutResizing() {
        val image = fitImage(jpg, SizeLimit(73_000, allowResize = false, minimumQuality = 50)) {
            ByteArray(it.quality * 1000)
        }
        assertTrue(image.settings.quality in 71..73)
        assertEquals(jpg.width, image.settings.width)
        assertEquals(image.settings.quality * 1000, image.bytes.size)
    }

    @Test
    fun meetsDifferentLimitsWithoutStretchingOrUpscaling() {
        for (kilobytes in listOf(50, 250, 760, 1000, 2000)) {
            val limit = SizeLimit(kilobytes * 1000L, originalBytes = 3_000_000L)
            val image = fitImage(jpg, limit) { ByteArray(it.width * it.height * 5) }
            assertTrue(image.bytes.size <= limit.bytes)
            assertTrue(image.settings.width in 1..jpg.width)
            assertTrue(abs(image.settings.width - 2 * image.settings.height) <= 1)
            assertEquals(65, image.settings.quality)
        }
    }

    @Test
    fun preservesLosslessSettingsAndRejectsImpossibleLimits() {
        val png = jpg.copy(format = ImageFormat.PNG)
        val image = fitImage(png, SizeLimit(40_000)) { ByteArray(it.width * it.height) }
        assertEquals(png.compression, image.settings.compression)
        assertTrue(image.bytes.size <= 40_000)
        assertFails { fitImage(png, SizeLimit(100, allowResize = false)) { ByteArray(101) } }
        assertFails { fitImage(png, SizeLimit(100)) { ByteArray(5000) } }
    }

    @Test
    fun triesToBeatTheOriginalButDoesNotDestroyTinyImages() {
        val limit = SizeLimit(250_000, originalBytes = 5000)
        val image = fitImage(jpg, limit) { ByteArray(it.quality * 70) }
        assertTrue(image.bytes.size < 5000)
        val tiny = jpg.copy(width = 10, height = 5)
        val copy = fitImage(tiny, limit) { ByteArray(5100) }
        assertEquals(10, copy.settings.width)
    }
}
