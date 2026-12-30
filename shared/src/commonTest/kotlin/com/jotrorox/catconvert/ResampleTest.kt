package com.jotrorox.catconvert

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResampleTest {
    private fun scale(source: Array<IntArray>, width: Int, height: Int, scaling: Scaling): Array<IntArray> {
        val target = Array(height) { IntArray(width) }
        resample(
            sourceWidth = source[0].size,
            sourceHeight = source.size,
            targetWidth = width,
            targetHeight = height,
            scaling = scaling,
            readRow = { y, row -> source[y].copyInto(row) },
            writeRow = { y, row -> row.copyInto(target[y]) },
        )
        return target
    }

    private fun gray(value: Int) = (0xFF shl 24) or (value shl 16) or (value shl 8) or value

    @Test
    fun plainColourStaysTheSame() {
        val colour = 0xFF3366CC.toInt()
        val source = Array(13) { IntArray(17) { colour } }
        for (scaling in Scaling.entries) {
            for ((width, height) in listOf(1 to 1, 5 to 40, 40 to 5, 17 to 13)) {
                val target = scale(source, width, height, scaling)
                assertTrue(target.all { row -> row.all { it == colour } }, "$scaling to $width x $height")
            }
        }
    }

    @Test
    fun nearestRepeatsAndSkipsPixels() {
        val source = arrayOf(intArrayOf(gray(0), gray(100), gray(200), gray(255)))
        assertContentEquals(intArrayOf(gray(100), gray(255)), scale(source, 2, 1, Scaling.NEAREST)[0])
        val doubled = intArrayOf(gray(0), gray(0), gray(100), gray(100), gray(200), gray(200), gray(255), gray(255))
        assertContentEquals(doubled, scale(source, 8, 1, Scaling.NEAREST)[0])
    }

    @Test
    fun shrinkingAveragesAllPixels() {
        val checkerboard = Array(64) { y -> IntArray(64) { x -> gray(if ((x + y) % 2 == 0) 0 else 255) } }
        for (scaling in Scaling.entries - Scaling.NEAREST) {
            val middle = scale(checkerboard, 8, 8, scaling)[4][4] and 0xFF
            assertTrue(middle in 120..135, "$scaling gave $middle")
        }
    }

    @Test
    fun coloursNeverExceedTheirAlpha() {
        val source = Array(8) { IntArray(8) { x -> if (x < 4) 0 else gray(255) } }
        for (scaling in Scaling.entries) {
            for (pixel in scale(source, 31, 31, scaling).flatMap { it.asList() }) {
                assertTrue((pixel and 0xFF) <= (pixel ushr 24), "$scaling")
            }
        }
    }

    @Test
    fun outputNameIsSafe() {
        assertEquals("a_b_c.webp", outputName(" a/b:c ", ImageFormat.WEBP.extension))
    }
}
