package dev.jotrorox.catconvert.codecs

import android.graphics.Bitmap
import java.io.Closeable

// These throw an IOException when they fail. They are not safe to use from several threads at once.

/** Reads a GIF, WebP or JPEG XL file picture by picture. */
class AnimationDecoder(file: ByteArray) : Closeable {
    val width: Int
    val height: Int

    /** 1 when the file is not an animation. */
    val frames: Int

    /** How often the animation is shown. 0 means endlessly. */
    val plays: Int
    private var reader: Long

    init {
        Codecs.load()
        val info = IntArray(4)
        reader = open(file, info)
        width = info[0]
        height = info[1]
        frames = info[2]
        plays = info[3]
    }

    /**
     * Fills [bitmap] with the next picture and returns for how many milliseconds it is shown, or 0 after the last one.
     *
     * @param bitmap has the configuration ARGB_8888 and 1/[shrink] of the animation's size, rounded up
     */
    fun read(shrink: Int, bitmap: Bitmap): Int {
        check(reader != 0L) { "Already closed" }
        return read(reader, shrink, bitmap)
    }

    override fun close() {
        close(reader)
        reader = 0
    }

    private external fun open(file: ByteArray, info: IntArray): Long
    private external fun read(reader: Long, shrink: Int, bitmap: Bitmap): Int
    private external fun close(reader: Long)
}

/**
 * Writes an animation with one of the formats in [Codecs].
 *
 * @param effort one of the numbers of cat_effort in codecs.h
 * @param exif a TIFF structure to add to the file
 */
class AnimationEncoder(
    format: Int,
    width: Int,
    height: Int,
    plays: Int,
    quality: Int,
    lossless: Boolean,
    effort: Int,
    exif: ByteArray?,
) : Closeable {
    private var writer: Long

    init {
        Codecs.load()
        writer = open(format, width, height, plays, quality, lossless, effort, exif)
    }

    /** Adds an sRGB bitmap with the configuration ARGB_8888 and the size of the animation. */
    fun write(bitmap: Bitmap, duration: Int) {
        check(writer != 0L) { "Already closed" }
        write(writer, bitmap, duration)
    }

    /** Ends the file and returns it. */
    fun finish(): ByteArray {
        check(writer != 0L) { "Already closed" }
        return finish(writer)
    }

    override fun close() {
        close(writer)
        writer = 0
    }

    private external fun open(
        format: Int,
        width: Int,
        height: Int,
        plays: Int,
        quality: Int,
        lossless: Boolean,
        effort: Int,
        exif: ByteArray?,
    ): Long
    private external fun write(writer: Long, bitmap: Bitmap, duration: Int)
    private external fun finish(writer: Long): ByteArray
    private external fun close(writer: Long)
}
