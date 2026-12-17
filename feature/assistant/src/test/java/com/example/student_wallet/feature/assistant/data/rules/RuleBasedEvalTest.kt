package com.example.student_wallet.feature.assistant.data.rules

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.Period
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Accuracy of the on-device parser on `assistant_eval_vi.tsv` (format documented in its header line). */
class RuleBasedEvalTest {

    private val seeded = listOf(
        "Ăn uống", "Tiền trọ & điện nước", "Di chuyển", "Đi chợ / Mua sắm", "Giải trí", "Học tập", "Trợ cấp / Lương",
    )
    private val parser = RuleBasedIntentParser()

    private data class Row(val group: String, val text: String, val expected: String)

    private fun loadRows(): List<Row> {
        val stream = javaClass.classLoader?.getResourceAsStream("assistant_eval_vi.tsv")
        assertNotNull("assistant_eval_vi.tsv missing from test classpath", stream)
        return stream!!.bufferedReader(Charsets.UTF_8).readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line ->
                val cols = line.split('\t')
                assertEquals("bad row: $line", 3, cols.size)
                Row(cols[0].trim(), cols[1].trim(), cols[2].trim())
            }
    }

    @Test
    fun `eval accuracy per group`() {
        val rows = loadRows()
        val entries = rows.filter { it.group == "entry" }
        val questions = rows.filter { it.group == "question" }
        assertEquals(60, entries.size)
        assertEquals(40, questions.size)

        val entryAcc = report("entry", entries)
        val questionAcc = report("question", questions)

        assertTrue("entry accuracy $entryAcc < 0.85", entryAcc >= 0.85)
        assertTrue("question accuracy $questionAcc < 0.70", questionAcc >= 0.70)
    }

    private fun report(group: String, rows: List<Row>): Double {
        var exact = 0
        var kindOnly = 0
        val misses = mutableListOf<String>()
        for (row in rows) {
            val actual = encode(parser.parseText(row.text, seeded).intent)
            if (actual == row.expected) exact++ else misses += "  '${row.text}'\n    expected ${row.expected}\n    actual   $actual"
            if (actual.substringBefore('|') == row.expected.substringBefore('|')) kindOnly++
        }
        val acc = exact.toDouble() / rows.size
        println("[$group] exact $exact/${rows.size} = ${"%.1f".format(acc * 100)}%, intent kind $kindOnly/${rows.size}")
        misses.forEach(::println)
        return acc
    }

    private fun encode(intent: AssistantIntent): String = when (intent) {
        is AssistantIntent.AddTransaction -> listOf(
            "ADD",
            intent.amount.toString(),
            if (intent.type == TransactionType.INCOME) "I" else "E",
            intent.categoryName ?: "-",
            when (intent.paymentMethod) {
                PaymentMethod.CASH -> "CASH"
                PaymentMethod.BANK_TRANSFER -> "BANK"
                PaymentMethod.MOMO -> "MOMO"
                PaymentMethod.OTHER -> "OTHER"
            },
            intent.dayOffset.toString(),
        ).joinToString("|")
        is AssistantIntent.SpendingQuery -> listOf(
            "SPEND",
            code(intent.period),
            if (intent.type == TransactionType.INCOME) "I" else "E",
            intent.categoryName ?: "-",
        ).joinToString("|")
        is AssistantIntent.TopCategories -> "TOP|${code(intent.period)}|${intent.limit}"
        is AssistantIntent.ComparePeriods -> "CMP|${code(intent.current)}|${code(intent.previous)}"
        is AssistantIntent.RecentTransactions -> "RECENT|${intent.limit}"
        AssistantIntent.Help -> "HELP"
        is com.example.student_wallet.feature.assistant.domain.GuidedRequest -> "TASKS"
        is AssistantIntent.Report -> intent.kind.name
        AssistantIntent.PlanBudget -> "PLAN_BUDGET"
        is AssistantIntent.Unknown -> "UNKNOWN"
    }

    private fun code(period: Period): String = when (period) {
        Period.Today -> "TODAY"
        Period.Yesterday -> "YDAY"
        Period.ThisWeek -> "TW"
        Period.LastWeek -> "LW"
        Period.ThisMonth -> "TM"
        Period.LastMonth -> "LM"
        is Period.LastNDays -> "D${period.days}"
    }
}
