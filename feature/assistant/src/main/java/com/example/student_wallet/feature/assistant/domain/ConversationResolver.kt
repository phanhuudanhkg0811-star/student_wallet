package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.data.rules.*
import com.example.student_wallet.feature.assistant.domain.AssistantIntent.*

internal sealed interface Turn {
    data class Query(val intent: AssistantIntent) : Turn
    data class Question(val text: String, val context: ConversationContext = ConversationContext(), val options: List<String> = emptyList()) : Turn
    data class Drafts(val entries: EntryResult.Entries) : Turn
    data class Edit(val index: Int, val row: Transaction) : Turn
    data class Plan(val income: Long, val saving: Long, val fixed: Map<Long, Long> = emptyMap()) : Turn
    /** With [assumedPeriod] the reply says that the period was not named. [summary] also shows where the money went. */
    data class Analysis(val kind: AnalysisKind, val period: Period = Period.ThisMonth, val category: String? = null, val claimedDrop: String? = null,
        val assumedPeriod: Boolean = false, val summary: Boolean = false, val afterRecurringBills: Boolean = false) : Turn
    /** [monthly] is set only when the user named what they can put aside and asked how long it takes. [target] 0, [saved] null and [months] null are still to be asked, in that order. */
    data class Goal(val target: Long, val saved: Long?, val months: Int?, val income: Long? = null, val mandatory: Long? = null, val name: String? = null, val monthly: Long? = null) : Turn {
        val missing: Slot? get() = when {
            target <= 0 -> Slot.PRICE
            saved == null -> Slot.SAVED
            months == null && saved < target -> Slot.MONTHS
            else -> null
        }
    }
    /** With [excluded], the total of the period without that category instead of a cut inside [slices]. */
    data class Scenario(val slices: List<Slice>, val period: Period, val compare: Boolean, val cutting: Boolean, val excluded: String? = null,
        val focus: ScenarioFocus = ScenarioFocus.SAVED) : Turn
    data object Recurring : Turn
    /** With [replacesLast] the last change is taken back first, so undo still leads to the version before it. */
    data class Revised(val rows: List<Transaction>, val replacesLast: Boolean = false) : Turn
    /** New rows for the draft already on screen. */
    data class Append(val rows: List<AddTransaction>) : Turn
    /** A finished answer that reads nothing: out of scope, or something the assistant does not do. */
    data class Reply(val text: String, val status: com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus) : Turn
    data object Undo : Turn
    /** Stops [what] is open; [rest] of the sentence is read on its own and answered in [then]. */
    data class Cancel(val what: Cancelled, val all: Boolean = false, val rest: String? = null, val then: Turn? = null) : Turn
    /** Goes back to an earlier topic and answers it [again]. */
    data class Resume(val context: ConversationContext, val again: Turn) : Turn
    /** The rows of a cancelled draft as a new draft, because the user asked for exactly that. */
    data object Redraft : Turn
    data class OpenSaved(val ids: List<Long>) : Turn
    /** The draft was meant, but not clearly enough to touch it: say what it still holds and close Save until that is settled. */
    data class Unclear(val hold: Hold) : Turn
    /** A question the ledger can answer only by putting several figures next to each other, or by saying what it cannot show. */
    data class Reasoned(val question: Reasoning) : Turn
    /** The last advice again, under changed conditions. */
    data class Rethink(val request: SemanticRequest, val rejected: Set<Strategy>) : Turn
    /** The user confirmed the draft as it is. */
    data object Keep : Turn
    data class UndoSteps(val count: Int) : Turn
}

internal enum class Cancelled { DRAFT, ENTRY, GOAL, PLAN, QUESTION, EVERYTHING, NOTHING }

/** Which of the three figures of a cut the question is about; the card shows all of them. */
enum class ScenarioFocus { SAVED, LEFT, WHOLE_LEFT }

enum class AnalysisKind { CASH_FLOW, INSIGHTS, FORECAST, UNUSUAL, ALLOWANCE }

internal object ConversationResolver {
    private val plan = Regex("""\b(?:sap xep chi tieu|len ke hoach|lap ke hoach|ke hoach chi|phan bo|lap ngan sach|muon tiet kiem|muon de danh|ngan sach thang sau|ke hoach tiet kiem)\b""")
    private val edit = Regex("""\b(?:sua (?:lai|thanh|so tien|khoan|giao dich|danh muc|.+? thanh)|doi thanh|doi lai|cap nhat|chuyen sang|dieu chinh|doi .+ thanh)\b""")
    private val forecast = Regex("""\b(?:cam cu|tru duoc|den het thang|du bao|du kien|du tien|du song|den cuoi thang|toi cuoi thang|moi ngay duoc|song den|song toi(?! gian))\b""")
    private val insights = Regex("""\b(?:phan tich|vi sao|tai sao|sao .*?(?:tieu|chi|ton)|sao tang|thoi quen|chi nhieu hon binh thuong)\b""")
    private val follow = Regex("""^(?:the |vay |con |the con )?(?:hom qua|hom nay|thang (?:truoc|nay|roi)|tuan (?:truoc|nay)|\d+ ngay qua)(?: thi sao| sao| nua)?[?.!]*$""")
    private val bought = Cues("mua", "đi ăn", "đi buffet", "đổ xăng", "ăn buffet", "đóng tiền", "nhận lương", "trả tiền", "thanh toán tiền")
    private val nextCategory = Regex("""^(?:the |vay |the thi )?(?:con|rieng|gio xem|xem) """)
    private val vaguePeriod = Cues("bữa đó", "bữa ấy", "hôm đó", "hôm ấy", "kỳ đó", "kỳ ấy", "hồi đó", "hồi ấy", "lúc đó", "tháng đó", "tháng ấy", "tuần đó", "tuần ấy",
        "dạo đó", "đợt đó", "ngày ấy", "lần đó", "lần ấy", "lần nọ", "hôm nọ", "bữa nọ", "khi đó", "kỳ nọ")
    private val thinnerWallet = Cues("ví .. nhẹ", "ví .. vơi", "ví .. hụt", "ví .. mỏng", "ví .. xẹp", "ví .. lép")
    /** "Xóa dòng hai", "Chuyển nó sang ăn uống": an edit of something the chat cannot see. */
    private val pointsAtEntry = Cues("xóa dòng", "xóa khoản", "bỏ dòng", "bỏ khoản", "sửa dòng", "đổi ngày", "đổi dòng", "chuyển nó", "sửa nó", "xóa nó", "đổi nó",
        "chuyển khoản đó", "chuyển khoản ấy")
    private val severalEdits = Regex("""(?:^|\s)(?:bo|xoa|doi|sua|khoan|dong)\b.*(?:,\s*|\s+va\s+)(?:bo|xoa|doi|sua|khoan|dong)\b""")
    private val enteredWithoutPrice = Cues("ghi", "nhập", "lưu", "vừa mua", "vừa trả", "vừa ăn", "vừa uống", "vừa thanh toán", "mới mua", "mới trả", "mới ăn", "đã mua",
        "đã trả", "đã thanh toán")
    private val justBought = Cues(*listOf("mới", "vừa", "nãy", "đã", "vừa mới").flatMap { a -> listOf("mua", "tậu", "sắm", "rinh", "rước", "đặt").map { "$a $it" } }.toTypedArray())
    private val payment = Regex("""^(?:bang |qua )?(?:momo|chuyen khoan|ck|tien mat|quet the)(?:[ ,.].*)?$""")
    private val purchase = Regex("""\b(?:mua|di an|di buffet|do xang|an buffet|dong tien|nhan luong|tra tien|thanh toan tien)\b""")

    private val PRICE_ANSWER = Cues("hết", "giá", "là", "tốn", "mất", "khoảng", "tầm", "cỡ", "chừng", "tổng", "cộng", "đúng", "tròn", "chẵn", "đồng", "nha", "nhé", "nè", "ạ", "á", "à", "a", "thôi", "đó", "bạn", "dạ", "ừ", "ờ", "mình", "tui", "tôi", "trả", "có")
    private val RECORDS = Cues("ghi", "nhập", "thêm", "tạo", "note")
    private val CHANGES = Cues("sửa", "đổi", "chỉnh")
    private val SOME_ENTRY = Cues("khoản", "giao", "dịch", "cái", "món", "chi", "thu", "đó", "kia", "này", "ấy", "mới", "một", "1")
    private val AROUND_AN_ORDER = Cues("giúp", "giùm", "dùm", "hộ", "cho", "tôi", "tui", "mình", "em", "bạn", "ơi", "với", "nha", "nhé", "nè", "đi", "ạ", "lại", "hãy", "muốn", "vào", "sổ", "nữa", "dạ")
    private val AGREES = Cues("ừ", "ờ", "ok", "đúng", "rồi", "ghi", "là", "khoản", "chi", "thu", "đi", "vào", "sổ", "nha", "nhé", "giúp", "mình", "tui", "cho", "luôn", "dạ", "ạ")
    private val SLIP = Cues("=nhầm", "=lộn", "ý mình là", "ý tôi là", "ý tui là", "ý là", "không phải")

    fun resolve(raw: String, ctx: ConversationContext, categories: List<Category>, drafts: List<Transaction>): Turn? {
        contextual(raw, ctx, categories, drafts)?.let { return it }
        // "tháng đó" is written out first, so that no rule after this has to know about it.
        val named = PeriodReference.expand(raw, ctx.subject?.period)
        if (named != raw) return resolveStandalone(named, ctx, categories, drafts)
        return resolveStandalone(raw, ctx, categories, drafts)
    }

    private fun resolveStandalone(raw: String, ctx: ConversationContext, categories: List<Category>, drafts: List<Transaction>): Turn? {
        val expenses = categories.filter { it.type == com.example.student_wallet.core.domain.model.TransactionType.EXPENSE }.map { it.name }
        val frame = SemanticFrame(raw, categories.map { it.name }, ctx.now.takeIf { it > 0 }, ctx.zone, expenses)
        // "không hỏi dự báo, hỏi tháng này tiêu bao nhiêu": the rules after the frame read only what the user stands by.
        val said = SemanticFrame.asserted(raw).trim(' ', ',', '.', ';')
        val rest = said.takeIf { frame.excluded == null && frame.corrects && Words(it).items.size >= 2 } ?: raw
        return resolve(raw, rest, frame, ctx, categories, drafts)
    }

    /**
     * Sentences that only make sense in this conversation: stop, undo, go back, and answers to what was just asked.
     * Read before anything else, because "ba triệu" or "6 tháng" says nothing on its own.
     */
    fun contextual(raw: String, ctx: ConversationContext, categories: List<Category>, drafts: List<Transaction>): Turn? {
        val names = categories.map { it.name }
        val frame = SemanticFrame(raw, names, ctx.now.takeIf { it > 0 }, ctx.zone)
        AdviceFollowUp.read(raw, frame, ctx.advice)?.let { return it }
        Reasoning.goalGap(raw, ctx)?.let { return Turn.Reasoned(it) }
        if (Reasoning.asksForBasis(raw)) return Turn.Reasoned(Reasoning.Basis)
        val control = DialogueControl.read(raw, ctx, drafts)
        if (control is Turn.Cancel && control.rest != null) {
            val left = if (control.what == Cancelled.DRAFT) emptyList() else drafts
            return control.copy(then = resolve(control.rest, ctx.dropped(), categories, left))
        }
        if (control != null) return control
        when (ctx.awaiting) {
            Slot.CATEGORY -> ctx.unfinished?.let { asked ->
                val expenses = categories.filter { it.type == com.example.student_wallet.core.domain.model.TransactionType.EXPENSE }.map { it.name }
                val name = CategoryKeywordMatcher.match(raw, expenses, com.example.student_wallet.core.domain.model.TransactionType.EXPENSE)
                if (name != null && VietnameseAmountParser.findAllAmounts(raw).isEmpty() && Words(raw).items.size <= 6)
                    return resolve("$asked $name", ctx.copy(awaiting = null, unfinished = null), categories, drafts)
            }
            Slot.ROW, Slot.SAME_NAME -> DraftCommand.finish(raw, drafts, categories, ctx)?.let { return it }
            else -> Unit
        }
        val asserted = SemanticFrame.asserted(raw).trim(' ', ',', '.', ';')
        val corrected = asserted != raw.trim().trim(' ', ',', '.', ';') || SLIP.matches(Words(raw).items)
        GoalDialogue.revise(raw, asserted.ifBlank { raw }, corrected, ctx)?.let { return it }
        ctx.pendingEntry?.let { entry ->
            val s = FoldedText.fold(raw).trim().trimEnd('?', '!', '.', ' ')
            val type = when (s) {
                "chi", "khoan chi", "la chi", "chi ra", "tien ra", "la khoan chi", "ghi chi", "ghi khoan chi" -> com.example.student_wallet.core.domain.model.TransactionType.EXPENSE
                "thu", "khoan thu", "la thu", "thu vao", "tien vao", "la khoan thu", "ghi thu", "ghi khoan thu" -> com.example.student_wallet.core.domain.model.TransactionType.INCOME
                else -> {
                    // "ừ ghi chi đi": nothing but a yes and which way the money went.
                    val said = Words(raw).items
                    val out = said.any { it.folded == "chi" }
                    if (out == said.any { it.folded == "thu" } || said.size > 7 || !said.all { AGREES.isWord(it) }) null
                        else if (out) com.example.student_wallet.core.domain.model.TransactionType.EXPENSE else com.example.student_wallet.core.domain.model.TransactionType.INCOME
                }
            }
            if (type != null) return Turn.Drafts(EntryResult.Entries(listOf(entry.copy(type = type, categoryName = entry.categoryName.takeIf { entry.type == type }))))
            if (s in setOf("ghi", "ghi di", "ghi luon", "u ghi di", "luu di", "ghi vao so", "u", "co", "dung roi", "ok", "thoi ghi di")) return Turn.Question("Khoản này là chi hay thu?", ctx, listOf(EntryGate.AS_EXPENSE, EntryGate.AS_INCOME))
        }
        return null
    }

    private fun resolve(whole: String, raw: String, frame: SemanticFrame, ctx: ConversationContext, categories: List<Category>, drafts: List<Transaction>): Turn? {
        // An entry in between does not make the last figure unknown: "còn tháng trước?" can only continue that figure.
        val subject = ctx.subject ?: ctx
        val text = FoldedText(raw)
        val original = text.folded.trim().trimEnd('?', '!', '.', ' ')
        val s = original.replace(Regex("""\s+"""), " ")
        if (CloudInputGuard.isClearlyOutOfScope(raw)) return Turn.Reply(LedgerDecision.OUT_OF_SCOPE, com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus.NOT_SUPPORTED)
        val names = categories.map { it.name }
        val amounts = VietnameseAmountParser.findAllAmounts(raw)
        if (s == "hoan tac sua" || s == "hoan tac") return Turn.Undo
        if (ctx.pendingEntry != null) {
            val type = when (s) {
                FoldedText.fold(EntryGate.AS_EXPENSE) -> com.example.student_wallet.core.domain.model.TransactionType.EXPENSE
                FoldedText.fold(EntryGate.AS_INCOME) -> com.example.student_wallet.core.domain.model.TransactionType.INCOME
                else -> null
            }
            if (type != null) return Turn.Drafts(EntryResult.Entries(listOf(ctx.pendingEntry.copy(type = type,
                categoryName = ctx.pendingEntry.categoryName.takeIf { ctx.pendingEntry.type == type }))))
        }
        if (amounts.isEmpty() && (frame.advice || '?' in raw) && SemanticRequest.RISKY.matches(Words(raw).items))
            return Turn.Reply("Mình không tư vấn đầu tư, vay nóng hay cá cược. Mình giúp được chuyện thu chi và tiết kiệm hằng ngày.", com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus.NOT_SUPPORTED)
        GoalDialogue.start(raw, names)?.let { return it }
        if (amounts.isEmpty()) GoalDialogue.worried(raw, names)?.let { return it }
        if (VietnameseAmountParser.hasRejectedPrice(text, amounts) ||
            Regex("""(?:^|[^\d])[-−]\s*\d|\bam\s+\d""").containsMatchIn(s)) {
            return Turn.Question("Kiểm tra lại từng số tiền. Mỗi khoản cần từ 1 đến 999.000.000 đ. Mình chưa thay đổi dòng nào.", ctx)
        }
        if (amounts.isNotEmpty() && Regex("""\b(?:tong chi|tong thu|xem chi tieu|xem bao cao|so voi thang)\b""").containsMatchIn(s)) {
            return Turn.Question("Mình chỉ tính trên sổ đã lưu. Bạn gửi riêng khoản cần ghi hoặc chọn xem sổ trước nhé.", ctx,
                listOf(if ("tong thu" in s) "Tổng thu tháng này" else "Tổng chi tháng này"))
        }
        if (amounts.isEmpty() && vaguePeriod.matches(Words(raw).items))
            return Turn.Question("Bạn muốn xem kỳ nào? Hãy nêu rõ ngày hoặc tháng cần so sánh.", ctx)
        if (drafts.isNotEmpty()) {
            chosenCategory(s, drafts, categories, ctx)?.let { return it }
        }
        // Several instructions in one sentence stay with the older rules, which apply all of them or none.
        if (!severalEdits.containsMatchIn(s)) DraftCommand.read(whole, drafts, categories, ctx)?.let { return it }
        // "ly cà phê sửa lại thành 40k" with no coffee in the draft must not fall on whichever row there is.
        val anotherThing = drafts.isNotEmpty() && RowReference.namesAnother(raw, drafts, names)
        if (drafts.isNotEmpty() && !anotherThing && DraftCommand.mayEdit(raw, drafts)) {
            revise(text, drafts, categories, ctx)?.let { return it }
        }
        if (amounts.isEmpty() && thinnerWallet.matches(Words(raw).items) && !Regex("""\b(?:tong chi|rong)\b""").containsMatchIn(s)) {
            if (!frame.why && !frame.advice) {
                val label = (frame.period ?: Period.ThisMonth).label()
                return Turn.Question("Bạn muốn xem tổng chi hay thu trừ chi?", options = listOf("Chi tiêu $label", "Dòng tiền ròng $label"))
            }
        }
        if (amounts.isEmpty()) Reasoning.read(raw, frame, ctx)?.let { return Turn.Reasoned(it) }
        FollowUp.read(raw, frame, ctx)?.let { return it }
        // The user believes the draft changed. Saying nothing about it would let the old rows be saved.
        DraftCommand.attempted(raw, drafts, ctx)?.let { return Turn.Unclear(it) }
        if (amounts.isEmpty()) emptyOrder(raw, ctx, drafts)?.let { return it }
        LedgerDecision.decide(frame, ctx)?.let { return it }
        if (amounts.isEmpty() && frame.lowest && !frame.recent && !frame.advice && (frame.spending || frame.target != RankTarget.NONE && frame.finance)) {
            val label = (frame.period ?: Period.ThisMonth).label()
            return Turn.Question("Mình mới xếp hạng được khoản chi từ cao xuống. Bạn muốn xem nhóm nào chi nhiều nhất không?", ctx,
                listOf("Nhóm chi nhiều nhất $label", "Giao dịch lớn nhất $label"))
        }
        // Only a period goes on about the last figure. "Nay lễ gì" names a day as well, but asks something else.
        if (frame.onlyPeriod || (frame.onlyPeriodAndGroup || frame.onlyNamesGroups && (frame.period != null || frame.periodBefore)) && (subject.lastQuery is TopCategories || subject.lastQuery is TopTransactions)) follow(frame, subject)?.let { return it }
        if (frame.vague && !frame.advice && !frame.why && !frame.comparison && !frame.highest && !frame.lowest && !frame.budget && !frame.net && !frame.future && !frame.recent &&
            !frame.spending && !frame.income && frame.expenseCategory == null && !frame.hypothetical) {
            val label = (frame.period ?: Period.ThisMonth).label()
            return Turn.Question("Bạn muốn xem tổng chi hay thu trừ chi?", ctx, listOf("Chi tiêu $label", "Dòng tiền ròng $label"))
        }
        // "không phải ăn uống mà là đi lại": the same figure for the category that remains.
        val corrected = subject.lastQuery as? SpendingQuery
        if (frame.corrects && corrected != null && amounts.isEmpty() && frame.expenseCategory != null && frame.periods.isEmpty() && !frame.highest && !frame.comparison && !frame.why)
            return Turn.Query(corrected.copy(categoryName = frame.expenseCategory, type = com.example.student_wallet.core.domain.model.TransactionType.EXPENSE))
        // "mới tậu một củ sạc": something was bought, only the price is missing.
        if (amounts.isEmpty() && (SpokenMoney.countsThings(text) || justBought.matches(Words(raw).items)) && !frame.asksAmount && frame.periods.isEmpty() && SentencePurpose(raw, names).let { it.purpose == Purpose.ENTRY && it.happened })
            return Turn.Question("Bạn đã trả bao nhiêu tiền cho “$raw”?", ConversationContext(missingAmount = raw))
        val request = FinanceRequests.resolve(text, ctx, categories, amounts)
        if (request != null && (!frame.unfamiliar || request is Turn.Question)) return if (request is Turn.Scenario && request.cutting) request.copy(focus = frame.focus) else request
        if (frame.unfamiliar) return null
        val amount = amounts.singleOrNull()
        if (amounts.isEmpty() && (frame.expenseCategory != null || Regex("""\b(?:mua|an|uong|chi|tra|nhan|buffet|pho|com|xe)\b""").containsMatchIn(s)) &&
            Regex("""\b\d{1,3}$""").containsMatchIn(s) && "thang" !in s) {
            val number = s.takeLastWhile { it.isDigit() }
            val stem = text.original.trim().trimEnd('?', '!', '.', ' ').dropLast(number.length)
            return Turn.Question("Bạn muốn ghi $number nghìn hay $number đồng?", options = listOf("$stem${number}k", "$stem$number đ"))
        }
        if (amounts.isEmpty() && (Regex("""\b(?:thay|va|do|mua|bom|sua|thay the)\b.*\b(?:lit|lop|chai|cu)\b|\bdoi (?:\S+ )?lop\b""").containsMatchIn(s) ||
            frame.expenseCategory != null && frame.periods.isEmpty() && !frame.asksAmount && Regex("""\b\d+ (?:lit|lop|chai|cu)$""").containsMatchIn(s))) {
            return Turn.Question("Bạn đã trả bao nhiêu tiền cho “$raw”?", ConversationContext(missingAmount = raw))
        }
        if (amounts.isEmpty() && Regex("""\b(?:\d+|mot|hai|ba|bon|nam|sau|bay|tam|chin)\s+(?:lit (?:nuoc|xang|dau)|lop xe|chai (?:nuoc|sua)|cu khoai)\b""").containsMatchIn(s) &&
            !Regex("""\b(?:bao nhieu|lich su|thang nay|thang truoc)\b""").containsMatchIn(s))
            return Turn.Question("Mình hiểu đây là số lượng. Bạn đã trả tổng cộng bao nhiêu?", ConversationContext(missingAmount = raw))
        val period = NamedDays.period(raw, ctx.now, ctx.zone) ?: VietnameseDateParser.period(raw)
        val planReply = ctx.planning && (s in listOf("0", "khong") ||
            amounts.isNotEmpty() && !purchase.containsMatchIn(s) &&
            (amounts.singleOrNull()?.let { text.original.removeRange(it.start, it.endExclusive).isBlank() } == true ||
                Regex("""\b(thu nhap|tiet kiem|de danh|luong)\b""").containsMatchIn(s)))
        val constrained = amounts.isNotEmpty() && Regex("""\b(?:thu nhap|luong|thu)\b""").containsMatchIn(s) &&
            Regex("""\b(?:de danh|tiet kiem|co dinh|moi ngay duoc)\b""").containsMatchIn(s)
        if (constrained || (plan.containsMatchIn(s) && Regex("""\b(?:chi|tien|thu nhap|luong|ngan sach|tiet kiem|de danh|thang toi|thang sau|tai chinh)\b""").containsMatchIn(s)) || planReply) {
            return planning(original, amounts, ctx, categories)
        }
        if (ctx.missingAmount != null && amount != null && !purchase.containsMatchIn(s) && '?' !in s) {
            val detail = text.original.removeRange(amount.start, amount.endExclusive).trim()
            // "hết 90 nghìn đó": only a price, so it belongs to what was asked about.
            val onlyPrice = Words(detail).items.all { PRICE_ANSWER.isWord(it) }
            if (detail.isEmpty() || onlyPrice || payment.matches(FoldedText.fold(detail))) {
                val combined = "${ctx.missingAmount} " + if (onlyPrice) text.original.substring(amount.start, amount.endExclusive) else raw
                val result = RuleBasedIntentParser().parseText(combined, names).intent
                if (result is AddTransaction) return Turn.Drafts(EntryResult.Entries(listOf(result)))
            }
        }
        if (edit.containsMatchIn(s) && (if (drafts.isEmpty()) !frame.advice else !anotherThing && DraftCommand.mayEdit(raw, drafts)) || drafts.isNotEmpty() && amounts.isEmpty() && payment.matches(s) && !purchase.containsMatchIn(s)) {
            return when (val change = correction(text, drafts, categories, amounts)) {
                // The change the user asked for is still missing from the draft.
                is Turn.Question -> change.copy(context = if (drafts.isEmpty()) ctx else ctx.held(Hold.CHANGE))
                else -> change
            }
        }
        if (amounts.isEmpty() && drafts.isEmpty() && pointsAtEntry.matches(Words(raw).items.take(6))) return correction(text, drafts, categories, amounts)
        val prior = when (val last = ctx.lastQuery) {
            is SpendingQuery -> last
            is CountTransactions -> SpendingQuery(last.period, last.type, last.categoryName)
            else -> null
        }
        if (prior != null && amounts.isEmpty() && nextCategory.containsMatchIn(s) && !follow.matches(s)) {
            val name = CategoryKeywordMatcher.match(text, names, prior.type)
            if (name != null) return Turn.Query(prior.copy(categoryName = name, period = period ?: prior.period))
        }
        if (period != null && follow.matches(s)) return follow(frame, subject) ?: Turn.Question("Bạn muốn xem tổng chi, tổng thu hay danh mục nào cho kỳ này?")
        if (amounts.isEmpty()) {
            if (frame.nextPeriod &&
                Regex("""\b(?:chi|thu|tieu|ton|het)\b""").containsMatchIn(s)) {
                return Turn.Question("Kỳ đó chưa diễn ra. Bạn có thể xem dự báo hoặc lập ngân sách.", options = listOf("Dự báo cuối tháng", "Lập kế hoạch tháng tới"))
            }
            if (Regex("""\b(?:tu dau thang|tu dau tuan)\b""").containsMatchIn(s) && ("tong chi" in s || "tong thu" in s)) {
                val kind = if ("tong thu" in s) com.example.student_wallet.core.domain.model.TransactionType.INCOME
                    else com.example.student_wallet.core.domain.model.TransactionType.EXPENSE
                val category = CategoryKeywordMatcher.match(raw, names, kind)
                return Turn.Query(SpendingQuery(if ("tu dau tuan" in s) Period.ThisWeek else Period.ThisMonth, kind, category))
            }
            if ("bat thuong" in s || "dot bien" in s) return Turn.Analysis(AnalysisKind.UNUSUAL)
            if (!frame.advice && forecast.containsMatchIn(s) && Regex("""\b(?:cuoi thang|chi|tien|song|tieu|so du|vi|ngan sach)\b""").containsMatchIn(s)) {
                return Turn.Analysis(AnalysisKind.FORECAST)
            }
            if (insights.containsMatchIn(s) && !frame.advice && !frame.highest && Regex("""\b(?:chi|tieu|ton|tien|xai|tang|giam|tai chinh)\b""").containsMatchIn(s)) return Turn.Analysis(AnalysisKind.INSIGHTS)
            if ("dong tien rong" in s || "thu chi rong" in s || "bien dong rong" in s || "thu tru chi" in s || "thu chi chenh lech" in s) {
                return Turn.Analysis(AnalysisKind.CASH_FLOW, period ?: Period.ThisMonth, assumedPeriod = period == null)
            }
            val entered = frame.category != null && !frame.asksAmount && !frame.highest && !frame.comparison && frame.periods.isEmpty() &&
                enteredWithoutPrice.matches(Words(raw).items)
            if ((bought.matches(Words(raw).items) || entered) && '?' !in raw && !Regex("""\bkhong$|\bgi\b|\b(bao nhieu|duoc khong|co nen|muon|se|dinh|thang nay|tuan nay|thang truoc|tuan truoc)\b""").containsMatchIn(s)) {
                return Turn.Question("Bạn cho mình biết số tiền của “$raw” nhé.", ConversationContext(missingAmount = raw))
            }
        }
        if (amounts.isEmpty()) clarify(raw, frame, names)?.let { return it }
        if (amounts.isNotEmpty()) {
            val check = EntryGate.check(raw, names, ctx.copy(pendingEntry = null), RuleBasedIntentParser().transactionFields(raw, names).takeIf { amounts.size == 1 })
            check?.let { return it }
        }
        return when (val batch = MultiTransactionParser.parse(raw, names)) {
            is EntryResult.Ask -> Turn.Question(batch.question)
            is EntryResult.Entries -> Turn.Drafts(batch)
            null -> null
        }
    }

    /** "Ghi giúp tôi một khoản", "sửa cái đó đi": an order without what it is about. Nothing can fill that in but the user. */
    private fun emptyOrder(raw: String, ctx: ConversationContext, drafts: List<Transaction>): Turn? {
        val words = Words(raw).items
        val order = words.filterNot { AROUND_AN_ORDER.isWord(it) }
        if ('?' in raw || order.size !in 2..4 || !order.all { RECORDS.isWord(it) || CHANGES.isWord(it) || SOME_ENTRY.isWord(it) } || order.none { SOME_ENTRY.isWord(it) }) return null
        return when {
            RECORDS.isWord(order.first()) -> Turn.Question("Bạn muốn ghi khoản gì, hết bao nhiêu tiền? Ví dụ “bún bò 35k”.", ctx)
            drafts.isEmpty() && CHANGES.isWord(order.first()) -> Turn.Question("Bạn muốn sửa khoản nào? Hiện không có nháp nào đang mở. Với khoản đã lưu, bạn mở tab Giao dịch nhé.", ctx)
            else -> null
        }
    }

    /**
     * The sentence is about the ledger and partly understood, but nothing here can answer it. Asking costs nothing and is
     * never wrong; Gemini is kept for questions that are open-ended or worded in ways the rules do not know.
     */
    private fun clarify(raw: String, frame: SemanticFrame, names: List<String>): Turn? {
        // A category keyword alone ("thủ đô nước Úc") is not a question about the ledger.
        val asksLedger = frame.spending || frame.income || frame.periods.isNotEmpty() || frame.asksWhich || frame.asksAmount
        if (!frame.finance || !asksLedger || !frame.surelyLedger || frame.needsModel || frame.unsupportedPeriod) return null
        val read = RuleBasedIntentParser().parseText(raw, names)
        val answered = read.confidence >= IntentRouter.DEFAULT_THRESHOLD && read.intent !is Unknown && (read.intent !is SpendingQuery || frame.totalAnswers)
        if (answered) return null
        val about = listOfNotNull(frame.expenseCategory ?: "chi tiêu", frame.period?.label()).joinToString(" ")
        return Turn.Question("Mình hiểu bạn đang hỏi về $about nhưng chưa chắc bạn muốn xem gì. Bạn chọn một cách nhé.", options = LedgerDecision.views(frame.period, frame.expenseCategory))
    }

    /** The previous question again for another period. */
    private fun follow(frame: SemanticFrame, ctx: ConversationContext): Turn? {
        val earlier = when (val last = ctx.lastQuery) {
            is SpendingQuery -> last.period
            is TopCategories -> last.period
            is TopTransactions -> last.period
            is CountTransactions -> last.period
            else -> null
        }
        val period = frame.period ?: if (!frame.periodBefore) return null else when (earlier) {
            Period.ThisWeek -> Period.LastWeek
            Period.Today -> Period.Yesterday
            else -> Period.LastMonth
        }
        ctx.scenario?.let { return it.copy(period = period, compare = false) }
        ctx.analysis?.let { if (it.kind == AnalysisKind.CASH_FLOW) return it.copy(period = period) else if (it.category != null) return Turn.Query(SpendingQuery(period, categoryName = it.category)) }
        return when (val previous = ctx.lastQuery) {
            is SpendingQuery -> Turn.Query(previous.copy(period = period))
            is TopCategories -> Turn.Query(previous.copy(period = period, assumedPeriod = false))
            is TopTransactions -> Turn.Query(if (frame.namesGroups) TopCategories(period) else previous.copy(period = period, assumedPeriod = false))
            is CountTransactions -> Turn.Query(previous.copy(period = period))
            ForecastTop -> Turn.Query(TopCategories(period))
            else -> null
        }
    }

    /** Tapping a category chip under a draft that still lacks one. */
    private fun chosenCategory(s: String, drafts: List<Transaction>, categories: List<Category>, ctx: ConversationContext): Turn? {
        if (ctx.topic != Topic.DRAFT && ctx.topic != Topic.NONE) return null
        val index = drafts.indices.singleOrNull { drafts[it].categoryId == 0L } ?: return null
        val name = s.removePrefix("danh muc ")
        val typed = Words(s).items
        val category = categories.find { it.type == drafts[index].type && FoldedText.fold(it.name).trim() == name }
            // "mua sắm", "đi lại": the category by another name, when nothing else is said.
            ?: categories.find { typed.size <= 3 && typed.none { word -> word.folded.any(Char::isDigit) } && it.type == drafts[index].type &&
                it.name == CategoryKeywordMatcher.match(FoldedText(s), categories.map(Category::name), drafts[index].type) } ?: return null
        return Turn.Edit(index, drafts[index].copy(categoryId = category.id, categoryName = category.name, categoryEmoji = category.emoji))
    }

    private fun planning(s: String, amounts: List<AmountMatch>, ctx: ConversationContext, categories: List<Category>): Turn {
        val fixed = ctx.fixed.toMutableMap()
        val expense = categories.filter { it.type == com.example.student_wallet.core.domain.model.TransactionType.EXPENSE }.associateBy { it.name }
        var income = ctx.income
        var saving = ctx.saving
        var end = 0
        if (ctx.planning && s in listOf("0", "khong")) saving = 0L
        for (a in amounts) {
            val hint = s.substring(end, a.start.coerceIn(end, s.length))
            end = a.endExclusive.coerceAtMost(s.length)
            val name = if (Regex("""\btro\b""").containsMatchIn(hint)) CategoryKeywordMatcher.HOUSING
                else CategoryKeywordMatcher.match(hint, expense.keys.toList())
            when {
                "tiet kiem" in hint || "de danh" in hint -> saving = a.amount
                "thu nhap" in hint || "luong" in hint || Regex("""\bthu\b""").containsMatchIn(hint) -> income = a.amount
                name != null -> {
                    val id = expense[name]?.id ?: return Turn.Question("Bạn cần có danh mục chi phù hợp để khóa khoản này.")
                    if (id in fixed) return Turn.Question("Bạn gộp các khoản cùng danh mục $name thành một số tiền cố định nhé.")
                    fixed[id] = a.amount
                }
                income == null -> income = a.amount
                hint.any(Char::isLetter) && !ctx.planning -> return Turn.Question("Bạn ghi rõ tên danh mục cố định và khoản muốn để dành nhé.")
                saving == null -> saving = a.amount
                else -> return Turn.Question("Bạn ghi rõ thu nhập và khoản muốn tiết kiệm nhé.", ctx)
            }
        }
        val next = ConversationContext(planning = true, income = income, saving = saving, fixed = fixed)
        return when {
            income == null -> Turn.Question("Thu nhập dự kiến tháng tới là bao nhiêu? Bạn có thể nhập “thu nhập 6tr, tiết kiệm 1tr”.", next)
            saving == null -> Turn.Question("Tháng tới bạn muốn để dành bao nhiêu? Nhập 0 nếu dùng toàn bộ thu nhập.", next)
            saving >= income -> Turn.Question("Khoản tiết kiệm cần nhỏ hơn thu nhập để còn tiền chi. Bạn muốn để dành bao nhiêu?", next.copy(saving = null))
            fixed.values.sum() > income - saving -> Turn.Question("Chi bắt buộc và tiền để dành vượt thu nhập. Hãy giảm khoản để dành hoặc lập lại kế hoạch.", next.copy(saving = null))
            else -> Turn.Plan(income, saving, fixed)
        }
    }

    private fun revise(text: FoldedText, drafts: List<Transaction>, categories: List<Category>, ctx: ConversationContext): Turn? {
        val s = text.folded
        val commands = Regex("""^(?:a nham[ ,]*|nham[ ,]*)?(?:bo |xoa |doi ngay |sua |doi khoan |khoan thu |dong thu )""")
        val indexed = Regex("""\b(?:khoan|dong)(?: thu)? (nhat|hai|ba|tu|bon|nam|sau|bay|tam|chin|muoi|\d{1,2})\b""")
        val paymentChange = Regex("""\b(?:thanh toan|tra bang|bang) (?:chuyen khoan|ck|momo|tien mat)\b""").containsMatchIn(s)
        val explicit = commands.containsMatchIn(s) || indexed.containsMatchIn(s)
        if (!explicit && (!paymentChange || VietnameseAmountParser.parse(s) != null)) return null
        if (s.startsWith("sua ") && !edit.containsMatchIn(s) && !indexed.containsMatchIn(s)) return null
        if ("da luu" in s || "trong so" in s || "giao dich" in s) return Turn.Question("Mở giao dịch đã lưu để kiểm tra trước khi sửa nhé.", ctx)
        val split = Regex("""(?:,\s*|\s+va\s+)(?=(?:bo|xoa|doi|sua|khoan|dong)\b)""")
        val clauses = split.split(s).map { it.trim() }.filter { it.isNotEmpty() }
        if (clauses.isEmpty()) return null
        if (clauses.size == 1 && edit.containsMatchIn(s) && !indexed.containsMatchIn(s) && !s.startsWith("doi ngay") && !paymentChange) return null
        val changes = mutableMapOf<Int, Transaction?>()
        fun unclear() = Turn.Unclear(if (clauses.any { it.startsWith("bo ") || it.startsWith("xoa ") }) Hold.REMOVE else Hold.CHANGE)
        for (clause in clauses) {
            val number = indexed.find(clause)?.groupValues?.get(1)
            val target = if (number != null) {
                val n = if (number == "nhat") 1 else SpokenMoney.count(number) ?: return unclear()
                (n - 1).takeIf { it in drafts.indices } ?: return unclear()
            } else {
                // The clause as it was typed: without its marks "giờ" would name a row called "chả giò".
                val at = s.indexOf(clause)
                val typed = if (at < 0 || clause.isEmpty()) clause else text.original.substring(text.originalRange(at, at + clause.length))
                val matches = RowReference.named(typed, drafts)
                matches.singleOrNull() ?: if (drafts.size == 1 && ("do" in clause || "khoan" in clause || "doi ngay" in clause)) 0 else return unclear()
            }
            if (changes.containsKey(target)) return unclear()
            val row = drafts[target]
            changes[target] = when {
                clause.startsWith("bo ") || clause.startsWith("xoa ") -> null
                clause.startsWith("doi ngay") -> {
                    val day = VietnameseDateParser.dayOffset(clause) ?: return unclear()
                    row.copy(timestampEpochMillis = java.time.Instant.ofEpochMilli(ctx.now).atZone(ctx.zone)
                        .plusDays(day.toLong()).toInstant().toEpochMilli())
                }
                else -> (correction(FoldedText(clause), listOf(row), categories, VietnameseAmountParser.findAllAmounts(clause), resolved = true) as? Turn.Edit)?.row
                    ?: return unclear()
            }
        }
        val rows = drafts.mapIndexedNotNull { index, row -> if (index in changes) changes[index] else row }
        return Turn.Revised(rows)
    }

    private fun correction(text: FoldedText, drafts: List<Transaction>, categories: List<Category>, amounts: List<AmountMatch>, resolved: Boolean = false): Turn {
        val s = text.folded
        if (drafts.isEmpty()) return Turn.Question("Chọn “Mở giao dịch” ở thẻ đã lưu để sửa đúng khoản nhé.")
        val named = RowReference.named(text.original, drafts)
        val candidates = drafts.indices.filter { index ->
            resolved || (drafts.size == 1 && !Regex("""\b(?:sua|doi|chinh|cap nhat) (?!lai\b|thanh\b|so tien\b|gia\b|tien\b|danh muc\b|ngay\b|nhom\b|no\b|cai (?:do|nay)\b|mon (?:do|nay)\b|khoan (?:do|nay)\b).+ thanh\b""").containsMatchIn(s)) || index in named
        }
        val index = candidates.singleOrNull() ?: return Turn.Unclear(Hold.CHANGE)
        val old = drafts[index]
        val target = s.substringAfterLast("danh muc ").substringAfterLast("chuyen sang ").substringAfterLast("thanh ")
        val category = CategoryKeywordMatcher.match(FoldedText(target), categories.map { it.name }, old.type)
        val match = categories.find { it.name == category && it.type == old.type }
        val method = when {
            "chuyen khoan" in s || Regex("""\bck\b""").containsMatchIn(s) -> PaymentMethod.BANK_TRANSFER
            "momo" in s -> PaymentMethod.MOMO
            "tien mat" in s -> PaymentMethod.CASH
            else -> null
        }
        if (amounts.size > 1 || amounts.isEmpty() && match == null && method == null) {
            return Turn.Question("Bạn muốn sửa số tiền, danh mục hay phương thức nào?")
        }
        val changeCategory = "danh muc" in s || "chuyen sang" in s || " thanh " in s || old.categoryId == 0L
        val cat = match.takeIf { changeCategory }
        if (amounts.isEmpty() && method == null && cat == null) return Turn.Question("Chọn danh mục trong thẻ để sửa khoản này nhé.")
        return Turn.Edit(index, old.copy(
            amount = amounts.singleOrNull()?.amount ?: old.amount,
            paymentMethod = method ?: old.paymentMethod,
            categoryId = cat?.id ?: old.categoryId,
            categoryName = cat?.name ?: old.categoryName,
            categoryEmoji = cat?.emoji ?: old.categoryEmoji,
        ))
    }
}
