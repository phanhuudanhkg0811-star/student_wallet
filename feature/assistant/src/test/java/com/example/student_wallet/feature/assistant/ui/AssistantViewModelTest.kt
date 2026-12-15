package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionEditor
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.data.AssistantPreferences
import com.example.student_wallet.feature.assistant.data.ReportedMessage
import com.example.student_wallet.feature.assistant.domain.AiProvider
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
            answerEngine = engine,
            preferences = prefs,
            clock = { now },
            zoneId = zone,
        )
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()
        return vm to job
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

        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("40.000"))
        vm.onIntent(AssistantUiIntent.UpdateDraftPaymentMethod(PaymentMethod.MOMO))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()

        val saved = transactionRepo.added.single()
        assertEquals(40_000L, saved.amount)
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

        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("0"))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.draft?.error)

        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("999000001"))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.draft?.error)

        vm.onIntent(AssistantUiIntent.UpdateDraftAmount(""))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.draft?.error)
        assertTrue(transactionRepo.added.isEmpty())

        vm.onIntent(AssistantUiIntent.UpdateDraftAmount("999000000"))
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        assertEquals(999_000_000L, transactionRepo.added.single().amount)
        job.cancel()
    }

    @Test
    fun `switching draft type picks a category of that type`() = runTest(dispatcher) {
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.OpenDraft("msg-x", draftTx()))
        vm.onIntent(AssistantUiIntent.UpdateDraftType(TransactionType.INCOME))
        runCurrent()
        assertEquals(salary.id, vm.uiState.value.draft?.categoryId)
        vm.onIntent(AssistantUiIntent.ConfirmDraft)
        advanceUntilIdle()
        assertEquals(TransactionType.INCOME, transactionRepo.added.single().type)
        job.cancel()
    }

    @Test
    fun `low confidence without consent asks once then routes to cloud after yes`() = runTest(dispatcher) {
        onDevice.result = ProviderResult.Success(AssistantIntent.Help, 0.3f, IntentSource.ON_DEVICE)
        cloud.result = ProviderResult.Success(AssistantIntent.TopCategories(Period.ThisMonth), 0.9f, IntentSource.CLOUD)
        val (vm, job) = createViewModel()

        vm.onIntent(AssistantUiIntent.SendMessage("hmm khó hiểu"))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showConsentDialog)
        assertEquals(0, cloud.calls)
        assertEquals(2, vm.uiState.value.messages.size)

        vm.onIntent(AssistantUiIntent.ConsentAnswered(true))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showConsentDialog)
        assertEquals(true, prefs.consent.value)
        assertEquals(1, cloud.calls)
        val last = vm.uiState.value.messages.last()
        assertEquals("answer:TopCategories", last.text)
        assertEquals(IntentSource.CLOUD, last.source)
        assertEquals(QuotaState("2026-11-28", 1), prefs.quota)
        job.cancel()
    }

    @Test
    fun `declined consent answers on device and never asks again`() = runTest(dispatcher) {
        onDevice.result = ProviderResult.Success(AssistantIntent.Help, 0.3f, IntentSource.ON_DEVICE)
        val (vm, job) = createViewModel()

        vm.onIntent(AssistantUiIntent.SendMessage("câu một"))
        advanceUntilIdle()
        vm.onIntent(AssistantUiIntent.ConsentAnswered(false))
        advanceUntilIdle()
        assertEquals(false, prefs.consent.value)
        assertEquals("answer:Help", vm.uiState.value.messages.last().text)
        assertEquals(IntentSource.ON_DEVICE, vm.uiState.value.messages.last().source)

        vm.onIntent(AssistantUiIntent.SendMessage("câu hai"))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showConsentDialog)
        assertEquals(0, cloud.calls)
        assertEquals(QuotaState(), prefs.quota)
        job.cancel()
    }

    @Test
    fun `quota is counted only when the cloud answered`() = runTest(dispatcher) {
        prefs.consent.value = true
        onDevice.result = ProviderResult.Success(AssistantIntent.Help, 0.95f, IntentSource.ON_DEVICE)
        val (vm, job) = createViewModel()

        // Confident on-device: cloud untouched, no quota.
        vm.onIntent(AssistantUiIntent.SendMessage("giúp"))
        advanceUntilIdle()
        assertEquals(QuotaState(), prefs.quota)

        // Low confidence, cloud unavailable: no quota.
        onDevice.result = ProviderResult.Success(AssistantIntent.Help, 0.2f, IntentSource.ON_DEVICE)
        cloud.result = ProviderResult.Unavailable(UnavailableReason.DISABLED)
        vm.onIntent(AssistantUiIntent.SendMessage("mơ hồ"))
        advanceUntilIdle()
        assertEquals(1, cloud.calls)
        assertEquals(QuotaState(), prefs.quota)

        // Cloud answers: one request counted.
        cloud.result = ProviderResult.Success(AssistantIntent.Help, 0.9f, IntentSource.CLOUD)
        vm.onIntent(AssistantUiIntent.SendMessage("mơ hồ nữa"))
        advanceUntilIdle()
        assertEquals(QuotaState("2026-11-28", 1), prefs.quota)
        job.cancel()
    }

    @Test
    fun `exhausted quota skips cloud`() = runTest(dispatcher) {
        prefs.consent.value = true
        prefs.quota = QuotaState("2026-11-28", 20)
        onDevice.result = ProviderResult.Success(AssistantIntent.Help, 0.2f, IntentSource.ON_DEVICE)
        val (vm, job) = createViewModel()
        vm.onIntent(AssistantUiIntent.SendMessage("mơ hồ"))
        advanceUntilIdle()
        assertEquals(0, cloud.calls)
        assertEquals(IntentSource.ON_DEVICE, vm.uiState.value.messages.last().source)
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

    private class FakeProvider(override val source: IntentSource) : AiProvider {
        var result: ProviderResult = ProviderResult.Unavailable(UnavailableReason.DISABLED)
        var calls = 0
        var lastContext: ParseContext? = null
        override suspend fun parse(text: String, context: ParseContext): ProviderResult {
            calls++
            lastContext = context
            return result
        }
    }

    private class FakeAnswerEngine : AnswerEngine {
        override fun answer(
            intent: AssistantIntent,
            transactions: List<Transaction>,
            categories: List<Category>,
            nowEpochMillis: Long,
            zoneId: ZoneId,
            formatMoney: (Long) -> String,
        ): AssistantAnswer = AssistantAnswer(
            text = "answer:${intent::class.simpleName}",
            cards = listOf(AnswerCard.Summary(amount = 0, category = "Tổng chi", period = "Tháng này", transactionCount = 0)),
        )
    }

    private class FakeTransactionRepository(categories: List<Category>) : TransactionRepository, TransactionEditor {
        val added = mutableListOf<Transaction>()
        private val categoriesFlow = MutableStateFlow(categories)
        private val transactions = MutableStateFlow<List<Transaction>>(emptyList())
        val rows get() = transactions.value
        override fun observeTransactions(): Flow<List<Transaction>> = transactions
        override fun observeCategories(): Flow<List<Category>> = categoriesFlow
        override suspend fun addTransaction(transaction: Transaction): Long {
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
        override val cloudConsent = MutableStateFlow<Boolean?>(null)
        val consent get() = cloudConsent
        var quota = QuotaState()
        val reports = mutableListOf<ReportedMessage>()
        override suspend fun setCloudConsent(granted: Boolean) {
            cloudConsent.value = granted
        }
        override suspend fun quotaState(): QuotaState = quota
        override suspend fun saveQuotaState(state: QuotaState) {
            quota = state
        }
        override suspend fun addReport(report: ReportedMessage) {
            reports += report
        }
        override suspend fun reports(): List<ReportedMessage> = reports
    }

    // endregion
}
