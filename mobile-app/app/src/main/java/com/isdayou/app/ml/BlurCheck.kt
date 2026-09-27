package com.isdayou.app.ml

import android.graphics.Bitmap
import android.graphics.Color

/**
 * Photo blur check before identification (Step 6b, manuscript Section 11.6: blur lowered accuracy by ~15 points).
 * Works on a separate 224 × 224 grayscale COPY. The photo given to the model is not changed (CLAUDE.md rule 1).
 */
object BlurCheck {
    const val SIZE = 224

    /**
     * Below this Laplacian variance the photo counts as blurry.
     * Calibrated on the Redmi 15 5G (27 Sep 2026): camera photos of 10 species shown on a screen.
     * Sharp: 529–2296 (10 photos). Blurry, phone shaken: 97–366 (11 photos). 450 lies in the gap.
     * Small sample; re-check with real fish before the manuscript is final (Section 11.6).
     */
    const val MIN_SHARPNESS = 450.0

    fun sharpness(photo: Bitmap): Double {
        val small = Bitmap.createScaledBitmap(photo, SIZE, SIZE, true)
        val pixels = IntArray(SIZE * SIZE)
        small.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        if (small !== photo) small.recycle()
        val gray = DoubleArray(pixels.size) { i ->
            val c = pixels[i]
            0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
        }
        return laplacianVariance(gray, SIZE, SIZE)
    }

    /** Variance of the 3 × 3 Laplacian [0 1 0; 1 −4 1; 0 1 0] over the inner pixels. Low = few edges = blurry. */
    fun laplacianVariance(gray: DoubleArray, width: Int, height: Int): Double {
        require(gray.size == width * height && width >= 3 && height >= 3)
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val lap = gray[i - width] + gray[i + width] + gray[i - 1] + gray[i + 1] - 4 * gray[i]
                sum += lap
                sumSq += lap * lap
                n++
            }
        }
        val mean = sum / n
        return sumSq / n - mean * mean
    }
}
