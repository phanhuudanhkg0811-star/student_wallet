package com.example.student_wallet.feature.assistant.domain

/** How a [Fact] is written for the reader. */
enum class FactUnit { VND, COUNT, PERMILLE }

/**
 * One figure the app calculated, with a name. Sentences and cards of a reply are both written from these, so they cannot
 * disagree, and a later cloud reply can refer to a figure by [id] without ever seeing [value].
 */
data class Fact(val id: String, val value: Long, val unit: FactUnit = FactUnit.VND)

/**
 * The arithmetic behind every ledger answer, in whole đồng. It only adds up what it is given; callers choose the rows.
 *
 * | Question                                   | Tool          | What is easy to mix up                                |
 * |--------------------------------------------|---------------|-------------------------------------------------------|
 * | how much in, how much out                  | [flow]        | a total answers only one side                         |
 * | which is the largest, and is it alone      | [leaders]     | ties share the first place                            |
 * | more or less than before                   | [Change]      | no earlier rows is "unknown", not "100% more"         |
 * | save x% of something                       | [Cut]         | saved, left of that part, left of the whole period    |
 * | the total without a category               | [without]     | left out is not saved                                 |
 * | how much may still be spent                | [Allowance]   | what was already spent; without a limit it is unknown |
 */
object FinanceTools {
    data class Flow(val income: Long, val expense: Long) {
        val net get() = income - expense
    }

    data class Change(val before: Long, val after: Long) {
        val delta get() = after - before

        /** null when there is nothing earlier to compare with. */
        val percent: Double? get() = if (before == 0L) null else delta * 100.0 / before
    }

    /** [whole] is every expense of the period, of which [base] is the part being cut. */
    data class Cut(val base: Long, val saved: Long, val whole: Long) {
        val left get() = base - saved
        val wholeLeft get() = whole - saved
    }

    data class Allowance(val limit: Long, val spent: Long) {
        val left get() = limit - spent
        val over get() = spent > limit
    }

    fun flow(income: Long, expense: Long) = Flow(income, expense)

    /** Every entry sharing the highest amount, largest first; empty when there is nothing above zero. */
    fun <T> leaders(items: List<T>, amount: (T) -> Long): List<T> {
        val top = items.maxOfOrNull(amount)?.takeIf { it > 0 } ?: return emptyList()
        return items.filter { amount(it) == top }
    }

    /** Whole đồng, rounded down, computed without overflow or floating point. */
    fun percentOf(amount: Long, percent: Int): Long = amount / 100 * percent + amount % 100 * percent / 100

    fun cut(parts: List<Pair<Long, Int>>, whole: Long): Cut =
        Cut(parts.sumOf { it.first }, parts.sumOf { (amount, percent) -> percentOf(amount, percent) }, whole)

    fun without(whole: Long, leftOut: Long): Long = whole - leftOut
}
