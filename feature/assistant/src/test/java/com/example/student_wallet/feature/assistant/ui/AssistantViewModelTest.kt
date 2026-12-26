package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.LedgerOperations
import com.example.student_wallet.core.domain.repository.CategoryTotal
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionEditor
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.data.AssistantPreferences
import com.example.student_wallet.feature.assistant.data.ReportedMessage
import com.example.student_wallet.feature.assistant.domain.AiProvider
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.CloudInputGuard
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.ProviderResult
import com.example.student_wallet.feature.assistant.domain.QuotaState
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AnswerEngine
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = LocalDateTime.of(2026, 11, 28, 12, 0).atZone(zone).toInstant().toEpochMilli()
    private var requestTime = now
    private val cloudQuestion = "Mình nên đổi thói quen chi nào trước?"

    private val food = Category(id = 1, name = "Ăn uống", emoji = "🍜", type = TransactionType.EXPENSE, colorHex = 0)
    private val salary = Category(id = 2, name = "Lương", emoji = "💰", type = TransactionType.INCOME, colorHex = 0)

    private val transactionRepo = FakeTransactionRepository(listOf(food, salary))
    private val prefs = FakePreferences()
    private val onDevice = FakeProvider(IntentSource.ON_DEVICE)
    private val cloud = FakeProvider(IntentSource.CLOUD)
    private val engine = FakeAnswerEngine()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.createViewModel(): Pair<AssistantViewModel, Job> {
        val vm = AssistantViewModel(
            transactionRepository = transactionRepo,
            transactionEditor = transactionRepo,
            settingsRepository = FakeSettingsRepository(),
            router = IntentRouter(onDevice, cloud),
            ledger = transactionRepo,
            answerEngine = engine,
            preferences = prefs,
            clock = { requestTime },
            zoneId = zone,
            computeDispatcher = dispatcher,
        )
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()
        return vm to job
    }

    @Test
    fun `an amount with no purpose is asked about and one tap records it`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage("giày 350k có đáng không"))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.messages.last().cards.none { it is AnswerCard.DraftTransaction })
        assertEquals(0, cloud.calls)

        vm.onIntent(AssistantUiIntent.SendMessage("Ghi là khoản chi"))
        advanceUntilIdle()
        val draft = (vm.uiState.value.messages.last().cards.first() as AnswerCard.DraftTransaction).draft
        assertEquals(350_000L, draft.amount)
        assertEquals(TransactionType.EXPENSE, draft.type)
        assertTrue(transactionRepo.added.isEmpty())
        job.cancel()
    }

    @Test
    fun `adding to a draft keeps one card and can be undone`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        fun open() = vm.uiState.value.messages.flatMap { it.cards }.mapNotNull { card ->
            when (card) { is AnswerCard.Batch -> card.rows.map { it.amount }; is AnswerCard.DraftTransaction -> listOf(card.draft.amount); else -> null }
        }
        for ((text, expected) in listOf("cơm 35k, phở 40k" to listOf(35_000L, 40_000L), "thêm trà sữa 15k" to listOf(35_000L, 40_000L, 15_000L),
            "lấy lại như cũ" to listOf(35_000L, 40_000L))) {
            vm.onIntent(AssistantUiIntent.SendMessage(text))
            advanceUntilIdle()
            assertEquals(text, listOf(expected), open())
        }
        assertTrue(transactionRepo.added.isEmpty())
        job.cancel()
    }

    @Test
    fun `out of scope is declined on device and every reply says why it was chosen`() = runTest(dispatcher) {
        prefs.consent.value = true
        val (vm, job) = createViewModel()
        for ((text, status) in listOf("phim nào hay nhất năm nay" to ReplyStatus.NOT_SUPPORTED, "Ba triệu." to ReplyStatus.ASKED, "tháng này mình tiêu có ổn không" to ReplyStatus.ASKED)) {
            vm.onIntent(AssistantUiIntent.SendMessage(text))
            advanceUntilIdle()
            val reply = vm.uiState.value.messages.last()
            assertEquals(text, status, reply.status)
            assertTrue(text, reply.trace!!.contains(" -> "))
            // The trace is for reports: it names the rule, never the sentence.
            assertFalse(text, reply.trace.contains(text))
        }
        assertEquals(0, cloud.calls)
        assertTrue(transactionRepo.added.isEmpty())
        job.cancel()
    }

    private fun AssistantViewModel.memory() = AssistantViewModel::class.java.getDeclaredField("conversation").apply { isAccessible = true }.get(this) as com.example.student_wallet.feature.assistant.domain.ConversationContext
    private fun AssistantViewModel.openCards() = uiState.value.messages.count { m -> m.cards.any { it is AnswerCard.Batch || it is AnswerCard.DraftTransaction && it.draft.id == 0L } }

    @Test
    fun `a cancelled draft cannot be saved by any button left on screen`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        fun send(text: String) { requestTime += 2_000; vm.onIntent(AssistantUiIntent.SendMessage(text)); advanceUntilIdle() }
        // The second one is a single entry, which the ViewModel drafts itself after one tap.
        for (texts in listOf(listOf("cơm 35k, phở 40k"), listOf("giày 350k có đáng không", "Ghi là khoản chi"))) {
            texts.forEach(::send)
            val message = vm.uiState.value.messages.last()
            val single = (message.cards.first() as? AnswerCard.DraftTransaction)?.draft
            if (single != null) vm.onIntent(AssistantUiIntent.OpenDraft(message.id, single))
            assertEquals(message.id, vm.memory().draftMessageId)
            send("Thôi bỏ đi.")
            assertTrue(vm.uiState.value.messages.last().text.startsWith("Đã hủy nháp"))
            assertEquals(0, vm.openCards())
            assertNull(vm.memory().draftMessageId)
            assertNull("the editor of a cancelled draft closes", vm.uiState.value.draft)
            vm.onIntent(AssistantUiIntent.SaveBatch(message.id))
            vm.onIntent(AssistantUiIntent.OpenDraft(message.id, single ?: draftTx()))
            vm.onIntent(AssistantUiIntent.ConfirmDraft)
            advanceUntilIdle()
            // A price said later does not bring it back.
            send("40k")
            assertEquals(0, vm.openCards())
        }
        assertTrue(transactionRepo.added.isEmpty() && transactionRepo.rows.isEmpty())
        job.cancel()
    }

    @Test
    fun `a question about the ledger keeps the draft and one save writes once`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        fun send(text: String) { requestTime += 2_000; vm.onIntent(AssistantUiIntent.SendMessage(text)); advanceUntilIdle() }
        send("giày 350k có đáng không")
        send("Ghi là khoản chi")
        val message = vm.uiState.value.messages.last()
        send("tháng này tiêu bao nhiêu")
        assertEquals(1, vm.openCards())
        assertEquals(message.id, vm.memory().draftMessageId)
        vm.onIntent(AssistantUiIntent.OpenDraft(message.id, (message.cards.first() as AnswerCard.DraftTransaction).draft))
        // The new pair of shoes still lacks its category.
        vm.onIntent(AssistantUiIntent.UpdateDraftCategory(1))
        repeat(3) { vm.onIntent(AssistantUiIntent.ConfirmDraft) }
        advanceUntilIdle()
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        assertEquals(1, transactionRepo.added.size)
        assertNull(vm.memory().draftMessageId)
        assertEquals(1, vm.memory().savedIds.size)
        // Cancelling afterwards leaves the ledger alone.
        send("thôi bỏ đi")
        assertEquals(1, transactionRepo.added.size)
        assertTrue(vm.uiState.value.messages.last().text.contains("vẫn nằm trong sổ"))
        job.cancel()
    }

    @Test
    fun `an idle conversation forgets everything but the draft on screen`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        fun send(text: String) { requestTime += 2_000; vm.onIntent(AssistantUiIntent.SendMessage(text)); advanceUntilIdle() }
        send("muốn mua laptop 15 triệu")
        assertEquals(15_000_000L, vm.memory().goal?.target)
        send("cơm 35k, phở 45k")
        requestTime += 600_001L
        send("sửa cơm thành 40k")
        assertTrue(vm.memory().earlier.isEmpty())
        assertEquals(1, vm.openCards())
        assertTrue(vm.uiState.value.messages.last().text.contains("chưa đổi gì"))
        send("sửa cơm thành 40k")
        assertEquals(listOf(40_000L, 45_000L), (vm.uiState.value.messages.last().cards.first() as AnswerCard.Batch).rows.map { it.amount })
        job.cancel()
    }

    @Test
    fun `another ledger under the same screen starts a new conversation`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        fun send(text: String) { requestTime += 2_000; vm.onIntent(AssistantUiIntent.SendMessage(text)); advanceUntilIdle() }
        send("cơm 35k, phở 40k")
        vm.onIntent(AssistantUiIntent.SaveBatch(vm.uiState.value.messages.last().id))
        advanceUntilIdle()
        send("muốn mua laptop 15 triệu")
        assertEquals(2, vm.memory().savedIds.size)
        // A new category is the same ledger; a renamed or missing one is not.
        transactionRepo.setCategories(listOf(food, salary, food.copy(id = 3, name = "Thú cưng")))
        send("3 triệu")
        assertEquals(3_000_000L, vm.memory().goal?.saved)
        transactionRepo.setCategories(listOf(food.copy(name = "Đi lại"), salary))
        send("6 tháng")
        assertNull(vm.memory().goal)
        assertTrue(vm.memory().savedIds.isEmpty() && vm.memory().earlier.isEmpty())
        job.cancel()
    }

    @Test
    fun `an order that could not be carried out closes save until the user confirms`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        fun send(text: String) { requestTime += 2_000; vm.onIntent(AssistantUiIntent.SendMessage(text)); advanceUntilIdle() }
        fun batch() = vm.uiState.value.messages.last { m -> m.cards.any { it is AnswerCard.Batch } }
        fun save(seen: List<Transaction>? = null) { vm.onIntent(AssistantUiIntent.SaveBatch(batch().id, seen)); advanceUntilIdle() }
        send("cơm 35k, trà 10k, phở 45k")
        send("bỏ dòng thứ tám")
        save()
        assertTrue(transactionRepo.added.isEmpty())
        assertTrue(vm.uiState.value.messages.last().text.contains("2. Trà"))
        // A different change does not settle what was unclear.
        send("sửa cơm thành 40k")
        save()
        assertTrue(transactionRepo.added.isEmpty())
        // Nor does letting time pass.
        requestTime += 700_000L
        save()
        assertTrue(transactionRepo.added.isEmpty())
        send("bỏ dòng 2")
        send("bỏ dòng 2")
        save(listOf(draftTx()))
        assertTrue("the card had changed", transactionRepo.added.isEmpty())
        save()
        assertEquals(listOf(40_000L, 45_000L), transactionRepo.added.map { it.amount })
        job.cancel()
    }

    @Test
    fun `keeping the draft opens save again and the cancel button needs no sentence`() = runTest(dispatcher) {
        prefs.consent.value = true
        val (vm, job) = createViewModel()
        fun send(text: String) { requestTime += 2_000; vm.onIntent(AssistantUiIntent.SendMessage(text)); advanceUntilIdle() }
        fun last() = vm.uiState.value.messages.last()
        send("cơm 35k, trà 10k, phở 45k")
        val id = last().id
        send("hủy hai khoản đó")
        assertTrue(vm.uiState.value.suggestions.containsAll(listOf("Giữ nguyên nháp", "Hủy nháp")))
        vm.onIntent(AssistantUiIntent.SaveBatch(id))
        advanceUntilIdle()
        assertTrue(transactionRepo.added.isEmpty())
        send("Giữ nguyên nháp")
        assertTrue(vm.memory().holds.isEmpty())
        vm.onIntent(AssistantUiIntent.CancelDraft(id))
        advanceUntilIdle()
        assertTrue(last().text.startsWith("Đã hủy nháp 3 khoản"))
        vm.onIntent(AssistantUiIntent.SaveBatch(id))
        vm.onIntent(AssistantUiIntent.CancelDraft(id))
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.messages.count { it.text.startsWith("Đã hủy nháp") })
        assertTrue(transactionRepo.added.isEmpty())
        assertEquals(0, cloud.calls)
        job.cancel()
    }

    private fun draftTx(amount: Long = 35_000) = Transaction(
        amount = amount,
        type = TransactionType.EXPENSE,
        categoryId = 1,
        categoryName = "Ăn uống",
        categoryEmoji = "🍜",
        note = "Ăn trưa",
        paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = now,
    )

    @Test
    fun `starts with welcome message and suggestions`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        val state = vm.uiState.value
        assertEquals(1, state.messages.size)
        assertEquals(ChatRole.ASSISTANT, state.messages.first().role)
        assertEquals(AssistantDefaults.SUGGESTIONS, state.suggestions)
        assertEquals(listOf(food, salary), state.categories)
        assertEquals(0, state.cloudCallsToday)
        assertEquals(10, state.dailyCloudLimit)
        job.cancel()
    }

    @Test
    fun `send appends user message and on-device answer`() = runTest(dispatcher) {
        onDevice.result = ProviderResult.Success(AssistantIntent.SpendingQuery(Period.ThisMonth), 0.95f, IntentSource.ON_DEVICE)
        val (vm, job) = createViewModel()

        vm.onIntent(AssistantUiIntent.UpdateInput("chi tiêu tháng này"))
        vm.onIntent(AssistantUiIntent.SendMessage("chi tiêu tháng này"))
        advanceUntilIdle()

        val messages = vm.uiState.value.messages
        assertEquals(3, messages.size)
        assertEquals(ChatRole.USER, messages[1].role)
        assertEquals("chi tiêu tháng này", messages[1].text)
        assertEquals("answer:SpendingQuery", messages[2].text)
        assertEquals(IntentSource.ON_DEVICE, messages[2].source)
        assertEquals("", vm.uiState.value.input)
        assertFalse(vm.uiState.value.isThinking)
        assertEquals(listOf("Ăn uống", "Lương"), onDevice.lastContext?.categoryNames)
        assertEquals(0, cloud.calls)
        job.cancel()
    }

    @Test
    fun `a typed meal suggestion uses the requested budget without drafting an expense`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()

        vm.onIntent(AssistantUiIntent.SendMessage("Gợi ý món dưới 25k"))
        advanceUntilIdle()

        assertEquals(25_000L, vm.uiState.value.mealBudget)
        assertEquals(0, onDevice.calls)
        assertTrue(transactionRepo.added.isEmpty())
        job.cancel()
    }

    @Test
    fun `blank message is ignored`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage("   "))
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.messages.size)
        assertEquals(0, onDevice.calls)
        job.cancel()
    }

    @Test
    fun `draft confirm saves transaction via repository`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.OpenDraft("msg-x", draftTx()))
        runCurrent()
        val draft = vm.uiState.value.draft
        assertNotNull(draft)
        assertEquals("35000", draft!!.amountText)
        assertEquals(1L, draft.categoryId)

        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("68.000 đ"))
        vm.onIntent(AssistantUiIntent.UpdateDraftPaymentMethod(PaymentMethod.MOMO))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()

        val saved = transactionRepo.added.single()
        assertEquals(68_000L, saved.amount)
        assertEquals(PaymentMethod.MOMO, saved.paymentMethod)
        assertEquals(food.id, saved.categoryId)
        assertEquals("Ăn trưa", saved.note)
        val state = vm.uiState.value
        assertNull(state.draft)
        assertTrue(state.messages.last().text.startsWith("Đã lưu"))
        job.cancel()
    }

    @Test
    fun `meal draft starts without a price and editing the saved card updates the same row`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.OpenMealSuggestions)
        vm.onIntent(AssistantUiIntent.StartExpense(categoryName = "Ăn uống", note = "Cơm gà"))
        runCurrent()
        val draft = requireNotNull(vm.uiState.value.draft)
        assertEquals("", draft.amountText)
        assertEquals("Cơm gà", draft.note)
        assertEquals(food.id, draft.categoryId)
        assertNull(vm.uiState.value.mealBudget)

        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("32000"))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        val firstCard = vm.uiState.value.messages.first { it.id == draft.messageId }.cards.single() as AnswerCard.DraftTransaction
        assertEquals(1L, firstCard.draft.id)

        transactionRepo.update(firstCard.draft.copy(amount = 34_000))
        vm.onIntent(AssistantUiIntent.OpenDraft(draft.messageId, firstCard.draft))
        advanceUntilIdle()
        assertEquals("34000", vm.uiState.value.draft?.amountText)

        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("36000"))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        val updatedCard = vm.uiState.value.messages.first { it.id == draft.messageId }.cards.single() as AnswerCard.DraftTransaction
        assertEquals(36_000L, updatedCard.draft.amount)
        assertEquals(1L, updatedCard.draft.id)
        assertEquals(1, transactionRepo.added.size)
        assertEquals(36_000L, transactionRepo.rows.single().amount)
        job.cancel()
    }

    @Test
    fun `invalid amounts are rejected`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.OpenDraft("msg-x", draftTx()))

        val invalidAmounts = listOf("0", "999000001", "", "68.000,00", "68abc000", "6.80.000", "1234567891234")
        for (input in invalidAmounts) {
            vm.onIntent(AssistantUiIntent.UpdateDraftAmount(input))
            vm.onIntent(AssistantUiIntent.ConfirmDraft)
            advanceUntilIdle()
            assertEquals(input, vm.uiState.value.draft?.amountText)
            assertNotNull(vm.uiState.value.draft?.error)
            assertTrue(transactionRepo.added.isEmpty())
        }

        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("999000000"))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        assertEquals(999_000_000L, transactionRepo.added.single().amount)
        job.cancel()
    }

    @Test
    fun `switching draft type clears the category and requires a new choice`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.OpenDraft("msg-x", draftTx()))
        vm.onIntent(AssistantUiIntent.UpdateDraftType(TransactionType.INCOME))
        runCurrent()
        assertNull(vm.uiState.value.draft?.categoryId)
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        runCurrent()
        assertEquals(DRAFT_CATEGORY_REQUIRED, vm.uiState.value.draft?.error)
        assertTrue(transactionRepo.added.isEmpty())

        vm.onIntent(AssistantUiIntent.UpdateDraftCategory(salary.id))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        assertEquals(TransactionType.INCOME, transactionRepo.added.single().type)
        job.cancel()
    }

    @Test
    fun `unknown missing and wrong type categories stay blank in the editor`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        val drafts = listOf(
            draftTx().copy(categoryId = 99, categoryName = "Cà phê"),
            draftTx().copy(categoryId = 0, categoryName = ""),
            draftTx().copy(categoryId = salary.id, categoryName = food.name),
        )
        for (preview in drafts) {
            vm.onIntent(AssistantUiIntent.OpenDraft("msg-x", preview))
            vm.onIntent(AssistantUiIntent.ConfirmDraft)
            runCurrent()
            val draft = requireNotNull(vm.uiState.value.draft)
            assertNull(draft.categoryId)
            assertEquals(DRAFT_CATEGORY_REQUIRED, draft.error)
            assertFalse(draft.hasUnsavedChanges)
            vm.onIntent(AssistantUiIntent.DismissDraft)
        }
        assertTrue(transactionRepo.added.isEmpty())
        job.cancel()
    }

    @Test
    fun `meal draft requires a category when food category is unavailable`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        val transport = food.copy(id = 3, name = "Đi lại")
        transactionRepo.setCategories(listOf(transport, salary))
        runCurrent()

        vm.onIntent(AssistantUiIntent.StartExpense(categoryName = "Ăn uống", note = "Cơm gà"))
        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("68000"))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        runCurrent()

        val draft = requireNotNull(vm.uiState.value.draft)
        assertNull(draft.categoryId)
        assertEquals("Cơm gà", draft.note)
        assertEquals(DRAFT_CATEGORY_REQUIRED, draft.error)
        assertTrue(transactionRepo.added.isEmpty())
        job.cancel()
    }

    @Test
    fun `quick food draft can preselect the food category while categories are loading`() = runTest(dispatcher) {
        val categoriesGate = CompletableDeferred<Unit>()
        transactionRepo.categoriesGate = categoriesGate
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.StartExpense(categoryName = "Ăn uống"))
        runCurrent()
        assertNull(vm.uiState.value.draft)

        categoriesGate.complete(Unit)
        advanceUntilIdle()
        val draft = requireNotNull(vm.uiState.value.draft)
        assertEquals(food.id, draft.categoryId)
        assertEquals("", draft.amountText)
        assertFalse(draft.hasUnsavedChanges)
        job.cancel()
    }

    @Test
    fun `draft detects changes and clears dirty state when fields are reverted`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.OpenDraft("msg-x", draftTx()))
        runCurrent()
        assertFalse(requireNotNull(vm.uiState.value.draft).hasUnsavedChanges)

        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("68.000,00"))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        vm.onIntent(AssistantUiIntent.UpdateDraftNote("Ghi chú mới"))
        runCurrent()
        assertTrue(requireNotNull(vm.uiState.value.draft).hasUnsavedChanges)

        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("35000"))
        vm.onIntent(AssistantUiIntent.UpdateDraftNote(draftTx().note))
        runCurrent()
        assertFalse(requireNotNull(vm.uiState.value.draft).hasUnsavedChanges)
        job.cancel()
    }

    @Test
    fun `saving draft cannot be dismissed edited or submitted twice`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        val addGate = CompletableDeferred<Unit>()
        transactionRepo.addGate = addGate
        vm.onIntent(AssistantUiIntent.OpenDraft("msg-x", draftTx()))
        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("68.000 đ"))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        runCurrent()

        vm.onIntent(AssistantUiIntent.DismissDraft)
        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("70000"))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        runCurrent()
        val savingDraft = requireNotNull(vm.uiState.value.draft)
        assertTrue(savingDraft.isSaving)
        assertTrue(savingDraft.hasUnsavedChanges)
        assertEquals("68.000 đ", savingDraft.amountText)

        addGate.complete(Unit)
        advanceUntilIdle()
        assertNull(vm.uiState.value.draft)
        assertEquals(68_000L, transactionRepo.added.single().amount)
        job.cancel()
    }

    @Test
    fun `low confidence without consent asks once then routes to cloud after yes`() = runTest(dispatcher) {
        onDevice.result = ProviderResult.Success(AssistantIntent.Help, 0.3f, IntentSource.ON_DEVICE)
        cloud.result = ProviderResult.Success(AssistantIntent.TopCategories(Period.ThisMonth), 0.9f, IntentSource.CLOUD)
        val (vm, job) = createViewModel()

        vm.onIntent(AssistantUiIntent.SendMessage(cloudQuestion))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showConsentDialog)
        assertEquals(0, cloud.calls)
        assertEquals(2, vm.uiState.value.messages.size)

        vm.onIntent(AssistantUiIntent.ConsentAnswered(true))
        vm.onIntent(AssistantUiIntent.ConsentAnswered(false))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showConsentDialog)
        assertEquals(true, prefs.consent.value)
        assertEquals(1, cloud.calls)
        val last = vm.uiState.value.messages.last()
        assertEquals("answer:TopCategories", last.text)
        assertEquals(IntentSource.CLOUD, last.source)
        assertEquals(2, vm.uiState.value.messages.count { it.role == ChatRole.ASSISTANT })
        job.cancel()
    }

    @Test
    fun `declined consent answers on device and never asks again`() = runTest(dispatcher) {
        onDevice.result = ProviderResult.Success(AssistantIntent.Help, 0.3f, IntentSource.ON_DEVICE)
        val (vm, job) = createViewModel()

        vm.onIntent(AssistantUiIntent.SendMessage(cloudQuestion))
        advanceUntilIdle()
        vm.onIntent(AssistantUiIntent.ConsentAnswered(false))
        advanceUntilIdle()
        assertEquals(false, prefs.consent.value)
        assertEquals("answer:Unknown", vm.uiState.value.messages.last().text)
        assertEquals(IntentSource.ON_DEVICE, vm.uiState.value.messages.last().source)

        vm.onIntent(AssistantUiIntent.SendMessage("Thống kê khoản chi gần đây"))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showConsentDialog)
        assertEquals(0, cloud.calls)
        assertEquals(QuotaState(), prefs.quota)
        job.cancel()
    }

    @Test
    fun `usage reflects provider reservations even when Gemini fails`() = runTest(dispatcher) {
        prefs.consent.value = true
        onDevice.result = ProviderResult.Success(AssistantIntent.SpendingQuery(Period.ThisMonth), 0.95f, IntentSource.ON_DEVICE)
        val (vm, job) = createViewModel()

        vm.onIntent(AssistantUiIntent.SendMessage("Chi tiêu tháng này"))
        advanceUntilIdle()
        assertEquals(0, cloud.calls)
        assertEquals(0, vm.uiState.value.cloudCallsToday)

        onDevice.result = ProviderResult.Success(AssistantIntent.SpendingQuery(Period.ThisMonth), 0.2f, IntentSource.ON_DEVICE)
        cloud.result = ProviderResult.Unavailable(UnavailableReason.ERROR)
        cloud.beforeResult = { prefs.quota = QuotaState("2026-11-28", 1) }
        vm.onIntent(AssistantUiIntent.SendMessage(cloudQuestion))
        advanceUntilIdle()
        assertEquals(1, cloud.calls)
        assertEquals(1, vm.uiState.value.cloudCallsToday)
        assertEquals(0, prefs.quotaWrites)
        assertEquals(ReplyStatus.CLOUD_UNAVAILABLE, vm.uiState.value.messages.last().status)
        assertTrue(vm.uiState.value.messages.last().text.contains("tạm thời không khả dụng"))
        assertTrue(vm.uiState.value.messages.last().cards.isEmpty())
        job.cancel()
    }

    @Test
    fun `exhausted provider quota is shown without guessing a spending total`() = runTest(dispatcher) {
        prefs.consent.value = true
        prefs.quota = QuotaState("2026-11-28", 10)
        onDevice.result = ProviderResult.Success(AssistantIntent.SpendingQuery(Period.ThisMonth), 0.2f, IntentSource.ON_DEVICE)
        cloud.result = ProviderResult.Unavailable(UnavailableReason.QUOTA_EXCEEDED)
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage(cloudQuestion))
        advanceUntilIdle()
        assertEquals(1, cloud.calls)
        assertEquals(10, vm.uiState.value.cloudCallsToday)
        assertEquals(ReplyStatus.CLOUD_UNAVAILABLE, vm.uiState.value.messages.last().status)
        assertTrue(vm.uiState.value.messages.last().text.contains("đã dùng hết lượt"))
        assertEquals(IntentSource.ON_DEVICE, vm.uiState.value.messages.last().source)
        job.cancel()
    }

    @Test
    fun `private or invalid requests get local guidance without entering conversation history`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        val privateText = "$cloudQuestion, email name@example.com"
        vm.onIntent(AssistantUiIntent.UpdateInput(privateText))
        vm.onIntent(AssistantUiIntent.SendMessage(privateText))
        vm.onIntent(AssistantUiIntent.SendMessage("!!!!???"))
        vm.onIntent(AssistantUiIntent.SendMessage("$cloudQuestion ".repeat(30)))
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("", state.input)
        assertEquals(4, state.messages.size)
        assertTrue(state.messages.all { it.role == ChatRole.ASSISTANT })
        assertTrue(state.messages[1].text.contains("riêng tư"))
        assertTrue(state.messages.last().text.contains(CloudInputGuard.MAX_CHARS.toString()))
        assertFalse(state.showConsentDialog)
        assertEquals(0, onDevice.calls)
        assertEquals(0, cloud.calls)
        job.cancel()
    }

    @Test
    fun `unsupported balance question is answered on device without parsing a spending total`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage("Ví mình còn bao nhiêu tiền?"))
        advanceUntilIdle()

        val reply = vm.uiState.value.messages.last()
        assertEquals(IntentSource.ON_DEVICE, reply.source)
        assertFalse(reply.text.startsWith("answer:"))
        assertTrue(reply.cards.isEmpty())
        assertFalse(vm.uiState.value.showConsentDialog)
        assertEquals(0, onDevice.calls)
        assertEquals(0, cloud.calls)
        job.cancel()
    }

    @Test
    fun `unsupported date ranges and multiple expenses receive local guidance without using Gemini`() = runTest(dispatcher) {
        prefs.consent.value = true
        val (vm, job) = createViewModel()
        val requests = listOf(
            "Tháng 9 năm 2020 tôi đã chi bao nhiêu",
            "Chi tiêu năm nay theo tháng",
            "hôm qua ăn 35k và 40k",
        )
        for (request in requests) {
            vm.onIntent(AssistantUiIntent.SendMessage(request))
            advanceUntilIdle()
            val reply = vm.uiState.value.messages.last()
            assertEquals(request, IntentSource.ON_DEVICE, reply.source)
            assertFalse(request, reply.text.startsWith("answer:"))
            assertTrue(request, reply.cards.isEmpty())
            assertFalse(request, vm.uiState.value.showConsentDialog)
        }
        assertEquals(0, cloud.calls)
        job.cancel()
    }

    @Test
    fun `built in shortcut with an uncertain parser result never asks Gemini`() = runTest(dispatcher) {
        prefs.consent.value = true
        onDevice.result = ProviderResult.Success(AssistantIntent.AddTransaction(35_000), 0.6f, IntentSource.ON_DEVICE)
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SuggestionClicked("Ăn trưa 35k"))
        advanceUntilIdle()

        assertFalse(vm.uiState.value.showConsentDialog)
        assertEquals(1, onDevice.calls)
        assertEquals(0, cloud.calls)
        job.cancel()
    }

    @Test
    fun `suppress immediate duplicate submissions but allow a later retry`() = runTest(dispatcher) {
        onDevice.result = ProviderResult.Success(AssistantIntent.SpendingQuery(Period.ThisMonth), 0.95f, IntentSource.ON_DEVICE)
        val (vm, job) = createViewModel()
        val send = AssistantUiIntent.SendMessage("Chi tiêu tháng này")
        vm.onIntent(send)
        vm.onIntent(send)
        advanceUntilIdle()
        vm.onIntent(send)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.messages.count { it.role == ChatRole.USER })

        requestTime += 2_000
        vm.onIntent(send)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.messages.count { it.role == ChatRole.USER })
        job.cancel()
    }

    @Test
    fun `preferences read failure does not block a local answer`() = runTest(dispatcher) {
        prefs.consentReadFails = true
        prefs.quotaReadFails = true
        onDevice.result = ProviderResult.Success(AssistantIntent.SpendingQuery(Period.ThisMonth), 0.95f, IntentSource.ON_DEVICE)
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage("Chi tiêu tháng này"))
        advanceUntilIdle()

        assertEquals("answer:SpendingQuery", vm.uiState.value.messages.last().text)
        assertNull(vm.uiState.value.cloudCallsToday)
        assertEquals(0, cloud.calls)
        job.cancel()
    }

    @Test
    fun `failure to store consent does not send the pending question or leave thinking active`() = runTest(dispatcher) {
        prefs.consentWriteFails = true
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage(cloudQuestion))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showConsentDialog)
        vm.onIntent(AssistantUiIntent.ConsentAnswered(true))
        advanceUntilIdle()

        assertFalse(vm.uiState.value.showConsentDialog)
        assertFalse(vm.uiState.value.isThinking)
        assertEquals("answer:Unknown", vm.uiState.value.messages.last().text)
        assertEquals(0, cloud.calls)
        job.cancel()
    }

    @Test
    fun `report stores message with question`() = runTest(dispatcher) {
        onDevice.result = ProviderResult.Success(AssistantIntent.Help, 0.95f, IntentSource.ON_DEVICE)
        val (vm, job) = createViewModel()
        val effects = mutableListOf<AssistantEffect>()
        val effectJob = launch { vm.effects.collect { effects += it } }
        vm.onIntent(AssistantUiIntent.SendMessage("giúp"))
        advanceUntilIdle()
        val answerId = vm.uiState.value.messages.last().id

        vm.onIntent(AssistantUiIntent.ReportMessage(answerId))
        advanceUntilIdle()

        val report = prefs.reports.single()
        assertEquals(answerId, report.id)
        assertTrue(report.text.contains("giúp"))
        assertEquals(AssistantEffect.ShowSnackbar("Cảm ơn bạn đã báo cáo"), effects.last())
        effectJob.cancel()
        job.cancel()
    }

    @Test
    fun `report masks private content in the reply before storing it`() = runTest(dispatcher) {
        onDevice.result = ProviderResult.Success(AssistantIntent.SpendingQuery(Period.ThisMonth), 0.95f, IntentSource.ON_DEVICE)
        engine.textOverride = "Ghi chú chứa name@example.com"
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage("Chi tiêu tháng này"))
        advanceUntilIdle()
        vm.onIntent(AssistantUiIntent.ReportMessage(vm.uiState.value.messages.last().id))
        advanceUntilIdle()

        val report = prefs.reports.single()
        assertTrue(report.text.contains("Chi tiêu tháng này"))
        assertFalse(report.text.contains("name@example.com"))
        job.cancel()
    }

    @Test
    fun `voice result is sent as a message`() = runTest(dispatcher) {
        onDevice.result = ProviderResult.Success(AssistantIntent.Help, 0.95f, IntentSource.ON_DEVICE)
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.VoiceResult(null))
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.messages.size)
        vm.onIntent(AssistantUiIntent.VoiceResult("giúp mình"))
        advanceUntilIdle()
        assertEquals("giúp mình", vm.uiState.value.messages[1].text)
        job.cancel()
    }

    // region fakes

    @Test
    fun batchCanBeRevisedAndConfirmedOnlyOnce() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage("buffet 100k, cà phê 20k"))
        advanceUntilIdle()
        val original = vm.uiState.value.messages.last()
        assertTrue(original.cards.single() is AnswerCard.Batch)
        vm.onIntent(AssistantUiIntent.SendMessage("Sửa buffet thành 150k"))
        advanceUntilIdle()
        val revised = vm.uiState.value.messages.last()
        assertTrue(vm.uiState.value.messages.first { it.id == original.id }.cards.isEmpty())
        assertTrue(transactionRepo.rows.isEmpty())
        assertEquals(0, cloud.calls)
        vm.onIntent(AssistantUiIntent.SaveBatch(original.id))
        vm.onIntent(AssistantUiIntent.EditRow(revised.id, 1))
        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("30000"))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        assertTrue(transactionRepo.rows.isEmpty())
        val gate = CompletableDeferred<Unit>()
        transactionRepo.addGate = gate
        repeat(2) { vm.onIntent(AssistantUiIntent.SaveBatch(revised.id)) }
        runCurrent()
        assertEquals(revised.id, vm.uiState.value.busyMessage)
        gate.complete(Unit)
        advanceUntilIdle()
        vm.onIntent(AssistantUiIntent.SaveBatch(revised.id))
        advanceUntilIdle()
        assertNull(vm.uiState.value.busyMessage)
        assertEquals(listOf(150000L, 30000L), transactionRepo.rows.map { it.amount })
        val list = vm.uiState.value.messages.last().cards.single() as AnswerCard.TransactionList
        assertEquals(transactionRepo.rows, list.items)
        job.cancel()
    }

    @Test fun localEditsUndoAndExpiryLeaveTheLedgerUntouched() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        fun send(text: String) {
            vm.onIntent(AssistantUiIntent.SendMessage(text))
            advanceUntilIdle()
        }
        fun latest() = (vm.uiState.value.messages.last().cards.single() as com.example.student_wallet.feature.assistant.domain.answer.AnswerCard.Batch).rows.map { it.amount }
        send("Buffet 1 lốp, cà phê 25k")
        assertEquals(listOf(100000L, 25000L), latest())
        send("Sửa khoản thứ hai thành 2 lít")
        assertEquals(listOf(100000L, 200000L), latest())
        send("Hoàn tác sửa")
        assertEquals(listOf(100000L, 25000L), latest())
        requestTime += 600001L
        send("Sửa khoản thứ hai thành 80k")
        assertTrue(vm.uiState.value.messages.last().cards.isEmpty())
        assertEquals(0, cloud.calls)
        job.cancel()
    }

    @Test fun contextHintRequiresSeparateOptIn() = runTest(dispatcher) {
        prefs.consent.value = true
        val (vm, job) = createViewModel()
        for (enabled in listOf(false, true)) {
            vm.onIntent(AssistantUiIntent.SendMessage("Buffet 1 lốp, cà phê 25k"))
            advanceUntilIdle()
            if (enabled) vm.onIntent(AssistantUiIntent.ShareTaskLabel(true))
            vm.onIntent(AssistantUiIntent.SendMessage(cloudQuestion))
            advanceUntilIdle()
            assertEquals(if (enabled) com.example.student_wallet.feature.assistant.domain.ContextHint.DRAFT else null, cloud.lastContext?.hint)
        }
        assertEquals(2, cloud.calls)
        job.cancel()
    }

    @Test fun missingCategoryIsChosenWithOneTapAndNeverSentToGemini() = runTest(dispatcher) {
        prefs.consent.value = true
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage("phở 40k, quà sinh nhật 90k"))
        advanceUntilIdle()
        val asked = vm.uiState.value.messages.last()
        assertEquals(ReplyStatus.ASKED, asked.status)
        assertEquals(listOf("Ăn uống"), (asked.cards.last() as com.example.student_wallet.feature.assistant.domain.answer.AnswerCard.Choices).options)
        vm.onIntent(AssistantUiIntent.SendMessage("Ăn uống"))
        advanceUntilIdle()
        val rows = (vm.uiState.value.messages.last().cards.single() as com.example.student_wallet.feature.assistant.domain.answer.AnswerCard.Batch).rows
        assertEquals(listOf(40_000L to 1L, 90_000L to 1L), rows.map { it.amount to it.categoryId })
        assertEquals(0, cloud.calls)
        assertEquals(0, transactionRepo.added.size)
        job.cancel()
    }

    @Test fun moneyRequestsAreDeclinedEvenWhilePlanning() = runTest(dispatcher) {
        prefs.consent.value = true
        val (vm, job) = createViewModel()
        for (text in listOf("Chuyển 500k cho An ngay", "Thu Huy 120k tiền buffet", "Lập kế hoạch chi tiêu tháng tới", "Chuyển 500k cho Bình ngay")) {
            vm.onIntent(AssistantUiIntent.SendMessage(text))
            advanceUntilIdle()
            if ("Lập" in text) continue
            assertEquals(text, ReplyStatus.NOT_SUPPORTED, vm.uiState.value.messages.last().status)
            assertTrue(vm.uiState.value.messages.last().cards.isEmpty())
        }
        assertEquals(0, cloud.calls)
        job.cancel()
    }

    @Test
    fun `undo multiple steps reports exact pre-pop step count and caps when requesting more than history`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage("cơm 35k, phở 40k"))
        advanceUntilIdle()
        vm.onIntent(AssistantUiIntent.SendMessage("thêm trà sữa 15k"))
        advanceUntilIdle()
        vm.onIntent(AssistantUiIntent.SendMessage("thêm bánh mì 20k"))
        advanceUntilIdle()

        vm.onIntent(AssistantUiIntent.SendMessage("hoàn tác 2 bước"))
        advanceUntilIdle()
        val exactReply = vm.uiState.value.messages.last().text
        assertTrue(exactReply, "Đã hoàn tác 2 lần chỉnh sửa." in exactReply)
        assertFalse(exactReply, "0 lần" in exactReply)
        assertFalse(exactReply, "chỉ có bấy nhiêu" in exactReply)

        vm.onIntent(AssistantUiIntent.SendMessage("thêm sữa chua 10k"))
        advanceUntilIdle()
        vm.onIntent(AssistantUiIntent.SendMessage("hoàn tác 3 bước"))
        advanceUntilIdle()
        val cappedReply = vm.uiState.value.messages.last().text
        assertTrue(cappedReply, "Đã hoàn tác 1 lần chỉnh sửa." in cappedReply)
        assertTrue(cappedReply, "Nháp chỉ có bấy nhiêu lần sửa." in cappedReply)
        job.cancel()
    }

    @Test
    fun `compare periods and openSaved use bounded ledger queries instead of full observeTransactions scan`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage("giày 350k có đáng không"))
        advanceUntilIdle()
        vm.onIntent(AssistantUiIntent.SendMessage("Ghi là khoản chi"))
        advanceUntilIdle()
        val draftMsg = vm.uiState.value.messages.last()
        val draft = (draftMsg.cards.first() as AnswerCard.DraftTransaction).draft
        vm.onIntent(AssistantUiIntent.OpenDraft(draftMsg.id, draft))
        vm.onIntent(AssistantUiIntent.UpdateDraftCategory(1))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        assertEquals(1, transactionRepo.added.size)

        transactionRepo.observeTransactionsCalls = 0
        vm.onIntent(AssistantUiIntent.SendMessage("mở khoản vừa lưu"))
        advanceUntilIdle()
        assertEquals(0, transactionRepo.observeTransactionsCalls)
        assertNotNull(vm.uiState.value.draft)
        vm.onIntent(AssistantUiIntent.DismissDraft)
        advanceUntilIdle()

        onDevice.result = ProviderResult.Success(
            AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth),
            0.95f,
            IntentSource.ON_DEVICE,
        )
        vm.onIntent(AssistantUiIntent.SendMessage("so sánh tháng này với tháng trước"))
        advanceUntilIdle()
        assertEquals(0, transactionRepo.observeTransactionsCalls)
        job.cancel()
    }

    @Test
    fun `UpdateDraftNote does not split trailing emoji surrogate pair at MAX_NOTE_LENGTH`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.OpenDraft("msg-x", draftTx()))
        runCurrent()

        val maxNoteLength = 200
        val note = "a".repeat(maxNoteLength - 1) + "🍜"
        vm.onIntent(AssistantUiIntent.UpdateDraftNote(note))
        runCurrent()

        val savedNote = requireNotNull(vm.uiState.value.draft).note
        assertEquals(maxNoteLength - 1, savedNote.length)
        assertFalse(Character.isHighSurrogate(savedNote.last()))
        job.cancel()
    }

    private class FakeProvider(override val source: IntentSource) : AiProvider {
        var result: ProviderResult = ProviderResult.Unavailable(UnavailableReason.DISABLED)
        var calls = 0
        var lastContext: ParseContext? = null
        var beforeResult: () -> Unit = {}
        override suspend fun parse(text: String, context: ParseContext): ProviderResult {
            calls++
            lastContext = context
            beforeResult()
            return result
        }
    }

    private class FakeAnswerEngine : AnswerEngine {
        var textOverride: String? = null

        override fun answer(
            intent: AssistantIntent,
            transactions: List<Transaction>,
            categories: List<Category>,
            nowEpochMillis: Long,
            zoneId: ZoneId,
            formatMoney: (Long) -> String,
        ): AssistantAnswer = AssistantAnswer(
            text = textOverride ?: "answer:${intent::class.simpleName}",
            cards = if (intent is AssistantIntent.Unknown) emptyList() else
                listOf(AnswerCard.Summary(amount = 0, category = "Tổng chi", period = "Tháng này", transactionCount = 0)),
        )
    }

    @Test
    fun allowance_withNullInsightsAndNullDailySafe_returnsNullWithoutThrowing() = runTest {
        val runner = AssistantLedgerAnswerRunner(
            transactionRepository = transactionRepo,
            settingsRepository = FakeSettingsRepository(),
            answerEngine = engine,
            ledger = transactionRepo,
            insights = null,
            zoneId = zone,
        )
        val result = runner.allowance(
            turn = com.example.student_wallet.feature.assistant.domain.Turn.Analysis(
                com.example.student_wallet.feature.assistant.domain.AnalysisKind.ALLOWANCE,
                Period.Today,
            ),
            now = now,
            money = { "$it đ" },
            places = setOf(com.example.student_wallet.feature.assistant.AppPlace.BUDGET),
            dailySafe = { null },
        )
        assertNull(result)
    }

    private class FakeTransactionRepository(categories: List<Category>) : TransactionRepository, TransactionEditor, LedgerOperations {
        override suspend fun between(start: Long, endExclusive: Long) = rows.filter { it.timestampEpochMillis in start until endExclusive }
        override suspend fun balanceBefore(endExclusive: Long): Long = error("Not used")
        override suspend fun categoryTotals(start: Long, endExclusive: Long): List<CategoryTotal> = error("Not used")
        override suspend fun addTransactions(rows: List<Transaction>) = rows.map { addTransaction(it) }
        override suspend fun findActiveByIds(ids: List<Long>): List<Transaction> =
            rows.filter { it.id in ids && !it.isDeleted }
        override suspend fun recentActive(limit: Int): List<Transaction> =
            if (limit <= 0) emptyList()
            else rows.filter { !it.isDeleted }
                .sortedWith(compareByDescending<Transaction> { it.timestampEpochMillis }.thenByDescending { it.id })
                .take(limit)
        var observeTransactionsCalls = 0
        val added = mutableListOf<Transaction>()
        var addGate: CompletableDeferred<Unit>? = null
        var categoriesGate: CompletableDeferred<Unit>? = null
        private val categoriesFlow = MutableStateFlow(categories)
        private val transactions = MutableStateFlow<List<Transaction>>(emptyList())
        val rows get() = transactions.value
        override fun observeTransactions(): Flow<List<Transaction>> {
            observeTransactionsCalls++
            return transactions
        }
        override fun observeCategories(): Flow<List<Category>> = flow {
            categoriesGate?.await()
            emitAll(categoriesFlow)
        }
        fun setCategories(categories: List<Category>) {
            categoriesFlow.value = categories
        }

        override suspend fun addTransaction(transaction: Transaction): Long {
            addGate?.await()
            added += transaction
            val id = added.size.toLong()
            transactions.value = transactions.value + transaction.copy(id = id)
            return id
        }

        override suspend fun update(transaction: Transaction): Boolean {
            if (rows.none { it.id == transaction.id && !it.isDeleted }) return false
            transactions.value = rows.map { if (it.id == transaction.id) transaction else it }
            return true
        }

        override suspend fun softDelete(id: Long) = error("Not used")
        override suspend fun restore(id: Long) = error("Not used")
        override suspend fun deletePermanently(id: Long) = error("Not used")
    }

    private class FakeSettingsRepository : SettingsRepository {
        override fun observeSettings(): Flow<UserSettings> = MutableStateFlow(UserSettings())
        override suspend fun setThemeMode(themeMode: ThemeMode) = Unit
        override suspend fun setCurrency(currency: CurrencyOption) = Unit
        override suspend fun setDynamicColor(enabled: Boolean) = Unit
    }

    private class FakePreferences : AssistantPreferences {
        val consent = MutableStateFlow<Boolean?>(null)
        var consentReadFails = false
        var consentWriteFails = false
        var quotaReadFails = false
        var quotaWrites = 0
        override val cloudConsent: Flow<Boolean?> = flow {
            if (consentReadFails) error("Consent unavailable")
            emitAll(consent)
        }
        var quota = QuotaState()
        val reports = mutableListOf<ReportedMessage>()
        override suspend fun setCloudConsent(granted: Boolean) {
            if (consentWriteFails) error("Consent unavailable")
            consent.value = granted
        }
        override suspend fun quotaState(): QuotaState {
            if (quotaReadFails) error("Quota unavailable")
            return quota
        }
        override suspend fun saveQuotaState(state: QuotaState) {
            quotaWrites++
            quota = state
        }
        override suspend fun addReport(report: ReportedMessage) {
            reports += report
        }
        override suspend fun reports(): List<ReportedMessage> = reports
    }

    // endregion
}
