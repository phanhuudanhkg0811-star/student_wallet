package com.example.student_wallet.feature.scanner.library

import kotlin.math.roundToLong

/** File sizes in 1024 based units with a Vietnamese decimal comma, e.g. "1,2 MB". */
object StorageSizeFormatter {

    private const val STEP = 1024L
    private val units = listOf("KB", "MB", "GB")

    fun format(bytes: Long): String {
        if (bytes < STEP) return "${bytes.coerceAtLeast(0L)} B"
        var unitSize = STEP
        var unitIndex = 0
        // Compare the rounded value so that e.g. 1023,99 KB is shown as 1 MB.
        while (unitIndex < units.lastIndex && tenths(bytes, unitSize) >= STEP * 10) {
            unitSize *= STEP
            unitIndex++
        }
        val value = tenths(bytes, unitSize)
        val whole = value / 10
        val fraction = value % 10
        val number = if (fraction == 0L) "$whole" else "$whole,$fraction"
        return "$number ${units[unitIndex]}"
    }

    private fun tenths(bytes: Long, unitSize: Long): Long =
        (bytes.toDouble() * 10 / unitSize).roundToLong()
}
