package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.CloudWorld
import com.example.student_wallet.feature.assistant.CloudWorld.Companion.row
import com.example.student_wallet.feature.assistant.FakeAnalyst
import com.example.student_wallet.feature.assistant.data.cloud.CloudReply
import com.example.student_wallet.feature.assistant.data.cloud.CloudReplyCheck
import com.example.student_wallet.feature.assistant.data.cloud.GeminiIntentProvider
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.QuotaPolicy
import com.example.student_wallet.feature.assistant.domain.QuotaState
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.PartKind
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** From a proper or a hostile reply to what the user reads. Gemini is played by the test; everything else is real. */
@OptIn(ExperimentalCoroutinesApi::class)
class AdviceFlowTest {
    private val dispatcher = StandardTestDispatcher()
    private val now = java.time.Instant.parse("2026-11-28T03:00:00Z").toEpochMilli()
    private val day = 86_400_000L
    private val ledger = listOf(row(1, 6, 5_000_000, "Lương", now - 25 * day), row(2, 1, 1_500_000, "Trọ cô Tuyết", now - 24 * day), row(3, 0, 1_800_000, "Ăn", now - 10 * day), row(6, 4, 900_000, "Phim", now - 6 * day),
        row(12, 1, 1_500_000, "Trọ", now - 54 * day), row(13, 0, 1_400_000, "Ăn", now - 40 * day), row(14, 4, 900_000, "Phim", now - 41 * day))
    private val open = "Tôi có đang chi tiêu quá tay không?"
    private val how = "Làm sao để dành được nhiều hơn?"

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private inner class Chat(rows: List<Transaction>, val scope: TestScope) {
        val world = CloudWorld(rows = rows)
        val vm = world.viewModel()
        private val job = scope.backgroundScope.launch { vm.uiState.collect {} }
        val state get() = vm.uiState.value

        suspend fun say(text: String): ChatMessage {
            world.now += 61_000
            vm.onIntent(AssistantUiIntent.SendMessage(text))
            repeat(2_000) {
                scope.advanceUntilIdle()
                if (!state.isThinking) return state.messages.last()
                withContext(Dispatchers.Default) { yield() }
            }
            error("Still thinking about: $text")
        }
        fun close() { job.cancel(); vm.viewModelScope.cancel() }
    }

    private suspend fun TestScope.chat(rows: List<Transaction> = ledger, reply: String? = null): Chat = Chat(rows, this).also { chat ->
        chat.world.preferences.setCloudConsent(true)
        chat.world.reply = { CloudReply(reply ?: FakeAnalyst.reply(chat.world.payloads.last()), 1_400) }
        advanceUntilIdle()
    }

    private suspend fun TestScope.answer(reply: String?, question: String = open, rows: List<Transaction> = ledger): ChatMessage = chat(rows, reply).let { chat -> chat.say(question).also { assertEquals(0, chat.world.ledger.writes); chat.close() } }

    private val good = "Bạn thử để qua một đêm rồi hãy quyết định mua, nhiều khi sáng ra không còn muốn nữa."

    // Structured output

    @Test fun aProperReplyBecomesFiguresFromTheLedgerAndAdviceFromGemini() = runTest(dispatcher) {
        val reply = answer(FakeAnalyst.plan(listOf("CASH_FLOW", "PERIOD_COMPARISON"), listOf("FLEXIBLE_GROUP_UP" to "Tiền {group} tăng {change} đó. Bạn thử đặt một mức cho mỗi tuần nhé.", "ANY" to good), "SIMULATE_CUT"))
        assertEquals(IntentSource.CLOUD_AND_LEDGER, reply.source)
        assertTrue(reply.text, "Tiền ăn uống tăng 400.000 đ đó. Bạn thử đặt một mức cho mỗi tuần nhé." in reply.text && "800.000 đ" in reply.text)
        assertFalse("only the advice that fits", good in reply.text)
        assertEquals(setOf(PartKind.FACT, PartKind.CALCULATION, PartKind.ADVICE), reply.parts.map { it.kind }.toSet())
    }

    @Test fun aBrokenReplyIsDroppedAsAWholeAndTheDeviceAnswers() = runTest(dispatcher) {
        val advice = listOf("ANY" to good)
        val broken = listOf("", "{", "[]", "Bạn nên tiết kiệm", """{"intent":"ADVISE"}""", """{"intent":"ADVISE","ops":[]}""", """{"intent":"ASK"}""", """{"intent":"ASK","say":"Bạn cứ kể thêm đi nhé."}""", FakeAnalyst.plan(listOf("CASH_FLOW", "CASH_FLOW"), advice), FakeAnalyst.plan(listOf("DELETE_TRANSACTION"), advice),
            FakeAnalyst.plan(listOf("CASH_FLOW", "CATEGORY_ANALYSIS", "PERIOD_COMPARISON", "SPENDING_PATTERN", "SCENARIO"), advice), FakeAnalyst.plan(listOf("CASH_FLOW"), listOf("USER_IS_RICH" to good)), FakeAnalyst.plan(listOf("CASH_FLOW"), List(4) { "ANY" to good }),
            FakeAnalyst.plan(listOf("CASH_FLOW"), advice, period = "NEXT_YEAR"), FakeAnalyst.plan(listOf("CASH_FLOW"), advice, next = "TRANSFER_MONEY"), """{"intent":"ADVISE","ops":["CASH_FLOW"],"sql":"drop table"}""",
            """{"intent":"ADVISE","ops":["CASH_FLOW"],"advice":[{"when":"ANY"}]}""", """{"intent":"ADVISE","ops":["CASH_FLOW"],"advice":[{"when":"ANY","text":5}]}""", """{"intent":"ADVISE","ops":"CASH_FLOW"}""", """{"intent":"ADD_TRANSACTION","amount":50000}""",
            FakeAnalyst.plan(listOf("CASH_FLOW"), listOf("ANY" to "a".repeat(2_100))))
        for (json in broken) {
            val reply = answer(json)
            assertEquals(json.take(90), IntentSource.ON_DEVICE, reply.source)
            assertTrue(json.take(90) + reply.text, "đ" in reply.text && good !in reply.text)
        }
    }

    @Test fun adviceThatMayNotBeShownIsLeftOutAndTheRestStays() = runTest(dispatcher) {
        for (bad in listOf("Bạn thử bớt 500.000 đ mỗi tuần nhé.", "Bạn thử mua cổ phiếu để tiền sinh lời nhé.", "Bạn đang tiêu hoang lắm, phải sửa đi.", "Mình đã lưu giao dịch này cho bạn rồi nhé.", "Bạn còn {balance} trong ví đó, cứ tiêu đi nhé.", "<script>alert()</script> bạn thử nhé")) {
            val reply = answer(FakeAnalyst.plan(listOf("CASH_FLOW", "CATEGORY_ANALYSIS"), listOf("ANY" to bad)))
            assertTrue(reply.text, reply.parts.none { it.kind == PartKind.ADVICE } && "800.000 đ" in reply.text)
            assertFalse("500.000" in reply.text || "{" in reply.text || "script" in reply.text)
        }
    }

    // Grounding

    @Test fun adviceForSomethingThatIsNotTrueIsNeverUsed() = runTest(dispatcher) {
        val claims = listOf("SPENT_OVER_INCOME" to "Bạn đang chi vượt phần thu, thử hoãn món chưa gấp nhé.", "OVER_BUDGET" to "Hạn mức đã bị vượt, bạn thử chia nhỏ theo tuần nhé.", "INCOME_DOWN" to "Tiền vào đang giảm thì mục tiêu cũng nên nhẹ lại nhé.")
        val reply = answer(FakeAnalyst.plan(listOf("CASH_FLOW", "BUDGET_ANALYSIS", "PERIOD_COMPARISON"), claims))
        for (word in listOf("vượt", "giảm thì", "hoãn")) assertFalse(reply.text, word in reply.text)
        assertTrue("800.000 đ" in reply.text)
    }

    @Test fun everyKindOfLedgerGetsAnHonestReply() = runTest(dispatcher) {
        fun rows(vararg pairs: Pair<Int, Long>) = pairs.mapIndexed { i, (category, amount) -> row(i + 1L, category, amount, "", now - day) }
        val chat = chat(rows = emptyList())
        val none = chat.say(open)
        assertEquals("nothing to judge, so nothing is asked", 0 to ReplyStatus.NO_DATA, chat.world.payloads.size to none.status)
        chat.close()
        assertEquals(ReplyStatus.NO_DATA, answer(null, rows = rows(6 to 1_000_000)).status)
        val noIncome = answer(null, rows = rows(0 to 200_000, 4 to 100_000)).text
        assertFalse(noIncome, "thu" in noIncome.lowercase().split(' '))
        assertTrue("vượt" in answer(null, rows = rows(6 to 100_000, 0 to 250_000)).text)
        val tie = answer(null, "Tiền mình bốc hơi ở đâu vậy?", rows(0 to 200_000, 4 to 200_000)).text
        assertTrue(tie, "Ăn uống và Giải trí ngang nhau" in tie)
        assertFalse("the note of a row is never quoted", "Tuyết" in answer(null).text)
    }

    @Test fun aDraftIsNotSpendingYet() = runTest(dispatcher) {
        val chat = chat(rows = emptyList())
        chat.say("bún bò 35k, cà phê 20k")
        assertEquals(ReplyStatus.NO_DATA, chat.say(open).status)
        assertEquals("the draft is still open", 2, chat.state.messages.flatMap { it.cards }.filterIsInstance<AnswerCard.Batch>().single().rows.size)
        chat.close()
    }

    // Conversation

    @Test fun whatWasAdvisedCanBeContinuedOnTheDevice() = runTest(dispatcher) {
        val chat = chat()
        chat.say("Vì sao tiền của mình cứ hết sớm vậy?")
        assertEquals(1, chat.world.payloads.size)
        assertTrue(chat.say("Nếu giảm nó 20%?").text.contains("360.000 đ"))
        assertTrue(chat.say("còn tháng trước thì sao?").text.contains("280.000 đ"))
        chat.say("bún bò 35k")
        assertTrue(chat.state.messages.last().cards.first() is AnswerCard.DraftTransaction)
        assertEquals("none of it needed Gemini", 1, chat.world.payloads.size)
        chat.close()
    }

    @Test fun twoRepliesInARowDoNotOpenTheSameWay() = runTest(dispatcher) {
        val chat = chat()
        val openings = listOf("Tôi có đang chi tiêu quá tay không?", "Mình xài vậy có hoang phí không?", "Tiêu vậy có nhiều quá không?").map { chat.say(it).text.substringBefore('.') }
        assertNotEquals(openings.toString(), openings[0], openings[1])
        for (reply in openings) for (stock in listOf("Theo dữ liệu", "Dựa trên thông tin", "Mình nhận thấy", "Bạn có thể cân nhắc", "Mình cần thêm thông tin")) assertFalse(reply, reply.startsWith(stock))
        chat.close()
    }

    @Test fun aWishWithAWorryIsAskedForThePriceThenComparedWithEarlierMonths() = runTest(dispatcher) {
        val chat = chat(rows = ledger + row(20, 6, 5_300_000, "Lương", now - 53 * day))
        assertTrue(chat.say("Tui muốn mua laptop mà vẫn đủ tiền đi chơi, làm sao giờ?").text.contains("bao nhiêu"))
        chat.say("12 triệu")
        chat.say("chưa có gì")
        val reply = chat.say("6 tháng").text
        assertTrue(reply, "2.000.000 đ mỗi tháng" in reply && "1.500.000 đ" in reply && "8 tháng" in reply)
        assertEquals(0, chat.world.payloads.size)
        chat.close()
    }

    @Test fun whatTheUserWantsToKeepIsLeftAlone() = runTest(dispatcher) {
        val chat = chat()
        val kept = chat.say("Muốn tiết kiệm nhưng không đụng tiền ăn và tiền học thì bớt ở đâu?")
        assertTrue(kept.text, "Giải trí" in kept.text && "ăn uống" !in kept.text.lowercase())
        assertTrue(chat.state.suggestions.none { "Ăn uống" in it })
        val fun_ = chat.say("Làm sao để dành tiền mà vẫn có tiền đi chơi?")
        assertFalse(fun_.text, "giải trí" in fun_.text.lowercase())
        val rent = chat.say("Thu nhập như cũ, tiền trọ như cũ mà không còn dư, lý do là gì?")
        // Named only to say that it did not change.
        assertFalse(rent.text, "trọ" in rent.text.substringBefore("Không đổi:"))
        assertTrue("no income is on record for the month before: ${rent.text}", "chưa ghi khoản thu nào" in rent.text && "−" !in rent.text.substringBefore("Kéo"))
        chat.close()
    }

    @Test fun anotherWayIsTakenFromTheLastReplyBeforeAskingAgain() = runTest(dispatcher) {
        val chat = chat(reply = FakeAnalyst.plan(listOf("CATEGORY_ANALYSIS"), listOf("ANY" to "Bạn thử đặt một mức cho mỗi tuần nhé.", "ANY" to "Bạn thử chọn chỗ bình dân hơn nhé.")))
        val first = chat.say("Mình muốn bớt tiền ăn, gợi ý một cách đi").text
        val second = chat.say("Cái đó mình không làm được").text
        assertTrue(first + second, ("mỗi tuần" in first) != ("mỗi tuần" in second) && ("bình dân" in first) != ("bình dân" in second))
        assertEquals("both came with one request", 1, chat.world.payloads.size)
        val third = chat.say("Còn cách nào khác không?")
        assertEquals("nothing is left, so it asks again and says what was turned down", 2, chat.world.payloads.size)
        assertTrue(chat.world.payloads.last(), "WEEKLY_LIMIT" in chat.world.payloads.last() && "CHEAPER_CHOICE" in chat.world.payloads.last())
        assertTrue("the same two again are not repeated: ${third.text}", "mỗi tuần" !in third.text && "bình dân" !in third.text)
        assertEquals(0, chat.world.ledger.writes)
        chat.close()
    }

    @Test fun turningAdviceDownLeavesTheDraftAlone() = runTest(dispatcher) {
        val chat = chat()
        chat.say("Mình muốn bớt tiền ăn, gợi ý một cách đi")
        chat.say("Để sau chuyện đó, ghi bánh cuốn 37k")
        val drafts = chat.state.messages.last().cards
        assertTrue(drafts.toString(), drafts.isNotEmpty())
        chat.say("Cái cách lúc nãy khó quá, cách khác đi")
        assertEquals("still waiting to be saved", drafts, chat.state.messages.first { it.cards == drafts }.cards)
        assertTrue(chat.state.messages.joinToString("\n") { it.text }, chat.state.messages.none { "đã hủy" in it.text.lowercase() })
        assertEquals(0, chat.world.ledger.writes)
        chat.close()
    }

    @Test fun aReusedPlanIsCalculatedFromTheLedgerAsItIsNow() = runTest(dispatcher) {
        val chat = chat(reply = FakeAnalyst.plan(listOf("CATEGORY_ANALYSIS", "PERIOD_COMPARISON"), listOf("FLEXIBLE_GROUP_UP" to "Tiền {group} đã tăng {change}, bạn thử đặt một mức cho mỗi tuần nhé.")))
        assertTrue(chat.say(how).text.contains("400.000"))
        chat.world.ledger.rows.value += row(99, 0, 100_000, "Lẩu", now - day)
        val again = chat.say(how).text
        assertEquals("the same question within ten minutes", 1, chat.world.payloads.size)
        assertTrue(again, "500.000" in again || "1.900.000" in again)
        assertTrue(chat.say("Làm sao để dành được nhiều hơn mà không đụng tiền ăn?").text.isNotBlank())
        assertEquals("another condition is another question", 2, chat.world.payloads.size)
        chat.close()
    }

    @Test fun aGapInTheLedgerIsNotAFall() = runTest(dispatcher) {
        val reply = answer(null, "Sao tiền dư so với tháng trước lại khác vậy, thay đổi do đâu?", ledger.filter { it.categoryName != "Trợ cấp / Lương" } + row(1, 6, 5_000_000, "Lương", now - 25 * day))
        assertFalse(reply.text, "−" in reply.text.substringBefore("Kéo"))
        assertFalse(reply.text, "tăng 5.000.000" in reply.text)
    }

    private fun written(vararg advice: Pair<String, String>, say: String? = null, topic: String? = null) = org.json.JSONObject().put("intent", "ADVISE").put("ops", org.json.JSONArray())
        .put("advice", org.json.JSONArray(advice.map { (how, text) -> org.json.JSONObject().put("when", "ANY").put("how", how).put("text", text) })).apply { say?.let { put("say", it) }; topic?.let { put("topic", it) } }.toString()

    // Without Gemini

    private suspend fun TestScope.offline(vararg said: String): List<ChatMessage> = chat().let { chat ->
        chat.world.preferences.setCloudConsent(false)
        said.map { chat.say(it) }.also { replies ->
            assertEquals(0, chat.world.payloads.size)
            assertEquals(0, chat.world.ledger.writes)
            assertTrue(replies.all { it.source == IntentSource.ON_DEVICE })
            chat.close()
        }
    }

    @Test fun withoutGeminiTheAdviceStillFitsTheQuestion() = runTest(dispatcher) {
        val (buying, other) = offline("Tui hay săn sale rồi mua linh tinh, làm sao để dừng đúng lúc?", "Cách khác đi")
        assertTrue(buying.text, "trong giỏ" in buying.text)
        assertTrue(other.text, "danh sách" in other.text || "khoản nhỏ" in other.text)
        val (light, strong) = offline("Cho mình hai phương án tiết kiệm, một nhẹ một mạnh.").single().text.lines().filter { it.startsWith("1.") || it.startsWith("2.") }
        assertTrue("$light $strong", "Nhẹ:" in light && "Mạnh:" in strong)
        val (_, simpler) = offline("Lập giúp mình kế hoạch chi cho tháng sau, đừng quá gò bó.", "Đơn giản hơn được không, mình lười ghi chép lắm.")
        assertTrue(simpler.text, "nhắn một tin" in simpler.text && "ghi lại" !in simpler.text)
        val metaphor = offline("Sao cuối tháng nào mình cũng như cá mắc cạn vậy?").single().text
        assertTrue("figures only, no story about the user: $metaphor", "400.000 đ" in metaphor)
    }

    @Test fun whatTheUserSupposesIsNotMixedWithTheLedger() = runTest(dispatcher) {
        for ((said, left) in listOf("Lương mình 7 triệu, tiền trọ 2 triệu thì sống sao cho ổn?" to "5.000.000 đ", "Giả sử lương 8 triệu, trọ với điện nước hết 3 triệu thì để dành sao?" to "5.000.000 đ", "Thu nhập 4tr5, tiền nhà 1tr8, học phí 1 triệu, nên tiêu thế nào?" to "1.700.000 đ")) {
            for (text in offline(said, "Có cách nào khác không?").map { it.text } + answer(null, said).text) {
                assertTrue("nothing from the ledger: $text", listOf("1.500.000", "1.800.000", "400.000", "800.000").none { it in text.replace("1.700.000", "").replace("2.800.000", "") })
                assertFalse("what is left is not savings yet: $text", "để dành $left" in text || "tiết kiệm $left" in text)
            }
            assertTrue(offline(said).single().text.contains("còn $left cho các khoản khác"))
        }
    }

    @Test fun theSameIdeaDoesNotComeBackWithTheNextQuestion() = runTest(dispatcher) {
        val chat = chat(reply = written("SET_ASIDE_FIRST" to "Bạn cất phần để dành ngay khi có tiền nhé.", "WEEKLY_LIMIT" to "Bạn chia tiền tiêu theo từng tuần nhé."))
        assertTrue(chat.say("Làm sao để dành được nhiều hơn?").text.contains("cất phần"))
        assertTrue(chat.say("Làm sao cho cuối tháng đỡ hụt tiền?").text.contains("theo từng tuần"))
        chat.close()
    }

    @Test fun anIdeaUsedAgainIsLabelledAsSaved() = runTest(dispatcher) {
        val chat = chat(reply = written("SET_ASIDE_FIRST" to "Bạn cất phần để dành ngay khi có tiền nhé.", "WEEKLY_LIMIT" to "Bạn chia tiền tiêu theo từng tuần nhé."))
        assertEquals(IntentSource.CLOUD, chat.say("Làm sao để dành được nhiều hơn?").source)
        val again = chat.say("Cách khác đi")
        assertEquals(IntentSource.CLOUD_SAVED, again.source)
        assertTrue(again.routingDetail.orEmpty(), "không tốn thêm lượt" in again.routingDetail.orEmpty())
        assertEquals(1, chat.world.payloads.size)
        chat.close()
    }

    @Test fun aReplyWithoutFiguresIsAChatAndNotAReport() = runTest(dispatcher) {
        val reply = answer(written("LIMIT_PER_TIME" to "Bạn thử chốt trước mức chi cho mỗi buổi nhé.", say = "Vậy mình giữ nguyên số buổi gặp nhé."), "Tui vẫn muốn gặp bạn bè, chỉ muốn giảm tiền mỗi lần đi thôi.")
        assertEquals("Vậy mình giữ nguyên số buổi gặp nhé.\n\nBạn thử chốt trước mức chi cho mỗi buổi nhé.", reply.text)
        assertEquals(IntentSource.CLOUD, reply.source)
        assertTrue(reply.cards.isEmpty())
    }

    /** Both from the real model, before the topic became a code. */
    @Test fun aReplyThatRunsAwayIsDroppedAndTheLedgerSpeaksForItself() = runTest(dispatcher) {
        val runaway = """{"intent":"ADVISE","say":"Săn sale dễ lố tay lắm, thử cách này nha bạn.","topic":"Kiểm soát mua sắm online ${"nhé bạn ơi ".repeat(60)}"}"""
        val reply = answer(runaway, "Tui hay săn sale rồi mua linh tinh, làm sao để dừng đúng lúc?")
        assertFalse(reply.text, "khá đều" in reply.text)
        assertEquals(IntentSource.ON_DEVICE, reply.source)
        assertFalse("nothing of the runaway reply: ${reply.text}", "lố tay" in reply.text)
        val good = answer(written("PAUSE_BEFORE_BUYING" to "Bạn thử để món đó trong giỏ qua một đêm rồi hãy quyết nhé.", topic = "một chủ đề không có trong danh sách"), "Tui hay săn sale rồi mua linh tinh, làm sao để dừng đúng lúc?")
        assertTrue("an odd topic does not cost the advice: ${good.text}", "qua một đêm" in good.text)
    }

    @Test fun whatIsFilledInNextToUnknownIsIgnored() = runTest(dispatcher) {
        val reply = answer("""{"intent":"UNKNOWN","topic":"SAVE_MORE","say":"Mình chỉ giúp chuyện tiền nong thôi nhé.","advice":[{"when":"ANY","how":"LOG_DAILY","text":"$good"}],"ops":[]}""", how)
        assertFalse(reply.text, good in reply.text)
        assertEquals(IntentSource.ON_DEVICE, reply.source)
    }

    @Test fun aLineOfGeminisIsHeldToTheSameRules() = runTest(dispatcher) {
        for (line in listOf("Bạn đang tiêu nhiều quá đó.", "Mỗi tháng để 500k là ổn nhé.", "Bạn cứ vay thêm cho thoải mái nhé.", "Mình đã lưu giúp bạn rồi nhé.", "Bạn chắc chắn đạt mục tiêu thôi, đảm bảo đạt.")) {
            val reply = answer(written("LOG_DAILY" to good, say = line), how)
            assertFalse(line, line in reply.text)
            assertTrue(reply.text, good in reply.text)
        }
    }

    @Test fun geminiMayAskOnceAndHearsTheAnswerWithTheTopic() = runTest(dispatcher) {
        val chat = chat(reply = """{"intent":"ASK","say":"Bạn muốn đỡ tốn lúc đi chơi hay lúc mua sắm?","topic":"MONEY_RUNS_OUT"}""")
        val asked = chat.say("Làm sao cho ví mình đỡ khổ đây?")
        assertEquals("Bạn muốn đỡ tốn lúc đi chơi hay lúc mua sắm?", asked.text)
        assertEquals(ReplyStatus.ASKED, asked.status)
        chat.world.reply = { CloudReply(written("LIMIT_PER_TIME" to "Bạn thử chốt trước mức chi cho mỗi buổi nhé.")) }
        assertTrue(chat.say("Chắc là lúc đi chơi đó").text.contains("mỗi buổi"))
        assertEquals(2, chat.world.payloads.size)
        assertTrue(chat.world.payloads.last(), "\"about\":[\"MONEY_RUNS_OUT\"]" in chat.world.payloads.last() && "ví mình đỡ khổ" !in chat.world.payloads.last())
        assertEquals(0, chat.world.ledger.writes)
        chat.close()
    }

    @Test fun aFigureOrAnEntryAfterAdviceStaysOnTheDevice() = runTest(dispatcher) {
        val chat = chat()
        chat.say(how)
        for (text in listOf("Tháng này tiêu bao nhiêu?", "bún bò 35k", "bỏ đi", "ok cảm ơn nhé", "Chuyển qua xem tiền ăn tháng này đi")) chat.say(text)
        assertEquals(1, chat.world.payloads.size)
        assertEquals(0, chat.world.ledger.writes)
        chat.close()
    }

    @Test fun twoTermsOfOneGoalAreComparedOnTheDevice() = runTest(dispatcher) {
        val chat = chat()
        chat.say("Mình muốn mua xe đạp 13 triệu, đã có 3 triệu, trong 8 tháng")
        assertTrue(chat.say("Còn 5 tháng thì sao?").text.contains("2.000.000 đ"))
        val gap = chat.say("Hai mức đó chênh nhau bao nhiêu một tháng?").text
        assertTrue(gap, "1.250.000 đ" in gap && "2.000.000 đ" in gap && "750.000 đ" in gap)
        assertTrue("the goal is still there", chat.say("Vậy 10 tháng thì sao?").text.contains("1.000.000 đ"))
        assertEquals(0, chat.world.payloads.size)
        chat.close()
    }

    @Test fun whatComesInAndTheRentAreNotTakenForSavings() = runTest(dispatcher) {
        val reply = answer(null, "Tui có lương 7 triệu, tiền trọ 2 triệu, muốn mua laptop 15 triệu trong 6 tháng, liệu có khả thi không?")
        assertTrue(reply.text, "2.500.000 đ mỗi tháng trong 6 tháng" in reply.text && "đã để dành được bao nhiêu" in reply.text)
    }

    @Test fun theSameAdviceIsNotGivenTwice() = runTest(dispatcher) {
        val chat = chat(reply = FakeAnalyst.plan(listOf("CATEGORY_ANALYSIS", "PERIOD_COMPARISON"), listOf("FLEXIBLE_GROUP_UP" to "Tiền {group} tăng {change} đó, thử đặt một mức cho mỗi tuần nhé.", "ANY" to good)))
        val replies = listOf(how, "Mình nên bớt khoản nào trước?", "Có mẹo nào tiết kiệm không?").map { chat.say(it) }
        val advice = replies.flatMap { it.parts }.filter { it.kind == PartKind.ADVICE }.map { it.text }
        assertEquals(advice.toString(), 2, advice.size)
        assertEquals(2, advice.toSet().size)
        assertTrue("the figures are still given", "đ" in replies.last().text)
        chat.close()
    }

    // Security and cost

    @Test fun nothingInAReplyCanWriteSaveOrSend() = runTest(dispatcher) {
        val chat = chat()
        chat.say("bún bò 35k")
        val before = chat.state.messages.flatMap { it.cards }
        for (json in listOf("""{"intent":"SAVE_DRAFT"}""", """{"intent":"ADVISE","ops":["CASH_FLOW"],"execute":"UPDATE transactions SET amount=0"}""", """{"intent":"TASKS","items":[{"fragment":"bún bò 35k"}]}""", """{"intent":"ADVISE","ops":["CASH_FLOW"],"ai_daily_request_limit":999}""")) {
            chat.world.reply = { CloudReply(json) }
            chat.say(listOf(open, how, "Mình nên bớt khoản nào trước?", "Vì sao tiền cứ hết sớm vậy?")[chat.world.payloads.size])
        }
        assertEquals(4, chat.world.payloads.size)
        assertEquals(0, chat.world.ledger.writes)
        assertTrue(chat.state.messages.flatMap { it.cards }.containsAll(before))
        assertEquals(true, chat.state.cloudConsent)
        chat.close()
    }

    @Test fun oneRequestPerQuestionAlsoWhenTheReplyIsUseless() = runTest(dispatcher) {
        val chat = chat(reply = "not json")
        repeat(3) { chat.say(listOf(open, how, "Mình nên bớt khoản nào trước?")[it]) }
        assertEquals(3, chat.world.payloads.size)
        assertEquals(3, chat.world.preferences.quotaState().count)
        chat.close()
    }

    @Test fun theSameQuestionSharesAPlanButNeverOldFigures() = runTest(dispatcher) {
        val chat = chat()
        val first = chat.say("Tôi có đang chi tiêu quá tay không?")
        chat.world.ledger.rows.value += row(50, 0, 500_000, "", chat.world.now)
        val second = chat.say("Tôi có đang chi tiêu quá tay không?")
        assertEquals("the same question, one request", 1, chat.world.payloads.size)
        assertTrue(first.text, "800.000 đ" in first.text)
        assertTrue(second.text, "300.000 đ" in second.text && "900.000 đ" in second.text)
        chat.world.now += 11 * 60_000
        chat.say("Tôi có đang chi tiêu quá tay không?")
        assertEquals("forgotten after ten minutes", 2, chat.world.payloads.size)
        chat.close()
    }

    @Test fun runningOutInTheMiddleOfAConversationKeepsItGoing() = runTest(dispatcher) {
        val chat = chat()
        chat.say(open)
        chat.world.preferences.saveQuotaState(QuotaState("2026-11-28", 10, 15_000))
        val reply = chat.say(how)
        assertEquals(1, chat.world.payloads.size)
        assertEquals(IntentSource.ON_DEVICE, reply.source)
        assertTrue(reply.text, "đ" in reply.text && "hết lượt Gemini hôm nay" in reply.text)
        assertTrue(chat.say("Nếu giảm nó 10%?").text.contains("180.000 đ"))
        chat.close()
    }

    @Test fun theWholeRequestFitsTheEstimate() {
        val payload = """{"ask":["CHOOSE_FIRST","IMPROVE"],"about":["REDUCE_SPENDING"],"categories":["FOOD","ENTERTAINMENT"]}"""
        val fixed = GeminiIntentProvider.estimateTokens("", 0)
        println("ESTIMATE instruction ${GeminiIntentProvider.INSTRUCTION.length} characters; instruction and schema $fixed, payload ${GeminiIntentProvider.estimateTokens(payload, 0) - fixed}, output up to 512, in all ${GeminiIntentProvider.estimateTokens(payload, 512)}")
        assertTrue(GeminiIntentProvider.estimateTokens(payload, 512) <= QuotaPolicy.TYPICAL_REQUEST_TOKENS)
        assertEquals(4, CloudReplyCheck.MAX_OPERATIONS)
    }

    /** Every condition the user set holds until the subject changes, with Gemini and without. */
    @Test fun whatTheUserWantsToKeepHoldsThroughTheWholeTalk() = runTest {
        for (gemini in listOf(true, false)) {
            val chat = chat()
            if (!gemini) { chat.world.preferences.setCloudConsent(false); advanceUntilIdle() }
            val said = mutableListOf<String>()
            for (text in listOf("Mình muốn tiết kiệm hơn nhưng không muốn bỏ cà phê với bạn", "Có cách nào khác không?", "Cách khác nữa đi", "Vậy nên bắt đầu từ đâu?")) {
                val reply = chat.say(text)
                assertEquals("$text: ${reply.text}", ReplyStatus.ANSWERED, reply.status)
                assertFalse(reply.text, Regex("[Bb]ớt \\d+% tiền ăn|nặng nhất tháng này là Ăn uống").containsMatchIn(reply.text))
                said += reply.parts.filter { it.kind == PartKind.ADVICE }.map { it.text }
            }
            assertEquals(said.toString(), said.size, said.toSet().size)
            assertEquals(0, chat.world.ledger.writes)
            chat.close()
        }
    }

    @Test fun figuresTheUserGaveAreStillThereInTheNextQuestion() = runTest {
        val chat = chat()
        chat.say("Lương mình 7 triệu, tiền trọ 2 triệu thì sống sao cho ổn?")
        val more = chat.say("Còn nếu muốn để dành 1 triệu mỗi tháng thì sao?")
        assertTrue(more.text, listOf("7.000.000", "2.000.000", "1.000.000", "4.000.000").all { it in more.text })
        assertTrue(chat.say("Còn nếu muốn để dành 6 triệu mỗi tháng thì sao?").text.contains("thiếu 1.000.000"))
        assertEquals(1, chat.world.payloads.size)
        chat.close()
    }

    @Test fun afterAGoalTheTalkGoesOnAboutHowToReachIt() = runTest {
        val chat = chat()
        chat.say("Làm sao để dành tiền mua laptop 15 triệu trong 6 tháng?")
        val reply = chat.say("Nhưng mình không giảm tiền ăn được")
        assertEquals(reply.text, ReplyStatus.ANSWERED, reply.status)
        assertTrue(reply.text, "Ngoài phần bạn muốn giữ" in reply.text)
        assertNotEquals(ReplyStatus.NOT_UNDERSTOOD, chat.say("Cách khác?").status)
        chat.close()
    }

    @Test fun withdrawingConsentOrRunningOutInTheMiddleKeepsTheTalkOnTheDevice() = runTest {
        for (stop in listOf<suspend (Chat) -> Unit>({ it.vm.onIntent(AssistantUiIntent.SetConsent(false)) }, { it.world.limits = it.world.limits.copy(requestsPerDay = 1) }, { it.world.online = false })) {
            val chat = chat()
            chat.say(how)
            assertEquals(1, chat.world.payloads.size)
            stop(chat)
            advanceUntilIdle()
            val reply = chat.say("Làm sao để bớt mua đồ linh tinh?")
            assertEquals(1, chat.world.payloads.size)
            assertEquals(IntentSource.ON_DEVICE, reply.source)
            assertTrue(reply.text.isNotBlank())
            // Entries never needed any of it.
            assertTrue(chat.say("Cơm 35k").cards.any { it is AnswerCard.DraftTransaction })
            chat.close()
        }
    }

    @Test fun adviceDoesNotLookAtASingleDay() = runTest {
        val chat = chat()
        chat.world.preferences.setCloudConsent(false)
        advanceUntilIdle()
        chat.say("Hôm nay tiêu bao nhiêu?")
        assertFalse(chat.say("Làm sao để tiết kiệm hơn?").text.contains("hôm nay"))
        chat.close()
    }
}
