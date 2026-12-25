package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.CloudWorld
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** What a sentence says must still be there in what is understood and in what would be sent. */
class SemanticFidelityTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = Instant.parse("2026-11-28T03:00:00Z").toEpochMilli()

    private fun frame(text: String) = SemanticFrame(text, CloudWorld.STANDARD, now, zone)
    private fun request(text: String) = SemanticRequest.of(text, frame(text))
    private fun payload(text: String, request: SemanticRequest? = null) = CloudPayload.of(text, ParseContext(CloudWorld.STANDARD, now, zone).also { it.request = request })?.json.orEmpty()
    /** The sentence goes as it is, and when it may not, these codes stand for it. */
    private fun assertSent(text: String, vararg parts: String) {
        assertEquals("{\"request\":\"$text\"}", payload(text))
        codes(text).let { json -> for (part in parts) assertTrue("$part of “$text” in $json", part in json) }
    }

    /** What would go if the sentence had a name in it. */
    private fun codes(text: String) = CloudPayload.structuredJson(text, ParseContext(CloudWorld.STANDARD, now, zone)).orEmpty()

    @Test fun aRefusalIsNotTurnedIntoAWish() {
        assertSent("Đừng khuyên mình giảm số buổi gặp bạn, làm sao đỡ tốn hơn?", "\"avoid\":[\"FEWER_MEETINGS\"")
        assertSent("Muốn tiết kiệm mà không phải nhịn ăn thì làm sao?", "\"avoid\":[\"SKIP_MEALS\"]")
        val refused = request("Không muốn giảm tiền ăn, bớt chỗ nào được?")
        assertEquals(setOf(CategoryKeywordMatcher.FOOD), refused.untouched)
        assertFalse(CategoryKeywordMatcher.FOOD in refused.categories)
    }

    @Test fun whatStaysIsSentAsProtectedWhereverItStands() {
        for (text in listOf("Giữ nguyên tiền trọ, chỗ nào bớt được?", "Tiền trọ để yên, chỗ nào bớt được?", "Bớt chỗ nào được mà không đụng tiền trọ?")) {
            assertSent(text, "\"protect\":[\"HOUSING\"]")
            assertFalse(text, "\"categories\"" in codes(text))
        }
    }

    @Test fun whatIsNamedBeforeSomewhereElseStays() {
        val both = setOf(CategoryKeywordMatcher.FOOD, CategoryKeywordMatcher.HOUSING)
        for (text in listOf("Tiền trọ với tiền ăn cố định rồi, xoay chỗ khác giúp", "Tiền ăn, tiền trọ vậy thôi, bớt khoản khác được không?")) assertEquals(text, both, request(text).untouched)
        assertEquals("nothing stays here", emptySet<String>(), request("Làm sao bớt tiền ăn và tiền trọ?").untouched)
    }

    @Test fun nextMonthIsNotThisMonth() {
        assertSent("Tháng tới mình nên chia tiền sao cho ổn?", "NEXT_MONTH")
        assertFalse("THIS_MONTH" in codes("Từ đầu tháng tới mình nên chia tiền sao cho ổn?"))
        assertEquals(Period.ThisMonth, request("Từ đầu tháng tới nay mình có tiêu quá tay không?").period)
    }

    @Test fun howManyWaysAndHowManyPartsStayApart() {
        assertSent("Gợi ý hai cách tiết kiệm đi", "\"count\":\"TWO\"")
        assertSent("Chia tiền thành ba phần giúp mình, nên chia sao?", "\"parts\":\"THREE\"")
        assertNull("a fraction is not a number of ways", request("Bớt một phần tư tiền giải trí thì sao?").count)
    }

    @Test fun cheaperEachTimeIsNotLessOften() {
        assertSent("Làm sao giảm tiền mỗi lần đi chơi?", "\"per\":\"OCCASION\"")
        assertFalse("\"per\"" in codes("Làm sao giảm tiền đi chơi?"))
    }

    @Test fun aConditionWithoutACodeGoesInOrdinaryWordsOrNotAtAll() {
        val sent = payload("Làm sao tiết kiệm mà đừng quá phức tạp?")
        assertTrue(sent, sent.isEmpty() || "đừng" in sent || "avoid" in sent || "keep" in sent)
        // A name inside the condition must not go out, and without it the condition would say something else.
        assertFalse("Vân" in payload("Làm sao tiết kiệm mà đừng cho Vân Quỳnh Ngọc Lan hay?"))
    }

    @Test fun lessIncomeIsNotJustIncome() {
        assertSent("Lương bị giảm thì mình nên làm gì?", "INCOME_FELL")
        assertFalse("REDUCE_SPENDING" in codes("Lương bị giảm thì mình nên làm gì?"))
        assertFalse("INCOME_FELL" in codes("Làm sao để dành nhiều hơn từ tiền lương?"))
    }

    @Test fun differentConditionsAreDifferentPayloads() {
        val base = "Gợi ý cách bớt tiền giải trí"
        val payloads = listOf(base, "Gợi ý hai cách bớt tiền giải trí", "Gợi ý cách bớt tiền giải trí nhẹ nhàng", "Gợi ý cách bớt tiền giải trí tháng trước", "Gợi ý cách bớt tiền giải trí mà không đụng tiền ăn", "Gợi ý cách bớt tiền giải trí mỗi lần đi").map { payload(it) }
        assertTrue(payloads.toString(), payloads.none(String::isEmpty))
        assertEquals(payloads.toString(), payloads.size, payloads.toSet().size)
        val asked = request(base)
        assertNotEquals("what was turned down changes the question", payload(base, asked), payload(base, asked.copy(rejected = setOf(Strategy.WEEKLY_LIMIT))))
    }

    // Goals

    private fun goal(text: String) = GoalDialogue.start(text, CloudWorld.STANDARD) as? Turn.Goal

    @Test fun whatIsSavedAlreadyIsNeverTakenForZero() {
        for (said in listOf("đã có 2 triệu", "đã để được 2 triệu", "đã dành được 2 triệu", "đang có sẵn 2 triệu", "tiết kiệm được 2 triệu", "đã tích góp 2 triệu"))
            assertEquals(said, 2_000_000L, goal("Mình muốn mua laptop 14 triệu, $said, trong 8 tháng thì mỗi tháng cần bao nhiêu?")?.saved)
        for (said in listOf("còn thiếu 12 triệu", "thiếu 12 triệu nữa")) assertEquals(said, 2_000_000L, goal("Mình muốn mua laptop 14 triệu, $said, trong 8 tháng")?.saved)
    }

    @Test fun aFigureThatCouldMeanTwoThingsIsAskedAbout() {
        val turn = GoalDialogue.start("Mình muốn mua laptop 14 triệu, 2 triệu, trong 8 tháng", CloudWorld.STANDARD)
        assertTrue(turn.toString(), turn is Turn.Question && "2.000.000" in turn.text)
    }

    @Test fun soMuchAMonthIsNotALengthOfOneMonth() {
        assertNull(GoalSlots("Hai mức đó chênh nhau bao nhiêu một tháng").months)
        assertEquals(1, GoalSlots("trong một tháng thôi").months)
    }

    @Test fun oneMonthIsCalledOneMonth() {
        val money: (Long) -> String = { "$it đ" }
        val goal = Turn.Goal(12_000_000, 0, 12)
        assertTrue("tháng duy nhất" in ScenarioMath.goalRoom(goal, 1_400_000, 1, money))
        assertFalse("tháng duy nhất" in ScenarioMath.goalRoom(goal, 1_400_000, 3, money))
        assertEquals("", ScenarioMath.goalRoom(goal, null, 0, money))
    }

    // Follow-ups to advice

    private val memory = AdviceMemory(request("Mình muốn bớt tiền ăn, gợi ý một cách đi"), null, setOf(Strategy.WEEKLY_LIMIT))
    private fun follow(text: String) = AdviceFollowUp.read(text, frame(text), memory)?.request

    @Test fun turningAnIdeaDownKeepsTheWishAndNeverCancels() {
        for (text in listOf("Cách khác đi", "Cái đó mình không làm được", "Khó quá, đổi cách nhé")) {
            val next = follow(text)
            assertEquals(text, setOf(Strategy.WEEKLY_LIMIT), next?.rejected)
            assertEquals(text, listOf(CategoryKeywordMatcher.FOOD), next?.categories)
        }
        assertEquals(setOf(Level.LIGHT), follow("Còn cách nào nhẹ hơn không?")?.levels)
        assertEquals(setOf(Level.STRONG), follow("Cho mình phương án mạnh hơn")?.levels)
        assertEquals(1, follow("Chỉ cần một việc dễ làm thôi")?.count)
        assertEquals(true, follow("Mình chỉ hỏi số liệu")?.figuresOnly)
    }

    @Test fun newConditionsAreAddedAndTurnedRound() {
        val kept = follow("Đừng khuyên mình cắt tiền ăn")
        assertEquals(setOf(CategoryKeywordMatcher.FOOD), kept?.untouched)
        assertEquals(emptyList<String>(), kept?.categories)
        assertEquals(setOf(CategoryKeywordMatcher.FOOD), follow("Đảo lại điều kiện lúc nãy")?.untouched)
    }

    @Test fun aQuestionOfItsOwnIsNotAFollowUp() {
        for (text in listOf("Tháng này tiêu bao nhiêu?", "Ý mình là tháng này tiêu nhiều nhất vào gì", "Bún bò 35k", "Hủy nháp đi")) assertNull(text, AdviceFollowUp.read(text, frame(text), memory))
        assertNull("nothing was advised yet", AdviceFollowUp.read("Cách khác đi", frame("Cách khác đi"), null))
    }

    @Test fun onlyTheRestIsReadAfterATopicIsSetAside() {
        assertEquals("ghi bún 30k", TopicSwitch.rest("Để sau chuyện tiết kiệm, ghi bún 30k"))
        assertEquals("", TopicSwitch.rest("Thôi chuyện đó để sau đi"))
        assertNull(TopicSwitch.rest("Bỏ qua phần nháp đi"))
        assertNull(TopicSwitch.rest("Tháng này tiêu bao nhiêu?"))
    }
}
