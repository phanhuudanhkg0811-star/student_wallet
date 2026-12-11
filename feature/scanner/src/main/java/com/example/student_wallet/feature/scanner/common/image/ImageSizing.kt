package com.example.student_wallet.feature.scanner.common.image

import kotlin.math.max
import kotlin.math.roundToInt

/** Pure size math used when compressing receipt pictures. */
object ImageSizing {

    /**
     * Largest power-of-two sub-sampling that still leaves the longer edge at least [maxEdge]
     * pixels, so the final scaling step never has to enlarge the bitmap.
     */
    fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
        require(maxEdge > 0)
        var sample = 1
        while (max(width, height) / (sample * 2) >= maxEdge) {
            sample *= 2
        }
        return sample
    }

    /** Size fitting within [maxEdge] while keeping the aspect ratio. Never enlarges. */
    fun fitWithin(width: Int, height: Int, maxEdge: Int): Pair<Int, Int> {
        require(width > 0 && height > 0 && maxEdge > 0)
        val longest = max(width, height)
        if (longest <= maxEdge) return width to height
        val scale = maxEdge.toDouble() / longest
        return (width * scale).roundToInt().coerceAtLeast(1) to
            (height * scale).roundToInt().coerceAtLeast(1)
    }
}
