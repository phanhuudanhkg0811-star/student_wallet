package com.example.student_wallet.feature.scanner.capture

import java.nio.ByteBuffer
import kotlin.math.abs

/** Samples an upright central strip on the analysis thread, without copying the camera bitmap. */
internal class ReceiptFrameDetector {
    private val previous = IntArray(96 * 128)
    private var initialized = false

    fun accepts(buffer: ByteBuffer, width: Int, height: Int, stride: Int, step: Int, rotation: Int): Boolean {
        if (width < 96 || height < 96 || stride <= 0 || step <= 0 ||
            (height - 1L) * stride + (width - 1L) * step >= buffer.remaining()
        ) return false
        val sideways = rotation == 90 || rotation == 270
        val w = if (sideways) height else width
        val h = if (sideways) width else height
        val crop = minOf(w * 3 / 4, h * 9 / 16)
        var lines = 0
        var paperRows = 0
        var changed = 0
        var gap = 3
        var textRows = 0
        val row = IntArray(96)
        for (y in 0 until 128) {
            val v = h / 2 + (y - 64) * crop / 96
            var light = 0
            for (x in row.indices) {
                val u = w / 2 + (x - 48) * crop / 96
                val sx = when (rotation) { 90 -> v; 180 -> width - 1 - u; 270 -> width - 1 - v; else -> u }
                val sy = when (rotation) { 90 -> height - 1 - u; 180 -> height - 1 - v; 270 -> u; else -> v }
                val sample = buffer.get(buffer.position() + sy * stride + sx * step).toInt() and 255
                val index = y * 96 + x
                if (abs(previous[index] - sample) > 30) changed++
                previous[index] = sample
                row[x] = sample
                if (sample >= 132) light++
            }
            if (light >= 58) paperRows++
            var strokes = 0
            for (x in 2..93) {
                if (row[x - 1] >= 132 && row[x - 1] - row[x] >= 32) strokes++
            }
            if (light >= 45 && strokes in 4..32) {
                if (gap >= 2) lines++
                textRows++
                gap = 0
            } else gap++
        }
        val steady = initialized && changed < previous.size / 16
        initialized = true
        return steady && paperRows >= 72 && lines >= 4 && textRows in 6..78
    }
}
