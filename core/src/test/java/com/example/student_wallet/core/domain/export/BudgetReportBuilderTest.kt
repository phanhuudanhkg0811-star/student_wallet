package com.example.student_wallet.core.domain.export

import com.example.student_wallet.core.data.export.CsvReportWriter
import com.example.student_wallet.core.data.export.XlsxReportWriter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.WalletSavingGoal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipInputStream

class BudgetReportBuilderTest {

    private val zone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

    private fun epochAt(date: LocalDate, hour: Int = 10): Long =
        date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun tx(
        id: Long,
        amount: Long,
        categoryId: Long,
        date: LocalDate,
        type: TransactionType = TransactionType.EXPENSE,
        isDeleted: Boolean = false,
    ): Transaction = Transaction(
        id = id,
        amount = amount,
        type = type,
        categoryId = categoryId,
        categoryName = "Cat $categoryId",
        categoryEmoji = "•",
        note = "note $id",
        paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = epochAt(date),
        isDeleted = isDeleted,
    )

    @Test
    fun `buildDocument filters active in-period expenses and computes totals chart and utilization`() {
        val plan = BudgetPlan(
            start = LocalDate.of(2026, 12, 1),
            end = LocalDate.of(2026, 12, 31),
            income = 5_000_000L,
        )
        val limits = listOf(
            BudgetLimit(periodKey = plan.key, categoryId = 1L, name = "Ăn uống", amount = 2_000_000L),
            BudgetLimit(periodKey = plan.key, categoryId = 2L, name = "Di chuyển", amount = 500_000L),
        )
        val transactions = listOf(
            // Active in-period expenses (count)
            tx(id = 1L, amount = 400_000L, categoryId = 1L, date = LocalDate.of(2026, 12, 1)),
            tx(id = 2L, amount = 600_000L, categoryId = 1L, date = LocalDate.of(2026, 12, 31)),
            tx(id = 3L, amount = 600_000L, categoryId = 2L, date = LocalDate.of(2026, 12, 15)),
            // Out-of-period expenses (ignore)
            tx(id = 4L, amount = 900_000L, categoryId = 1L, date = LocalDate.of(2026, 11, 30)),
            tx(id = 5L, amount = 900_000L, categoryId = 1L, date = LocalDate.of(2027, 1, 1)),
            // Deleted expense (ignore)
            tx(id = 6L, amount = 800_000L, categoryId = 2L, date = LocalDate.of(2026, 12, 10), isDeleted = true),
            // Income (ignore)
            tx(id = 7L, amount = 5_000_000L, categoryId = 1L, date = LocalDate.of(2026, 12, 5), type = TransactionType.INCOME),
        )
        val goals = listOf(
            WalletSavingGoal(id = 1L, name = "Laptop", target = 10_000_000L, saved = 2_500_000L, daily = 50_000L),
        )

        val doc = BudgetReportBuilder.buildDocument(
            plan = plan,
            limits = limits,
            transactions = transactions,
            goals = goals,
            currency = CurrencyOption.VND,
            zoneId = zone,
            generatedAtMillis = epochAt(LocalDate.of(2026, 12, 26), hour = 9),
        )

        // KPI cards: planIncome, totalLimit, totalSpent, totalSaved
        assertEquals(4, doc.kpiCards.size)
        assertEquals("5.000.000 đ", doc.kpiCards[0].value)
        assertEquals("2.500.000 đ", doc.kpiCards[1].value)
        assertEquals("1.600.000 đ", doc.kpiCards[2].value)
        assertEquals("64%", doc.kpiCards[2].detail)
        assertEquals("2.500.000 đ", doc.kpiCards[3].value)

        // Sections
        assertEquals(2, doc.sections.size)
        val allocSection = doc.sections[0]
        assertEquals(setOf(1, 2, 3, 4), allocSection.numericColumns)
        assertEquals(listOf("Ăn uống", "2.000.000 đ", "1.000.000 đ", "1.000.000 đ", "50%"), allocSection.rows[0])
        assertEquals(listOf("Di chuyển", "500.000 đ", "600.000 đ", "−100.000 đ", "120%"), allocSection.rows[1])

        // Flat headers/rows mirror allocations section
        assertEquals(allocSection.headers, doc.headers)
        assertEquals(allocSection.rows, doc.rows)

        // Goals section
        val goalsSection = doc.sections[1]
        assertEquals(setOf(1, 2, 3), goalsSection.numericColumns)
        assertEquals(listOf("Laptop", "2.500.000 đ", "10.000.000 đ", "25%"), goalsSection.rows[0])

        // Chart ordered descending by spent
        val chart = doc.chart
        assertNotNull(chart)
        assertEquals(listOf("Ăn uống", "Di chuyển"), chart!!.items.map { it.label })
        assertEquals(listOf(1_000_000L, 600_000L), chart.items.map { it.value })
    }

    @Test
    fun `buildDocument handles zero limit and zero goal target without divide by zero`() {
        val plan = BudgetPlan(
            start = LocalDate.of(2026, 12, 1),
            end = LocalDate.of(2026, 12, 31),
            income = 0L,
        )
        val limits = listOf(
            BudgetLimit(periodKey = plan.key, categoryId = 1L, name = "Khác", amount = 0L),
        )
        val goals = listOf(
            WalletSavingGoal(id = 1L, name = "Dự phòng", target = 0L, saved = 100_000L, daily = 0L),
        )

        val doc = BudgetReportBuilder.buildDocument(
            plan = plan,
            limits = limits,
            transactions = listOf(tx(id = 1L, amount = 50_000L, categoryId = 1L, date = LocalDate.of(2026, 12, 5))),
            goals = goals,
            currency = CurrencyOption.VND,
            zoneId = zone,
        )

        assertEquals("0%", doc.sections[0].rows[0][4])
        assertEquals("0%", doc.sections[1].rows[0][3])
        assertEquals("0%", doc.kpiCards[2].detail)
    }

    @Test
    fun `buildDocument handles null plan and empty limits and goals with empty messages`() {
        val labels = BudgetReportLabels()
        val doc = BudgetReportBuilder.buildDocument(
            plan = null,
            limits = emptyList(),
            transactions = emptyList(),
            goals = emptyList(),
            currency = CurrencyOption.USD,
            zoneId = zone,
            labels = labels,
        )

        assertEquals(4, doc.kpiCards.size)
        assertEquals("$0", doc.kpiCards[0].value)
        assertNull(doc.chart)
        assertEquals(2, doc.sections.size)
        assertTrue(doc.sections[0].rows.isEmpty())
        assertEquals(labels.emptyAllocationsMessage, doc.sections[0].emptyMessage)
        assertTrue(doc.sections[1].rows.isEmpty())
        assertEquals(labels.emptyGoalsMessage, doc.sections[1].emptyMessage)
        assertTrue(doc.rows.isEmpty())
    }

    @Test
    fun `suggestedFileNamePrefix produces filesystem safe ascii without slashes`() {
        val plan = BudgetPlan(
            start = LocalDate.of(2026, 12, 1),
            end = LocalDate.of(2026, 12, 31),
            income = 5_000_000L,
        )
        val prefix = BudgetReportBuilder.suggestedFileNamePrefix(plan)
        assertFalse(prefix.contains('/'))
        assertFalse(prefix.contains('\\'))
        assertTrue(prefix.matches(Regex("^[a-zA-Z0-9_-]+$")))
        assertEquals("StudentWallet_Budget_2026-12-01_2026-12-31", prefix)

        val nullPrefix = BudgetReportBuilder.suggestedFileNamePrefix(null)
        assertTrue(nullPrefix.matches(Regex("^[a-zA-Z0-9_-]+$")))
    }

    @Test
    fun `buildDocument serializes cleanly through CsvReportWriter and XlsxReportWriter`() {
        val plan = BudgetPlan(
            start = LocalDate.of(2026, 12, 1),
            end = LocalDate.of(2026, 12, 31),
            income = 4_000_000L,
        )
        val doc = BudgetReportBuilder.buildDocument(
            plan = plan,
            limits = listOf(BudgetLimit(plan.key, 1L, "Ăn uống", 1_500_000L)),
            transactions = listOf(tx(1L, 300_000L, 1L, LocalDate.of(2026, 12, 3))),
            goals = listOf(WalletSavingGoal(1L, "Du lịch", 5_000_000L, 1_000_000L, 20_000L)),
            currency = CurrencyOption.VND,
            zoneId = zone,
        )

        val csvBytes = ByteArrayOutputStream().use { out ->
            CsvReportWriter.write(doc, out)
            out.toByteArray()
        }
        val csvText = csvBytes.toString(StandardCharsets.UTF_8)
        assertTrue(csvText.contains("Ăn uống"))
        assertTrue(csvText.contains("Du lịch"))
        assertTrue(csvText.contains("20%"))

        val xlsxBytes = ByteArrayOutputStream().use { out ->
            XlsxReportWriter.write(doc, out)
            out.toByteArray()
        }
        val entries = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(xlsxBytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries += entry.name
                zip.closeEntry()
            }
        }
        assertTrue(xlsxBytes.isNotEmpty())
        assertTrue(entries.contains("xl/worksheets/sheet1.xml"))
        assertTrue(entries.contains("xl/workbook.xml"))
    }
}
