package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.MoneyDirection
import com.example.student_wallet.feature.assistant.data.rules.SpokenMoney
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.Word
import com.example.student_wallet.feature.assistant.data.rules.Words

/**
 * What each figure in a sentence about a goal stands for. The nearest word decides, so one sentence can give several.
 *
 * | Said                                             | Slot                                      |
 * |--------------------------------------------------|-------------------------------------------|
 * | giá, mua, the name of the thing                  | [price]                                   |
 * | có sẵn, đã để dành được; "0 đ", "chưa có gì"      | [saved]                                   |
 * | có thêm, để dành thêm                            | [moreSaved]                               |
 * | góp X mỗi tháng                                  | [monthly]                                 |
 * | trong, còn, thành, tức N tháng                   | [months], the time in all                 |
 * | thêm N tháng, bớt N tháng                        | [moreMonths], unless the result is given  |
 * | "thay cho 6 tháng", "từ 6 tháng"                 | the old value, ignored                    |
 */
internal class GoalSlots(raw: String, name: String? = null) {
    val source = Words(raw).source
    val words = Words(raw).items
    private val folded = FoldedText.fold(source)
    private val nameWords = name?.let { Words(it).items.map(Word::folded) }.orEmpty().toSet()
    private val amounts = VietnameseAmountParser.findAllAmounts(source)
    private val used = mutableListOf<IntRange>()

    var price: Long? = null; private set
    var saved: Long? = null; private set
    var moreSaved: Long? = null; private set
    var monthly: Long? = null; private set
    var months: Int? = null; private set
    var moreMonths: Int? = null; private set
    /** "còn thiếu 12 triệu": what is still to be saved. */
    var lacking: Long? = null; private set
    /** "lương 7 triệu, trọ 2 triệu": what comes in and what has to go out, neither of which is put aside already. */
    var income: Long? = null; private set
    var mandatory: Long? = null; private set
    /** Figures nothing around them explains. */
    val loose = mutableListOf<Long>()

    init {
        for (hit in amounts) {
            used += hit.start until hit.endExclusive
            val before = words.filter { it.endExclusive <= hit.start }.takeLast(7).let { near -> near.filter { it.clause == near.last().clause } }
            val after = words.filter { it.start >= hit.endExclusive }.take(3).let { near -> near.filter { it.clause == (before.lastOrNull() ?: near.first()).clause } }
            fun last(cues: Cues) = cues.hits(before).maxOfOrNull { it.last } ?: -1
            val have = last(HAVE)
            val cost = maxOf(last(PRICE), before.indexOfLast { it.folded in nameWords && it.folded.length > 1 })
            val each = PER_MONTH.hits(after).any { it.first == 0 } || last(MONTHLY).let { it >= 0 && it == before.lastIndex }
            val lacks = last(LACKS)
            // "tiết kiệm từ lương được 3 triệu" is still money put aside.
            val kept = have >= 0 && before.lastOrNull()?.folded == "duoc"
            when {
                last(EARNS).let { it > maxOf(have, cost, lacks) && it > last(OWES) } && !kept -> income = hit.amount
                last(OWES) > maxOf(have, cost, lacks) -> mandatory = (mandatory ?: 0) + hit.amount
                lacks > maxOf(have, cost) -> lacking = hit.amount
                each -> monthly = hit.amount
                last(MORE) > have && have >= 0 || MORE_SAVED.matches(before) -> moreSaved = hit.amount
                have > cost -> saved = hit.amount
                cost >= 0 && price == null -> price = hit.amount
                else -> loose += hit.amount
            }
        }
        ZERO.find(folded)?.takeIf { saved == null }?.let { saved = 0; used += it.range }
        if (saved == null && NOTHING.matches(words)) saved = 0
        lacking?.let { left ->
            val known = price
            // With the price given, what is missing says what is there; without it, it is all there is to save for.
            if (known == null) { price = left; saved = 0 } else if (saved == null && left <= known) saved = known - left
        }
        readMonths()
    }

    private fun readMonths() {
        val lengths = LENGTH.findAll(folded).mapNotNull { hit ->
            val number = hit.groupValues[1]
            val count = if (number == "nua") 0.5 else (number.toIntOrNull() ?: SpokenMoney.count(number.substringBefore(' ')) ?: return@mapNotNull null).toDouble() +
                if (' ' in number) SpokenMoney.count(number.substringAfter(' ')) ?: 0 else 0
            val unit = if (hit.groupValues[2] == "nam") 12 else 1
            val total = count * unit + if (hit.groupValues[3].isNotEmpty()) unit * 0.5 else 0.0
            // "góp 2 triệu một tháng" is a rate, not a length.
            if (total % 1.0 != 0.0 || total == 1.0 && (monthly != null || PER_MONTH_TEXT.containsMatchIn(folded))) null else hit.range to total.toInt()
        }.toList()
        val totals = mutableListOf<Pair<Int, Boolean>>()
        for ((range, count) in lengths) {
            used += range
            val before = folded.take(range.first).trimEnd()
            when {
                OLD.containsMatchIn(before) || BECOMES.containsMatchIn(folded.drop(range.last + 1)) -> Unit
                LONGER.containsMatchIn(before) -> moreMonths = count
                SHORTER.containsMatchIn(before) -> moreMonths = -count
                else -> totals += count to RESULT.containsMatchIn(before)
            }
        }
        // "thêm N tháng, tức M tháng": the result is what the user is sure of.
        months = (totals.lastOrNull { it.second } ?: totals.lastOrNull())?.first
        if (months != null) moreMonths = null
    }

    val given get() = listOf(price, saved, moreSaved, monthly, months, moreMonths).any { it != null }
    /** Words that carry no figure. */
    val around = words.filter { word -> used.none { word.start in it } && word.folded.any { !it.isDigit() } && word.folded !in nameWords }

    companion object {
        private val HAVE = Cues("có", "đã có", "có sẵn", "sẵn", "để dành được", "để dành", "để được", "đã để", "dành được", "đã dành", "tích góp được", "tích góp", "đã tích", "tích lũy được", "đang có", "gom góp được", "tiết kiệm được", "tiết kiệm", "dành dụm được", "dành dụm", "tích được", "gom được", "góp được", "đã góp", "trong tay", "tiền đã có")
        private val EARNS = Cues("lương", "thu nhập", "trợ cấp", "học bổng", "ba mẹ cho", "mẹ cho")
        private val OWES = Cues("tiền trọ", "trọ", "tiền nhà", "tiền phòng", "học phí", "cố định", "bắt buộc", "tiền điện", "tiền nước")
        private val LACKS = Cues("còn thiếu", "thiếu", "còn phải góp", "còn lại phải góp", "cần thêm")
        private val MORE = Cues("thêm")
        private val MORE_SAVED = Cues("có thêm", "góp thêm", "để dành thêm", "tiết kiệm thêm", "được thêm", "dành thêm")
        private val PRICE = Cues("giá", "loại", "máy", "bản", "con", "chiếc", "cái", "mua", "sắm", "tậu", "mục tiêu", "nhắm", "ngắm", "đổi", "lên đời")
        val PER_MONTH = Cues("mỗi tháng", "một tháng", "hàng tháng", "1 tháng", "từng tháng", "/ tháng")
        private val MONTHLY = Cues("mỗi tháng góp", "mỗi tháng để dành", "mỗi tháng để dành được", "mỗi tháng góp được", "mỗi tháng bỏ ra", "mỗi tháng dành", "mỗi tháng", "một tháng góp", "hàng tháng góp", "tháng góp", "tháng góp được")
        val NOTHING = Cues("chưa có gì", "chưa có", "không có gì", "không có đồng", "đồng nào", "chưa được đồng", "chưa để dành", "chưa tiết kiệm", "chưa góp", "chưa dành", "từ con số 0", "từ số không")
        private val ZERO = Regex("""(?:\b(?:co|co san|san|duoc|la|dang) )0 ?(?:d|dong|k|vnd)?\b(?![.,]?\d)""")
        private val PER_MONTH_TEXT = Regex("""\b(?:moi|hang|tung) thang\b|\bgop\b.*\b(?:mot|1) thang\b|\b(?:nhieu|may|chenh) (?:mot|1) thang\b""")
        private val LENGTH = Regex("""\b(nua|\d{1,3}|muoi (?:mot|hai|ba|bon|lam|sau|bay|tam|chin)|mot|hai|ba|bon|tu|nam|sau|bay|tam|chin|muoi) (thang|nam)( ruoi)?\b(?! (?:nay|truoc|sau|toi|roi|do|ay)\b)""")
        private val LONGER = Regex("""\b(?:them|keo dai|gian ra|lui|cong)(?: (?:them|ra|them khoang))*$""")
        private val SHORTER = Regex("""\b(?:bot|giam|giam di|bot di|rut ngan|rut bot|som hon|it hon)(?: di)?$""")
        private val RESULT = Regex("""\b(?:tuc|tuc la|thanh|con|xuong|len|nghia la|tong|tong cong|la|vi chi|lay|bang)(?: (?:con|la|chi))*$""")
        private val OLD = Regex("""\b(?:thay cho|thay vi|khong phai|chu khong phai|thay)$""")
        private val BECOMES = Regex("""^ (?:thanh|xuong|len|sang|bang|xuong con) (?:\d|mot|hai|ba|bon|nam|sau|bay|tam|chin|muoi|nua)""")
    }
}

/**
 * Saving up for one thing: price, what is saved already, how many months. The three can come in any order and be changed
 * later. A sentence counts as an answer only if every word in it can belong to one, so an entry or a question asked in
 * between is read as what it is.
 */
internal object GoalDialogue {
    private const val WORTH_SAVING_FOR = 1_000_000L

    /** "Tôi muốn mua laptop 15 triệu", "nhắm cái đàn 8 triệu, đã có 2 triệu", "mua tủ 6 triệu trong 3 tháng". */
    fun start(raw: String, names: List<String>): Turn? {
        val all = Words(raw).items
        val words = all.dropWhile { ASIDE.isWord(it) }
        if (words.isEmpty() || NEVER.matches(words)) return null
        val named = name(raw)
        val slots = GoalSlots(raw, named)
        val timed = (slots.months != null || slots.monthly != null || PLANS.matches(words)) && slots.price != null
        val hit = wish(words) ?: BUY.hits(words).firstOrNull().takeIf { timed } ?: return null
        val clause = words.filter { it.clause == words[hit.first].clause }
        // "tháng sau mình muốn bắt đầu để dành mua": anything may come first as long as it is not another matter.
        val opening = words.take(hit.first).filterNot { OPENING.isWord(it) }
        if (!timed && (opening.isNotEmpty() && (slots.price == null || opening.size > 5 || ELSEWHERE.matches(opening)) || '?' in raw) || NOT_A_WISH.matches(clause)) return null
        if (words.take(hit.first).any { MoneyDirection.PEOPLE.isWord(it) && !OPENING.isWord(it) } || HAPPENED.matches(clause)) return null
        val price = slots.price ?: slots.loose.firstOrNull()
        if (price == null) {
            val food = CategoryKeywordMatcher.match(raw, names) == CategoryKeywordMatcher.FOOD
            return if (named == null || food || slots.given || words.size > 8 || words.any { it.folded.any(Char::isDigit) }) null else Turn.Goal(0, null, null, name = named)
        }
        if (price < WORTH_SAVING_FOR && !timed || slots.loose.size > 1 || slots.months?.let { it !in 1..120 } == true) return null
        val goal = Turn.Goal(price, slots.saved, slots.months, slots.income, slots.mandatory, name = named).spread(slots.monthly)
        // A second figure that was not understood may be what is saved already. Working from zero would be a wrong answer.
        val unread = slots.loose.singleOrNull()?.takeIf { slots.price != null && goal.saved == null && slots.monthly == null } ?: return goal
        val money = MoneyFormatter.format(unread)
        return Turn.Question("$money là số bạn đã có hay số muốn góp mỗi tháng?", ConversationContext(goal = goal), listOf("Đã có $money", "Mỗi tháng góp $money"))
    }

    /** "Muốn mua laptop mà vẫn đủ tiền đi chơi": a wish and a worry. The price comes first; what it leaves is shown with the result. */
    fun worried(raw: String, names: List<String>): Turn.Goal? {
        if (SemanticFrame.ADVICE.matches(Words(raw).items)) return null
        return WORRY.find(raw)?.let { start(raw.substring(0, it.range.first), names) }?.takeIf { it is Turn.Goal && it.target == 0L } as? Turn.Goal
    }

    private fun wish(words: List<Word>) = WANT_TO_BUY.hits(words).minWithOrNull(compareBy({ it.first }, { -it.last }))

    /** What is being bought, for the replies: "laptop", "xe máy". */
    fun name(raw: String): String? {
        val words = Words(raw).items
        val source = Words(raw).source
        val hit = wish(words) ?: BUY.hits(words).firstOrNull() ?: return null
        val end = VietnameseAmountParser.findAllAmounts(raw).firstOrNull { it.start > words[hit.last].start }?.start
        val named = words.drop(hit.last + 1).takeWhile { (end == null || it.start < end) && it.clause == words[hit.last].clause }.dropWhile { ARTICLE.isWord(it) }.dropLastWhile { AROUND.isWord(it) }
        return if (named.size in 1..4) source.substring(named.first().start, named.last().endExclusive) else null
    }

    /** An answer or a change to the goal in [ctx]; null when the sentence is about something else. */
    fun revise(raw: String, said: String, corrects: Boolean, ctx: ConversationContext): Turn? {
        val goal = ctx.goal ?: return null
        val slots = GoalSlots(said, goal.name)
        if (slots.words.isEmpty()) return null
        fun has(cues: Cues) = cues.matches(slots.words)
        if (ctx.awaiting == Slot.SAVED && BARE_ZERO.matches(FoldedText.fold(said).trim().trimEnd('.', ' '))) return goal.copy(saved = 0, monthly = null)
        val strange = slots.around.filterNot { ANSWER.isWord(it) }.let { left -> if (slots.months != null || slots.price != null) left.filterNot { BUY.isWord(it) } else left }
        // "trong ống heo có 7 triệu": strange words are fine once it is clear what is being answered, unless they name something bought or asked.
        if (strange.isNotEmpty() && (!slots.given || ELSEWHERE.matches(strange) || strange.any { MoneyDirection.PEOPLE.isWord(it) } || slots.words.size > 20 ||
                CategoryKeywordMatcher.match(strange.joinToString(" ") { said.substring(it.start, it.endExclusive) }, CategoryKeywordMatcher.STANDARD) != null)) return null
        if (slots.loose.size > 1) return null
        val months = slots.months ?: slots.moreMonths?.let { (goal.months ?: return@let null) + it }
        if (months != null && months !in 1..120) return Turn.Question("Mình tính được từ 1 đến 120 tháng. Bạn muốn mua trong bao nhiêu tháng?", ctx)
        if (slots.moreMonths != null && goal.months == null) return Turn.Question("Mình chưa có thời hạn ban đầu để cộng thêm. Bạn muốn mua trong bao nhiêu tháng?", ctx)
        val changed = goal.copy(target = slots.price ?: goal.target, saved = slots.saved ?: slots.moreSaved?.plus(goal.saved ?: 0) ?: goal.saved, months = months ?: goal.months, monthly = null)
        if (slots.monthly != null && goal.target > 0) return changed.spread(slots.monthly)
        val amount = slots.loose.singleOrNull()
        if (amount == null) {
            val bare = said.trim().trimEnd('.', '?', '!').toIntOrNull()
            return when {
                slots.given -> changed
                bare != null && ctx.awaiting == Slot.MONTHS && bare in 1..120 -> goal.copy(months = bare, monthly = null)
                ctx.awaiting == Slot.SAVED && (bare == 0 || slots.words.singleOrNull()?.folded in setOf("chua", "khong")) -> goal.copy(saved = 0, monthly = null)
                has(ASKS_AGAIN) && goal.target > 0 -> goal
                else -> null
            }
        }
        return when {
            corrects && ctx.lastSlot == Slot.PRICE || ctx.awaiting == Slot.PRICE -> changed.copy(target = amount)
            corrects && ctx.lastSlot == Slot.SAVED || ctx.awaiting == Slot.SAVED -> changed.copy(saved = amount)
            ctx.awaiting == Slot.MONTHS -> Turn.Question("Bạn góp số này mỗi tháng, hay đây là số đã có?", ctx, listOf("Mỗi tháng góp ${MoneyFormatter.format(amount)}", "Đã có ${MoneyFormatter.format(amount)}"))
            else -> Turn.Question("Số này là giá mới hay số bạn đã có?", ctx, listOf("Giá ${MoneyFormatter.format(amount)}", "Đã có ${MoneyFormatter.format(amount)}"))
        }
    }

    /** How long it takes when [each] is put aside every month. */
    private fun Turn.Goal.spread(each: Long?): Turn.Goal {
        val missing = target - (saved ?: 0)
        return if (each == null || each <= 0 || missing <= 0) this else copy(months = ((missing + each - 1) / each).coerceAtMost(1_200).toInt(), saved = saved ?: 0, monthly = each)
    }

    private fun combine(first: List<String>, second: List<String>) = first.flatMap { a -> second.map { "$a $it" } }.toTypedArray()
    private val WORRY = Regex("""\s(?:(?:mà|ma) (?:vẫn|van|ngại|ngai|sợ|so|không|khong|lo)|nhưng|nhung)\s""", RegexOption.IGNORE_CASE)
    private val BUY = Cues("mua", "sắm", "tậu", "đổi")
    private val WANT_TO_BUY = Cues(*combine(listOf("muốn", "định", "dự định", "dự tính", "tính", "cần", "thích", "mong", "sẽ", "để", "mục tiêu", "mục tiêu để", "kế hoạch"), listOf("mua", "sắm", "tậu", "đổi", "lên đời")),
        "để dành mua", "tiết kiệm mua", "mục tiêu", "=nhắm", "=ngắm", "nhắm mua", "ngắm mua")
    private val OPENING = Cues("tôi", "tui", "mình", "em", "tớ", "đang", "cũng", "rất", "có", "à", "ừ", "giờ", "chắc", "hè này", "năm nay", "bạn ơi", "ý", "là", "cho", "giúp", "lập", "đặt", "tạo", "lên", "tính", "giùm")
    /** "à mà", "ủa mà": turning to something else. */
    private val ASIDE = Cues("à", "mà", "ủa", "ờ", "ừ", "ê", "nè", "thôi", "giờ")
    private val NOT_A_WISH = Cues("có nên", "nên", "đáng", "được không", "không mua", "nếu", "nhưng", "gợi ý", "tư vấn", "hay là", "hoặc")
    private val NEVER = Cues("có nên", "có đáng", "chưa mua", "không mua", "đang bán")
    private val HAPPENED = Cues("đã mua", "vừa mua", "mới mua", "mua rồi", "vừa sắm", "mới sắm", "đã trả", "mới trả")
    private val PLANS = Cues("cần góp", "phải góp", "góp bao nhiêu", "góp mấy", "để dành mỗi tháng", "góp mỗi tháng", "phải để dành")
    private val ARTICLE = Cues("một", "cái", "con", "chiếc", "cây", "thêm", "lại", "sang")
    private val AROUND = Cues("giá", "tầm", "khoảng", "cỡ", "chừng", "hết", "với", "trị giá", "gần", "nha", "nhé", "nè", "á", "ạ", "quá")
    private val BARE_ZERO = Regex("""0 ?(?:d|dong|k|vnd)?(?: nao| thoi)?""")
    /** Something done or asked, so not an answer about the goal. */
    private val ELSEWHERE = Cues("trả", "đóng", "nộp", "nạp", "ăn", "uống", "đổ", "chi", "tiêu", "xài", "tốn", "nhận", "gửi", "chuyển", "bán", "mượn", "vay", "quẹt", "ghi", "thu", "so", "nhóm", "nên",
        "hôm", "tuần", "nay", "qua", "tổng", "nhất", "đáng", "nợ", "lương", "mua")
    private val ASKS_AGAIN = Cues("còn thiếu", "thiếu bao nhiêu", "bao lâu", "mỗi tháng", "mấy tháng")
    /** Everything that may surround a figure or a length in an answer. */
    private val ANSWER = Cues("tôi", "tui", "mình", "em", "tớ", "bạn", "à", "ừ", "ờ", "dạ", "ạ", "á", "nha", "nhé", "nè", "nhỉ", "cơ", "thôi", "rồi", "là", "ý", "nhầm", "lộn", "không", "phải", "chưa", "gì", "hết", "có", "đã", "được",
        "sẵn", "mới", "hiện", "đang", "chỉ", "khoảng", "tầm", "cỡ", "chừng", "gần", "hơn", "cả", "để", "dành", "dụm", "tiết", "kiệm", "góp", "tích", "nếu", "thì", "sao", "trong", "vòng", "sau", "còn", "lại", "đổi",
        "thành", "giá", "loại", "máy", "bản", "con", "chiếc", "cái", "mỗi", "tháng", "một", "từng", "hàng", "bao", "lâu", "nhiêu", "mấy", "thiếu", "thêm", "khỏi", "hả", "vậy", "thử", "tăng", "giảm", "lên", "xuống", "xong",
        "cần", "muốn", "kịp", "ra", "đi", "nữa", "tính", "với", "chắc", "hay", "cho", "sửa", "tiền", "số", "đồng", "nào", "tức", "nghĩa", "thay", "bằng", "lấy", "từ", "xuống", "kéo", "dài", "rút", "ngắn", "bớt", "giãn", "thời", "gian",
        "hạn", "quên", "nãy", "giờ", "thế", "tổng cộng", "vẫn", "giữ", "các", "khác", "cứ", "đính", "chính")
}
