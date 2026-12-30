package com.jotrorox.catconvert

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue
import org.jetbrains.skia.Color
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

class CodecTest {
    /** Red on the left, clear on the right. */
    private val source = openImage(
        Surface.makeRasterN32Premul(200, 100).run {
            canvas.drawRect(Rect(0f, 0f, 100f, 100f), Paint().apply { color = Color.RED })
            makeImageSnapshot().encodeToData()!!.bytes
        },
    )

    private val settings = ConvertSettings(ImageFormat.JPG, width = source.width, height = source.height)

    private fun convert(settings: ConvertSettings) = openImage(encodeImage(source, settings))

    private fun SourceImage.pixel(x: Int, y: Int): Int =
        IntArray(1).also { decodePreview(bytes).readPixels(it, x, y, 1, 1) }[0]

    @Test
    fun writesEveryOfferedFormatInEverySize() {
        assertEquals(ImageFormat.entries.toSet(), writableFormats)
        for (format in writableFormats) {
            for ((width, height) in listOf(200 to 100, 50 to 26, 320 to 64, 151 to 77)) {
                val result = convert(settings.copy(format = format, width = width, height = height))
                assertEquals(width to height, result.width to result.height, "$format")
                val left = result.pixel(width / 4, height / 2)
                assertTrue((left shr 16 and 0xFF) > 230 && (left and 0xFF) < 30, "$format: ${left.toUInt().toString(16)}")
            }
        }
    }

    @Test
    fun jpgFillsClearAreasWithWhiteAndPngKeepsThem() {
        for (width in listOf(200, 100)) {
            val scaled = settings.copy(width = width, height = width / 2)
            val white = convert(scaled).pixel(width * 3 / 4, 20)
            assertTrue((0..2).all { (white shr it * 8 and 0xFF) > 250 }, white.toUInt().toString(16))
            assertEquals(0, convert(scaled.copy(format = ImageFormat.PNG)).pixel(width * 3 / 4, 20))
        }
    }

    @Test
    fun onlyJpgLosesTransparency() {
        for (format in writableFormats) {
            val pixel = convert(settings.copy(format = format)).pixel(180, 20)
            assertEquals(if (format == ImageFormat.JPG) 255 else 0, pixel ushr 24, "$format")
        }
    }

    /** Many colours, with an odd size. */
    private val colorful = openImage(
        Surface.makeRasterN32Premul(151, 77).run {
            for (y in 0 until 77) {
                for (x in 0 until 151) {
                    val pixel = Color.makeRGB(x * 255 / 150, y * 255 / 76, (x * y) % 256)
                    canvas.drawRect(Rect.makeXYWH(x.toFloat(), y.toFloat(), 1f, 1f), Paint().apply { color = pixel })
                }
            }
            makeImageSnapshot().encodeToData()!!.bytes
        },
    )

    private fun SourceImage.pixels(): IntArray =
        IntArray(width * height).also { decodePreview(bytes).readPixels(it, 0, 0, width, height) }

    @Test
    fun losslessKeepsEveryPixel() {
        for (format in losslessFormats) {
            val file = encodeImage(colorful, ConvertSettings(format, lossless = true, width = 151, height = 77))
            assertContentEquals(colorful.pixels(), openImage(file).pixels(), "$format")
        }
    }

    @Test
    fun colorsStayCloseWithEveryFormat() {
        val expected = colorful.pixels()
        // With 256 colours, a GIF can't show each of these.
        for (format in writableFormats - ImageFormat.GIF) {
            val file = encodeImage(colorful, ConvertSettings(format, compression = 5, width = 151, height = 77))
            val actual = openImage(file).pixels()
            for (shift in listOf(16, 8)) { // Blue changes too quickly for formats that store fewer colours.
                val difference = expected.indices.sumOf {
                    abs((expected[it] shr shift and 0xFF) - (actual[it] shr shift and 0xFF)).toDouble()
                } / expected.size
                assertTrue(difference < 12, "$format is off by $difference")
            }
        }
    }

    @Test
    fun moreCompressionMakesSmallerFiles() {
        for (format in writableFormats.filter { it.lossy }) {
            val sizes = listOf(0, 25, 50, 90).map {
                encodeImage(colorful, ConvertSettings(format, compression = it, width = 151, height = 77)).size
            }
            assertEquals(sizes.sortedDescending(), sizes, "$format")
        }
    }

    @Test
    fun effortChangesTheFileButNotLosslessPixels() {
        for (format in ImageFormat.entries.filter { hasEffort(it, lossless = true, animated = false) }) {
            for (lossless in listOf(false, true)) {
                val files = Effort.entries.map {
                    encodeImage(colorful, ConvertSettings(format, lossless = lossless, effort = it, width = 151, height = 77))
                }
                assertTrue(!files.last().contentEquals(files.first()), "$format, $lossless")
                if (!lossless) continue // JPEG XL then uses some of the effort for a better picture, not a smaller file.
                assertTrue(files.last().size < files.first().size, "$format: ${files.map { it.size }}")
                for (file in files) assertContentEquals(colorful.pixels(), openImage(file).pixels(), "$format")
            }
        }
    }

    /** What iOS 16 does with every JPEG XL file. */
    @Test
    fun readsJpegXlWithoutTheSystem() {
        val jxl = settings.copy(format = ImageFormat.JXL, keepMetadata = true, keepLocation = true)
        val photo = openImage(photoWithLocation(source.bytes))
        val png = openImage(jxlToPng(encodeImage(photo, jxl)))
        assertEquals(200 to 100, png.width to png.height)
        assertTrue(png.hasLocation && "Lens 50mm" in imageProperties(png.bytes).toString())

        val clear = openImage(jxlToPng(encodeImage(source, jxl)))
        assertEquals(0, clear.pixel(180, 20))
        assertTrue(!clear.hasLocation && (clear.pixel(20, 20) shr 16 and 0xFF) > 230)
    }

    @Test
    fun metadataIsAddedAndOnlyKeptWhenAsked() {
        val tagged = settings.copy(metadata = mapOf(MetadataTag.LENS to "Lens 50mm", MetadataTag.CUSTOM to "Hello cat"))
        val first = encodeImage(source, tagged)
        assertTrue("Lens 50mm" in first.decodeToString() && "Hello cat" in first.decodeToString())

        val reopened = openImage(first)
        assertTrue("Lens 50mm" in encodeImage(reopened, settings.copy(keepMetadata = true)).decodeToString())
        assertTrue("Lens 50mm" !in encodeImage(reopened, settings).decodeToString())
    }

    @Test
    fun turnsMirrorsAndCropsExactly() {
        // Four coloured quarters: red, green / blue, white.
        val quarters = openImage(
            Surface.makeRasterN32Premul(40, 20).run {
                for ((index, quarterColor) in listOf(Color.RED, Color.GREEN, Color.BLUE, Color.WHITE).withIndex()) {
                    val x = index % 2 * 20f
                    val y = index / 2 * 10f
                    canvas.drawRect(Rect(x, y, x + 20, y + 10), Paint().apply { color = quarterColor })
                }
                makeImageSnapshot().encodeToData()!!.bytes
            },
        )
        // The quarters clockwise from the top left, after 0 to 3 clockwise turns.
        val clockwise = listOf(Color.RED, Color.GREEN, Color.WHITE, Color.BLUE)
        for ((turns, mirrored) in (0..3).flatMap { listOf(it to false, it to true) }) {
            val (width, height) = Edit(turns).size(40, 20)
            // One pixel less on each side.
            val crop = IntRect(1, 1, width - 1, height - 1)
            val edit = Edit(turns, crop, mirrored)
            val png = ConvertSettings(ImageFormat.PNG, width = crop.width, height = crop.height, edit = edit)
            val result = openImage(encodeImage(quarters, png))
            assertEquals(crop.size, IntSize(result.width, result.height))
            val middleX = width / 2 - 1
            val middleY = height / 2 - 1
            // Right beside the middle, where a shift by one pixel or any blur would show.
            val pixels = listOf(
                result.pixel(middleX - 1, middleY - 1),
                result.pixel(middleX, middleY - 1),
                result.pixel(middleX, middleY),
                result.pixel(middleX - 1, middleY),
            )
            val turned = List(4) { clockwise[(it - turns + 4) % 4] }
            val expected = if (mirrored) listOf(turned[1], turned[0], turned[3], turned[2]) else turned
            assertEquals(expected, pixels, "$turns turns, mirrored: $mirrored")
            val preview = decodePreview(quarters.bytes, edit)
            assertEquals(crop.size, IntSize(preview.width, preview.height))
            assertEquals(expected[0], IntArray(1).also { preview.readPixels(it, middleX - 1, middleY - 1, 1, 1) }[0])
        }
    }

    @Test
    fun locationIsOnlyKeptWhenAsked() {
        val photo = openImage(photoWithLocation(source.bytes))
        assertTrue(photo.hasLocation && !source.hasLocation)
        for (format in writableFormats.filter { it.hasMetadata }) {
            val kept = settings.copy(format = format, keepMetadata = true)
            fun properties(settings: ConvertSettings) = imageProperties(encodeImage(photo, settings)).toString()

            val withoutLocation = properties(kept)
            assertTrue("Lens 50mm" in withoutLocation, "$format: $withoutLocation")
            assertTrue("GPS" !in withoutLocation && "Vienna" !in withoutLocation, "$format: $withoutLocation")
            assertTrue(!openImage(encodeImage(photo, kept)).hasLocation, "$format")
            assertTrue(openImage(encodeImage(photo, kept.copy(keepLocation = true))).hasLocation, "$format")
            assertTrue("Lens 50mm" !in properties(kept.copy(keepMetadata = false, keepLocation = true)))
            assertTrue(!openImage(encodeImage(photo, kept.copy(keepMetadata = false, keepLocation = true))).hasLocation)
        }
    }

    @Test
    fun brokenFilesFail() {
        assertFails { openImage(ByteArray(0)) }
        assertFails { openImage(ByteArray(100)) }
    }
}
