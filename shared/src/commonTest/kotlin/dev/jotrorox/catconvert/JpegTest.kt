package dev.jotrorox.catconvert

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

class JpegTest {
    private fun segment(marker: Int, content: ByteArray): ByteArray {
        val size = content.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (size shr 8).toByte(), size.toByte()) + content
    }

    private val start = byteArrayOf(0xFF.toByte(), 0xD8.toByte())
    private val exif = ByteArray(300) { it.toByte() }
    private val xmp = "<xml/>".encodeToByteArray()

    @Test
    fun findsBothKindsOfMetadata() {
        val jpeg = start + segment(0xE0, ByteArray(14)) +
            segment(0xE1, XMP_HEADER.encodeToByteArray() + xmp) +
            segment(0xE1, EXIF_HEADER.encodeToByteArray() + exif) +
            segment(0xDA, ByteArray(6))
        assertContentEquals(exif, jpeg.jpegMetadata(EXIF_HEADER))
        assertContentEquals(xmp, jpeg.jpegMetadata(XMP_HEADER))
    }

    @Test
    fun survivesFilesWithoutMetadata() {
        val hidden = segment(0xE1, EXIF_HEADER.encodeToByteArray() + exif)
        for (bytes in listOf(
            ByteArray(0),
            start,
            start + segment(0xDA, ByteArray(6)) + hidden,
            (start + hidden).copyOf(100),
        )) {
            assertNull(bytes.jpegMetadata(EXIF_HEADER))
        }
    }
}
