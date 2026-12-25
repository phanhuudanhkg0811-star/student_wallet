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
                withContext(Dispatchers.Default) { Thread.sleep(1) }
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

    @Test fun payingOnADayIsNoPriceOfThatNumber() = runTest {
        // Whether it was paid already is asked, with a button to record it; the amount itself is understood.
        val paid = reply("ngày 17 đóng tiền trọ 2tr")
        assertEquals(paid.text, ReplyStatus.ASKED, paid.status)
        assertFalse(paid.text, "Kiểm tra lại từng số tiền" in paid.text)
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
