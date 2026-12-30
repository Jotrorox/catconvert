package com.jotrorox.catconvert

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The source pixels that make up one target pixel, and how much each counts. */
private class Contribution(val start: Int, val weights: FloatArray)

/**
 * Scales an image row by row, so only a few source rows are in memory at once.
 *
 * Pixels are ARGB with premultiplied alpha. [readRow] fills a source row and is called with
 * rising rows; [writeRow] receives every target row in order.
 */
internal fun resample(
    sourceWidth: Int,
    sourceHeight: Int,
    targetWidth: Int,
    targetHeight: Int,
    scaling: Scaling,
    readRow: (y: Int, row: IntArray) -> Unit,
    writeRow: (y: Int, row: IntArray) -> Unit,
) {
    val columns = contributions(sourceWidth, targetWidth, scaling)
    val rows = contributions(sourceHeight, targetHeight, scaling)

    // Source rows already scaled to the target width, in a ring buffer.
    val window = Array(rows.maxOf { it.weights.size }) { FloatArray(targetWidth * 4) }
    val sourceRow = IntArray(sourceWidth)
    val sum = FloatArray(targetWidth * 4)
    val targetRow = IntArray(targetWidth)
    var nextRow = 0

    rows.forEachIndexed { y, contribution ->
        nextRow = max(nextRow, contribution.start)
        while (nextRow < contribution.start + contribution.weights.size) {
            readRow(nextRow, sourceRow)
            scaleRow(sourceRow, columns, window[nextRow % window.size])
            nextRow++
        }
        sum.fill(0f)
        contribution.weights.forEachIndexed { i, weight ->
            val row = window[(contribution.start + i) % window.size]
            for (x in sum.indices) sum[x] += row[x] * weight
        }
        for (x in targetRow.indices) {
            val alpha = sum[x * 4].roundToInt().coerceIn(0, 255)
            // Sharpening filters overshoot; a premultiplied colour can't exceed its alpha.
            val red = sum[x * 4 + 1].roundToInt().coerceIn(0, alpha)
            val green = sum[x * 4 + 2].roundToInt().coerceIn(0, alpha)
            val blue = sum[x * 4 + 3].roundToInt().coerceIn(0, alpha)
            targetRow[x] = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
        }
        writeRow(y, targetRow)
    }
}

private fun scaleRow(source: IntArray, columns: Array<Contribution>, target: FloatArray) {
    var out = 0
    for (column in columns) {
        var alpha = 0f
        var red = 0f
        var green = 0f
        var blue = 0f
        val weights = column.weights
        for (i in weights.indices) {
            val pixel = source[column.start + i]
            val weight = weights[i]
            alpha += (pixel ushr 24) * weight
            red += (pixel shr 16 and 0xFF) * weight
            green += (pixel shr 8 and 0xFF) * weight
            blue += (pixel and 0xFF) * weight
        }
        target[out++] = alpha
        target[out++] = red
        target[out++] = green
        target[out++] = blue
    }
}

private fun contributions(source: Int, target: Int, scaling: Scaling): Array<Contribution> {
    val scale = source.toDouble() / target
    if (scaling == Scaling.NEAREST) {
        return Array(target) { Contribution(min(((it + 0.5) * scale).toInt(), source - 1), floatArrayOf(1f)) }
    }
    // Widening the filter when shrinking averages the skipped pixels instead of dropping them.
    val stretch = max(1.0, scale)
    val support = scaling.radius * stretch
    return Array(target) {
        val center = (it + 0.5) * scale
        val start = floor(center - support).toInt().coerceIn(0, source - 1)
        val end = ceil(center + support).toInt().coerceIn(start + 1, source)
        val weights = DoubleArray(end - start) { i -> scaling.weight((start + i + 0.5 - center) / stretch) }
        val total = weights.sum()
        Contribution(start, FloatArray(weights.size) { i -> (weights[i] / total).toFloat() })
    }
}

private val Scaling.radius: Double
    get() = when (this) {
        Scaling.NEAREST -> 0.5
        Scaling.BILINEAR -> 1.0
        Scaling.BICUBIC -> 2.0
        Scaling.LANCZOS -> 3.0
    }

private fun Scaling.weight(distance: Double): Double {
    val x = abs(distance)
    return when {
        x >= radius -> 0.0
        this == Scaling.BILINEAR -> 1 - x
        this == Scaling.LANCZOS -> sinc(x) * sinc(x / 3)
        // Catmull-Rom
        x < 1 -> (1.5 * x - 2.5) * x * x + 1
        else -> ((-0.5 * x + 2.5) * x - 4) * x + 2
    }
}

private fun sinc(x: Double): Double = if (x < 1e-8) 1.0 else sin(PI * x) / (PI * x)
