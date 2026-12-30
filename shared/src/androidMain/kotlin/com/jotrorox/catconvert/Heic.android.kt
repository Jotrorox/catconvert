package com.jotrorox.catconvert

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.EncoderCapabilities
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

// HEIC pictures are compressed with HEVC, a video format covered by patents. Like for videos, the app
// asks the device to do it, and must not bring an encoder or decoder of its own.
//
// AndroidX has a HeifWriter for this, but version 1.2.0 distorts pictures of up to 512 pixels whose width is not
// a multiple of 16. Here every picture is made of tiles, which all have the same size that suits every encoder.

/** The width and height of the tiles, in pixels. */
private const val TILE = 512

/** How long the encoder may take for a single tile, in milliseconds. */
private const val TIMEOUT = 10_000L

/** Says that a sample for the muxer is Exif data. The constant for this is hidden in Android's MediaCodec. */
private const val FLAG_EXIF = 16

/** The device's encoder for HEIC, or null when it has none. */
internal val heicEncoder: MediaCodecInfo? by lazy {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return@lazy null
    val encoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { codec ->
        codec.isEncoder && codec.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) } &&
            codec.hevc.videoCapabilities!!.isSizeSupported(TILE, TILE) &&
            CodecCapabilities.COLOR_FormatYUV420Flexible in codec.hevc.colorFormats
    }
    // Others can only aim for a file size, whatever the picture needs.
    encoders.find { it.hevc.encoderCapabilities!!.isBitrateModeSupported(EncoderCapabilities.BITRATE_MODE_CQ) }
        ?: encoders.firstOrNull()
}

/** Video encoders always have the parts of it used here. */
private val MediaCodecInfo.hevc: CodecCapabilities get() = getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC)

/**
 * Writes this opaque sRGB bitmap to a HEIC [file].
 *
 * @param exif a TIFF structure to add to the file
 */
@RequiresApi(Build.VERSION_CODES.P)
internal fun Bitmap.writeHeic(file: File, quality: Int, exif: ByteArray?, checkCancelled: () -> Unit) {
    val encoder = heicEncoder ?: throw IOException("This device can't write HEIC")
    val columns = (width + TILE - 1) / TILE
    val rows = (height + TILE - 1) / TILE
    val codec = MediaCodec.createByCodecName(encoder.name)
    try {
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_HEIF)
        try {
            codec.configure(tileFormat(encoder, quality, rows * columns), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val pixels = IntArray(TILE * TILE)
            codec.encodeTiles(
                count = rows * columns,
                checkCancelled = checkCancelled,
                fill = { index, image ->
                    readTile(index % columns * TILE, index / columns * TILE, pixels)
                    image.fill(pixels)
                },
                onFormat = { format ->
                    format.setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_IMAGE_ANDROID_HEIC)
                    format.setInteger(MediaFormat.KEY_WIDTH, width)
                    format.setInteger(MediaFormat.KEY_HEIGHT, height)
                    format.setInteger(MediaFormat.KEY_TILE_WIDTH, TILE)
                    format.setInteger(MediaFormat.KEY_TILE_HEIGHT, TILE)
                    format.setInteger(MediaFormat.KEY_GRID_ROWS, rows)
                    format.setInteger(MediaFormat.KEY_GRID_COLUMNS, columns)
                    format.setInteger(MediaFormat.KEY_IS_DEFAULT, 1)
                    muxer.addTrack(format)
                    muxer.start()
                    if (exif != null) {
                        val data = ByteBuffer.wrap(EXIF_HEADER.encodeToByteArray() + exif)
                        muxer.writeSampleData(0, data, MediaCodec.BufferInfo().apply { set(0, data.limit(), 0, FLAG_EXIF) })
                    }
                },
                onTile = { data, info -> muxer.writeSampleData(0, data, info) },
            )
            muxer.stop() // Fails when something could not be written.
        } finally {
            muxer.release()
        }
    } finally {
        codec.release()
    }
}

/** All tiles are sent as a video without any relation between its pictures, which lasts one second. */
@RequiresApi(Build.VERSION_CODES.P)
private fun tileFormat(encoder: MediaCodecInfo, quality: Int, tiles: Int): MediaFormat {
    val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, TILE, TILE)
    format.setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatYUV420Flexible)
    format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_NTSC)
    format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_FULL)
    format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
    format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0)
    format.setInteger(MediaFormat.KEY_FRAME_RATE, tiles)
    val capabilities = encoder.hevc.encoderCapabilities!!
    // Encoders spread the quality over all quantizers from 51 to 0. The best third of them makes huge files
    // without looking any better. This gives files about as large as AVIF's.
    val quantizer = 16 + (100 - quality) / 3
    val encoderQuality = 100 - quantizer * 100 / 51
    if (capabilities.isBitrateModeSupported(EncoderCapabilities.BITRATE_MODE_CQ)) {
        val range = capabilities.qualityRange
        format.setInteger(MediaFormat.KEY_BITRATE_MODE, EncoderCapabilities.BITRATE_MODE_CQ)
        format.setInteger(MediaFormat.KEY_QUALITY, range.lower + (range.upper - range.lower) * encoderQuality / 100)
    } else {
        // Up to 1.5 bits for each pixel.
        val bits = tiles.toLong() * TILE * TILE * 3 / 2 * encoderQuality / 100
        val bitrate = encoder.hevc.videoCapabilities!!.bitrateRange.clamp(bits.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        val isConstant = capabilities.isBitrateModeSupported(EncoderCapabilities.BITRATE_MODE_CBR)
        format.setInteger(
            MediaFormat.KEY_BITRATE_MODE,
            if (isConstant) EncoderCapabilities.BITRATE_MODE_CBR else EncoderCapabilities.BITRATE_MODE_VBR,
        )
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
    }
    return format
}

/** Sends [count] tiles through the encoder, and hands over its format and then every tile in the same order. */
private fun MediaCodec.encodeTiles(
    count: Int,
    checkCancelled: () -> Unit,
    fill: (index: Int, image: Image) -> Unit,
    onFormat: (MediaFormat) -> Unit,
    onTile: (ByteBuffer, MediaCodec.BufferInfo) -> Unit,
) {
    val info = MediaCodec.BufferInfo()
    var sent = 0
    var received = 0
    var lastProgress = System.nanoTime()
    while (received < count) {
        checkCancelled()
        // After the last tile comes an empty one, which says that there are no more.
        val input = if (sent <= count) dequeueInputBuffer(0) else -1
        if (input >= 0) {
            val time = sent * 1_000_000L / count
            if (sent < count) {
                val size = getInputBuffer(input)!!.capacity()
                fill(sent, getInputImage(input) ?: throw IOException("The encoder takes no pictures"))
                queueInputBuffer(input, 0, size, time, 0)
            } else {
                queueInputBuffer(input, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            sent++
        }
        val output = dequeueOutputBuffer(info, 5_000)
        if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) onFormat(outputFormat)
        if (output >= 0) {
            // The format already has the configuration.
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val data = getOutputBuffer(output)!!
                info.set(info.offset, info.size, info.presentationTimeUs, 0)
                onTile(data, info)
                received++
            }
            releaseOutputBuffer(output, false)
        }
        if (input >= 0 || output >= 0) lastProgress = System.nanoTime()
        if (System.nanoTime() - lastProgress > TIMEOUT * 1_000_000) throw IOException("The encoder hangs")
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 && received < count) {
            throw IOException("The encoder left out a part of the picture")
        }
    }
}

/** Reads the tile with this corner. Outside of the bitmap, its edge is repeated, which compresses best. */
private fun Bitmap.readTile(left: Int, top: Int, pixels: IntArray) {
    val tileWidth = minOf(TILE, width - left)
    val tileHeight = minOf(TILE, height - top)
    getPixels(pixels, 0, TILE, left, top, tileWidth, tileHeight)
    for (y in 0 until tileHeight) {
        val row = y * TILE
        pixels.fill(pixels[row + tileWidth - 1], row + tileWidth, row + TILE)
    }
    for (y in tileHeight until TILE) pixels.copyInto(pixels, y * TILE, (tileHeight - 1) * TILE, tileHeight * TILE)
}

/** Turns the pixels of a tile into brightness, and one colour for every four of them. */
private fun Image.fill(pixels: IntArray) {
    val (luma, blue, red) = planes
    val lumaRow = ByteArray(TILE)
    for (y in 0 until TILE) {
        for (x in 0 until TILE) {
            val pixel = pixels[y * TILE + x]
            val sum = 19595 * (pixel shr 16 and 0xFF) + 38470 * (pixel shr 8 and 0xFF) + 7471 * (pixel and 0xFF)
            lumaRow[x] = (sum + 32768 shr 16).toByte()
        }
        luma.put(y, lumaRow, TILE)
    }
    val blueRow = ByteArray(TILE / 2)
    val redRow = ByteArray(TILE / 2)
    for (y in 0 until TILE / 2) {
        for (x in 0 until TILE / 2) {
            val at = (y * TILE + x) * 2
            fun color(offset: Int, shift: Int) = pixels[at + offset] shr shift and 0xFF
            fun sum(shift: Int) = color(0, shift) + color(1, shift) + color(TILE, shift) + color(TILE + 1, shift)
            val r = sum(16)
            val g = sum(8)
            val b = sum(0)
            // The factors are for 16 fractional bits, and the sums are four times as large as a colour.
            blueRow[x] = (-11059 * r - 21709 * g + 32768 * b + (128 shl 18) + (1 shl 17) shr 18).coerceAtMost(255).toByte()
            redRow[x] = (32768 * r - 27439 * g - 5329 * b + (128 shl 18) + (1 shl 17) shr 18).coerceAtMost(255).toByte()
        }
        blue.put(y, blueRow, TILE / 2)
        red.put(y, redRow, TILE / 2)
    }
}

private fun Image.Plane.put(y: Int, row: ByteArray, width: Int) {
    val start = y * rowStride
    if (pixelStride == 1) {
        buffer.position(start)
        buffer.put(row, 0, width)
    } else {
        for (x in 0 until width) buffer.put(start + x * pixelStride, row[x])
    }
}
