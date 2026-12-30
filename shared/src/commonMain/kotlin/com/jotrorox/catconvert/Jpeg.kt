package com.jotrorox.catconvert

// Both systems can only write metadata into some formats, but always into JPG. For the built-in
// codecs it is written into a tiny JPG first, and then taken out of that.

internal const val EXIF_HEADER = "Exif\u0000\u0000"
internal const val XMP_HEADER = "http://ns.adobe.com/xap/1.0/\u0000"

/** The metadata in this JPG that starts with [header], without the header itself. */
internal fun ByteArray.jpegMetadata(header: String): ByteArray? {
    val prefix = header.encodeToByteArray()
    fun byte(index: Int) = this[index].toInt() and 0xFF
    var start = 2 // After the marker every JPG starts with.
    while (start + 4 <= size && byte(start) == 0xFF) {
        val marker = byte(start + 1)
        if (marker == 0xDA) return null // The image itself.
        val end = start + 2 + (byte(start + 2) shl 8 or byte(start + 3))
        val content = start + 4
        if (end > size) return null
        if (marker == 0xE1 && end - content > prefix.size && prefix.indices.all { this[content + it] == prefix[it] }) {
            return copyOfRange(content + prefix.size, end)
        }
        start = end
    }
    return null
}
