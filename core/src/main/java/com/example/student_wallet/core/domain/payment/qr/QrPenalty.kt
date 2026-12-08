package com.example.student_wallet.core.domain.payment.qr

import kotlin.math.abs

/** The four penalty rules used to choose the mask pattern. Lower scores scan more reliably. */
internal object QrPenalty {
    private const val RUN_PENALTY = 3
    private const val BLOCK_PENALTY = 3
    private const val FINDER_PENALTY = 40
    private const val BALANCE_PENALTY = 10

    /** [modules] is a row major grid of [size] x [size] modules, true meaning dark. */
    fun score(size: Int, modules: BooleanArray): Int {
        var result = 0
        for (line in 0 until size) {
            result += lineScore(size) { modules[line * size + it] }
            result += lineScore(size) { modules[it * size + line] }
        }
        result += blockScore(size, modules)
        result += balanceScore(modules)
        return result
    }

    /** Long runs of one colour and finder-like 1:1:3:1:1 sequences within a row or column. */
    private inline fun lineScore(size: Int, isDark: (Int) -> Boolean): Int {
        var result = 0
        val history = RunHistory(size)
        var runDark = false
        var runLength = 0
        for (position in 0 until size) {
            if (isDark(position) == runDark) {
                runLength++
                if (runLength == 5) {
                    result += RUN_PENALTY
                } else if (runLength > 5) {
                    result++
                }
            } else {
                history.add(runLength)
                // A pattern can only be complete once the light run after it has ended.
                if (!runDark) result += history.finderPatterns() * FINDER_PENALTY
                runDark = !runDark
                runLength = 1
            }
        }
        return result + history.finish(runDark, runLength) * FINDER_PENALTY
    }

    private fun blockScore(size: Int, modules: BooleanArray): Int {
        var result = 0
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val index = y * size + x
                val dark = modules[index]
                if (dark == modules[index + 1] &&
                    dark == modules[index + size] &&
                    dark == modules[index + size + 1]
                ) {
                    result += BLOCK_PENALTY
                }
            }
        }
        return result
    }

    /** Penalises every further 5% step the share of dark modules lies away from 50%. */
    private fun balanceScore(modules: BooleanArray): Int {
        val total = modules.size
        val dark = modules.count { it }
        val steps = (abs(dark * 20 - total * 10) + total - 1) / total - 1
        return steps * BALANCE_PENALTY
    }

    /** Lengths of the latest seven runs of a line, the most recent one first. */
    private class RunHistory(private val size: Int) {
        private val runs = IntArray(7)

        fun add(length: Int) {
            // The quiet zone extends the light run at the start of the line.
            val extended = if (runs[0] == 0) length + size else length
            runs.copyInto(runs, destinationOffset = 1, startIndex = 0, endIndex = runs.size - 1)
            runs[0] = extended
        }

        /** Must be called right after a light run was added. */
        fun finderPatterns(): Int {
            val unit = runs[1]
            val core = unit > 0 && runs[2] == unit && runs[3] == unit * 3 &&
                runs[4] == unit && runs[5] == unit
            if (!core) return 0
            var count = 0
            if (runs[0] >= unit * 4 && runs[6] >= unit) count++
            if (runs[6] >= unit * 4 && runs[0] >= unit) count++
            return count
        }

        /** Closes the line, including the quiet zone after it, and counts the last patterns. */
        fun finish(runDark: Boolean, runLength: Int): Int {
            var lightLength = runLength
            if (runDark) {
                add(runLength)
                lightLength = 0
            }
            add(lightLength + size)
            return finderPatterns()
        }
    }
}
