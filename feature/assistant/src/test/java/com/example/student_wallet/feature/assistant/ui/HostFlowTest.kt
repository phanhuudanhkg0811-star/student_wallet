package com.example.student_wallet.feature.assistant.ui

import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.budget.CashflowForecast
import com.example.student_wallet.core.domain.budget.CommitmentForecastResult
import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.AppDestination
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.AssistantHost
import com.example.student_wallet.feature.assistant.CloudWorld
import com.example.student_wallet.feature.assistant.CloudWorld.Companion.row
import com.example.student_wallet.feature.assistant.DailyAllowanceAfterBills
import com.example.student_wallet.feature.assistant.DailySafe
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import com.example.student_wallet.feature.assistant.ui.components.withAmounts
import kotlinx.coroutines.CancellationException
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The assistant and the app around it: which screens it opens, what it says when there is none, and what the robot shows. */
@OptIn(ExperimentalCoroutinesApi::class)
class HostFlowTest {
    private val everything = AppPlace.entries.toSet()

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private inner class Chat(
        val scope: TestScope,
        host: AssistantHost?,
        rows: List<Transaction>,
        language: AppLanguage = AppLanguage.SYSTEM,
    ) {
        val world = CloudWorld(rows = rows, language = language)
        val vm = world.viewModel()
        val opened = mutableListOf<AppDestination>()
        init {
            scope.backgroundScope.launch { vm.uiState.collect {} }
            scope.backgroundScope.launch { vm.effects.collect { if (it is AssistantEffect.Open) opened += it.destination } }
            host?.let(vm::connect)
        }
        val state get() = vm.uiState.value
        suspend fun settle() {
            repeat(2_000) {
                scope.advanceUntilIdle()
                if (!state.isThinking) return
                withContext(Dispatchers.Default) { yield() }
            }
            error("Still thinking")
        }
        suspend fun say(text: String): ChatMessage {
            world.now += 61_000
            vm.onIntent(AssistantUiIntent.SendMessage(text))
            settle()
            return state.messages.last()
        }
        fun close() = vm.viewModelScope.cancel()
    }

    private fun chat(
        host: AssistantHost? = AssistantHost(everything),
        rows: List<Transaction> = emptyList(),
        language: AppLanguage = AppLanguage.SYSTEM,
        body: suspend TestScope.(Chat) -> Unit,
    ) = runTest {
        val chat = Chat(this, host, rows, language)
        advanceUntilIdle()
        body(chat)
        chat.close()
    }

    private fun ChatMessage.place() = cards.filterIsInstance<AnswerCard.OpenPlace>().singleOrNull()?.destination

    @Test fun attributionAlignsShortMonthsAndMonthlySpendingStillIncludesToday() = chat(
        rows = listOf(
            row(1, 0, 40_000, "", Instant.parse("2026-02-28T05:00:00Z").toEpochMilli()),
            row(2, 0, 40_000, "", Instant.parse("2026-03-28T05:00:00Z").toEpochMilli()),
            row(3, 0, 20_000, "", Instant.parse("2026-03-31T05:00:00Z").toEpochMilli()),
        ),
    ) { chat ->
        chat.world.now = Instant.parse("2026-03-31T06:00:00Z").toEpochMilli()

        val attribution = chat.say("Nhóm nào kéo lên, nhóm nào kéo xuống?")
        val spending = chat.say("Tháng này đã chi bao nhiêu?")

        val summary = spending.cards.filterIsInstance<AnswerCard.Summary>().single()
        assertEquals(60_000L, summary.amount)
        val analysis = attribution.cards.filterIsInstance<AnswerCard.Analysis>().single()
        assertEquals(0L, analysis.rows.single { it.label == "Tổng chi thay đổi" }.amount)
        assertEquals("Thay đổi trong 28 ngày đầu tháng", analysis.title)
    }

    @Test fun anOrderOpensTheScreenAndWritesNothing() = chat { chat ->
        val orders = listOf(
            "Quét hóa đơn giúp mình" to AppPlace.RECEIPT_CAPTURE,
            "Quét mã QR" to AppPlace.QR_SCAN,
            "Xem lại hóa đơn" to AppPlace.RECEIPT_LIBRARY,
            "Mở máy quét" to AppPlace.SCANNER,
        )
        for ((text, place) in orders) {
            assertEquals(text, place, chat.say(text).place()?.place)
            assertEquals(text, place, chat.opened.last().place)
        }
        assertEquals(orders.size, chat.opened.size)
        assertEquals(0, chat.world.ledger.writes)
        assertTrue(chat.world.payloads.isEmpty())
    }

    @Test fun aPaymentRequestCarriesTheAmountAndTheNoteButCreatesNothing() = chat { chat ->
        val asked = listOf(
            Triple("Tạo QR thu 150k tiền ăn tối", 150_000L, "Tiền ăn tối"),
            Triple("Tạo QR thu tiền ăn tối 150k", 150_000L, "Tiền ăn tối"),
            Triple("tao qr thu 150k tien an toi", 150_000L, "Tien an toi"),
            Triple("Giúp mình tạo QR nhận tiền 80.000đ cà phê với", 80_000L, "Cà phê"),
            Triple("Tạo QR thu 150k từ An tiền ăn tối", 150_000L, "Tiền ăn tối"),
            Triple("Tạo QR thu An 150k tiền ăn tối", 150_000L, "Tiền ăn tối"),
            Triple("Tạo QR thu 1tr2 tiền trọ tháng 12 nhé", 1_200_000L, "Tiền trọ tháng 12"),
            Triple("Tạo QR thu 150k", 150_000L, null),
            Triple("Tạo QR thu 150k từ An", 150_000L, null),
            Triple("Tạo QR thu tiền ăn tối", null, "Tiền ăn tối"),
            Triple("Tạo QR thu tiền", null, null),
            Triple("Tạo QR thu 0đ tiền ăn", null, "Tiền ăn"),
            Triple("Tạo QR thu -150k tiền ăn", null, "Tiền ăn"),
            Triple("Tạo QR thu 1500 tỷ tiền ăn", null, "Tiền ăn"),
        )
        for ((text, amount, note) in asked) {
            val reply = chat.say(text)
            assertEquals(text, AppDestination(AppPlace.PAYMENT_REQUEST, amount, note), chat.opened.last())
            assertEquals(text, amount != null, Regex("""\d đ""").containsMatchIn(reply.text))
            assertEquals(text, note != null, "nội dung “" in reply.text)
            assertTrue(reply.text, "chưa tạo mã và chưa ghi gì" in reply.text)
            assertTrue(reply.cards.none { it is AnswerCard.DraftTransaction })
        }
        assertEquals(asked.size, chat.opened.size)
        assertEquals(0, chat.world.ledger.writes)
        assertTrue(chat.world.payloads.isEmpty())
    }

    @Test fun tabsAreOpenedByNameAndOfferedWhereAReplyNamesThem() = chat { chat ->
        for ((text, place) in listOf("Mở tab Nhóm" to AppPlace.GROUP, "mở nhóm" to AppPlace.GROUP, "Mở lịch sử giao dịch" to AppPlace.TRANSACTIONS, "vào ngân sách" to AppPlace.BUDGET)) {
            assertEquals(text, place, chat.say(text).place()?.place)
            assertEquals(text, place, chat.opened.last().place)
        }
        val before = chat.opened.size
        for ((text, place) in listOf("Nhóm trọ còn ai chưa trả?" to AppPlace.GROUP, "Sửa giao dịch thế nào?" to AppPlace.TRANSACTIONS, "Chia bill 300k cho 3 người" to AppPlace.GROUP))
            assertEquals(text, place, chat.say(text).place()?.place)
        // A reply that only mentions a tab leaves going there to the user.
        assertEquals(before, chat.opened.size)
        assertNull(chat.say("mở nhóm chi nhiều nhất tháng này").place())
    }

    @Test fun aRequestAlreadyMadeOrOnlyAskedAboutDoesNotOpenAnything() = chat { chat ->
        for (text in listOf("Đã tạo QR thu 150k tiền ăn tối", "Làm sao để tạo QR thu tiền?")) chat.say(text)
        assertTrue(chat.opened.isEmpty())
    }

    @Test fun aQuestionAboutHowOnlyOffersTheScreen() = chat { chat ->
        for (text in listOf("Làm sao để quét hóa đơn?", "An nợ mình 50k", "Tiền An chuyển về chưa?")) {
            chat.say(text)
            assertTrue(text, chat.opened.isEmpty())
        }
        val owed = chat.say("An nợ mình 50k")
        assertEquals(AppPlace.PAYMENT_REQUEST, owed.place()?.place)
    }

    @Test fun withoutAHostThereIsNoButtonThatDoesNothing() = chat(host = null) { chat ->
        for (text in listOf("Quét hóa đơn giúp mình", "Quét mã QR", "Xem lại hóa đơn", "Tạo QR thu 150k tiền ăn", "Mở máy quét")) {
            val reply = chat.say(text)
            assertNull(text, reply.place())
            assertTrue(reply.text, "Quét hóa đơn & QR" in reply.text)
        }
        assertTrue(chat.opened.isEmpty())
    }

    @Test fun anEntryThatMentionsAReceiptIsStillAnEntry() = chat { chat ->
        val reply = chat.say("Quét hóa đơn 50k ăn trưa")
        assertTrue(reply.cards.any { it is AnswerCard.DraftTransaction })
        assertTrue(chat.opened.isEmpty())
    }

    @Test fun safeToSpendIsTheFigureOfTheBudgetFeature() {
        val now = java.time.Instant.parse("2026-11-28T03:00:00Z").toEpochMilli()
        val host = AssistantHost(everything, dailySafe = { DailySafe(perDay = 123_000, remaining = 369_000, daysLeft = 3) })
        chat(host, listOf(row(1, 0, 40_000, "Cơm", now - 60_000), row(2, 6, 5_000_000, "Lương", now - 86_400_000L * 5))) { chat ->
            for (text in listOf("Hôm nay mình còn được tiêu bao nhiêu?", "Mức chi an toàn hôm nay")) {
                val reply = chat.say(text)
                assertTrue(reply.text, listOf("123.000", "369.000", "3 ngày", "40.000").all { it in reply.text })
                // The balance of the wallet is not something to spend today.
                assertFalse(reply.text, "4.960.000" in reply.text)
                assertEquals(AppPlace.BUDGET, reply.place()?.place)
            }
            assertTrue(chat.opened.isEmpty())
        }
    }

    @Test fun anOverspentBudgetLeavesNothingSafe() = chat(AssistantHost(everything, dailySafe = { DailySafe(0, -50_000, 3) })) { chat ->
        val reply = chat.say("Hôm nay mình còn được tiêu bao nhiêu?")
        assertTrue(reply.text, "vượt 50.000" in reply.text && "0 đ" in reply.text)
    }

    @Test fun withoutABudgetNoFigureIsMadeUp() = chat(AssistantHost(everything, dailySafe = { null })) { chat ->
        for (host in listOf(AssistantHost(everything, dailySafe = { null }), AssistantHost(everything, dailySafe = { error("broken") }))) {
            chat.vm.connect(host)
            val reply = chat.say("Hôm nay mình còn được tiêu bao nhiêu?")
            assertFalse(reply.text, Regex("""\d{1,3}\.\d{3}""").containsMatchIn(reply.text))
            assertEquals(AppPlace.BUDGET, reply.place()?.place)
        }
    }

    @Test fun spendingOfAMonthMeansAllOfItHoweverItIsTyped() {
        val now = java.time.Instant.parse("2026-11-28T03:00:00Z").toEpochMilli()
        chat(rows = listOf(row(1, 0, 40_000, "Cơm", now - 60_000), row(2, 4, 100_000, "Phim", now - 60_000))) { chat ->
            for (text in listOf("Chi tiêu tháng này", "Chi tieu thang nay", "chi tieu thang nay bao nhieu")) {
                assertTrue("40.000" in chat.say("Thang nay an uong het bao nhieu?").text)
                val reply = chat.say(text)
                assertTrue("$text: ${reply.text}", "140.000" in reply.text)
            }
        }
    }

    @Test fun theSameMessageTwiceInARowIsOneEntry() = chat { chat ->
        chat.vm.onIntent(AssistantUiIntent.SendMessage("Cơm 35k"))
        chat.vm.onIntent(AssistantUiIntent.SendMessage("Cơm 35k"))
        chat.settle()
        assertEquals(1, chat.state.messages.count { it.role == ChatRole.USER })
        assertEquals(1, chat.state.messages.flatMap { it.cards }.count { it is AnswerCard.DraftTransaction })
    }

    @Test fun twoItemsAreSavedOnceWithTheirTotalAndTheRobotIsGlad() = chat { chat ->
        val draft = chat.say("Bún bò 35k, cà phê 25k")
        assertTrue(draft.cards.single() is AnswerCard.Batch)
        chat.say("Sửa cà phê thành 30k")
        val message = chat.state.messages.last { message -> message.cards.any { it is AnswerCard.Batch } }
        chat.vm.onIntent(AssistantUiIntent.SaveBatch(message.id))
        chat.vm.onIntent(AssistantUiIntent.SaveBatch(message.id))
        chat.settle()
        val saved = chat.state.messages.single { it.saved }
        assertEquals(2, chat.world.ledger.writes)
        assertTrue(saved.text, "2 khoản" in saved.text && "65.000" in saved.text)
        assertEquals("Đã ghi vào sổ", (saved.cards.single() as AnswerCard.TransactionList).title)
        assertEquals(listOf("Hôm nay tiêu bao nhiêu?", "Chi tiêu tháng này"), followUps(chat.state))
        assertFalse(chat.state.canUndo)
    }

    @Test fun aCancelledDraftCannotBeSaved() = chat { chat ->
        val draft = chat.say("Bún bò 35k, cà phê 25k")
        chat.say("Thôi bỏ đi")
        chat.vm.onIntent(AssistantUiIntent.SaveBatch(draft.id))
        chat.settle()
        assertEquals(0, chat.world.ledger.writes)
    }

    @Test fun aNewChatStartsEmptyAndForgetsDraftsButKeepsTheLedger() = chat { chat ->
        val draft = chat.say("Cơm 35k")
        chat.vm.onIntent(AssistantUiIntent.ClearChat)
        chat.settle()
        assertEquals(1, chat.state.messages.size)
        chat.vm.onIntent(AssistantUiIntent.OpenDraft(draft.id, (draft.cards.single() as AnswerCard.DraftTransaction).draft))
        chat.vm.onIntent(AssistantUiIntent.ConfirmDraft)
        chat.settle()
        assertEquals(0, chat.world.ledger.writes)
        assertFalse(chat.say("Sửa thành 40k").cards.any { it is AnswerCard.DraftTransaction })
    }

    @Test fun theManagementPageShowsTheLimitThatApplies() = chat { chat ->
        assertEquals(CloudStatus.OFF, chat.state.cloudStatus)
        chat.vm.onIntent(AssistantUiIntent.SetConsent(true))
        assertTrue(chat.state.showConsentDialog || chat.settle().let { chat.state.showConsentDialog })
        chat.vm.onIntent(AssistantUiIntent.ConsentAnswered(true))
        chat.settle()
        assertEquals(CloudStatus.READY, chat.state.cloudStatus)
        suspend fun now(change: () -> Unit): CloudStatus {
            change()
            chat.vm.connect(AssistantHost(everything))
            chat.settle()
            return chat.state.cloudStatus
        }
        assertEquals(CloudStatus.OFFLINE, now { chat.world.online = false })
        assertEquals(CloudStatus.USED_UP, now { chat.world.limits = chat.world.limits.copy(requestsPerDay = 0) })
        assertEquals(CloudStatus.NOT_CONFIGURED, now { chat.world.enabled = false })
        chat.world.enabled = true
        chat.vm.onIntent(AssistantUiIntent.SetConsent(false))
        chat.settle()
        assertEquals(CloudStatus.OFF, chat.state.cloudStatus)
    }

    @Test fun theRobotFollowsTheChat() {
        fun state(status: ReplyStatus, saved: Boolean = false) = AssistantUiState(messages = listOf(
            ChatMessage("0", ChatRole.ASSISTANT, "Chào", timestampEpochMillis = 0), ChatMessage("1", ChatRole.USER, "a", timestampEpochMillis = 0),
            ChatMessage("2", ChatRole.ASSISTANT, "b", timestampEpochMillis = 0, status = status, saved = saved)))
        assertEquals(AssistantMood.LISTENING, moodOf(state(ReplyStatus.ANSWERED), listening = true))
        assertEquals(AssistantMood.THINKING, moodOf(state(ReplyStatus.ANSWERED).copy(isThinking = true)))
        assertEquals(AssistantMood.SUCCESS, moodOf(state(ReplyStatus.ANSWERED, saved = true)))
        assertEquals(AssistantMood.NEED_CLARIFICATION, moodOf(state(ReplyStatus.ASKED)))
        assertEquals(AssistantMood.WARNING, moodOf(state(ReplyStatus.CLOUD_UNAVAILABLE)))
        assertEquals(AssistantMood.ERROR, moodOf(state(ReplyStatus.FAILED)))
        assertEquals(AssistantMood.IDLE, moodOf(state(ReplyStatus.ANSWERED)))
    }

    @Test fun onlyAmountsAreHighlighted() {
        fun bold(text: String) = withAmounts(text).let { shown -> shown.spanStyles.map { shown.text.substring(it.start, it.end) } }.also { assertEquals(text, withAmounts(text).text.replace('\u00A0', ' ')) }
        assertEquals(listOf("1.200.000\u00A0đ", "35.000\u00A0đ"), bold("Tháng 11 bạn chi 1.200.000 đ, trong đó cơm 35.000 đ."))
        assertTrue(bold("Bạn có 3 đơn trong 28 ngày, giảm 20%.").isEmpty())
    }

    private fun afterBillsSnapshot(
        basePerDay: Long = 250_000L,
        baseRemaining: Long = 5_000_000L,
        daysLeft: Long = 20L,
        committedUpcoming: Long = 3_000_000L,
        discretionaryRemaining: Long = 2_000_000L,
        discretionaryDailySafe: Long = 100_000L,
        unavailable: Boolean = false,
        todaySpent: Long? = 0L,
    ) = DailyAllowanceAfterBills(
        planKey = "2026-04-11/2026-04-30",
        periodStart = LocalDate.of(2026, 4, 11),
        periodEnd = LocalDate.of(2026, 4, 30),
        asOfDate = LocalDate.of(2026, 4, 11),
        zoneId = ZoneId.of("Asia/Ho_Chi_Minh"),
        base = DailySafe(perDay = basePerDay, remaining = baseRemaining, daysLeft = daysLeft),
        commitments = if (unavailable) {
            CommitmentForecastResult.Unavailable
        } else {
            CommitmentForecastResult.Available(
                CashflowForecast(
                    periodStart = LocalDate.of(2026, 4, 11),
                    periodEnd = LocalDate.of(2026, 4, 30),
                    daysLeft = daysLeft,
                    spentSoFar = 1_000_000L,
                    committedUpcoming = committedUpcoming,
                    projectedTotalSpend = 1_000_000L + committedUpcoming,
                    discretionaryRemaining = discretionaryRemaining,
                    discretionaryDailySafe = discretionaryDailySafe,
                    upcomingOccurrences = emptyList(),
                    committedByCategory = emptyMap(),
                ),
            )
        },
        todaySpent = todaySpent,
    )

    @Test fun explicitAfterBillsQuestionShowsAdjustedFirstThenBaseAndPlainRemainsUnchanged() {
        var afterBillsCalls = 0
        val host = AssistantHost(
            places = everything,
            dailySafe = { DailySafe(perDay = 250_000L, remaining = 5_000_000L, daysLeft = 20L) },
            dailySafeAfterBills = {
                afterBillsCalls++
                afterBillsSnapshot()
            },
        )
        chat(host = host, language = AppLanguage.EN) { chat ->
            val explicit = chat.say("How much can I spend today after rent?")
            assertEquals(1, afterBillsCalls)
            assertTrue(explicit.text, "April 11–30" in explicit.text)
            assertTrue(explicit.text, "100.000 đ" in explicit.text)
            assertTrue(explicit.text, "3.000.000 đ" in explicit.text)
            assertTrue(explicit.text, "250.000 đ" in explicit.text)
            assertTrue("Adjusted figure must come before base figure: ${explicit.text}", explicit.text.indexOf("100.000 đ") < explicit.text.indexOf("250.000 đ"))
            assertTrue(explicit.text, "Select April 11–30 in Budget to compare" in explicit.text)
            assertEquals(AppPlace.BUDGET, explicit.place()?.place)
            assertTrue(chat.world.payloads.isEmpty())

            // Ordinary plain allowance request does NOT call dailySafeAfterBills and preserves existing reply
            val plain = chat.say("Hôm nay mình còn được tiêu bao nhiêu?")
            assertEquals(1, afterBillsCalls)
            assertTrue(plain.text, "250.000" in plain.text)
            assertFalse(plain.text, "100.000" in plain.text)
            assertEquals(AppPlace.BUDGET, plain.place()?.place)
        }
    }

    @Test fun verifiedZeroCommitmentsStatesNoUnpostedBillsWithoutRepeatingFigure() = chat(
        host = AssistantHost(
            places = everything,
            dailySafeAfterBills = {
                afterBillsSnapshot(
                    committedUpcoming = 0L,
                    discretionaryRemaining = 5_000_000L,
                    discretionaryDailySafe = 250_000L,
                )
            },
        ),
        language = AppLanguage.EN,
    ) { chat ->
        val reply = chat.say("What's my daily allowance after recurring bills?")
        assertTrue(reply.text, "no unposted recurring bills in this period" in reply.text)
        assertEquals(reply.text, 1, Regex.escape("250.000 đ").toRegex().findAll(reply.text).count())
        assertEquals(AppPlace.BUDGET, reply.place()?.place)
    }

    @Test fun overcommittedPlanShowsZeroAdjustedFirstAndExplainsBillsExceedBudget() = chat(
        host = AssistantHost(
            places = everything,
            dailySafeAfterBills = {
                afterBillsSnapshot(
                    committedUpcoming = 5_500_000L,
                    discretionaryRemaining = -500_000L,
                    discretionaryDailySafe = 0L,
                )
            },
        ),
        language = AppLanguage.EN,
    ) { chat ->
        val reply = chat.say("How much can I spend today after recurring bills?")
        assertTrue(reply.text, "exceeds your available budget" in reply.text)
        assertTrue(reply.text, "5.500.000 đ" in reply.text)
        assertTrue(reply.text, "500.000 đ" in reply.text)
        assertTrue(reply.text, "250.000 đ" in reply.text)
        assertTrue(reply.text, reply.text.indexOf("0 đ") in 0 until reply.text.indexOf("250.000 đ"))
    }

    @Test fun absentFailingOrUnavailableForecastPreservesBaseAndExplainsUnverifiedBills() = chat(
        host = AssistantHost(places = everything),
        language = AppLanguage.EN,
    ) { chat ->
        val base = DailySafe(perDay = 250_000L, remaining = 5_000_000L, daysLeft = 20L)
        val hosts = listOf(
            // Absent dailySafeAfterBills capability (default null)
            AssistantHost(places = everything, dailySafe = { base }, dailySafeAfterBills = null),
            // Failing dailySafeAfterBills callback
            AssistantHost(places = everything, dailySafe = { base }, dailySafeAfterBills = { error("read failed") }),
            // Unavailable commitments inside snapshot
            AssistantHost(places = everything, dailySafe = { base }, dailySafeAfterBills = { afterBillsSnapshot(unavailable = true) }),
        )
        for (host in hosts) {
            chat.vm.connect(host)
            val reply = chat.say("How much can I spend today after rent?")
            assertTrue(reply.text, "couldn't verify recurring bills" in reply.text)
            assertTrue(reply.text, "250.000 đ" in reply.text)
            assertFalse(reply.text, "no unposted recurring bills" in reply.text)
            assertEquals(AppPlace.BUDGET, reply.place()?.place)
        }
    }

    @Test fun missingBudgetAndClosedPeriodSentinelUseNeutralWordingWithNoDailyFigures() = chat(
        host = AssistantHost(places = everything),
        language = AppLanguage.EN,
    ) { chat ->
        val hosts = listOf(
            AssistantHost(places = everything, dailySafe = { null }, dailySafeAfterBills = { null }),
            AssistantHost(places = emptySet(), dailySafe = null, dailySafeAfterBills = null),
            AssistantHost(places = everything, dailySafe = { DailySafe(250_000L, 5_000_000L, 20L) }, dailySafeAfterBills = { afterBillsSnapshot(daysLeft = 0L, basePerDay = 0L, discretionaryDailySafe = 0L) }),
        )
        for ((index, host) in hosts.withIndex()) {
            chat.vm.connect(host)
            val reply = chat.say("How much can I spend today after rent?")
            assertEquals(ReplyStatus.NO_DATA, reply.status)
            assertTrue(reply.text, "I don't have a usable budget for today." in reply.text)
            assertFalse(reply.text, reply.text.any(Char::isDigit))
            if (index == 1) {
                assertNull(reply.place())
            } else {
                assertEquals(AppPlace.BUDGET, reply.place()?.place)
            }
        }
    }

    @Test fun todaysRecordedSpendIsContextOnlyAndNeverSubtractedAgain() = chat(
        host = AssistantHost(
            places = everything,
            dailySafeAfterBills = {
                afterBillsSnapshot(
                    basePerDay = 250_000L,
                    discretionaryDailySafe = 100_000L,
                    todaySpent = 40_000L,
                )
            },
        ),
        language = AppLanguage.EN,
    ) { chat ->
        val reply = chat.say("How much can I spend today after rent?")
        assertTrue(reply.text, "100.000 đ" in reply.text)
        assertTrue(reply.text, "250.000 đ" in reply.text)
        assertTrue(reply.text, "40.000 đ" in reply.text)
        assertTrue(reply.text, "already included" in reply.text)
        // Must never subtract 40,000 again from 100,000 (60,000) or 250,000 (210,000)
        assertFalse(reply.text, "60.000 đ" in reply.text)
        assertFalse(reply.text, "210.000 đ" in reply.text)
    }

    @Test fun cancellationFromAfterBillsCallbackIsPreserved() = chat(
        host = AssistantHost(
            places = everything,
            dailySafe = { DailySafe(250_000L, 5_000_000L, 20L) },
            dailySafeAfterBills = { throw CancellationException("cancelled") },
        ),
        language = AppLanguage.EN,
    ) { chat ->
        val beforeCount = chat.state.messages.size
        chat.world.now += 61_000
        chat.vm.onIntent(AssistantUiIntent.SendMessage("How much can I spend today after rent?"))
        chat.settle()
        // Only the user message was added; cancellation was NOT swallowed into a fallback reply.
        assertEquals(beforeCount + 1, chat.state.messages.size)
        assertEquals(ChatRole.USER, chat.state.messages.last().role)
    }
}
