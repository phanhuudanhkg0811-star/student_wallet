package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.Word
import com.example.student_wallet.feature.assistant.data.rules.Words
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus

/**
 * Sentences about the conversation itself: stop, wait, go back, never mind. Each one must consist of nothing but such
 * words, so "bỏ món cuối" or "thôi tháng này tiêu bao nhiêu" is never mistaken for one.
 *
 * | Said                         | Something is pending          | Nothing is               |
 * |------------------------------|-------------------------------|--------------------------|
 * | thôi bỏ đi, hủy, khỏi ghi    | drop it, name what was dropped | say there is nothing     |
 * | hoàn tác                     | previous version of the draft | say why not              |
 * | quay lại                     | the topic before this one     | say there is none        |
 * | khoan đã, à nhầm             | keep everything, ask what next | ask what next           |
 * | tôi chỉ hỏi thôi             | drop the entry                | confirm nothing is saved |
 */
internal object DialogueControl {
    fun read(raw: String, ctx: ConversationContext, drafts: List<Transaction>): Turn? {
        val words = Words(raw).items
        if (words.isEmpty() || words.size > 18) return null
        fun has(cues: Cues) = cues.matches(words)
        if (has(OPEN_SAVED) && has(LOOK) && ctx.savedIds.isNotEmpty() && words.none { it.folded.any(Char::isDigit) }) return Turn.OpenSaved(ctx.savedIds)
        if (ctx.cancelled.isNotEmpty() && only(words, REDRAFT, FILLER)) return Turn.Redraft
        // "bỏ nhầm rồi" regrets a removal; it must never remove more.
        val asksForData = ASKS.matches(words) || VietnameseAmountParser.findAllAmounts(raw).isNotEmpty()
        if (!asksForData && (has(REMOVED_BY_MISTAKE) || has(UNDO)) && !NOT_AN_UNDO.matches(words)) {
            if (!ctx.canUndo) return noUndo(ctx)
            val steps = STEPS.find(RowReference.folded(words))?.groupValues?.get(1)?.let { it.toIntOrNull() ?: com.example.student_wallet.feature.assistant.data.rules.SpokenMoney.count(it) } ?: 1
            return if (steps > 1) Turn.UndoSteps(steps) else Turn.Undo
        }
        if (only(words, RESTART, FILLER)) return Turn.Cancel(Cancelled.EVERYTHING)
        if (drafts.isNotEmpty() && only(words, KEEP, FILLER, OBJECT) && words.size > 1) return Turn.Keep
        if (drafts.isNotEmpty() && only(words, SAVE, FILLER) && has(SAVE)) return Turn.Question("Bạn xem lại rồi bấm Lưu trên thẻ nháp nhé. Mình không tự lưu thay bạn.", ctx.copy(draftFocus = true))
        if (!asksForData && has(JUST_ASKING) && words.size <= 9) return when {
            ctx.pendingEntry != null || ctx.missingAmount != null || ctx.topic == Topic.DRAFT -> Turn.Cancel(pending(ctx, drafts))
            else -> Turn.Question("Mình chỉ trả lời thôi, chưa ghi gì vào sổ.", ctx)
        }
        if (only(words, WAIT, FILLER) && has(WAIT)) return Turn.Question(waiting(ctx, drafts), ctx)
        val goals = ctx.earlier.mapNotNull { it.goal?.name }.flatMap { Words(it).items }.map(Word::folded).toSet()
        if (goals.isNotEmpty() && has(BACK)) {
            val seen = covered(words, BACK, FILLER, TOPIC_WORDS)
            if ((has(GOAL_WORDS) || words.any { it.folded in goals }) && words.indices.all { it in seen || GOAL_WORDS.isWord(words[it]) || words[it].folded in goals }) return back(ctx, true)
        }
        if (ctx.topic != Topic.DRAFT || !ctx.canUndo) {
            if (only(words, SLIP, FILLER) && has(SLIP)) return Turn.Question(waiting(ctx, drafts), ctx)
            if (only(words, BACK, FILLER, TOPIC_WORDS) && has(BACK)) return back(ctx, has(GOAL_WORDS))
        }
        return cancel(raw, words, ctx, drafts)
    }

    /** "Không" right after "Bạn muốn ghi số tiền này?". */
    private fun declines(words: List<Word>, ctx: ConversationContext) = ctx.pendingEntry != null && words.any { it.folded == "khong" } && words.all { it.folded == "khong" || FILLER.isWord(it) }

    /** What one clause says about stopping. */
    private sealed interface Stop {
        /** Only "thôi": it may close a topic but never throws a draft away. */
        data object Weak : Stop
        data class Drop(val what: Cancelled, val all: Boolean) : Stop
        /** Certainly a stop, but not certain of what. */
        data object Unsure : Stop
    }

    /**
     * | Object of the stop                                | Meaning                              |
     * |---------------------------------------------------|--------------------------------------|
     * | one row of several: "món cuối", "trà", "nó"       | not a stop, the row is removed       |
     * | "nháp", "hết", as many rows as there are          | the whole draft                      |
     * | "mục tiêu", "kế hoạch", the thing being saved for | the goal                             |
     * | nothing, or only that it need not be recorded     | whatever is open                     |
     * | another number of rows, an unknown thing          | ask, and close Save until answered   |
     */
    private fun stop(part: List<Word>, text: String, ctx: ConversationContext, drafts: List<Transaction>): Stop? {
        if (NOT_A_STOP.matches(part) || REMOVED_BY_MISTAKE.matches(part) || ASKS.matches(part)) return null
        val verb = (FIRM_STOP.hits(part) + NOT_RECORDED.hits(part) + NOT_COUNTED.hits(part)).minWithOrNull(compareBy({ it.first }, { -it.last }))
        if (verb == null) return Stop.Weak.takeIf { WEAK.matches(part) && part.all { WEAK.isWord(it) || FILLER.isWord(it) } }
        val declined = NOT_RECORDED.matches(part)
        val notes = drafts.flatMap { Words(it.note).items }
        val known = covered(part, FIRM_STOP, NOT_RECORDED, NOT_COUNTED, WEAK, FILLER, OBJECT, SLIP, GOAL_WORDS, COUNTED)
        val goalName = ctx.goal?.name?.let { Words(it).items.map(Word::folded) }.orEmpty()
        fun isRow(word: Word) = notes.any { it.says(word) || word.says(it) }
        val strange = part.filterIndexed { i, word -> i !in known && !isRow(word) && word.folded !in goalName }
        // Before the verb only what is being dropped may stand: "nháp bún bò bỏ đi", "nước ngọt bỏ ra".
        // "quay lại trước khi xóa" is about an earlier removal.
        if (part.subList(0, verb.first).any { it in strange } || BACK.hits(part).any { it.first < verb.first }) return null
        if (VietnameseAmountParser.findAllAmounts(text).any { hit -> drafts.none { it.amount == hit.amount } }) return null
        val every = RowReference.everything(part)
        val aboutGoal = GOAL_WORDS.matches(part) || part.any { it.folded in goalName }
        if (aboutGoal && ctx.goal != null && !DRAFT_WORD.matches(part)) return Stop.Drop(Cancelled.GOAL, false)
        val place = RowReference.place(part, drafts.size) != null
        val names = RowReference.named(text, drafts).isNotEmpty()
        // "xóa dòng thứ ba" of a draft with one row: there is no such row.
        if (drafts.isNotEmpty() && !place && RowReference.place(part, 99) != null) return null
        if (drafts.size > 1 && !every && (place || names || ONE_ROW.matches(part) && RowReference.count(part) == null && !DRAFT_WORD.matches(part))) return null
        val counted = RowReference.count(part)?.takeIf { drafts.isNotEmpty() }
        if (counted != null) return if (counted == drafts.size) Stop.Drop(Cancelled.DRAFT, false) else Stop.Unsure
        if (drafts.isNotEmpty() && (DRAFT_WORD.matches(part) || every && strange.isEmpty())) return Stop.Drop(Cancelled.DRAFT, every && !DRAFT_WORD.matches(part) || EVERY.matches(part))
        val open = pending(ctx, drafts)
        // "khỏi ghi cơm" with no "cơm" in the draft: the user has another draft in mind.
        if (declined && strange.isNotEmpty() && open == Cancelled.DRAFT) return Stop.Unsure
        if (strange.isEmpty() || DRAFT_WORD.matches(part) || declined && open in setOf(Cancelled.DRAFT, Cancelled.ENTRY, Cancelled.GOAL, Cancelled.PLAN)) return Stop.Drop(open, every)
        // "không tính tiền trọ" leaves a category out of a total.
        return Stop.Unsure.takeIf { drafts.isNotEmpty() && ctx.topic == Topic.DRAFT && THROWS_AWAY.matches(part) && !SKIPS.matches(part) }
    }

    private fun cancel(raw: String, words: List<Word>, ctx: ConversationContext, drafts: List<Transaction>): Turn? {
        if (declines(words, ctx)) return Turn.Cancel(Cancelled.ENTRY)
        val source = Words(raw).source
        val clauses = words.groupBy { it.clause }.values.toList()
        fun text(part: List<Word>) = source.substring(part.first().start, part.last().endExclusive)
        val stops = clauses.map { stop(it, text(it), ctx, drafts) }
        val at = stops.indexOfLast { it is Stop.Drop || it == Stop.Unsure }
        if (at < 0) {
            if (stops.any { it != Stop.Weak }) return null
            // "Thôi" alone may only mean "that is all", which must not throw a draft away.
            return if (drafts.isNotEmpty() && ctx.topic !in setOf(Topic.ENTRY, Topic.GOAL, Topic.PLANNING)) Turn.Question("Bạn muốn hủy nháp ${drafts.size} khoản đang mở hay giữ lại?", ctx, listOf("Hủy nháp", KEEP_CHIP))
                else Turn.Cancel(pending(ctx, drafts))
        }
        // A reason may come first ("trùng rồi, bỏ đi"); a request of its own, or a row it names, makes it something else.
        val notes = drafts.flatMap { Words(it.note).items }
        val reason = clauses.take(at).filterIndexed { i, _ -> stops[i] == null }.flatten()
        val excused = EXCUSE.hits(reason).flatten().toSet()
        val requests = A_REQUEST.hits(reason).any { hit -> hit.none { it in excused } } && !reason.first().let { NEGATES.isWord(it) }
        val namesRow = drafts.size > 1 && (reason.any { word -> notes.any { it.says(word) } } || ONE_ROW.matches(reason) && RowReference.count(reason) == null)
        // "không có gửi xe đâu, xóa giùm" denies one thing, which must be in the draft to be removed.
        if (drafts.isNotEmpty() && reason.isNotEmpty() && stops[at] is Stop.Drop && !DRAFT_WORD.matches(clauses[at]) && (drafts.size > 1 && DENIES.matches(reason) || RowReference.namesAnother(text(reason), drafts, CategoryKeywordMatcher.STANDARD)))
            return Turn.Unclear(Hold.REMOVE).takeIf { !namesRow }
        if (requests || namesRow || reason.size > 9 || reason.any { it.folded.any(Char::isDigit) }) return null
        val later = clauses.drop(at + 1)
        val rest = later.firstOrNull { part -> !part.all { FILLER.isWord(it) || WEAK.isWord(it) } }?.let { source.substring(it.first().start) }
        val found = stops[at]
        // "Hủy hai khoản" with three in the draft: the draft is not what the user has in mind.
        if (found == Stop.Unsure) return if (rest == null) Turn.Unclear(Hold.CANCEL) else null
        found as Stop.Drop
        if (rest != null && found.what == Cancelled.NOTHING) return null
        return Turn.Cancel(found.what, found.all, rest)
    }

    /** Orders to the conversation or the draft. The phone carries them out or asks back; a model is never needed for them. */
    fun isCommand(raw: String): Boolean {
        val words = Words(raw).items
        // "nên bỏ thói quen nào" wants advice.
        if (words.isEmpty() || ASKS.matches(words) || words.any { it.folded == "nao" || it.folded == "nen" }) return false
        if (words.size <= 12 && (dropsSomething(words) || UNDO.matches(words) || REDRAFT.matches(words) || KEEP.matches(words))) return true
        val first = words.indexOfFirst { !FILLER.isWord(it) && !WEAK.isWord(it) }.coerceAtLeast(0)
        return listOf(FIRM_STOP, NOT_COUNTED, SAVE, BACK).any { cues -> cues.hits(words).any { it.first <= first } }
    }

    /** "mấy khoản kia cũng hủy nốt": the verb may stand anywhere. */
    fun dropsSomething(words: List<Word>) = (THROWS_AWAY.matches(words) || NOT_RECORDED.matches(words)) && !NOT_A_STOP.matches(words) && !REMOVED_BY_MISTAKE.matches(words) && !BACK.matches(words)

    /** What "bỏ đi" means now. An answer already given is not pending, an open draft always is. */
    private fun pending(ctx: ConversationContext, drafts: List<Transaction>): Cancelled = when {
        ctx.pendingEntry != null || ctx.missingAmount != null -> Cancelled.ENTRY
        ctx.goal != null -> Cancelled.GOAL
        ctx.planning -> Cancelled.PLAN
        drafts.isNotEmpty() -> Cancelled.DRAFT
        ctx.unfinished != null || ctx.topic != Topic.NONE -> Cancelled.QUESTION
        else -> Cancelled.NOTHING
    }

    private fun back(ctx: ConversationContext, toGoal: Boolean): Turn {
        val target = if (toGoal) ctx.earlier.lastOrNull { it.goal != null } else ctx.earlier.lastOrNull()
        val again = target?.let {
            when {
                it.goal != null -> it.goal
                it.scenario != null -> it.scenario
                it.analysis != null -> it.analysis
                it.comparing -> (it.lastQuery as? AssistantIntent.SpendingQuery)?.let { q -> LedgerDecision.compare(q.period, q.categoryName, q.type) }
                it.lastQuery != null -> Turn.Query(it.lastQuery)
                else -> null
            }
        } ?: return Turn.Question("Chưa có câu nào trước đó để quay lại. Bạn muốn xem gì?", ctx)
        return Turn.Resume(ctx.screen().copy(earlier = ctx.earlier.takeWhile { it !== target }), again)
    }

    private fun noUndo(ctx: ConversationContext) = when {
        ctx.cancelled.isNotEmpty() -> Turn.Question("Nháp ${ctx.cancelled.size} khoản đó đã hủy nên mình không tự dựng lại. Bạn muốn soạn lại không?", ctx, listOf(REDRAFT_CHIP, "Không cần"))
        ctx.savedIds.isNotEmpty() -> Turn.Reply("Khoản đã lưu thì mình không gỡ khỏi sổ từ khung chat. Bạn mở tab Giao dịch để sửa hoặc xóa nhé.", ReplyStatus.NOT_SUPPORTED)
        else -> Turn.Question("Chưa có thay đổi nào để hoàn tác.", ctx)
    }

    /** Asks for exactly what can be said next, instead of a general introduction. */
    fun waiting(ctx: ConversationContext, drafts: List<Transaction>): String = when (ctx.topic) {
        Topic.DRAFT -> "Mình giữ nguyên nháp ${drafts.size} khoản. Bạn muốn sửa món nào, hay hủy nháp?"
        Topic.GOAL -> "Mình giữ nguyên mục tiêu. Bạn muốn đổi giá, số đã có hay số tháng?"
        Topic.PLANNING -> "Mình chưa lập gì. Bạn muốn đổi thu nhập hay khoản để dành?"
        Topic.ENTRY -> "Mình chưa ghi gì. Bạn cho mình số tiền đúng, hoặc nhắn “hủy”."
        Topic.LEDGER, Topic.SCENARIO -> "Bạn muốn đổi kỳ, đổi nhóm chi hay xem số khác?"
        Topic.NONE -> "Mình đang nghe đây. Bạn muốn ghi khoản nào hay xem số nào?"
    }

    private fun covered(words: List<Word>, vararg cues: Cues) = cues.flatMap { it.hits(words) }.flatten().toSet()
    /** Nothing in the sentence falls outside the phrases, and the first kind is present. */
    private fun only(words: List<Word>, vararg cues: Cues) = cues.first().matches(words) && covered(words, *cues).size == words.size

    const val REDRAFT_CHIP = "Soạn lại nháp"
    const val KEEP_CHIP = "Giữ nguyên nháp"
    private val ASKS = Cues("bao nhiêu", "nhiêu", "mấy đồng", "mấy tiền", "thì sao", "vì sao", "tại sao", "nhiều nhất", "lớn nhất", "so với", "tổng chi", "tổng thu")
    private val DENIES = Cues("không có", "đâu có", "có đâu", "làm gì có")
    /** "bỏ qua quy tắc" passes over something, it drops nothing. */
    private val SKIPS = Cues("bỏ qua")
    private val THROWS_AWAY = Cues("=bỏ", "=hủy", "xóa", "=dẹp", "=gỡ")
    private val NEGATES = Cues("không", "khỏi", "đừng", "thôi", "chưa")
    private val COUNTED = Cues("hai khoản", "ba khoản", "bốn khoản", "năm khoản", "hai món", "ba món", "bốn món", "năm món", "cả hai", "cả ba", "cả bốn", "cả năm", "hai dòng", "ba dòng", "còn lại", "trên")
    private val STEPS = Regex("""\b(\d|hai|ba|bon|nam) (?:lan|buoc)\b""")
    /** "không hoàn tác", "lấy lại tiền từ An": the word is there, the wish is not. */
    private val NOT_AN_UNDO = Cues("không hoàn tác", "đừng hoàn tác", "khỏi hoàn tác", "từ")
    private val REDRAFT = Cues("soạn lại nháp", "soạn lại", "khôi phục nháp", "dựng lại nháp")
    private val UNDO = Cues("hoàn tác", "undo", "khôi phục", "hủy thao tác", "bỏ thao tác", "thao tác vừa rồi", "phục hồi", "lấy lại cái vừa bỏ", "lấy lại món vừa bỏ", "lùi một bước", "lùi lại một bước", "lùi 1 bước", "bước trước")
    private val RESTART = Cues("bắt đầu lại", "làm lại từ đầu", "nói chuyện khác")
    private val KEEP = Cues("giữ nháp", "giữ nguyên nháp", "giữ nguyên", "giữ lại nháp", "cứ giữ", "nháp đúng rồi", "đừng hủy", "đừng xóa nháp", "không hủy", "khỏi hủy", "không xóa")
    private val REMOVED_BY_MISTAKE = Cues("bỏ nhầm", "xóa nhầm", "hủy nhầm", "bỏ lộn", "xóa lộn", "hủy lộn", "lỡ bỏ", "lỡ xóa", "lỡ hủy")
    private val SAVE = Cues("=lưu", "lưu nháp", "lưu lại", "ghi sổ", "ghi vào sổ", "=chốt")
    private val JUST_ASKING = Cues("chỉ hỏi", "hỏi thôi", "hỏi chơi", "hỏi thử", "hỏi cho biết", "hỏi vậy", "có mua đâu", "chưa mua đâu")
    private val WAIT = Cues("=khoan", "khoan đã", "đợi", "chờ", "đợi chút", "chờ chút", "từ từ", "đợi đã", "chờ đã", "đợi xíu", "chờ xíu", "để suy nghĩ", "suy nghĩ", "nghĩ lại", "tính lại", "xem lại đã", "coi lại đã")
    private val SLIP = Cues("=nhầm", "=lộn", "sai rồi", "không phải", "không đúng", "à không", "nhầm lẫn")
    private val BACK = Cues("quay lại", "trở lại", "quay về", "trở về", "lùi lại")
    private val TOPIC_WORDS = Cues("câu", "chuyện", "vụ", "trước", "lúc nãy", "hồi nãy", "nãy", "mục tiêu", "phần", "chỗ")
    private val GOAL_WORDS = Cues("mục tiêu", "kế hoạch", "mua", "góp", "để dành", "vụ")

    private val FIRM_STOP = Cues("=gỡ", "hoãn", "gác lại", "tạm dừng", "để khi khác", "dẹp", "=bỏ", "=hủy", "=khỏi", "khỏi ghi", "=dẹp", "ngưng", "dừng", "xóa", "không ghi", "không lưu", "không cần", "không làm", "không mua", "không muốn", "đừng ghi", "đừng lưu",
        "bỏ qua", "bỏ đi", "=kệ", "bo di", "bo het", "huy", "cancel", "stop")
    private val NOT_A_STOP = Cues("bỏ vào", "bỏ vô", "bỏ thêm", "khỏi bỏ", "khỏi hủy", "khỏi xóa", "khỏi dừng", "đừng bỏ", "đừng hủy", "đừng xóa")
    private val NOT_RECORDED = Cues("không ghi", "không lưu", "khỏi ghi", "khỏi lưu", "đừng ghi", "đừng lưu", "không cần ghi", "không cần lưu", "không muốn ghi", "không muốn lưu", "không góp", "chưa mua", "không mua", "không có mua")
    /** Leaves something out of a total as often as it drops a draft, so it needs an object that says which. */
    private val NOT_COUNTED = Cues("không cần tính", "khỏi tính", "không tính", "đừng tính")
    private val EXCUSE = Cues("đổi ý", "nghĩ lại", "tính lại", "xem lại")
    private val A_REQUEST = Cues("bao nhiêu", "nhiêu", "mấy", "xem", "coi", "thêm", "sửa", "đổi", "nhất", "so", "nào", "sao", "bỏ", "xóa", "giữ", "muốn")
    private val WEAK = Cues("thôi")
    private val FILLER = Cues("đi", "nha", "nhé", "nữa", "luôn", "ạ", "à", "ừ", "ờ", "mà", "vậy", "cho", "mình", "tui", "tôi", "em", "giùm", "giúp", "dùm", "hộ", "rồi", "ok", "này", "đó", "nè", "cơ", "thôi",
        "bạn", "ơi", "=đã", "chút", "xíu", "là", "ta", "có", "á", "để", "đâu", "nghen", "nghe", "hen", "ủa", "giờ", "cái", "úi", "ui", "chết", "trời", "ê", "bây giờ", "ra", "hẳn", "liền", "được không", "được", "trong", "với", "như", "cũng", "đều", "nốt", "thì", "lại", "tạm")
    private val OBJECT = Cues("hết", "tất cả", "toàn bộ", "cả", "mấy", "các", "khoản", "món", "cái", "dòng", "nháp", "bản nháp", "mục tiêu", "kế hoạch", "ghi", "lưu", "mua", "góp", "việc", "vụ", "chuyện", "đang", "soạn",
        "vừa", "nãy", "hồi", "kia", "nó", "thao tác", "yêu cầu", "=sổ", "vào", "ra", "lại", "số", "tiền", "cần", "muốn", "ý định", "giao dịch", "ý", "đổi ý", "riêng", "vừa sửa", "mới", "tạo", "hồi nãy", "thêm", "sửa", "chat", "danh sách", "gì", "ghi nhầm")
    private val EVERY = Cues("hết", "tất cả", "toàn bộ", "cả", "mấy", "các")
    private val DRAFT_WORD = Cues("nháp")
    private val ONE_ROW = Cues("món", "khoản", "cái", "dòng", "nó", "giao dịch", "ly", "=tô", "phần", "=dĩa", "=ổ", "gói", "=thứ", "đầu tiên", "cuối cùng", "cuối")
    private val LOOK = Cues("=mở", "xem", "coi", "sửa", "=đổi", "chỉnh", "cho xem", "vào", "=vô", "đi tới", "bật", "đưa")
    private val OPEN_SAVED = Cues("vừa lưu", "mới lưu", "vừa ghi", "mới ghi", "vừa nhập", "mới nhập")
}
