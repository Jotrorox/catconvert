package dev.jotrorox.catconvert

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class CodecTest {
    private fun png(bitmap: Bitmap): ByteArray =
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    /** Red on the left, clear on the right. */
    private val source = openImage(
        png(
            Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).also {
                Canvas(it).drawRect(0f, 0f, 100f, 100f, Paint().apply { color = Color.RED })
            },
        ),
    )

    /** Many colours, with the odd size that decoders get wrong most often. */
    private val colorful = Bitmap.createBitmap(151, 77, Bitmap.Config.ARGB_8888).also {
        for (y in 0 until 77) for (x in 0 until 151) it.setPixel(x, y, Color.rgb(x * 255 / 150, y * 255 / 76, (x * y) % 256))
    }

    private val settings = ConvertSettings(ImageFormat.JPG, width = source.width, height = source.height)

    private fun convert(settings: ConvertSettings) = openImage(encodeImage(source, settings))

    private fun SourceImage.pixels(): IntArray =
        IntArray(width * height).also { decodePreview(bytes).readPixels(it, 0, 0, width, height) }

    private fun SourceImage.pixel(x: Int, y: Int): Int = pixels()[y * width + x]

    private fun assertRed(pixel: Int, message: String) = assertTrue(
        pixel ushr 24 > 250 && (pixel shr 16 and 0xFF) > 230 && (pixel shr 8 and 0xFF) < 30 && (pixel and 0xFF) < 30,
        "$message: ${pixel.toUInt().toString(16)}",
    )

    @Test
    fun writesEveryFormatInEverySize() {
        assertEquals(ImageFormat.entries.toSet(), writableFormats)
        for (format in writableFormats) {
            for ((width, height) in listOf(200 to 100, 50 to 26, 320 to 64, 1 to 1, 3 to 201)) {
                val result = convert(settings.copy(format = format, width = width, height = height))
                assertEquals(width to height, result.width to result.height, "$format")
                if (width > 4) assertRed(result.pixel(width / 4, height / 2), "$format $width × $height")
            }
        }
    }

    @Test
    fun otherAppsCanOpenHeicAndAvif() {
        for (format in listOf(ImageFormat.HEIC, ImageFormat.AVIF)) {
            for ((width, height) in listOf(200 to 100, 151 to 77)) {
                val opaque = Edit(crop = androidx.compose.ui.unit.IntRect(0, 0, 100, 100))
                val file = encodeImage(source, settings.copy(format = format, width = width, height = height, edit = opaque))
                val bitmap = BitmapFactory.decodeByteArray(file, 0, file.size)
                assertEquals(width to height, bitmap.width to bitmap.height, "$format")
                assertRed(bitmap.getPixel(width - 1, height - 1), "$format")
            }
        }
    }

    @Test
    fun heicMovesNoEdges() {
        // The edge is between two of the blocks of 2 × 2 pixels that share a colour. Video encoders
        // only take some sizes, and the rest must not be stretched to one of these.
        for ((width, height) in listOf(8 to 4, 200 to 100, 504 to 34, 516 to 1026, 1500 to 1000)) {
            val file = encodeImage(source, settings.copy(ImageFormat.HEIC, width = width, height = height, scaling = Scaling.NEAREST))
            val bitmap = BitmapFactory.decodeByteArray(file, 0, file.size)
            for (y in listOf(0, height - 1)) {
                assertRed(bitmap.getPixel(width / 2 - 1, y), "Left of the edge, $width × $height")
                assertTrue(bitmap.getPixel(width / 2, y) and 0xFF > 200, "Right of the edge, $width × $height")
            }
        }
    }

    @Test
    fun writesLargeHeicPictures() {
        val large = settings.copy(format = ImageFormat.HEIC, width = 4500, height = 1500, scaling = Scaling.NEAREST)
        val file = encodeImage(source, large)
        for (shrink in listOf(PREVIEW_SIZE, 100)) {
            val preview = decodePreview(file, maxSize = shrink)
            val pixels = IntArray(preview.width * preview.height).also { preview.readPixels(it) }
            assertRed(pixels[0], "Top left")
            assertRed(pixels[pixels.size - preview.width], "Bottom left")
            assertTrue(pixels.last() and 0xFF > 230, "Bottom right")
        }
        assertEquals(4500 to 1500, openImage(file).run { width to height })
    }

    @Test
    fun onlyJpgAndHeicLoseTransparency() {
        for (format in writableFormats) {
            val pixel = convert(settings.copy(format = format)).pixel(180, 20)
            assertEquals(if (format in setOf(ImageFormat.JPG, ImageFormat.HEIC)) 255 else 0, pixel ushr 24, "$format")
        }
    }

    @Test
    fun losslessKeepsEveryPixel() {
        val image = openImage(png(colorful))
        for (format in losslessFormats) {
            val file = encodeImage(image, ConvertSettings(format, lossless = true, width = 151, height = 77))
            assertContentEquals(image.pixels(), openImage(file).pixels(), "$format")
        }
    }

    @Test
    fun colorsStayCloseWithEveryFormat() {
        val image = openImage(png(colorful))
        val expected = image.pixels()
        // With 256 colours, a GIF can't show each of these.
        for (format in writableFormats - ImageFormat.GIF) {
            val file = encodeImage(image, ConvertSettings(format, compression = 5, width = 151, height = 77))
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
        val image = openImage(png(colorful))
        for (format in writableFormats.filter { it.lossy }) {
            val sizes = listOf(0, 25, 50, 90).map {
                encodeImage(image, ConvertSettings(format, compression = it, width = 151, height = 77)).size
            }
            assertEquals(sizes.sortedDescending(), sizes, "$format")
        }
    }

    @Test
    fun metadataAndLocationAreOnlyKeptWhenAsked() {
        val file = File.createTempFile("photo", ".jpg")
        file.writeBytes(encodeImage(source, settings))
        ExifInterface(file).apply {
            setLatLong(48.2, 16.37)
            setAttribute(ExifInterface.TAG_LENS_MODEL, "Lens 50mm")
            saveAttributes()
        }
        val photo = openImage(file.readBytes())
        file.delete()
        assertTrue(photo.hasLocation)

        for (format in writableFormats.filter { it.hasMetadata }) {
            // Opening the result once more also reads the metadata of formats that only the built-in codecs know.
            fun reopened(settings: ConvertSettings): SourceImage {
                val converted = openImage(encodeImage(photo, settings.copy(format = format)))
                val jpg = settings.copy(format = ImageFormat.JPG, keepMetadata = true, keepLocation = true)
                assertEquals(converted.hasLocation, openImage(encodeImage(converted, jpg)).hasLocation, "$format")
                return openImage(encodeImage(converted, jpg))
            }

            fun SourceImage.lens() =
                ExifInterface(ByteArrayInputStream(bytes)).getAttribute(ExifInterface.TAG_LENS_MODEL)

            val kept = reopened(settings.copy(keepMetadata = true))
            assertEquals("Lens 50mm", kept.lens(), "$format")
            assertTrue(!kept.hasLocation, "$format")
            assertTrue(reopened(settings.copy(keepMetadata = true, keepLocation = true)).hasLocation, "$format")
            val removed = reopened(settings)
            assertTrue(removed.lens() == null && !removed.hasLocation, "$format")
        }
    }

    @Test
    fun brokenFilesFail() {
        assertFails { openImage(ByteArray(0)) }
        assertFails { openImage(ByteArray(100)) }
        for (format in listOf(ImageFormat.AVIF, ImageFormat.HEIC, ImageFormat.JXL)) {
            val half = encodeImage(source, settings.copy(format = format)).run { copyOf(size / 2) }
            assertFails("$format") { decodePreview(half) }
        }
    }
}
