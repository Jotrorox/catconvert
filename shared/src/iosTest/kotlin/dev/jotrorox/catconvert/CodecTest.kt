package dev.jotrorox.catconvert

import kotlin.test.Test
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
        PickedFile(
            "test.png",
            Surface.makeRasterN32Premul(200, 100).run {
                canvas.drawRect(Rect(0f, 0f, 100f, 100f), Paint().apply { color = Color.RED })
                makeImageSnapshot().encodeToData()!!.bytes
            },
        ),
    )

    private val settings = ConvertSettings(ImageFormat.JPG, width = source.width, height = source.height)

    private fun convert(settings: ConvertSettings) = openImage(PickedFile("out", encodeImage(source, settings)))

    private fun SourceImage.pixel(x: Int, y: Int): Int =
        IntArray(1).also { preview.readPixels(it, x, y, 1, 1) }[0]

    @Test
    fun writesEveryOfferedFormatInEverySize() {
        assertTrue(writableFormats.containsAll(listOf(ImageFormat.JPG, ImageFormat.PNG, ImageFormat.HEIC)))
        println("Writable: $writableFormats")
        for (format in writableFormats) {
            for ((width, height) in listOf(200 to 100, 50 to 26, 320 to 64)) {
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
    fun moreCompressionMakesSmallerFiles() {
        assertTrue(
            encodeImage(source, settings.copy(compression = 90)).size < encodeImage(source, settings.copy(compression = 0)).size,
        )
    }

    @Test
    fun metadataIsAddedAndOnlyKeptWhenAsked() {
        val tagged = settings.copy(metadata = mapOf(MetadataTag.LENS to "Lens 50mm", MetadataTag.CUSTOM to "Hello cat"))
        val first = encodeImage(source, tagged)
        assertTrue("Lens 50mm" in first.decodeToString() && "Hello cat" in first.decodeToString())

        val reopened = openImage(PickedFile("tagged.jpg", first))
        assertTrue("Lens 50mm" in encodeImage(reopened, settings.copy(keepMetadata = true)).decodeToString())
        assertTrue("Lens 50mm" !in encodeImage(reopened, settings).decodeToString())
    }

    @Test
    fun brokenFilesFail() {
        assertFails { openImage(PickedFile("a.jpg", ByteArray(0))) }
        assertFails { openImage(PickedFile("a.jpg", ByteArray(100))) }
    }
}
