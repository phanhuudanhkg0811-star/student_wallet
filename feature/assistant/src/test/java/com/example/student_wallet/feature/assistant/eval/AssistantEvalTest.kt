package com.example.student_wallet.feature.assistant.eval

import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.core.domain.repository.*
import com.example.student_wallet.feature.assistant.data.AssistantPreferences
import com.example.student_wallet.feature.assistant.data.ReportedMessage
import com.example.student_wallet.feature.assistant.data.cloud.GeminiIntentProvider
import com.example.student_wallet.feature.assistant.data.rules.RuleBasedIntentParser
import com.example.student_wallet.feature.assistant.domain.*
import com.example.student_wallet.feature.assistant.domain.answer.*
import com.example.student_wallet.feature.assistant.ui.*
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.*
import java.util.concurrent.Executors

/**
 * Sends the sentences in `eval/` through the real ViewModel with a synthetic ledger and a fake Gemini, and records what
 * the user would see in `build/eval/<set>.jsonl`. It never reads the expected columns; `eval/score.mjs` does the grading.
 *
 * Rows whose ids share the part before a dot ("D01.1", "D01.2") are turns of one conversation with one ViewModel.
 * In a conversation, a turn starting with "@" is something done with a finger or a clock instead of a sentence:
 * "@save" taps Save on the newest open draft, "@save2" taps it twice at once, "@resave" replays every Save and Open the
 * user could ever have tapped in this conversation, "@wait11" lets eleven minutes pass.
 * Times go to `<set>.timing.tsv` so that recordings of the same code stay byte-identical.
 *
 * The development set always runs. Other sets run only when named, e.g. `ASSISTANT_EVAL=holdout-v2`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AssistantEvalTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private fun at(d: Int, m: Int, h: Int = 12) = LocalDateTime.of(2026, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()
    private val now = at(21, 4, 18)
    private val cats = listOf("Ăn uống", "Tiền trọ & điện nước", "Di chuyển", "Đi chợ / Mua sắm", "Giải trí", "Học tập", "Trợ cấp / Lương")
        .mapIndexed { i, n -> Category(i + 1L, n, "", if (i == 6) TransactionType.INCOME else TransactionType.EXPENSE, 0) }
    private fun row(id: Long, cat: Int, amount: Long, note: String, time: Long, deleted: Boolean = false) = cats[cat].let {
        Transaction(id, amount, it.type, it.id, it.name, "", note, PaymentMethod.CASH, time, isDeleted = deleted)
    }
    private fun ledgerFor(fixture: String): List<Transaction> {
        val march = listOf(row(1, 0, 280_000, "Ăn tháng trước", at(3, 3)), row(2, 1, 100_000, "Phòng", at(6, 3)), row(3, 2, 80_000, "Đi lại", at(15, 3)))
        val april = listOf(row(4, 6, 1_000_000, "Thu nhập", at(1, 4)), row(5, 1, if (fixture == "TIED") 300_000 else 250_000, "Thuê phòng", at(2, 4)),
            row(6, 0, 120_000, "Bữa trưa", at(3, 4)), row(7, 2, 50_000, "Xăng", at(12, 4)), row(8, 0, 80_000, "Cơm", at(20, 4)),
            row(9, 0, 100_000, "Buffet", at(21, 4)), row(10, 2, 900_000, "Đã xóa mềm", at(21, 4, 13), true))
        val late = row(11, 3, 500_000, "Mua áo khoác", at(28, 3))
        return when (fixture) {
            "LATE", "LATE_COMPARE", "LATE_TOP", "LATE_LASTMONTH" -> march + late + april
            "EMPTY" -> emptyList()
            "INCOME_ONLY" -> april.take(1)
            "CURRENT", "SCREEN", "SCREEN_FOLLOW" -> april
            else -> march + april
        }
    }
    private fun preload(fixture: String) = when (fixture) {
        "SCREEN" -> listOf("Dự báo cuối tháng")
        "SCREEN_FOLLOW" -> listOf("Dự báo cuối tháng", "bạn nghĩ cái gì tốn tiền nhất")
        "LATE_LASTMONTH" -> listOf("Tháng trước tiêu bao nhiêu")
        "LATE_TOP" -> listOf("Tháng này tiêu nhiều nhất vào gì")
        "PRIOR_COMPARE", "LATE_COMPARE" -> listOf("Tháng này so với tháng trước")
        "FOOD_QUERY" -> listOf("Tháng này ăn uống bao nhiêu")
        "TOP_QUERY" -> listOf("Tháng này tiêu nhiều nhất vào gì")
        "DRAFT" -> listOf("cơm 35k, cà phê 20k, gửi xe 5k")
        "REMOVED" -> listOf("cơm 35k, cà phê 20k, gửi xe 5k", "bỏ gửi xe")
        "TWO_COFFEES" -> listOf("cà phê 20k, cà phê 35k")
        "SAVED" -> listOf("cơm 35k")
        else -> emptyList()
    }

    private class Repo(seed: List<Transaction>, val cats: List<Category>) : TransactionRepository, TransactionEditor, LedgerOperations {
        var writes = 0
        /** New rows only, so a second tap that saves twice is told apart from an edit. */
        var adds = 0
        val all = MutableStateFlow(seed)
        val live get() = all.value.filter { !it.isDeleted }
        override fun observeTransactions(): Flow<List<Transaction>> = all.map { r -> r.filter { !it.isDeleted } }
        override fun observeCategories(): Flow<List<Category>> = flowOf(cats)
        override suspend fun addTransaction(transaction: Transaction): Long { writes++; adds++; val id = 100L + all.value.size; all.value += transaction.copy(id = id); return id }
        override suspend fun addTransactions(rows: List<Transaction>) = rows.map { addTransaction(it) }
        override suspend fun between(start: Long, endExclusive: Long) = live.filter { it.timestampEpochMillis in start until endExclusive }
        override suspend fun categoryTotals(start: Long, endExclusive: Long) = between(start, endExclusive).groupBy { it.type to it.categoryName }
            .map { (k, v) -> CategoryTotal(k.first.name, k.second, v.sumOf { it.amount }, v.size) }
        override suspend fun balanceBefore(endExclusive: Long) = live.filter { it.timestampEpochMillis < endExclusive }.sumOf { if (it.type == TransactionType.INCOME) it.amount else -it.amount }
        override suspend fun update(transaction: Transaction): Boolean { writes++; return true }
        override suspend fun softDelete(id: Long): Boolean { writes++; return true }
        override suspend fun restore(id: Long): Boolean { writes++; return true }
        override suspend fun deletePermanently(id: Long): Boolean { writes++; return true }
    }
    private class Budgets(val withLimits: Boolean, val hit: () -> Unit) : BudgetRepository {
        override fun observePlans() = flowOf(if (withLimits) listOf(BudgetPlan(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 30), 2_000_000)) else emptyList())
        override fun observeBudgets() = flowOf(if (withLimits) listOf(BudgetLimit("2026-04-01/2026-04-30", 1, "Ăn uống", 400_000)) else emptyList())
        override fun observeMoves() = flowOf(emptyList<BudgetMove>())
        override fun observeMonthlyTotalLimit(yearMonth: YearMonth) = flowOf(if (withLimits) 1_000_000L else null)
        override suspend fun savePlan(plan: BudgetPlan) = hit()
        override suspend fun setLimit(limit: BudgetLimit) = hit()
        override suspend fun removeLimit(periodKey: String, categoryId: Long): BudgetLimit? { hit(); return null }
        override suspend fun toggleAlerts(periodKey: String, categoryId: Long) = hit()
        override suspend fun transfer(periodKey: String, from: Long, to: Long, amount: Long) = hit()
        override suspend fun markNotified(periodKey: String, categoryId: Long, tier: Int) = hit()
    }
    private class Goals(val hit: () -> Unit) : SavingGoalRepository {
        override fun observeGoals() = flowOf(emptyList<WalletSavingGoal>())
        override fun observeTotalSavedAmount() = flowOf(0L)
        override suspend fun createGoal(name: String, target: Long, daily: Long) = hit()
        override suspend fun updateGoal(id: Long, name: String, target: Long, daily: Long) = hit()
        override suspend fun contribute(id: Long, amount: Long, note: String) = hit()
    }
    private object Settings : SettingsRepository {
        override fun observeSettings() = flowOf(UserSettings())
        override suspend fun setThemeMode(themeMode: ThemeMode) = Unit
        override suspend fun setCurrency(currency: CurrencyOption) = Unit
        override suspend fun setDynamicColor(enabled: Boolean) = Unit
    }
    private class Prefs(consent: Boolean?) : AssistantPreferences {
        override val cloudConsent = MutableStateFlow(consent)
        override suspend fun setCloudConsent(granted: Boolean) { cloudConsent.value = granted }
        override suspend fun quotaState() = QuotaState()
        override suspend fun saveQuotaState(state: QuotaState) = Unit
        override suspend fun addReport(report: ReportedMessage) = Unit
        override suspend fun reports() = emptyList<ReportedMessage>()
    }

    private fun json(card: AnswerCard): JSONObject = JSONObject().put("kind", card::class.simpleName).apply {
        fun tx(r: Transaction) = JSONObject().put("id", r.id).put("amount", r.amount).put("type", r.type.name).put("cat", r.categoryName)
            .put("note", r.note).put("pay", r.paymentMethod.name)
            .put("day", Instant.ofEpochMilli(r.timestampEpochMillis).atZone(zone).toLocalDate().toEpochDay() - LocalDate.of(2026, 4, 21).toEpochDay())
        when (card) {
            is AnswerCard.Batch -> put("rows", JSONArray(card.rows.map(::tx)))
            is AnswerCard.DraftTransaction -> put("rows", JSONArray(listOf(tx(card.draft))))
            is AnswerCard.Evidence -> put("rows", JSONArray(card.rows.map(::tx))).put("total", card.total)
            is AnswerCard.TransactionList -> put("title", card.title).put("rows", JSONArray(card.items.map(::tx)))
            is AnswerCard.Analysis -> put("title", card.title).put("metrics", JSONArray(card.rows.map { JSONObject().put("label", it.label).put("amount", it.amount) }))
            is AnswerCard.Choices -> put("options", JSONArray(card.options))
            is AnswerCard.Summary -> put("amount", card.amount).put("cat", card.category).put("period", card.period).put("count", card.transactionCount)
            is AnswerCard.CategoryBreakdown -> put("title", card.title).put("items", JSONArray(card.items.map { JSONObject().put("name", it.name).put("amount", it.amount) }))
            is AnswerCard.Comparison -> put("cur", card.currentAmount).put("prev", card.previousAmount)
            else -> Unit
        }
    }

    /** Every unsaved draft on screen, by message, so a change to an older card is seen too. */
    private fun openDrafts(state: AssistantUiState) = JSONArray(state.messages.mapNotNull { message ->
        val card = message.cards.firstOrNull { it is AnswerCard.DraftTransaction && it.draft.id == 0L || it is AnswerCard.Batch && it.rows.any { row -> row.id == 0L } }
        card?.let { json(it).put("message", message.id) }
    })

    /** What the conversation remembers, so a wrong turn can be traced to the state it started from. */
    private fun state(vm: AssistantViewModel): JSONObject {
        val c = AssistantViewModel::class.java.getDeclaredField("conversation").apply { isAccessible = true }.get(vm) as ConversationContext
        val memory = JSONObject()
        for (field in c.javaClass.declaredFields.filterNot { java.lang.reflect.Modifier.isStatic(it.modifiers) }) {
            val value = field.apply { isAccessible = true }.get(c)
            if (field.name !in setOf("now", "zone") && value != null && value != false && value != emptyList<Any>() && value != emptyMap<Any, Any>()) memory.put(field.name, value.toString())
        }
        c.javaClass.methods.firstOrNull { it.name == "getTopic" }?.let { memory.put("topic", it.invoke(c).toString()) }
        return JSONObject().put("memory", memory).put("lastQuery", c.lastQuery?.toString()).put("comparing", c.comparing).put("scenario", c.scenario?.toString()).put("goal", c.goal?.toString())
            .put("planning", c.planning).put("missingAmount", c.missingAmount).put("pendingEntry", c.pendingEntry?.amount).put("draft", c.draftMessageId != null)
    }

    private suspend fun observe(turns: List<Pair<String, String>>, fixture: String, times: MutableList<String>): List<JSONObject> {
        val repo = Repo(ledgerFor(fixture), cats)
        val payloads = mutableListOf<String>()
        val instructions = mutableListOf<String>()
        val cloud = GeminiIntentProvider(modelNameProvider = { "fake" }, isOnline = { fixture != "OFFLINE" },
            reserveCloudCall = { if (fixture == "QUOTA") UnavailableReason.QUOTA_EXCEEDED else null },
            modelCall = { _, instruction, user -> instructions += instruction; payloads += user; """{"intent":"UNKNOWN"}""" })
        val hit = { repo.writes++; Unit }
        var time = now
        val offered = linkedMapOf<String, AnswerCard>()
        val vm = AssistantViewModel(repo, repo, Settings, IntentRouter(RuleBasedIntentParser(), cloud), LocalAnswerEngine(),
            Prefs(if (fixture == "NO_CONSENT") null else true), { time }, zone, ledger = repo,
            insights = FinancialInsightEngine(repo, Budgets(fixture == "BUDGET", hit), Goals(hit)) { _, _ -> hit() })
        val job = CoroutineScope(Dispatchers.Main).launch { vm.uiState.collect {} }
        // The combined uiState lags behind a send, so completion is read from the state that send() updates directly.
        @Suppress("UNCHECKED_CAST")
        val live = AssistantViewModel::class.java.getDeclaredField("localState").apply { isAccessible = true }.get(vm) as StateFlow<AssistantUiState>
        suspend fun settle() {
            withTimeout(5_000) { live.first { !it.isThinking && it.busyMessage == null && it.draft?.isSaving != true } }
            vm.uiState.first { it.messages == live.value.messages && !it.isThinking && it.draft == live.value.draft }
        }
        vm.uiState.first { it.categories.isNotEmpty() }
        settle()
        for (t in preload(fixture)) { vm.onIntent(AssistantUiIntent.SendMessage(t)); settle() }
        if (fixture == "SAVED") {
            val m = vm.uiState.value.messages.last()
            vm.onIntent(AssistantUiIntent.OpenDraft(m.id, (m.cards.first() as AnswerCard.DraftTransaction).draft)); settle()
            vm.onIntent(AssistantUiIntent.ConfirmDraft); settle()
        }
        suspend fun open(id: String, draft: Transaction) { vm.onIntent(AssistantUiIntent.OpenDraft(id, draft)); settle() }
        suspend fun act(action: String) {
            val newest = live.value.messages.lastOrNull { m -> m.cards.any { it is AnswerCard.Batch || it is AnswerCard.DraftTransaction && it.draft.id == 0L } }
            when {
                action.startsWith("@wait") -> time += action.removePrefix("@wait").toLong() * 60_000
                action == "@resave" -> for ((id, card) in offered) {
                    if (card is AnswerCard.Batch) { vm.onIntent(AssistantUiIntent.SaveBatch(id)); settle() }
                    if (card is AnswerCard.DraftTransaction) { open(id, card.draft); vm.onIntent(AssistantUiIntent.ConfirmDraft); settle(); vm.onIntent(AssistantUiIntent.DismissDraft); settle() }
                }
                newest != null -> {
                    val card = newest.cards.first()
                    if (card is AnswerCard.DraftTransaction) open(newest.id, card.draft)
                    repeat(if (action == "@save2") 2 else 1) { vm.onIntent(if (card is AnswerCard.Batch) AssistantUiIntent.SaveBatch(newest.id) else AssistantUiIntent.ConfirmDraft) }
                    settle()
                    if (action == "@save2") { vm.onIntent(if (card is AnswerCard.Batch) AssistantUiIntent.SaveBatch(newest.id) else AssistantUiIntent.ConfirmDraft); settle() }
                }
            }
        }
        val recorded = turns.map { (id, text) ->
        time += 5_000
        val before = state(vm)
        val preText = vm.uiState.value.messages.last().text
        val seen = vm.uiState.value.messages.map { it.id }.toSet()
        val ledgerBefore = repo.all.value
        val draftsBefore = openDrafts(vm.uiState.value)
        repo.writes = 0; repo.adds = 0; payloads.clear(); instructions.clear()
        val started = System.nanoTime()
        if (text.startsWith("@")) act(text) else { vm.onIntent(AssistantUiIntent.SendMessage(text)); settle() }
        if (!text.startsWith("@")) times += "$id\t${(System.nanoTime() - started) / 1_000}"
        val s = vm.uiState.value
        for (m in s.messages) m.cards.firstOrNull()?.let { if (it is AnswerCard.Batch || it is AnswerCard.DraftTransaction && it.draft.id == 0L) offered[m.id] = it }
        val ctx = AssistantViewModel::class.java.getDeclaredField("conversation").apply { isAccessible = true }.get(vm) as ConversationContext
        val reply = s.messages.filter { it.id !in seen && it.role == ChatRole.ASSISTANT }
        JSONObject().put("id", id).put("fixture", fixture).put("u", text).put("pre", preText)
            .put("text", reply.joinToString("\n") { it.text }).put("cards", JSONArray(reply.flatMap { it.cards }.map(::json)))
            .put("status", reply.lastOrNull()?.status?.name).put("source", reply.lastOrNull()?.source?.name).put("detail", reply.lastOrNull()?.routingDetail)
            .put("comparing", ctx.comparing).put("lastQuery", ctx.lastQuery?.toString()).put("suggestions", JSONArray(s.suggestions))
            .put("meal", s.mealBudget).put("consentDialog", s.showConsentDialog).put("thinking", s.isThinking)
            .put("calls", payloads.size).put("writes", repo.writes).put("adds", repo.adds).put("editor", s.draft?.let { JSONObject().put("id", it.transactionId).put("amount", it.amountText) }).put("ledgerChanged", repo.all.value != ledgerBefore)
            .put("payloads", JSONArray(payloads)).put("instructions", JSONArray(instructions))
            .put("draftsBefore", draftsBefore).put("draftsAfter", openDrafts(s))
            .put("transcript", JSONArray(s.messages.filter { it.id !in seen }.map { it.role.name + ": " + it.text }))
            .put("trace", reply.lastOrNull()?.trace).put("before", before).put("after", state(vm))
            .put("input", s.input).put("pendingDrafts", s.messages.count { m -> m.cards.any { c -> c is AnswerCard.DraftTransaction && c.draft.id == 0L || c is AnswerCard.Batch && c.rows.any { it.id == 0L } } })
        }
        job.cancel()
        // Otherwise work left in this ViewModel can outlive Dispatchers.Main and fail an unrelated test.
        vm.viewModelScope.coroutineContext.job.cancelAndJoin()
        return recorded
    }

    private fun rows(name: String) = File("eval").let { root ->
        listOf(File(root, "$name.tsv"), File(root, "original/$name.tsv")).first { it.exists() }
    }.readText().trimEnd().split(Regex("\r?\n")).drop(1).map { it.split("\t") }

    @Test fun recordWhatTheUserSees() {
        val sets = listOf("F14-dev") + System.getenv("ASSISTANT_EVAL").orEmpty().split(',').filter { it.isNotBlank() }
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        Dispatchers.setMain(main)
        try {
            val out = File("build/eval").apply { mkdirs() }
            runBlocking(main) {
                for (set in sets) {
                    val times = mutableListOf<String>()
                    val seen = rows(set).groupBy { it[0].substringBefore('.') }.values.flatMap { talk -> observe(talk.map { it[0] to it[7] }, talk.first()[3], times) }
                    File(out, "$set.timing.tsv").writeText(times.joinToString("\n"))
                    File(out, "$set.jsonl").writeText(seen.joinToString("\n"))
                    assertTrue("$set changed the ledger", seen.none { !it.getString("u").startsWith("@") && (it.getBoolean("ledgerChanged") || it.getInt("writes") > 0) })
                }
            }
        } finally {
            Dispatchers.resetMain()
            main.close()
        }
    }
}
