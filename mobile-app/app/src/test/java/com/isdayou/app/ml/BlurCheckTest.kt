package com.isdayou.app.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlurCheckTest {
    private val n = 32

    private fun checkerboard() = DoubleArray(n * n) { i -> if ((i % n + i / n) % 2 == 0) 255.0 else 0.0 }

    /** 3 × 3 box blur, edges copied, to make a blurry version of an image. */
    private fun boxBlur(src: DoubleArray): DoubleArray = DoubleArray(src.size) { i ->
        val x = i % n; val y = i / n
        if (x == 0 || y == 0 || x == n - 1 || y == n - 1) src[i]
        else (-1..1).sumOf { dy -> (-1..1).sumOf { dx -> src[(y + dy) * n + x + dx] } } / 9
    }

    @Test fun flatImageHasZeroSharpness() =
        assertEquals(0.0, BlurCheck.laplacianVariance(DoubleArray(n * n) { 128.0 }, n, n), 1e-9)

    @Test fun sharpEdgesScoreHigh() =
        assertTrue(BlurCheck.laplacianVariance(checkerboard(), n, n) > BlurCheck.MIN_SHARPNESS)

    @Test fun blurLowersTheScore() {
        val sharp = BlurCheck.laplacianVariance(checkerboard(), n, n)
        val blurred = BlurCheck.laplacianVariance(boxBlur(boxBlur(checkerboard())), n, n)
        assertTrue(blurred < sharp / 10)
    }
}
