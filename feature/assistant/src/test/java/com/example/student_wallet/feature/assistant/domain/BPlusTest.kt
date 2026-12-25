package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.assistant.data.rules.*
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class BPlusTest {
    private val names = listOf("Ăn uống", "Đi chợ / Mua sắm", "Di chuyển", "Học tập", "Tiền trọ & điện nước", "Trợ cấp / Lương")
    private val cats = names.mapIndexed { i, n -> Category(i+1L, n, "", if (i == 5) TransactionType.INCOME else TransactionType.EXPENSE, 0) }
    private val today = LocalDate.of(2026,12,17)
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = today.atStartOfDay(zone).toInstant().toEpochMilli()
    private val ctx = ConversationContext(now = now, zone = zone)
    private fun turn(s: String, rows: List<Transaction> = emptyList(), context: ConversationContext = ctx) =
        ConversationResolver.resolve(s, context, cats, rows)
    private fun row(id: Long, note: String, price: Long, months: Long = 0) =
        Transaction(id, price, TransactionType.EXPENSE, 1, names[0], "", note, PaymentMethod.CASH,
            today.minusMonths(months).atStartOfDay(zone).toInstant().toEpochMilli())

    @Test fun moneySlangWordsAndSpans() {
        val cases = mapOf("1 lốp" to 100000L, "hai lốp" to 200000L, "3 lit" to 300000L,
            "2 xịch" to 200000L, "nửa củ" to 500000L, "một lít rưỡi" to 150000L,
            "hai triệu rưỡi" to 2500000L, "ba mươi lăm nghìn" to 35000L,
            "một trăm linh năm ngàn" to 105000L, "hai triệu ba trăm nghìn" to 2300000L,
            "hai xị" to 200000L, "1 chai" to 1000000L, "20 cành" to 20000L)
        for ((phrase, amount) in cases) {
            val input = "ăn phở hết $phrase nhé"
            val hit = VietnameseAmountParser.findAllAmounts(input).singleOrNull()
            assertEquals(phrase, amount, hit?.amount)
            assertEquals(phrase, input.substring(hit!!.start, hit.endExclusive))
        }
    }
    @Test fun physicalMeasuresDoNotBecomeMoney() {
        for (s in listOf("đổ 2 lít xăng", "mua 1 chai nước", "thay 2 lốp xe", "mua 2 củ khoai", "mua ba chai sữa", "bình 3 lít", "mua 1 lốp")) {
            assertNull(s, VietnameseAmountParser.parse(s))
            assertEquals(s, listOf(800000L), VietnameseAmountParser.findAllAmounts("$s 800k").map { it.amount })
        }
    }
    @Test fun g04PlanAndG10ForecastAreLocal() {
        for (s in listOf("Sắp xếp chi tiêu tháng tới sao cho hợp lý", "Sap xep chi tieu thang toi sao cho hop ly")) {
            for (end in listOf("", "?", "?!")) {
                assertNull(LocalAssistantHelp.answer(s+end))
                assertTrue((turn(s+end) as Turn.Question).context.planning)
            }
        }
        for (s in listOf("Với mức chi tiêu hiện tại liệu mình cầm cự được đến hết tháng không", "Với mức chi tiêu hiện tại, liệu mình cầm cự được đến hết tháng không?", "voi muc chi tieu hien tai lieu minh tru duoc den het thang khong")) {
            assertNull(LocalAssistantHelp.answer(s))
            assertEquals(Turn.Analysis(AnalysisKind.FORECAST),turn(s))
            assertNull(CategoryKeywordMatcher.match(s, names))
        }
        for (s in listOf("Mua tài liệu 35k","mua tai lieu 35k")) assertEquals(names[3], CategoryKeywordMatcher.match(s,names))
        assertTrue(turn("Tháng tới tôi đã chi bao nhiêu?") is Turn.Question)
    }
    @Test fun groupedEditsAndUnambiguousInputs() {
        val rows = listOf(row(0,"Tủ lạnh",10000000),row(0,"Buffet",100000),row(0,"Gửi xe",5000))
        val edit = turn("Sửa buffet thành 150k, bỏ gửi xe", rows) as Turn.Revised
        assertEquals(listOf(10000000L,150000L), edit.rows.map { it.amount })
        val indexed = turn("Sửa khoản thứ hai thành 80k",rows) as Turn.Revised
        assertEquals(80000L,indexed.rows[1].amount)
        assertEquals(65000L, (turn("Bún bò 35k cà phê 25k gửi xe 5k") as Turn.Drafts).entries.rows.sumOf { it.amount })
        assertEquals(60000L,(turn("Mua hai ly trà sữa mỗi ly ba mươi nghìn") as Turn.Drafts).entries.rows.single().amount)
        for (s in listOf("Ăn 35","Chưa mua tủ lạnh 10tr","Nếu mua tủ lạnh 10tr thì sao?", "2 ly cà phê 30k", "Đi ăn -35k")) {
            assertTrue(s,turn(s) is Turn.Question)
        }
    }
    @Test fun fixedAllowanceAndGoal() {
        val plan = turn("Thu nhập 6tr, trọ 1tr5, muốn để dành 1tr tháng tới") as Turn.Plan
        assertEquals(mapOf(5L to 1500000L),plan.fixed)
        val preview = BudgetPlanner.propose(today, zone, emptyList(), cats, plan.income, plan.saving, fixed = plan.fixed)
        assertEquals(3500000L,preview.limits.filterNot { it.categoryId == 5L }.sumOf { it.amount })
        val goal = turn("Muốn mua laptop 15tr trong 6 tháng, đã có 3tr") as Turn.Goal
        assertTrue(ScenarioMath.goal(goal, Long::toString).text.contains("2000000"))
        assertTrue(turn("Thu nhập 6tr, trọ 5tr, muốn để dành 2tr") is Turn.Question)
    }
    @Test fun simulationsFilterAndNeverDoubleCount() {
        val rows = listOf(row(1,"trà sữa",100000),row(2,"Grab",200000),row(3,"GrabFood",900000))
        val cut = turn("Nếu bỏ trà sữa và giảm Grab một nửa thì sao?") as Turn.Scenario
        val answer = ScenarioMath.simulate(cut,rows,emptyList(),Long::toString)
        assertEquals(2,(answer.cards.last() as AnswerCard.Evidence).total)
        assertTrue(answer.text.contains("200000"))
        val compare = turn("Tháng này ăn uống bao nhiêu, so tháng trước và thử giảm 30% trên tháng này") as Turn.Scenario
        assertTrue(compare.compare)
        assertTrue(ScenarioMath.simulate(compare,rows,emptyList(),Long::toString).text.contains("360000"))
        assertTrue(turn("Nếu giảm 120% tiền ăn") is Turn.Question)
        val overlap = turn("Nếu bỏ trà sữa và giảm ăn uống 30%") as Turn.Scenario
        assertTrue(ScenarioMath.simulate(overlap,rows,emptyList(),Long::toString).cards.isEmpty())
    }
    @Test fun monthlyPatternNeedsThreeCompleteMonths() {
        val rows = (1L..3L).map { row(it,"Netflix",89000,it) }
        assertEquals(1,ScenarioMath.recurring(rows,today,zone).size)
        assertTrue(ScenarioMath.recurring(rows.take(2),today,zone).isEmpty())
        assertTrue(ScenarioMath.recurring(rows + rows[0],today,zone).isEmpty())
        assertTrue(ScenarioMath.recurring(rows+row(4,"Netflix",89000),today,zone).single().paid)
    }

    @Test fun unsafeOrMixedInputsDoNotProducePartialRows() {
        val before = listOf(row(0, "Buffet", 100000))
        for (s in listOf("buffet 1000tr, phở 35k", "phở 0k, trà sữa 35k", "sửa thành -5k",
            "sửa laptop thành 15tr", "ghi phở 35k và xem tổng chi tháng này", "So với bữa đó?")) {
            assertTrue(s, turn(s, before).let { it is Turn.Question || it is Turn.Unclear })
        }
        assertTrue((turn("Sắp   xếp chi  tiêu tháng tới") as Turn.Question).context.planning)
        for (s in listOf("Lốp = gì?", "1 lít bao nhiêu tiền?", "một xị là gì?"))
            assertTrue(s, (turn(s) as Turn.Question).text.contains("100.000"))
        assertEquals("2 lốp xe", (turn("2 lốp xe") as Turn.Question).context.missingAmount)
    }

    @Test fun goalUsesOnlyExplicitNumbersAcrossTurns() {
        val first = turn("Mục tiêu laptop 15tr trong 6 tháng") as Turn.Goal
        val next = turn("đã có 3tr", context = ctx.copy(goal = first)) as Turn.Goal
        val full = turn("thu nhập 6tr, chi bắt buộc 3tr", context = ctx.copy(goal = next)) as Turn.Goal
        assertTrue(ScenarioMath.goal(full, Long::toString).text.contains("Còn 1000000"))
        assertTrue(ScenarioMath.goal(full.copy(income = 4000000), Long::toString).text.contains("thiếu 1000000"))
    }

    @Test fun followUpPreservesKeywordAndPercentage() {
        val cut = turn("Nếu giảm 20% trà sữa tháng này?") as Turn.Scenario
        val prior = ctx.copy(scenario = cut)
        assertEquals(cut.copy(period = Period.LastMonth),turn("Còn tháng trước?", context = prior))
        val changed = turn("Nếu giảm 35%?", context = prior) as Turn.Scenario
        assertEquals("trà sữa", changed.slices.single().keyword)
        assertEquals(35, changed.slices.single().percent)
        assertTrue(turn("Còn tháng trước?", context = ctx) is Turn.Question)
    }

    @Test fun independentOfflineExamplesHaveExactValuesOrClarifyBeforeWriting() = kotlinx.coroutines.test.runTest {
        var attempts = 0
        val provider = object : AiProvider {
            override val source = IntentSource.CLOUD
            override suspend fun parse(text: String, context: ParseContext): ProviderResult {
                attempts++
                return ProviderResult.Unavailable(UnavailableReason.OFFLINE)
            }
        }
        val router = IntentRouter(RuleBasedIntentParser(),provider)
        val examples = mapOf(
            "Ăn trưa ba lít" to listOf(300000L),
            "Buffet hai xị rưỡi" to listOf(250000L),
            "Phở bốn mươi hai nghìn" to listOf(42000L),
            "Cà phê hết nửa lốp" to listOf(50000L),
            "Mua sách 2 lốp, trà sữa 43k" to listOf(200000L,43000L),
            "Ăn tối 1 lít, đi xe 28k" to listOf(100000L,28000L),
            "Hôm qua buffet 1 xịch, cà phê 23k" to listOf(100000L,23000L),
            "Mua hai ly cà phê mỗi ly 27k" to listOf(54000L),
            "Thay 2 lốp xe" to emptyList(),
            "Đổ 4 lít xăng" to emptyList(),
            "Phở 20k, cà phê 0k" to emptyList(),
            "Ăn sáng 47" to emptyList(),
            "Mua ba món 180k" to emptyList(),
            "Chưa trả tiền ăn 65k" to emptyList(),
            "Nếu mua máy lạnh 8tr thì sao?" to emptyList(),
            "Giảm 130% tiền ăn" to emptyList(),
        )
        val start = System.nanoTime()
        val errors = mutableListOf<String>()
        var questions = 0
        for ((raw, expected) in examples) {
            val actual = when (val local = turn(raw)) {
                is Turn.Question -> { questions++; emptyList() }
                is Turn.Drafts -> local.entries.rows.map { it.amount }
                null -> {
                    val result = router.route(raw, ParseContext(names, now), CloudAccess.ALLOWED)
                    listOfNotNull((result.intent as? AssistantIntent.AddTransaction)?.amount)
                }
                else -> null
            }
            if (actual != expected) errors += "$raw -> $actual"
        }
        println("B+ cases=${examples.size}, cloud=$attempts, elapsedUs=${(System.nanoTime()-start)/1000}, errors=$errors")
        assertTrue(errors.toString(), errors.isEmpty())
        assertEquals(8, questions)
        assertEquals(0,attempts)
    }
}
