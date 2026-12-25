package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.EntryResult
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.MultiTransactionParser
import com.example.student_wallet.feature.assistant.data.rules.SpokenMoney
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.VietnameseDateParser
import com.example.student_wallet.feature.assistant.data.rules.Word
import com.example.student_wallet.feature.assistant.data.rules.Words
import java.time.Instant

/**
 * One instruction about the draft on screen: which row, what to do, and the new value. A row changes only when exactly
 * one row is meant; anything less certain asks, and a sentence that is not about the draft returns null.
 *
 * | The row is given by                         | Example                                   |
 * |---------------------------------------------|-------------------------------------------|
 * | its place                                   | "món đầu", "dòng 2", "khoản cuối"         |
 * | its name, and its place among equal names   | "bánh", "cái bánh thứ hai"                |
 * | its name and its present price              | "bánh 10k thành 12k"                      |
 * | the last row that was touched               | "nó", "cái vừa thêm", "hôm qua cơ"        |
 */
internal object DraftCommand {
    fun read(raw: String, drafts: List<Transaction>, categories: List<Category>, context: ConversationContext, forced: Int? = null): Turn? {
        val words = Words(raw).items
        if (words.isEmpty()) return null
        fun has(cues: Cues) = cues.matches(words)
        val focused = context.topic == Topic.DRAFT || context.topic == Topic.NONE || forced != null
        val undoes = has(UNDO) || focused && (has(BACK) || has(REGRET) && VietnameseAmountParser.findAllAmounts(raw).isEmpty())
        if (forced == null && context.canUndo && !has(FROM_SOMEONE) && undoes && !(has(NOT_THAT_ROW) && RowReference.place(words, drafts.size) != null)) return Turn.Undo
        if (drafts.isEmpty() || '?' in raw || has(QUESTION) || has(SAVED)) return null
        // Talking about something else, only a plain instruction still reaches the draft.
        val callsRow = INSTRUCTION.matches(words) && RowReference.named(raw, drafts).size == 1 && VietnameseAmountParser.findAllAmounts(raw).isNotEmpty()
        if (!focused && !callsRow && !INSTRUCTION.hits(words).any { hit -> words.subList(0, hit.first).all { POLITE.isWord(it) } }) return null

        val names = categories.map { it.name }
        if (forced == null) eachClause(raw, drafts, categories, context)?.let { return it }
        val kept = SemanticFrame.asserted(raw)
        val keptWords = Words(kept).items
        val amounts = VietnameseAmountParser.findAllAmounts(kept)
        val removes = REMOVE.hits(words).any { hit -> hit.first == 0 || words.subList(0, hit.first).none { ACTED.matches(listOf(it)) } }
        val changes = has(CHANGE)
        // "lát nữa ghé mua hộp bút 60k" and "học thêm hết 1tr5" share a word with "thêm trà sữa 30k", not its meaning.
        val opensAdd = ADD.hits(words).any { hit -> words.subList(0, hit.first).all { POLITE.isWord(it) || JOINS.isWord(it) } }
        val appends = has(APPEND) && (amounts.isEmpty() && opensAdd || amounts.isNotEmpty() && (opensAdd || has(ADDS_HERE) || FORGOT.hits(words).any { it.first == 0 } || words.last().folded == "nua" || words.dropLast(1).lastOrNull()?.folded == "nua") &&
            SentencePurpose(raw, names).purpose in setOf(Purpose.ENTRY, Purpose.UNCLEAR) && !HAS_MONEY.matches(words))

        val pointed = RowReference.place(words, drafts.size)
        if (forced == null && has(NOT_THAT_ROW) && amounts.isEmpty()) elsewhere(keptWords, drafts, categories, context)?.let { return it }
        val byAmount = AMOUNT_TARGET.find(FoldedText.fold(raw))?.let { hit ->
            VietnameseAmountParser.parse(hit.groupValues[1])?.let { value -> drafts.indices.filter { drafts[it].amount == value }.singleOrNull() }
        }
        val named = RowReference.named(raw, drafts)
        // Several rows of one name: its present price or "thứ hai" tells them apart.
        val apart = named.takeIf { it.size > 1 }?.let { rows ->
            rows.filter { i -> amounts.size > 1 && amounts.any { it.amount == drafts[i].amount } || removes && amounts.any { it.amount == drafts[i].amount } }.singleOrNull()
                ?: RowReference.among(words, rows)
        }
        val recent = (context.lastRow?.takeIf { it in drafts.indices } ?: drafts.indices.singleOrNull()).takeIf { RowReference.pointsBack(words) }
        val target = forced ?: apart ?: pointed ?: byAmount ?: named.singleOrNull() ?: recent

        // "thêm trứng nên là 35k": the extra explains the new price, it is not another row.
        if (forced == null && focused && has(RESULT) && amounts.size == 1 && pointed == null && byAmount == null && named.size != 1) {
            val row = context.lastRow?.takeIf { it in drafts.indices } ?: drafts.indices.singleOrNull() ?: return which(raw, context)
            return Turn.Edit(row, drafts[row].copy(amount = amounts.single().amount))
        }
        if (appends && !changes && !removes && pointed == null && byAmount == null && recent == null) {
            val rest = APPEND_WORDS.fold(raw.replace(JOINED, "")) { text, word -> text.replace(Regex("""(?iu)(?<![\p{L}])$word(?![\p{L}])"""), " ") }.replace(Regex("""\s+"""), " ").trim(' ', ',', '.')
            if (amounts.isEmpty()) return if (rest.isNotEmpty() && opensAdd && Words(rest).items.size <= 5)
                Turn.Question("“$rest” bao nhiêu tiền?", context.copy(missingAmount = rest, appending = true)) else null
            return when (val entry = MultiTransactionParser.parse(rest, names) ?: MultiTransactionParser.single(rest, names)) {
                is EntryResult.Entries -> if (drafts.size + entry.rows.size <= MAX_ROWS) Turn.Append(entry.rows)
                    else Turn.Question("Mỗi lần mình nhận tối đa $MAX_ROWS khoản. Bạn lưu nháp này trước nhé.", context)
                is EntryResult.Ask -> Turn.Question(entry.question, context)
                null -> null
            }
        }
        val day = VietnameseDateParser.findDayOffset(kept)?.dayOffset
        val payment = PAYMENTS.firstOrNull { (cues, _) -> has(cues) }?.second
        if (removes) {
            // "không tính ăn uống" is about a total; a row has to be called by its own name for that.
            val row = target ?: (if (has(NOT_COUNTED) && drafts.none { RowReference.alike(raw, it.note) }) null else sameCategory(raw, drafts, names)) ?: return if (named.size > 1) which(raw, context) else null
            if (amounts.any { it.amount != drafts[row].amount } && byAmount == null) return null
            return Turn.Revised(drafts.filterIndexed { i, _ -> i != row })
        }
        fun revised(old: Transaction) = old.copy(
            timestampEpochMillis = day?.let { Instant.ofEpochMilli(context.now).atZone(context.zone).plusDays(it.toLong()).toInstant().toEpochMilli() } ?: old.timestampEpochMillis,
            paymentMethod = payment ?: old.paymentMethod,
        )
        // "cả hai khoản là hôm qua", "tất cả trả bằng momo".
        if (drafts.size > 1 && target == null && named.isEmpty() && amounts.isEmpty() && (day != null || payment != null) && has(EVERY_ROW)) return Turn.Revised(drafts.map(::revised))

        // "hôm qua cơ", "à nhầm, 50k": only the new value, so it belongs to the row last talked about.
        val corrects = has(SLIP) || changes || kept != Words(raw).source
        val paying = PAYMENTS.flatMap { it.first.hits(keptWords) }.flatten().toSet()
        val around = keptWords.filterIndexed { i, word -> amounts.none { word.start in it.start until it.endExclusive } && i !in paying && !AROUND_VALUE.isWord(word) && !DAY_WORDS.isWord(word) }
        val onlyValue = focused && context.topic == Topic.DRAFT && target == null && named.isEmpty() && keptWords.isNotEmpty() &&
            CategoryKeywordMatcher.match(kept, names) == null && (around.isEmpty() || has(MISTAKE) && around.size <= 2 && CategoryKeywordMatcher.match(around.joinToString(" ") { it.folded }, names) == null)
        if (onlyValue && (corrects || amounts.isEmpty() && (day != null || payment != null))) {
            val row = context.lastRow?.takeIf { it in drafts.indices } ?: drafts.indices.singleOrNull() ?: return which(raw, context)
            // "nhầm 10 nghìn, 48k thôi": the first figure is the mistake, not the price.
            val value = amounts.filterNot { hit -> amounts.size > 1 && words.lastOrNull { it.endExclusive <= hit.start }?.let { WRONG.isWord(it) } == true }.map { it.amount }.distinct()
            if (value.size > 1 || value.isEmpty() && day == null && payment == null) return null
            return Turn.Edit(row, revised(drafts[row]).copy(amount = value.singleOrNull() ?: drafts[row].amount))
        }
        val stated = target != null && (changes || forced != null || pointed != null || apart != null || recent != null || LINKS.hits(words).isNotEmpty())
        val figure = amounts.map { it.amount }.distinct().let { all ->
            // "từ 10k lên 12k", "bánh 10k thành 12k": the present price only identifies the row.
            if (target != null && (all.size > 1 || byAmount != null)) all.filter { it != drafts[target].amount } else all
        }
        if (figure.size > 1 || figure.isNotEmpty() && !changes && !stated) return if (figure.size == 1) sameName(raw, named, figure.single(), drafts, words, context) else null
        if (figure.isEmpty() && day == null && payment == null && !changes && !has(LINKS)) return null
        val row = target ?: (if (figure.isEmpty() || has(ORDERS_CHANGE)) sameCategory(raw, drafts, names) else null)
            ?: return if (named.size > 1 && (figure.isNotEmpty() || day != null || payment != null)) which(raw, context) else null
        val old = drafts[row]
        val category = CategoryKeywordMatcher.match(afterLink(kept), names, old.type)?.takeIf { figure.isEmpty() && day == null && payment == null && it != old.categoryName }
            ?.let { name -> categories.find { it.name == name && it.type == old.type } }
        if (figure.isEmpty() && day == null && payment == null && category == null) return null
        val changed = revised(old).copy(
            amount = figure.singleOrNull() ?: old.amount,
            categoryId = category?.id ?: old.categoryId, categoryName = category?.name ?: old.categoryName, categoryEmoji = category?.emoji ?: old.categoryEmoji,
        )
        return if (pointed != null) Turn.Revised(drafts.mapIndexed { i, it -> if (i == row) changed else it }) else Turn.Edit(row, changed)
    }

    /** "Trà uống hôm qua, cơm vẫn hôm nay": one instruction per clause, each naming its own row. All of them apply or none. */
    private fun eachClause(raw: String, drafts: List<Transaction>, categories: List<Category>, context: ConversationContext): Turn? {
        val source = Words(raw)
        val clauses = source.items.groupBy { it.clause }.values.map { source.source.substring(it.first().start, it.last().endExclusive) }
        if (clauses.size < 2) return null
        val rows = clauses.map { RowReference.named(it, drafts).singleOrNull() ?: return null }
        if (rows.distinct().size != rows.size) return null
        var changed = drafts
        for ((clause, row) in clauses.zip(rows)) {
            if (STAYS.matches(Words(clause).items)) continue
            changed = when (val turn = read(clause, changed, categories, context.copy(undo = emptyList()), forced = row)) {
                is Turn.Edit -> changed.toMutableList().also { it[turn.index] = turn.row }
                is Turn.Revised -> turn.rows.takeIf { it.size == changed.size } ?: return null
                else -> return null
            }
        }
        return if (changed == drafts) null else Turn.Revised(changed)
    }

    /**
     * Whether a sentence nothing could carry out was an instruction about the draft. "sửa xe 80k" and "bỏ ống heo 20k"
     * use the same verbs for something new.
     */
    fun attempted(raw: String, drafts: List<Transaction>, context: ConversationContext): Hold? {
        if (drafts.isEmpty() || '?' in raw) return null
        val words = Words(raw).items
        // Saved entries, questions and the ledger are other matters. "mấy thứ lặt vặt" counts nothing and asks nothing.
        if (ASKS.matches(words) || SAVED.matches(words) || LEDGER_TALK.matches(words) || UNDO.matches(words) || REGRET.matches(words) || BROUGHT_BACK.matches(words)) return null
        val points = pointsAtRow(raw, words, drafts)
        val removes = removes(words) || context.topic == Topic.DRAFT && words.size <= 12 && DialogueControl.dropsSomething(words)
        val changes = opens(ORDERS_CHANGE, words) && (points || TO_VALUE.matches(words) || words.size <= 3 && VietnameseAmountParser.findAllAmounts(raw).isEmpty())
        if (!removes && !changes && !(points && CHANGE.matches(words))) return null
        if (context.topic != Topic.DRAFT && !points && !(changes && TO_VALUE.matches(words))) return null
        // With a price that is on no row, the same verbs name something paid for: "bỏ ống heo 20k", "sửa xe 80k".
        val amounts = VietnameseAmountParser.findAllAmounts(raw)
        if (removes && amounts.isNotEmpty() && RowReference.place(words, 99) == null && amounts.none { hit -> drafts.any { it.amount == hit.amount } }) return null
        if (!points && amounts.isNotEmpty() && (removes || !TO_VALUE.matches(words))) return null
        return if (removes) Hold.REMOVE else Hold.CHANGE
    }

    /** Whether the older rules, which read without marks, may treat this as an edit: "đòi lại", "gội đầu" and "bố cho" only look like one. */
    fun mayEdit(raw: String, drafts: List<Transaction>): Boolean {
        val words = Words(raw).items
        if (LEDGER_TALK.matches(words) || ASKS.matches(words) || SAVED.matches(words)) return false
        val points = pointsAtRow(raw, words, drafts)
        if (points) return true
        val ordered = opens(ORDERS_CHANGE, words) || CHANGE.matches(words) || PAYMENTS.any { it.first.matches(words) }
        return if (VietnameseAmountParser.findAllAmounts(raw).isEmpty()) ordered || removes(words) else ordered && TO_VALUE.matches(words)
    }

    private fun pointsAtRow(raw: String, words: List<Word>, drafts: List<Transaction>) =
        RowReference.place(words, 99) != null || RowReference.named(raw, drafts).isNotEmpty() || RowReference.pointsBack(words)
    private fun removes(words: List<Word>) = opens(REMOVE, words)
    private fun opens(cues: Cues, words: List<Word>) = cues.hits(words).any { hit -> words.subList(0, hit.first).all { POLITE.isWord(it) || it.clause != words[hit.first].clause } }

    /** Completes an instruction that only lacked its row, or a choice between changing a row and adding one. */
    fun finish(raw: String, drafts: List<Transaction>, categories: List<Category>, context: ConversationContext): Turn? {
        val asked = context.unfinished ?: return null
        if (drafts.isEmpty()) return null
        val words = Words(raw).items
        val ready = context.copy(awaiting = null, unfinished = null, draftFocus = true)
        if (context.awaiting == Slot.SAME_NAME) {
            val row = context.lastRow ?: return null
            val amount = VietnameseAmountParser.findAllAmounts(asked).singleOrNull()?.amount ?: return null
            val given = VietnameseAmountParser.findAllAmounts(raw)
            return when {
                given.any { it.amount != amount } -> null
                ADDS_NEW.matches(words) && words.all { ADDS_NEW.isWord(it) || POLITE.isWord(it) || ROW_WORDS.isWord(it) } -> read("thêm $asked", drafts, categories, ready)
                ORDERS_CHANGE.matches(words) && words.size <= 8 -> Turn.Edit(row, drafts[row].copy(amount = amount))
                else -> null
            }
        }
        if (words.size > 7) return null
        val rows = if (EVERY_ROW.matches(words)) drafts.indices.toList() else listOfNotNull(RowReference.place(words, drafts.size) ?: words.singleOrNull()?.folded?.toIntOrNull()?.let { RowReference.nth(it.toString(), drafts.size) }
            ?: VietnameseAmountParser.findAllAmounts(raw).singleOrNull()?.let { given -> drafts.indices.filter { drafts[it].amount == given.amount }.singleOrNull() })
        val row = rows.singleOrNull() ?: return null
        return read(asked, drafts, categories, ready, forced = row)
    }

    /** "không phải khoản đó, khoản thứ hai": the same change on another row, instead of the one just made. */
    private fun elsewhere(words: List<Word>, drafts: List<Transaction>, categories: List<Category>, context: ConversationContext): Turn? {
        val edit = context.lastEdit ?: return null
        val before = context.undo.lastOrNull() ?: return null
        val row = RowReference.place(words, before.size) ?: return null
        return when (val turn = read(edit, before, categories, context.copy(undo = emptyList()), forced = row)) {
            is Turn.Edit -> Turn.Revised(before.toMutableList().also { it[turn.index] = turn.row }, replacesLast = true)
            is Turn.Revised -> turn.copy(replacesLast = true)
            else -> null
        }
    }

    /** "cà phê 25k" with a coffee already in the draft: a new price or another cup, only the user knows. */
    private fun sameName(raw: String, named: List<Int>, amount: Long, drafts: List<Transaction>, words: List<Word>, context: ConversationContext): Turn? {
        val row = named.singleOrNull() ?: return null
        if (context.topic != Topic.DRAFT || drafts[row].amount == amount) return null
        val note = FoldedText.fold(RowReference.spelling(drafts[row].note)).trim().split(' ')
        val left = words.filter { word -> VietnameseAmountParser.findAllAmounts(raw).none { word.start in it.start until it.endExclusive } }
        // Any further word makes it another thing: "cà phê sữa 25k".
        if (left.any { it.folded !in note && it.folded !in listOf("cafe", "caphe", "coffee", "cf") && !AROUND_VALUE.isWord(it) }) return null
        return Turn.Question("Nháp đã có “${drafts[row].note}”. Bạn muốn sửa thành ${MoneyFormatter.format(amount)} hay ghi thêm khoản mới?",
            context.copy(awaiting = Slot.SAME_NAME, unfinished = raw, lastRow = row), listOf("Sửa thành ${MoneyFormatter.format(amount)}", "Ghi khoản mới"))
    }

    private const val MAX_ROWS = 12
    /** "sửa ... thành 80k" gives a new value; "đổi nhớt 150k" names something paid for. */
    private val TO_VALUE = Cues("thành", "lên", "xuống", "còn", "sang", "về", "là", "sửa lại", "đổi lại", "chỉnh lại")
    private val STAYS = Cues("vẫn", "giữ", "giữ nguyên", "để yên", "không đổi")

    private fun which(raw: String, context: ConversationContext) =
        Turn.Question("Có nhiều dòng khớp nên mình chưa đổi gì. Bạn ghi số thứ tự, ví dụ “dòng 2”.", context.held(if (REMOVE.matches(Words(raw).items)) Hold.REMOVE else Hold.CHANGE).copy(awaiting = Slot.ROW, unfinished = raw))

    /** "giữ xe" for a row noted "gửi xe": another name for the only row of that category. */
    private fun sameCategory(raw: String, drafts: List<Transaction>, names: List<String>): Int? {
        val category = CategoryKeywordMatcher.match(raw, names) ?: return null
        val row = drafts.indices.filter { drafts[it].categoryName == category }.singleOrNull() ?: return null
        // "sửa bánh mì" must not change "bún mọc" because both are food: the name has to share a word, or be the category itself.
        return row.takeIf { RowReference.alike(raw, drafts[row].note) || category.split('/', '&').any { part -> FoldedText(raw).find(part.trim(), false).isNotEmpty() } }
    }

    private fun afterLink(text: String) = Regex("""(?iu)(?:danh mục|thuộc|sang|thành|vào)\s""").findAll(text).lastOrNull()?.let { text.substring(it.range.last + 1) }.orEmpty()

    private val AMOUNT_TARGET = Regex("""\b(?:khoan|dong|cai|mon|muc) (\d+(?:[.,]\d+)*\s*(?:k|nghin|ngan|tr|trieu|d|dong)?)\b""")

    private val UNDO = Cues("hoàn tác", "khôi phục", "phục hồi", "undo", "như cũ", "lấy lại", "đừng bỏ", "đừng xóa", "bỏ nhầm", "xóa nhầm", "thêm lại",
        "để lại như", "vào lại", "vô lại", "lùi một bước", "lùi lại một bước", "bước trước", "hủy thao tác", "thao tác vừa rồi", "lỡ tay", "lỡ xóa", "lỡ bỏ")
    private val BACK = Cues("trở lại", "quay lại", "đổi ý")
    private val REGRET = Cues("trả lại", "bấm nhầm", "bấm lộn", "nhầm rồi", "lộn rồi", "cho lại", "giữ lại", "để lại")
    private val FROM_SOMEONE = Cues("từ")
    private val SAVED = Cues("đã lưu", "trong sổ", "khỏi sổ", "vừa lưu", "mới lưu", "giao dịch", "hạn mức", "ngân sách", "giới hạn chi")
    private val LEDGER_TALK = Cues("xem nào", "coi thử", "cho tui coi", "cho mình coi", "cho mình xem", "cho tui xem", "phép tính", "tổng chi", "tổng thu", "tháng này", "tháng trước", "tuần này", "tuần trước", "nhóm chi")
    private val QUESTION = Cues("bn", "bnhieu", "thì sao", "bao nhiêu", "nhiêu", "mấy", "vì sao", "tại sao", "nhiều nhất", "lớn nhất", "cao nhất", "tốn nhất", "ít nhất", "so với")
    private val NOT_COUNTED = Cues("không tính", "khỏi tính", "đừng tính")
    private val BROUGHT_BACK = Cues("vừa bỏ", "mới bỏ", "vừa xóa", "mới xóa", "vừa hủy", "mới hủy")
    private val ASKS = Cues("bao nhiêu", "nhiêu", "mấy đồng", "mấy tiền", "mấy lần", "vì sao", "tại sao", "nhiều nhất", "lớn nhất", "cao nhất", "so với", "thì sao", "nào")
    private val REMOVE = Cues("=bỏ", "xóa", "gỡ", "gạch", "loại", "hủy", "không tính", "không ghi", "khỏi ghi", "khỏi tính", "đừng ghi", "đừng tính", "không lưu", "khỏi lưu", "đừng lưu", "bo")
    /** "mua bò kho", "ăn bò": typed without marks these look like "bỏ". */
    private val ACTED = Cues("mua", "ăn", "uống", "trả")
    private val CHANGE = Cues("sửa", "đổi", "chỉnh", "cập nhật", "chuyển sang", "chuyển về", "chuyển ngày", "chuyển qua", "dời", "thành", "mới đúng", "đúng ra", "nhầm", "lộn",
        "ghi sai", "chứ không phải", "không phải", "phải là", "lên", "xuống", "còn có", "thuộc", "thực ra", "thật ra", "thực tế", "chính xác", "đúng là", "mới phải", "mới chuẩn")
    private val ORDERS_CHANGE = Cues("sửa", "đổi", "chỉnh", "cập nhật")
    private val LINKS = Cues("là", "có", "chỉ", "lận", "mà", "bằng", "qua", "về", "sang", "thuộc", "chứ", "cơ", "thôi")
    private val APPEND = Cues("thêm", "bổ sung", "còn .. nữa", "nữa", "quên", "sót", "còn thiếu")
    private val ADD = Cues("thêm", "ghi thêm", "bổ sung", "cộng thêm", "tính thêm", "cho thêm")
    private val ADDS_HERE = Cues("thêm vào", "vào danh sách", "vào nháp", "vô nháp", "còn thiếu", "còn sót", "ghi thêm", "bổ sung", "thêm cả")
    private val FORGOT = Cues("quên", "sót", "còn")
    private val JOINS = Cues("với cả", "với", "và", "và cả", "còn", "quên", "ghi")
    private val HAS_MONEY = Cues("có sẵn", "đã có", "đang có", "hiện có")
    private val ADDS_NEW = Cues("mới", "thêm", "ghi thêm", "khoản mới", "khác")
    private val ROW_WORDS = Cues("khoản", "món", "ghi", "là")
    private val APPEND_WORDS = listOf("cộng thêm", "tính thêm", "cho thêm", "thêm vào đó", "vào đó", "vào danh sách này", "vào danh sách", "thêm vào danh sách này", "ghi thêm", "bổ sung", "thêm vào", "thêm", "còn sót", "còn thiếu", "sót", "quên", "nữa", "vô nháp", "vào nháp", "còn", "đi", "khoản", "món",
        "nha", "nhé", "tui", "mình")
    private val JOINED = Regex("""(?iu)^\s*(?:(?:à|ừ|rồi|cho|với cả|và cả|với|và|ghi)\s+)+""")
    private val INSTRUCTION = Cues("sửa", "=đổi", "chỉnh", "cập nhật", "=bỏ", "xóa", "gỡ", "thêm", "ghi thêm", "bổ sung")
    private val POLITE = Cues("mình", "tui", "tôi", "em", "giúp", "giùm", "dùm", "hộ", "à", "ừ", "thôi", "vậy", "nha", "nhé", "đi", "cho", "ơi", "bạn", "rồi", "thì")
    private val NOT_THAT_ROW = Cues("không phải khoản", "không phải món", "không phải cái", "không phải dòng", "sai dòng", "sai khoản", "sai món", "nhầm dòng", "nhầm khoản", "nhầm món", "lộn món", "lộn dòng", "=nhầm", "=lộn", "không phải")
    private val SLIP = Cues("nhầm", "lộn", "ý là", "ý mình", "ý tui", "ý tôi", "mới đúng", "thực ra", "thật ra", "đúng ra", "phải là", "sửa", "sửa lại", "đổi")
    private val EVERY_ROW = Cues("cả hai", "cả ba", "cả bốn", "cả 2", "cả 3", "cả 4", "tất cả", "toàn bộ", "hết các", "mấy món", "mấy khoản", "các khoản", "các món", "hai khoản", "hai món", "đều")
    private val AROUND_VALUE = Cues("là", "cơ", "à", "ừ", "nha", "nhé", "nè", "ạ", "thôi", "mới", "đúng", "nhầm", "lộn", "ý", "mình", "tui", "tôi", "em", "phải", "thực", "thật", "ra", "chứ", "trả", "bằng", "qua", "sửa", "lại",
        "đổi", "thành", "hết", "có", "chỉ", "lận", "giá", "rồi", "đã", "mua", "ăn", "từ", "hồi", "của", "ngày", "đi", "vào", "cho", "chính", "xác", "số", "tiền", "tăng", "giảm", "lên", "xuống", "còn", "chuẩn", "chuyện", "lúc", "bữa", "giùm", "giúp", "dùm", "hộ", "với", "bạn")
    private val RESULT = Cues("nên là", "nên thành", "nên hết", "nên tổng", "nên lên", "nên còn", "thành ra")
    private val WRONG = Cues("nhầm", "lộn", "sai", "thừa", "dư")
    private val MISTAKE = Cues("nhầm", "lộn", "mới đúng", "=sai", "ghi sai")
    private val DAY_WORDS = Cues("hôm", "bữa", "nay", "qua", "kia", "sáng", "trưa", "chiều", "tối", "ngày", "trước")
    private val PAYMENTS = listOf(
        Cues("chuyển khoản", "ck", "ngân hàng", "quẹt thẻ") to PaymentMethod.BANK_TRANSFER, Cues("momo") to PaymentMethod.MOMO, Cues("tiền mặt") to PaymentMethod.CASH,
    )
}
