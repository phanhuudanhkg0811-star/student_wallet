package com.example.student_wallet.feature.assistant.ui

import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.CloudWorld
import com.example.student_wallet.feature.assistant.CloudWorld.Companion.row
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import java.time.Instant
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "Tổng kết ví nay" was answered with this month's spending. The whole chat is used, only Google and the clock are made up. */
@OptIn(ExperimentalCoroutinesApi::class)
class WalletSummaryTest {
    private val now = Instant.parse("2026-11-28T03:00:00Z").toEpochMilli()
    private val hour = 3_600_000L
    private val day = 24 * hour
    private val ledger = listOf(row(1, 6, 5_000_000, "Lương", now - 20 * day), row(2, 0, 700_000, "Ăn", now - 10 * day),
        row(3, 0, 35_000, "Phở", now - hour), row(4, 2, 20_000, "Grab", now - 2 * hour))

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    /** The replies to [said], one after another in the same chat. */
    private suspend fun TestScope.replies(vararg said: String, rows: List<Transaction> = ledger, tapped: Boolean = false): List<ChatMessage> {
        val world = CloudWorld(now = now, rows = rows)
        val vm = world.viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        advanceUntilIdle()
        val replies = said.map { text ->
            world.now += 5_000
            vm.onIntent(if (tapped) AssistantUiIntent.SuggestionClicked(text) else AssistantUiIntent.SendMessage(text))
            var waited = 0
            while (true) {
                advanceUntilIdle()
                if (!vm.uiState.value.isThinking) break
                check(waited++ < 2_000) { "Still thinking: $text" }
                withContext(Dispatchers.Default) { yield() }
            }
            vm.uiState.value.messages.last()
        }
        assertTrue(world.payloads.isEmpty())
        assertEquals(0, world.ledger.writes)
        vm.viewModelScope.cancel()
        return replies
    }
    private suspend fun TestScope.reply(text: String, rows: List<Transaction> = ledger) = replies(text, rows = rows).single()

    @Test fun aSummaryOfTodayIsAboutToday() = runTest {
        for (text in listOf("tổng kết ví nay", "Tổng kết ví nay", "tong ket vi nay", "nay tổng kết ví", "tổng kết ví hôm nay", "tổng kết hôm nay", "tổng kết nay",
            "tổng kết ví nay thế nào", "tổng kết nhanh ví nay giúp mình", "tổng kết thu chi hôm nay", "tóm tắt ví hôm nay")) {
            assertEquals(text, "Hôm nay chi 55.000 đ, chưa ghi khoản thu nào.", reply(text).text)
        }
    }

    @Test fun spendingTodayIsUnderstoodWhereverNayStands() = runTest {
        for (text in listOf("tổng kết chi tiêu nay", "tiêu nay bao nhiêu", "nay tiêu bao nhiêu", "Mình tiêu nay hết bao nhiêu?"))
            assertEquals(text, "Hôm nay bạn đã chi 55.000 đ (2 giao dịch).", reply(text).text)
    }

    @Test fun aSummaryShowsMoneyInMoneyOutAndTheDifference() = runTest {
        val month = reply("tổng kết ví tháng này")
        assertEquals("Tháng này thu 5.000.000 đ, chi 755.000 đ: còn dư 4.245.000 đ.", month.text)
        val card = month.cards.filterIsInstance<AnswerCard.Analysis>().single()
        assertEquals(listOf("Thu" to 5_000_000L, "Chi" to 755_000L, "Chênh lệch" to 4_245_000L), card.rows.map { it.label to it.amount })
        assertEquals(listOf("Ăn uống" to 735_000L, "Di chuyển" to 20_000L), month.cards.filterIsInstance<AnswerCard.CategoryBreakdown>().single().items.map { it.name to it.amount })
        // "Từ đầu tháng tới nay" still ends today instead of asking about today alone.
        assertEquals(month.text, reply("tổng kết ví từ đầu tháng tới nay").text)
    }

    @Test fun aPeriodNobodyNamedIsSaid() = runTest {
        val (summary, before) = replies("tổng kết ví", "còn hôm nay thì sao")
        assertEquals("Bạn chưa nêu kỳ nên mình tạm xét tháng này. Tháng này thu 5.000.000 đ, chi 755.000 đ: còn dư 4.245.000 đ.", summary.text)
        assertFalse(before.text, "tạm xét" in before.text)
        assertTrue(before.text, before.text.startsWith("Hôm nay chi 55.000 đ"))
        assertTrue(reply("tổng kết chi tiêu").text.startsWith("Bạn chưa nêu kỳ nên mình tạm xét tháng này. Tháng này bạn đã chi 755.000 đ"))
        assertTrue(reply("có bao nhiêu giao dịch ăn uống").text.startsWith("Bạn chưa nêu kỳ"))
        assertFalse("tạm xét" in reply("chi tiêu tháng này").text)
    }

    @Test fun aSummaryDoesNotContinueTheLastQuestion() = runTest {
        val (_, all) = replies("tổng kết ví nay", "tổng kết ví")
        assertTrue(all.text, all.text.startsWith("Bạn chưa nêu kỳ nên mình tạm xét tháng này. Tháng này thu 5.000.000 đ"))
        val (_, both) = replies("hôm nay ăn uống hết bao nhiêu", "ăn nhiều hơn hay đi lại nhiều hơn")
        assertFalse(both.text, "Di chuyển" in both.text)
    }

    /** The day an entry is written down for, counted back from 28/11/2026, a Saturday. */
    @Test fun anEntryIsPutOnTheDayItNames() = runTest {
        fun ChatMessage.days() = cards.flatMap { card -> when (card) { is AnswerCard.DraftTransaction -> listOf(card.draft); is AnswerCard.Batch -> card.rows; else -> emptyList() } }
            .map { Triple(it.note, it.amount, ((now + 60_000 - it.timestampEpochMillis) / day).toInt()) }
        for ((text, expected) in listOf(
            "ngày 17 đóng tiền trọ 2tr" to Triple("Đóng tiền trọ", 2_000_000L, 11), "thứ hai đi chợ 50k" to Triple("Đi chợ", 50_000L, 5), "mua sách 80k hôm thứ tư" to Triple("Mua sách", 80_000L, 3),
            "25/11 ăn phở 45k" to Triple("Ăn phở", 45_000L, 3), "ngày 30/10 mua áo 200k" to Triple("Mua áo", 200_000L, 29), "chủ nhật xem phim 90k" to Triple("Xem phim", 90_000L, 6),
            "thứ sáu đổ xăng 60k" to Triple("Đổ xăng", 60_000L, 1))) {
            val reply = reply(text)
            assertEquals("$text: ${reply.text}", listOf(expected), reply.days())
        }
        val two = reply("ngày 20 ăn bún 35k, cà phê 25k").days()
        assertEquals(listOf(35_000L to 8, 25_000L to 8), two.map { it.second to it.third })
        val (_, moved) = replies("bún bò 35k", "đổi ngày thành 17/11")
        assertEquals(moved.text, listOf(11), moved.days().map { it.third })
    }

    /** On the 28th the 30th is still to come, and a question about a day is no entry. */
    @Test fun aDayToComeAndAQuestionStayWhatTheyAre() = runTest {
        for (text in listOf("ngày 30 đóng tiền trọ 2tr", "ngày 17 tiêu quá 1 triệu chưa", "thứ hai tiêu bao nhiêu")) assertTrue(text, reply(text).cards.none { it is AnswerCard.DraftTransaction })
        assertTrue(reply("ngày 30 đóng tiền trọ 2tr").text.startsWith("Khoản này chưa diễn ra"))
    }

    @Test fun payingOnADayIsNoPriceOfThatNumber() = runTest {
        assertEquals(2_000_000L, (reply("ngày 17 đóng tiền trọ 2tr").cards.first() as AnswerCard.DraftTransaction).draft.amount)
        assertTrue(reply("đóng tiền trọ 2tr").cards.first() is AnswerCard.DraftTransaction)
    }

    @Test fun anEmptyDayIsNotFilledWithTheMonth() = runTest {
        val empty = reply("tổng kết ví nay", rows = ledger.take(2))
        assertEquals("Hôm nay sổ chưa có khoản nào. Bạn có quên ghi không?", empty.text)
        assertEquals(ReplyStatus.NO_DATA, empty.status)
    }

    @Test fun otherSummariesAreNotTheWallet() = runTest {
        for (text in listOf("tổng kết trận đấu hôm nay", "tóm tắt bài học hôm nay", "tổng kết ăn uống hôm nay"))
            assertFalse(text, "chưa ghi khoản thu nào" in reply(text).text)
    }

    /** The bubble says it sums up today, so a tap has to do that. */
    @Test fun theRobotAsksWhatItsBubbleSays() = runTest {
        val night = MascotCheckInPrompts.greetingForHour(hour = 23, isFirstWalletVisit = false, session = 2)
        assertEquals("Hôm nay chi 55.000 đ, chưa ghi khoản thu nào.", replies(requireNotNull(night.question), tapped = true).single().text)
        assertEquals(null, MascotCheckInPrompts.greetingForHour(hour = 8, isFirstWalletVisit = false, session = 2).question)
    }
}
