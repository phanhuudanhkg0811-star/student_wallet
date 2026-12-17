package com.example.student_wallet.feature.scanner.receipt

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One line of recognised text with its bounding box in image pixels. */
data class RecognizedLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
)

/** Fractions of the upright image, independent of decoding resolution. */
data class ReceiptRegion(val left: Float, val top: Float, val right: Float, val bottom: Float)

internal fun ReceiptRow.region(): ReceiptRegion? {
    val image = lines.firstOrNull() ?: return null
    val w = image.imageWidth.toFloat()
    val h = image.imageHeight.toFloat()
    if (w <= 0 || h <= 0 || lines.any {
            it.left < 0 || it.top < 0 || it.right > w || it.bottom > h ||
                it.left >= it.right || it.top >= it.bottom
        }) return null
    return ReceiptRegion(
        lines.minOf { it.left } / w, lines.minOf { it.top } / h,
        lines.maxOf { it.right } / w, lines.maxOf { it.bottom } / h,
    )
}

/** Everything printed at the same height on the receipt, ordered left to right. */
data class ReceiptRow(val lines: List<RecognizedLine>) {

    // A wide gap keeps numbers of neighbouring columns from reading as one grouped value.
    val text: String = lines.joinToString(COLUMN_GAP) { it.text.trim() }

    val height: Int = lines.maxOfOrNull { it.bottom - it.top } ?: 0

    private companion object {
        const val COLUMN_GAP = "   "
    }
}

/**
 * Receipt labels and amounts are usually recognised as separate blocks, so visual rows are
 * rebuilt from the vertical overlap of the boxes.
 */
object ReceiptRows {

    private const val MIN_OVERLAP = 0.5

    fun group(lines: List<RecognizedLine>): List<ReceiptRow> {
        val rows = mutableListOf<MutableList<RecognizedLine>>()
        lines.filter { it.text.isNotBlank() }
            .sortedWith(compareBy({ it.top + it.bottom }, { it.left }))
            .forEach { line ->
                val row = rows
                    .map { members -> members to overlapWith(members, line) }
                    .filter { it.second >= MIN_OVERLAP }
                    .maxByOrNull { it.second }
                    ?.first
                if (row != null) row.add(line) else rows.add(mutableListOf(line))
            }
        return rows
            .sortedBy { members -> members.sumOf { it.top + it.bottom }.toDouble() / members.size }
            .map { members -> ReceiptRow(members.sortedBy { it.left }) }
    }

    /**
     * Share of the smaller height covered by [line] and its horizontally closest neighbour in
     * the row. Comparing with the neighbour only tolerates a slightly tilted photo.
     */
    private fun overlapWith(row: List<RecognizedLine>, line: RecognizedLine): Double {
        if (row.any { sharesColumn(it, line) }) return 0.0
        val neighbour = row.minBy { abs((it.left + it.right) - (line.left + line.right)) }
        val shared = min(neighbour.bottom, line.bottom) - max(neighbour.top, line.top)
        val smaller = min(neighbour.bottom - neighbour.top, line.bottom - line.top)
        return if (smaller <= 0) 0.0 else shared.toDouble() / smaller
    }

    /** Two boxes stacked on top of each other can never belong to the same row. */
    private fun sharesColumn(first: RecognizedLine, second: RecognizedLine): Boolean {
        val shared = min(first.right, second.right) - max(first.left, second.left)
        val smaller = min(first.right - first.left, second.right - second.left)
        return smaller > 0 && shared > smaller / 2
    }
}
