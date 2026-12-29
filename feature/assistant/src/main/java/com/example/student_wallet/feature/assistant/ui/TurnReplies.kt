package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.repository.LedgerOperations
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.domain.AdviceTool
import com.example.student_wallet.feature.assistant.domain.AnalysisKind
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AnswerEngine
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.Cancelled
import com.example.student_wallet.feature.assistant.domain.CloudAccess
import com.example.student_wallet.feature.assistant.domain.FinancialInsightEngine
import com.example.student_wallet.feature.assistant.domain.Hold
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.RouteResult
import com.example.student_wallet.feature.assistant.domain.RowReference
import com.example.student_wallet.feature.assistant.domain.ScenarioMath
import com.example.student_wallet.feature.assistant.domain.Turn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** Carries out what a sentence was understood to mean and words the reply. */
internal class TurnReplies(
    private val session: ChatSession,
    private val drafts: DraftActions,
    private val editor: DraftEditor,
    private val transactionRepository: TransactionRepository,
    private val settingsRepository: SettingsRepository,
    private val router: IntentRouter,
    answerEngine: AnswerEngine,
    private val ledger: LedgerOperations?,
    private val insights: FinancialInsightEngine?,
    allowanceStrings: AllowanceStrings = DefaultAllowanceStrings,
) {
    private val ledgerRunner = AssistantLedgerAnswerRunner(
        transactionRepository, settingsRepository, answerEngine, ledger, insights, session.zoneId, allowanceStrings,
    )

    /** The days without an entry are pointed out once in a chat, not under every figure. */
    var gapNoted = false

    fun describe(turn: Turn): String = when (turn) {
        is Turn.Query -> turn.intent::class.simpleName.orEmpty()
        is Turn.Analysis -> turn.kind.name
        else -> turn::class.simpleName.orEmpty()
    }

    /** A draft without a category gets one-tap choices; it is never sent to Gemini just to guess one. */
    fun askForCategory(answer: AssistantAnswer, categories: List<Category>): AssistantAnswer {
        val rows = when (val card = answer.cards.firstOrNull()) {
            is AnswerCard.DraftTransaction -> listOf(card.draft)
            is AnswerCard.Batch -> card.rows
            else -> return answer
        }
        val open = rows.withIndex().filter { it.value.categoryId == 0L }
        if (open.isEmpty()) return answer
        val row = open.first()
        val question = when {
            rows.size == 1 -> "Mình chưa rõ danh mục. Bạn chọn danh mục rồi kiểm tra trước khi lưu nhé."
            open.size == 1 -> "Mình tìm thấy ${rows.size} khoản, khoản ${row.index + 1} chưa rõ danh mục. Bạn chọn danh mục cho khoản đó nhé."
            else -> "Mình tìm thấy ${rows.size} khoản, ${open.size} khoản chưa rõ danh mục. Bạn chạm từng dòng để chọn nhé."
        }
        val names = categories.filter { it.id > 0 && it.type == row.value.type }.map { it.name }.take(6)
        val choices = if (open.size == 1 && names.isNotEmpty()) listOf(AnswerCard.Choices(names)) else emptyList()
        return answer.copy(text = question, cards = answer.cards + choices, status = ReplyStatus.ASKED)
    }

    suspend fun handle(
        turn: Turn, categories: List<Category>, now: Long,
        route: RouteResult = RouteResult(AssistantIntent.Help, IntentSource.ON_DEVICE),
        said: String,
    ) {
        val currency = settingsRepository.observeSettings().first().currency
        val money = { amount: Long -> MoneyFormatter.format(amount, currency) }
        session.append(noteGap(reply(turn, categories, now, route, said, money)), route)
    }

    /** A total up to today says less when nothing was written down for days. Only the user knows whether something is missing. */
    suspend fun noteGap(answer: AssistantAnswer): AssistantAnswer {
        val total = answer.facts.any { it.id == "total" || it.id == "expense" || it.id == "top_category" }
        val period = session.conversation.period
        if (gapNoted || !total || answer.status != ReplyStatus.ANSWERED || ledger == null || !(period == Period.ThisWeek || period == Period.ThisMonth || period is Period.LastNDays)) return answer
        val now = session.clock()
        val last = ledger.between(now - GAP_LOOKBACK, now).filterNot { it.isDeleted }.maxOfOrNull { it.timestampEpochMillis }
        val days = FinancialInsightEngine.idleDays(last, now, session.zoneId)
        if (days < GAP_DAYS) return answer
        gapNoted = true
        return answer.copy(text = "${answer.text} $days ngày gần đây chưa ghi khoản nào nên số này có thể thiếu.")
    }

    private suspend fun reply(turn: Turn, categories: List<Category>, now: Long, route: RouteResult, said: String, money: (Long) -> String): AssistantAnswer {
        val changesDraft = turn is Turn.Edit || turn is Turn.Revised || turn is Turn.Append || turn == Turn.Undo || turn is Turn.UndoSteps
        if (changesDraft && session.conversation.stale) {
            session.conversation = session.conversation.copy(stale = false, draftFocus = true).held(if (turn is Turn.Revised && turn.rows.size < session.pendingRows().size) Hold.REMOVE else Hold.CHANGE)
            return AssistantAnswer("Nháp ${session.pendingRows().size} khoản này đã để hơn 10 phút nên mình chưa đổi gì. Nếu vẫn muốn sửa nháp này, bạn nhắn lại nhé.", status = ReplyStatus.ASKED)
        }
        return when (turn) {
            is Turn.Reasoned -> {
                val goal = session.conversation.goal
                session.remember(session.conversation.after(turn))
                kotlinx.coroutines.withContext(session.computeDispatcher) { requireNotNull(insights).reason(turn.question, now, session.zoneId, goal, money) }
            }
            is Turn.Rethink -> error("Handled before")
            is Turn.Cancel -> cancel(turn, categories, now, route, money)
            is Turn.Resume -> {
                session.remember(turn.context.copy(draftMessageId = session.conversation.draftMessageId))
                reply(turn.again, categories, now, route, said, money)
            }
            Turn.Redraft -> {
                val rows = session.conversation.cancelled
                session.remember(session.conversation.dropped().copy(cancelled = emptyList()))
                askForCategory(AssistantAnswer("Mình đã soạn lại nháp. Bạn kiểm tra trước khi lưu nhé.", listOfNotNull(draftCardFor(rows))), categories)
            }
            is Turn.OpenSaved -> openSaved(turn.ids)
            is Turn.Unclear -> {
                session.remember(session.conversation.held(turn.hold).copy(draftFocus = true, unfinished = null, awaiting = null))
                AssistantAnswer(drafts.holdText(turn.hold, session.pendingRows()), status = ReplyStatus.ASKED)
            }
            Turn.Keep -> {
                session.remember(session.conversation.copy(draftFocus = true, unfinished = null, awaiting = null, stale = false, holds = session.conversation.holds - session.conversation.draftMessageId.orEmpty()))
                AssistantAnswer("Mình giữ nguyên nháp ${session.pendingRows().size} khoản: ${RowReference.list(session.pendingRows(), money)}. Bạn bấm Lưu trên thẻ khi đã đúng.", status = ReplyStatus.ASKED)
            }
            is Turn.Query -> {
                session.remember(session.conversation.after(turn))
                buildAnswer(turn.intent, categories, now)
            }
            is Turn.Question -> {
                session.remember(session.conversation.after(turn))
                val estimate = if (turn.context.planning && turn.context.income == null) {
                    insights?.suggestedIncome(now, session.zoneId)
                } else null
                val question = if (estimate == null) turn.text else
                    turn.text + " Trung bình ${estimate.second} tháng có thu gần đây là ${money(estimate.first)}."
                val options = buildList {
                    addAll(turn.options)
                    if (estimate != null) add("Thu nhập ${estimate.first}đ")
                    if (turn.context.planning && turn.context.income != null) add("0")
                    if (turn.context.missingAmount != null || turn.context.planning) add("Hủy")
                }
                AssistantAnswer(question, if (options.isEmpty()) emptyList() else listOf(AnswerCard.Choices(options)), ReplyStatus.ASKED)
            }
            is Turn.Reply -> {
                // A refusal or a digression settles nothing, so what was being asked still stands.
                session.remember(session.conversation.copy(pendingEntry = null))
                AssistantAnswer(turn.text, status = turn.status)
            }
            is Turn.Drafts -> {
                val rows = turn.entries.rows.map { toDraftTransaction(it, categories, now, session.zoneId) }
                if (session.conversation.appending && session.pendingRows().isNotEmpty()) return revise(Turn.Append(turn.entries.rows), session.pendingRows() + rows, session.pendingRows(), said)
                session.remember(session.conversation.left())
                val result = requireNotNull(draftCardFor(rows))
                val prompt = if (rows.size == 1) "Bạn kiểm tra khoản này nhé." else "Mình tìm thấy ${rows.size} khoản. Chạm từng dòng để chỉnh."
                askForCategory(AssistantAnswer(turn.entries.explanation ?: prompt, listOf(result)), categories)
            }
            is Turn.Edit, is Turn.Revised, is Turn.Append, Turn.Undo, is Turn.UndoSteps -> {
                val before = session.pendingRows()
                val rows = when (turn) {
                    is Turn.Edit -> before.toMutableList().also { it[turn.index] = turn.row }
                    is Turn.Revised -> turn.rows
                    is Turn.Append -> before + turn.rows.map { toDraftTransaction(it, categories, now, session.zoneId) }
                    is Turn.UndoSteps -> session.conversation.undo.let { it.getOrNull((it.size - turn.count).coerceAtLeast(0)) }
                    else -> session.conversation.undo.lastOrNull()
                }
                if (rows == null) {
                    AssistantAnswer("Không còn thao tác sửa nháp để hoàn tác.")
                } else {
                    revise(turn, rows, before, said)
                }
            }
            is Turn.Goal -> {
                session.remember(session.conversation.after(turn))
                val reading = if (turn.missing != null) null else kotlinx.coroutines.withContext(session.computeDispatcher) {
                    insights?.evidence(listOf(AdviceTool.SAVING_GOAL), Period.ThisMonth, now, session.zoneId, turn)?.reading
                }
                ScenarioMath.goal(turn, money).let { it.copy(text = it.text + ScenarioMath.goalRoom(turn, reading?.usualLeft, reading?.monthsSeen ?: 0, money)) }
            }
            is Turn.Analysis, is Turn.Plan, Turn.Recurring, is Turn.Scenario -> {
                session.remember(session.conversation.after(turn))
                if (turn is Turn.Analysis && turn.kind == AnalysisKind.ALLOWANCE && turn.category == null) {
                    val handled = if (turn.afterRecurringBills) {
                        ledgerRunner.allowanceAfterBills(now, money, session.places, session.dailySafe, session.dailySafeAfterBills)
                    } else {
                        ledgerRunner.allowance(turn, now, money, session.places, session.dailySafe)
                    }
                    handled?.let { return it }
                }
                kotlinx.coroutines.withContext(session.computeDispatcher) {
                    requireNotNull(insights).answer(turn, categories, now, session.zoneId, money)
                }
            }
        }
    }

    private suspend fun cancel(turn: Turn.Cancel, categories: List<Category>, now: Long, route: RouteResult, money: (Long) -> String): AssistantAnswer {
        val before = session.conversation
        val text = when (turn.what) {
            Cancelled.DRAFT -> drafts.dropDrafts(if (turn.all) session.openDrafts() else listOfNotNull(before.draftMessageId), money).text
            Cancelled.ENTRY -> {
                session.remember(before.dropped().copy(draftFocus = before.appending))
                val what = before.missingAmount?.let { "“$it”" } ?: before.pendingEntry?.let { "khoản ${money(it.amount)}" }.orEmpty()
                "Đã bỏ $what, chưa ghi gì vào sổ."
            }
            Cancelled.GOAL -> {
                session.remember(before.dropped())
                "Đã dừng mục tiêu ${before.goal?.name.orEmpty()}".trimEnd() + "." + session.pendingRows().size.let { if (it > 0) " Nháp $it khoản vẫn giữ." else "" }
            }
            Cancelled.PLAN -> { session.remember(before.dropped()); "Đã dừng lập kế hoạch, chưa thay đổi ngân sách nào." }
            Cancelled.QUESTION -> { session.remember(before.left()); "Đã dừng câu vừa hỏi. Sổ không thay đổi." }
            Cancelled.EVERYTHING -> {
                session.remember(before.screen().copy(cancelled = emptyList()))
                "Mình bắt đầu lại nhé." + session.pendingRows().size.let { if (it > 0) " Nháp $it khoản trên màn hình vẫn giữ." else "" }
            }
            Cancelled.NOTHING -> if (before.savedIds.isNotEmpty()) "Khoản vừa lưu vẫn nằm trong sổ. Muốn xóa, bạn mở tab Giao dịch nhé." else "Hiện không có nháp hay mục tiêu nào đang mở để hủy."
        }
        if (turn.rest == null) return AssistantAnswer(text)
        // The rest of the sentence is a request of its own and is answered in the same reply.
        val next = turn.then?.let { reply(it, categories, now, route, turn.rest, money) }
            ?: askForCategory(buildAnswer(router.route(turn.rest, ParseContext(categoryNames = categories.map { it.name }, nowEpochMillis = now, zoneId = session.zoneId)) { CloudAccess.LOCAL_ONLY }.intent
                .also { session.remember(session.conversation.after(it)) }, categories, now), categories)
        return next.copy(text = "${text.substringBefore(". ")}. ${next.text}")
    }

    /** Text and any cards for a change to the draft; the old card gives way to a new one below it. */
    private fun revise(turn: Turn, rows: List<Transaction>, before: List<Transaction>, said: String): AssistantAnswer {
        val previousId = session.conversation.draftMessageId
        val outcome = computeDraftRevision(session.conversation, turn, rows, before, said, MAX_UNDO)
        session.carriedHold = outcome.carriedHold
        session.conversation = outcome.nextConversation
        session.state.update { state ->
            state.copy(
                canUndo = outcome.nextConversation.canUndo,
                messages = state.messages.map { message ->
                    if (message.id == previousId) message.copy(cards = emptyList(), text = "Đã cập nhật ở dưới.")
                    else message
                },
            )
        }
        return outcome.answer
    }

    private suspend fun openSaved(ids: List<Long>): AssistantAnswer {
        val shown = session.state.value.messages.flatMap { it.cards }.flatMap { card -> when (card) { is AnswerCard.DraftTransaction -> listOf(card.draft); is AnswerCard.TransactionList -> card.items; else -> emptyList() } }.associateBy { it.id }
        // After a restore the same id can be someone else's entry. An edited one still shares its price, note or time.
        val active = ledger?.findActiveByIds(ids)
            ?: transactionRepository.observeTransactions().first().filter { it.id in ids && !it.isDeleted }
        val rows = active.filter { row ->
            shown[row.id].let { it != null && (it.amount == row.amount || it.note == row.note || it.timestampEpochMillis == row.timestampEpochMillis) }
        }
        val message = session.state.value.messages.lastOrNull { m -> m.cards.any { it is AnswerCard.DraftTransaction && it.draft.id in ids || it is AnswerCard.TransactionList && it.items.any { row -> row.id in ids } } }
        return when {
            rows.isEmpty() -> AssistantAnswer("Khoản đó không còn trong sổ.", status = ReplyStatus.NO_DATA)
            rows.size > 1 || message == null -> AssistantAnswer("Bạn vừa lưu ${rows.size} khoản. Chạm vào khoản cần mở trên thẻ “Đã ghi vào sổ”, hoặc xem ở tab Giao dịch.", status = ReplyStatus.ASKED)
            else -> {
                val editor = editor.editorState(message.id, rows.single())
                session.state.update { it.copy(draft = editor) }
                AssistantAnswer("Mình mở lại khoản vừa lưu. Đổi xong bạn bấm Lưu, hoặc xem ở tab Giao dịch.")
            }
        }
    }

    suspend fun buildAnswer(intent: AssistantIntent, categories: List<Category>, now: Long): AssistantAnswer =
        ledgerRunner.buildAnswer(intent, categories, now, session.currency)

    private companion object {
        const val GAP_DAYS = 3
        const val GAP_LOOKBACK = 60L * 86_400_000
    }
}
