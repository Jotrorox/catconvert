package dev.jotrorox.catconvert.codecs

import android.graphics.Bitmap

/** The encoders and decoders built into the app. See codecs.h. These throw an IOException when they fail. */
object Codecs {
    init {
        System.loadLibrary("catcodecs")
    }

    // Keep in sync with cat_format in codecs.h.
    const val WEBP = 0
    const val AVIF = 1
    const val JXL = 2
    const val GIF = 3

    /** Loads the library for the classes below. */
    internal fun load() = Unit

    class Info(
        /** The size of the upright image. */
        @JvmField val width: Int,
        @JvmField val height: Int,
        @JvmField val opaque: Boolean,
        /** False when [decode] would show the wrong colours. */
        @JvmField val srgb: Boolean,
        /** A TIFF structure. */
        @JvmField val exif: ByteArray?,
    )

    /**
     * Encodes an sRGB bitmap with the configuration ARGB_8888.
     *
     * @param effort one of the numbers of cat_effort in codecs.h
     * @param exif a TIFF structure to add to the file
     */
    @JvmStatic
    external fun encode(
        format: Int,
        bitmap: Bitmap,
        quality: Int,
        lossless: Boolean,
        effort: Int,
        exif: ByteArray?,
    ): ByteArray

    /** Reads an AVIF or JPEG XL file. */
    @JvmStatic
    external fun readInfo(file: ByteArray): Info

    /**
     * Fills [bitmap] with the upright image.
     *
     * @param bitmap has the configuration ARGB_8888 and 1/[shrink] of the image's size, rounded up
     */
    @JvmStatic
    external fun decode(file: ByteArray, shrink: Int, bitmap: Bitmap)
}
