package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.MoneyDirection
import com.example.student_wallet.feature.assistant.data.rules.RuleBasedIntentParser
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.Words

/** Why someone wrote a sentence about money. Only [ENTRY] and [LENT] may become a draft. */
internal enum class Purpose {
    ENTRY, LENT, BORROWED, EDITING, PLANNED, SUPPOSED, COLLECTING, MAYBE_RECEIVED, CLAIMED, LOOKUP, ADVICE, PRICE, SETTING, SPLITTING, SHARED_BILL, UNCLEAR,
}

/**
 * An amount alone is not a request to write to the ledger. Every path that can create a draft asks this class first.
 * The default is to ask: an entry needs its own evidence (a record or payment verb, something the user buys, or a short
 * "name + price" note) and must be a plain statement. What makes a sentence something else is mostly function words,
 * which are a closed set, so [notAStatement] looks for those rather than for every verb of wishing or wondering.
 * Rows are tried from top to bottom.
 *
 * | Evidence                                                   | Purpose                      |
 * |------------------------------------------------------------|------------------------------|
 * | someone says they paid, or "has it arrived"                | [Purpose.CLAIMED]            |
 * | code to receive, remind, ask back, "still owes me"         | [Purpose.COLLECTING]         |
 * | "chia bill"                                                | [Purpose.SHARED_BILL]        |
 * | what is left + spread over days                            | [Purpose.SPLITTING]          |
 * | borrow or lend, unless it is being paid back               | [Purpose.BORROWED], [Purpose.LENT] |
 * | change or delete + something in the ledger               | [Purpose.EDITING]            |
 * | limit or budget + set                                      | [Purpose.SETTING]            |
 * | open or find + something in the ledger                     | [Purpose.LOOKUP]             |
 * | if, suppose, for example                                   | [Purpose.SUPPOSED]           |
 * | intention, or a future time without "already"              | [Purpose.PLANNED]            |
 * | should I, is it worth it                                   | [Purpose.ADVICE]             |
 * | a shop's price or a remark on one, nothing bought          | [Purpose.PRICE]              |
 * | any other question                                         | [Purpose.LOOKUP]             |
 * | a figure and no other word                                | [Purpose.UNCLEAR]            |
 * | bare "thu" without "already"                               | [Purpose.MAYBE_RECEIVED]     |
 * | evidence of an entry in a plain statement                  | [Purpose.ENTRY]              |
 * | anything else                                              | [Purpose.UNCLEAR]            |
 */
internal class SentencePurpose(raw: String, categoryNames: List<String>) {
    private val words = Words(raw).items
    private fun has(cues: Cues) = cues.matches(words)
    private fun Cues.at(index: Int) = words.getOrNull(index)?.let { matches(listOf(it)) } == true
    private fun clauseBefore(index: Int, reach: Int) = ((index - reach).coerceAtLeast(0) until index).filter { words[it].clause == words[index].clause }
    private fun clauseAfter(index: Int, reach: Int) = (index + 1..(index + reach).coerceAtMost(words.lastIndex)).filter { words[it].clause == words[index].clause }

    /** Whether one of the phrases, however many words long, starts within [reach] words in the same clause. */
    private fun names(cues: Cues, index: Int, reach: Int) = cues.hits(words).any { it.first in index + 1..index + reach && words[it.first].clause == words[index].clause }

    private val amounts = VietnameseAmountParser.findAllAmounts(raw)
    val hasAmount = amounts.isNotEmpty()
    private val opening = words.indices.firstOrNull { !LEAD_IN.at(it) } ?: 0

    /** "vừa trả", "trả rồi". "vừa" at the end means "just enough". */
    val done = DONE.hits(words).any { hit -> words.getOrNull(hit.first - 1)?.folded !in PAST_UNITS } || JUST.hits(words).any { it.last != words.lastIndex }
    private val bought = CategoryKeywordMatcher.match(raw, categoryNames) != null
    private val records = has(RECORD)
    private val acts = ACT.hits(words).any { hit -> clauseBefore(hit.first, 3).none { NOT_YET.at(it) } }
    private val paid = PAID.matches(words)
    private val asks = '?' in raw || has(ASKS) || words.lastOrNull()?.let { last -> ENDS_ASKING.matches(listOf(last)) } == true

    /** A purchase or a record, as opposed to "xe uống 3 lít xăng một tuần" or "lớp có 2 chai cồn". */
    val happened = records || done || BUYS.at(opening) || BUYS.hits(words).any { clauseBefore(it.first, 2).all { i -> LEAD_IN.at(i) || MoneyDirection.isPastTime(words[i]) } }

    /** "Ba triệu.": an answer to something or half a thought, never an entry by itself. */
    private val bareFigure = hasAmount && !done && words.none { word -> amounts.none { word.start in it.start until it.endExclusive } && !PARTICLE.isWord(word) }

    val purpose: Purpose = when {
        bareFigure -> Purpose.UNCLEAR
        claimed() -> Purpose.CLAIMED
        collecting() -> Purpose.COLLECTING
        hasAmount && sharing() -> Purpose.SHARED_BILL
        hasAmount && !has(EARNINGS) && has(SPREAD) && (has(REMAINING) || has(UNTIL_LATER)) -> Purpose.SPLITTING
        else -> loan() ?: when {
            hasAmount && has(SET) && has(LIMIT) -> Purpose.SETTING
            hasAmount && CHANGE.at(opening) && LEDGER.hits(words).any { it.first == opening + 1 } -> Purpose.EDITING
            hasAmount && (has(OPEN_LEDGER) || LOOK.hits(words).any { hit -> names(LEDGER, hit.last, 5) } || has(WHERE_IS) && has(LEDGER)) -> Purpose.LOOKUP
            has(SUPPOSE) || asks && has(IN_CASE) -> Purpose.SUPPOSED
            has(INTEND) || !done && (has(LATER) || has(MODAL) || onDayOfMonth()) || has(NOT_BOUGHT) -> Purpose.PLANNED
            (has(CONSIDER) || asks && has(SHOULD)) && !records && !(done && !asks) -> Purpose.ADVICE
            hasAmount && !records && (has(SHOP_PRICE) || sellerNamed() || remarked() && !paid) && !done && amounts.size == 1 -> Purpose.PRICE
            asks && !(records && !has(CHOICE)) -> if (has(CHOICE) && has(RECEIVE)) Purpose.MAYBE_RECEIVED else Purpose.LOOKUP
            hasAmount && !done && RECEIVE.at(opening) && words.getOrNull(opening + 1)?.folded !in WEEKDAYS && !has(RECEIVED_SOURCE) -> Purpose.MAYBE_RECEIVED
            !RECORD.at(opening) && notAStatement() -> Purpose.UNCLEAR
            records || done || acts || bought || short() -> Purpose.ENTRY
            else -> Purpose.UNCLEAR
        }
    }

    /**
     * Looks only at the clause holding the amount, plus openings that colour the whole sentence: "đi grab 65k, trời mưa quá"
     * is still an entry, "quán đó phở có 30k" and "đang nhắm con laptop 14 triệu" are not.
     */
    private fun notAStatement(): Boolean {
        val clauses = amounts.mapNotNull { amount -> words.firstOrNull { it.start >= amount.start }?.clause }.toSet()
        val near = words.filter { it.clause in clauses }
        fun within(cues: Cues) = cues.matches(near)
        val vague = INDEFINITE.hits(near).map { it.first }.toSet()
        val interrogative = near.indices.any { it !in vague && INTERROGATIVE.isWord(near[it]) }
        val undone = near.zipWithNext().any { (a, b) -> NOT_YET.isWord(a) && (ACT.isWord(b) || DARE.isWord(b)) }
        val conditional = near.zipWithNext().any { (a, b) -> COPULA.isWord(a) && ACT.isWord(b) }
        val estimated = !done && amounts.any { amount -> words.lastOrNull { it.endExclusive <= amount.start }?.let { it.clause in clauses && ESTIMATE.isWord(it) } == true }
        val pointsAtGoods = !done && !acts && near.indices.any { DEMONSTRATIVE.isWord(near[it]) && near.getOrNull(it - 1)?.folded !in TIME_UNITS }
        // "Vy mua túi 300k", "Vy khoe mua túi 300k": someone else's purchase.
        val someoneElses = words.getOrNull(opening)?.let { MoneyDirection.isName(it) && !CategoryKeywordMatcher.isKeyword(it.folded) } == true &&
            words.getOrNull(opening + 1)?.let { BUYS.isWord(it) || SAYS.isWord(it) } == true
        val bounded = amounts.any { amount ->
            val last = words.indexOfLast { it.endExclusive <= amount.start }
            last >= 0 && words[last].clause in clauses && BEFORE_FIGURE.hits(words).any { it.last == last }
        }
        // "gần trường bún 30k": where something is sold and nothing about buying it.
        val elsewhere = !done && !acts && within(PLACE)
        // "có sẵn 5 triệu": money the user has, not money that moved.
        val owns = !acts && !bought && within(OWNS)
        val exclaimed = within(EXCLAIM_CLAUSE) && !PAID.matches(near)
        return interrogative || undone || bounded || conditional || estimated || pointsAtGoods || someoneElses || elsewhere || owns || exclaimed ||
            within(LINKING) || within(ONGOING) || !done && within(UPCOMING) ||
            has(HEARSAY) || has(WISH) || PRICE_TAG.at(opening) || MANAGE.at(opening)
    }

    /** "ngày 12 nộp quỹ": may be ahead, and the day cannot be put on the draft. "ngày 2 bữa" counts meals. */
    private fun onDayOfMonth() = words.indices.any { i ->
        words[i].folded in DAY_NAMES && words.getOrNull(i + 1)?.folded?.toIntOrNull() in 1..31 && words.getOrNull(i + 2)?.folded !in PER_DAY
    }

    /** "mắc ghê", "chát thiệt": an adjective of price with an exclamation. */
    private fun remarked() = PRICY.hits(words).any { hit -> clauseAfter(hit.last, 1).any { EXCLAIM.at(it) } }

    /** "bên kia đường bán 25k": someone else sells; "bán xe được 700k" and "mình bán" are the user's own sale. */
    private fun sellerNamed() = SELL.hits(words).any { hit ->
        val before = clauseBefore(hit.first, 6)
        before.isNotEmpty() && before.none { MoneyDirection.SELF.at(it) || MoneyDirection.isPastTime(words[it]) || SALE_MONEY.at(it) || FOR.at(it) } && clauseAfter(hit.last, 6).none { PASSIVE.at(it) }
    }

    /** "Huy bảo gửi 120k rồi", "tiền của Tú tới chưa": the user wants to know, nobody confirmed the money is here. */
    private fun claimed(): Boolean {
        // "Sếp mới nói mai sẽ chuyển": a promise, nothing to check yet, even if it was made just now.
        if (has(WILL) || !done && (has(PROMISED) || has(LATER))) return false
        val said = SAYS.hits(words).any { hit ->
            val speaker = clauseBefore(hit.first, 1).firstOrNull()
            speaker != null && !MoneyDirection.SELF.at(speaker) && !GIVE.at(speaker) && clauseAfter(hit.last, 4).any { GIVE.at(it) }
        }
        val money = hasAmount || has(MONEY)
        val askedIfPaid = ENDS_ASKING.at(words.lastIndex) && GIVE.hits(words).any { hit ->
            clauseBefore(hit.first, 3).let { near -> near.isNotEmpty() && near.none { MoneyDirection.SELF.at(it) } && near.any { MoneyDirection.isPerson(words[it]) } }
        } && words.last().folded == "chua"
        // "Phúc chuyển rồi mà chưa thấy" doubts a payment; "Phúc chưa chuyển" (chưa first) says there was none.
        val doubted = GIVE.hits(words).any { hit ->
            clauseBefore(hit.first, 3).any { MoneyDirection.isPerson(words[it]) || ANYONE.at(it) } && (hit.last + 1..words.lastIndex).any { NOT_THERE.at(it) || it == words.lastIndex && ENDS_ASKING.at(it) }
        }
        // "tới 1 triệu chưa" asks about a limit, "tiền tới chưa" about an arrival.
        val arrived = ARRIVED.hits(words).any { hit -> words.getOrNull(hit.first + 1)?.folded?.any(Char::isDigit) != true }
        // "khỏi đối chiếu" waves it away.
        val reconciling = RECONCILE.hits(words).any { hit -> clauseBefore(hit.first, 4).none { NOT_YET.at(it) } }
        return said || money && (arrived || ofSomeone() || has(WAITING) || reconciling || doubted) || askedIfPaid
    }

    /** "chia ba", "mỗi đứa": among people; spreading over days is [Purpose.SPLITTING]. */
    private fun sharing() = !has(OVER_DAYS) && (has(SHARED_BILL) || has(EACH_PERSON) ||
        DIVIDE.hits(words).any { hit -> words.getOrNull(hit.last + 1)?.let { SHARES.isWord(it) || it.folded.all(Char::isDigit) } == true })

    /** "đã có 35k của Khánh chưa". */
    private fun ofSomeone() = words.lastOrNull()?.folded == "chua" && OF.hits(words).any { hit -> words.getOrNull(hit.last + 1)?.let(MoneyDirection::isName) == true }

    private fun collecting(): Boolean {
        if (hasAmount && !done && has(CODE) && TAKE.hits(words).any { hit -> clauseAfter(hit.last, 4).any { OF.at(it) || FROM.at(it) } }) return true
        if (has(PAY_BY_CODE)) return false
        if (hasAmount && MAKE.hits(words).any { hit -> (CODE.at(hit.last) || clauseAfter(hit.last, 5).any { CODE.at(it) && words.getOrNull(it + 1)?.folded != "otp" }) }) return true
        // "Vy với Khoa còn chưa đưa tiền ăn 120k": someone else, with "chưa" in front of the giving verb.
        val unpaid = hasAmount && GIVE.hits(words).any { hit ->
            val before = clauseBefore(hit.first, 6)
            clauseBefore(hit.first, 2).any { NOT_THERE.at(it) } && before.any { MoneyDirection.isPerson(words[it]) } && before.none { MoneyDirection.SELF.at(it) }
        }
        // "bảo Thảo trả 90k": an order to pass on, unlike "Thảo bảo đã trả 90k".
        val passedOn = hasAmount && TELL.at(opening) && clauseAfter(opening, 2).any { MoneyDirection.isPerson(words[it]) } && clauseAfter(opening, 5).any { GIVE.at(it) }
        return !done && (passedOn || unpaid || has(REMIND) || has(STILL_OWES) || hasAmount && has(ASK_BACK))
    }

    /** The word order says who lends: "cho An mượn" lends, "An cho mình mượn" borrows, "trả ... mượn" settles. */
    private fun loan(): Purpose? {
        if (!hasAmount) return null
        // "mua vay 200k" typed without marks buys a skirt ("váy").
        val at = LOAN.hits(words).firstOrNull { hit -> hit.first == 0 || !BUYS.at(hit.first - 1) }?.first ?: opening.takeIf { LOOSE_LOAN.at(it) && !BUYS.at(it + 1) } ?: return null
        val before = clauseBefore(at, 8)
        // "mượn 50k mai trả" promises to pay back; "trả An 100k mượn hôm trước" and "An mượn 100k trả rồi" have.
        if (before.any { REPAY.at(it) } || done && clauseAfter(at, 6).any { REPAY.at(it) }) return null
        val given = before.lastOrNull { FOR.at(it) }
        val lender = given != null && at == given + 1 && clauseBefore(given, 3).any { MoneyDirection.isPerson(words[it]) } && clauseBefore(given, 3).none { MoneyDirection.SELF.at(it) }
        if (lender) return Purpose.BORROWED
        if (given != null) return if ((given + 1 until at).any { MoneyDirection.SELF.at(it) } || before.any { it < given && PASSIVE.at(it) }) Purpose.BORROWED else Purpose.LENT
        val toMe = clauseAfter(at, 2).any { MoneyDirection.SELF.at(it) }
        val other = before.firstOrNull { !LEAD_IN.at(it) && MoneyDirection.isPerson(words[it]) }
        return if (toMe || other != null && !MoneyDirection.SELF.at(before.first())) Purpose.LENT else Purpose.BORROWED
    }

    /** "kẹo 10k", "quỹ lớp 50k": little more than a name and a price. */
    private fun short() = words.count { word -> word.folded.none(Char::isDigit) && !FILLER.matches(listOf(word)) } <= SHORT_NOTE

    private companion object {
        const val SHORT_NOTE = 5
        /** "thu 5 an pho": Thursday typed without marks. */
        val WEEKDAYS = setOf("2", "3", "4", "5", "6", "7", "hai", "ba", "tu", "nam", "sau", "bay")

        val LEAD_IN = Cues("hãy", "giúp", "giùm", "dùm", "hộ", "mình", "tui", "tôi", "em", "đã", "vừa", "mới", "rồi", "này", "nè", "ơi", "ừ", "à", "bạn")
        val FILLER = Cues("mình", "tui", "tôi", "của", "cho", "là", "cái", "một", "nha", "nhé", "nè", "ạ", "tiền", "hết", "k", "tr", "nghìn", "ngàn", "triệu", "đồng", "đ",
            "ck", "momo", "chuyển khoản", "tiền mặt")
        val DONE = Cues("đã", "rồi", "xong")
        /** "tuần rồi" is last week, not "already". */
        val PAST_UNITS = setOf("tuan", "thang", "hom", "nam", "bua", "ky", "dot")
        val DAY_NAMES = setOf("ngay", "mung", "mong")
        val PER_DAY = setOf("bua", "lan", "ly", "cu", "chai", "goi", "o")
        val PARTICLE = Cues("nha", "nhé", "nè", "ạ", "à", "đó", "thôi", "dạ", "ừ", "khoảng", "tầm", "cỡ", "chừng", "đồng", "đ", "vnd", "hết", "là", "a", "tròn", "chẵn")
        val WILL = Cues("sẽ")
        val PROMISED = Cues("=hẹn", "hứa")
        val CHANGE = Cues("sửa", "=đổi", "chỉnh", "xóa", "=hủy", "=bỏ", "=gỡ", "cập nhật")
        val WHERE_IS = Cues("đâu rồi", "=ở đâu", "=đâu mất", "đâu ta")
        val PLACE = Cues("kế bên", "bên kia", "đối diện", "gần trường", "gần nhà", "đầu hẻm", "bên cạnh", "ngoài kia", "đầu ngõ")
        val JUST = Cues("vừa", "mới")
        val NOT_YET = Cues("chưa", "không", "đừng", "khỏi")

        val RECORD = Cues("ghi", "nhập", "lưu", "note", "thêm", "tách")
        val ACT = Cues("mua", "trả", "đóng", "nộp", "nạp", "ăn", "uống", "đổ", "chi", "tiêu", "xài", "tốn", "mất", "hết", "nhận", "bán", "gửi", "cho", "biếu", "tặng", "chuyển", "ck", "thuê",
            "đặt", "book", "sửa", "thay", "vá", "cắt", "hớt", "khám", "in", "photo", "góp", "quẹt", "cà thẻ", "đi", "xem", "chơi", "sắm", "tậu", "rước", "lãnh", "lĩnh", "được",
            "kiếm", "bồi", "đền", "cọc", "thanh toán", "phạt")
        val MONEY = Cues("tiền", "khoản", "lương")
        val EARNINGS = Cues("thu nhập", "lương")
        val GIVE = Cues("trả", "gửi", "chuyển", "ck", "đưa", "=bắn", "bank", "thanh toán")
        val ANYONE = Cues("ai")
        val NOT_THERE = Cues("chưa")

        val SAYS = Cues("nói", "=báo", "=bảo", "=kêu", "=nhắn", "khoe", "hứa")
        val ARRIVED = Cues("về chưa", "tới chưa", "vô chưa", "vào chưa", "đến chưa", "nhận chưa", "nhận được chưa", "về .. chưa", "vào .. chưa", "vô .. chưa", "tới .. chưa")
        val WAITING = Cues("chờ nhận", "đang chờ", "chờ .. trả", "chưa thấy .. về", "chưa thấy .. trả", "chưa thấy .. chuyển", "chưa thấy tiền", "chưa thấy đâu",
            "chưa thấy tới", "chưa thấy vô", "chưa thấy vào", "chưa nhận được")
        val RECONCILE = Cues("đối chiếu")

        val OF = Cues("của")
        val FROM = Cues("=từ")
        val TAKE = Cues("lấy", "thu", "nhận", "đòi")
        val CODE = Cues("mã", "qr", "vietqr")
        val MAKE = Cues("tạo", "làm", "xin", "xuất", "gửi", "đưa", "lấy mã", "lấy qr", "cho mình", "cho tui", "cho tôi", "cho em", "cho xin", "cần")
        val PAY_BY_CODE = Cues("quét", "bằng qr", "qua qr", "bằng mã", "qua mã")
        val TELL = Cues("=bảo", "=kêu", "=nhắn", "nhắc", "giục", "nói")
        val REMIND = Cues("nhắc .. trả", "nhắc .. chuyển", "nhắc .. gửi", "giục .. trả", "hối .. trả")
        val ASK_BACK = Cues("xin lại", "=đòi", "thu hồi", "lấy lại .. từ", "lấy lại .. của")
        val STILL_OWES = Cues("chưa trả mình", "chưa trả tui", "chưa trả tôi", "chưa trả tiền mình", "chưa trả tiền cho mình", "chưa trả tiền tui", "thiếu mình", "thiếu tui",
            "thiếu tôi", "nợ mình", "nợ tui", "nợ tôi")
        val SHARED_BILL = Cues("chia bill", "chia hóa đơn", "chia tiền", "chia đầu người", "share bill")

        val BUYS = Cues("mua", "đổ", "thay", "sắm", "tậu", "rinh", "rước", "đặt", "vá", "sửa", "ăn", "uống")
        val DIVIDE = Cues("chia", "chia cho")
        val EACH_PERSON = Cues("mỗi đứa", "mỗi người", "mỗi bạn", "từng đứa", "từng người")
        val SHARES = Cues("đôi", "đều", "hai", "ba", "bốn", "năm", "sáu", "bảy")
        val OVER_DAYS = Cues("ngày", "bữa", "tuần", "tháng", "phần")
        val SPREAD = Cues("chia", "san", "rải", "tiêu đều", "xài đều", "chi đều", "mỗi ngày", "một ngày", "từng ngày", "các ngày", "mỗi bữa", "một bữa")
        val REMAINING = Cues("còn", "có", "quỹ", "dư")
        val UNTIL_LATER = Cues("cuối tháng", "hết tháng", "cuối tuần")

        val LOAN = Cues("=mượn", "=vay")
        val LOOSE_LOAN = Cues("mượn", "vay")
        val REPAY = Cues("trả", "hoàn")
        val FOR = Cues("cho")
        val PASSIVE = Cues("được", "dc")

        val SET = Cues("đặt", "chỉnh", "nâng", "hạ", "tăng", "giảm", "đổi", "sửa", "set", "cài", "tạo", "thêm")
        val LIMIT = Cues("hạn mức", "ngân sách", "giới hạn", "mức chi", "định mức")
        val LOOK = Cues("=mở", "xem", "coi", "tìm", "lọc", "=tra", "kiểm tra", "liệt kê", "hiện", "cho xem", "kiếm lại", "kiếm giúp", "kiếm giùm", "kiếm hộ", "kiếm khoản", "kiếm giao dịch", "kiếm bill", "kiếm hóa đơn", "lục", "bật lại", "coi lại", "xem lại")
        val LEDGER = Cues("khoản", "giao dịch", "dòng", "lịch sử", "sổ", "bill", "hóa đơn", "biên lai")
        val OPEN_LEDGER = Cues("mở khoản", "mở giao dịch", "mở dòng", "mở lại", "mở sổ", "xem khoản", "xem giao dịch", "xem lại", "xem yêu cầu", "xem dòng", "coi khoản",
            "coi giao dịch", "coi lại",
            "tìm khoản", "tìm giao dịch", "tìm lại", "lọc khoản", "lọc giao dịch", "tra khoản", "tra giao dịch", "liệt kê", "kiểm tra khoản", "kiểm tra giao dịch", "cho xem khoản",
            "xóa khoản", "xóa giao dịch")

        val SUPPOSE = Cues("nếu", "giả sử", "giả dụ", "giả định", "cho là", "cứ cho", "xem như", "giả như", "ví dụ", "coi như", "thử tính", "tính thử")
        val IN_CASE = Cues("lỡ")
        val INTEND = Cues("dự định", "định mua", "định .. mua", "định đổi", "định sắm", "sẽ", "sắp", "sắp tới", "chuẩn bị", "muốn", "tính mua", "tính đổi", "tính sắm", "để dành",
            "dành dụm", "gom",
            "cần mua", "cần trả", "cần đóng", "cần nộp", "phải mua", "phải trả", "phải đóng", "phải nộp", "kế hoạch", "mục tiêu", "tham khảo", "hỏi giá", "coi giá", "xem giá")
        /** Not said of money already spent. "phải" alone is an obligation; "đã phải trả" is excluded by "already". */
        val MODAL = Cues("chắc", "phải", "cần", "có thể", "dự kiến", "dự trù", "dự tính", "dự phòng chi", "tính .. mua", "tính .. .. mua", "tính .. sắm", "tính .. đổi", "tính .. sửa")
        val LATER = Cues("lát nữa", "lát", "tí nữa", "chút nữa", "xíu nữa", "hôm nào", "bữa nào", "khi nào", "lúc nào", "kỳ tới", "kỳ sau", "đợt tới", "năm tới", "sắp tới",
            "tới đây", "ngày mai", "=mai", "sáng mai", "tối mai", "=mốt", "tuần sau", "tuần tới", "tháng sau", "tháng tới", "cuối tuần này", "cuối tháng này", "năm sau", "mai mốt",
            *listOf("hai", "ba", "tư", "năm", "sáu", "bảy", "2", "3", "4", "5", "6", "7").flatMap { listOf("=thứ $it tới", "thứ $it sau") }.toTypedArray(), "=chủ nhật tới", "chủ nhật sau")
        val NOT_BOUGHT = Cues("chưa mua", "chưa trả", "chưa chi", "chưa đóng", "không mua", "chưa nhận", "chưa thu")
        val SHOULD = Cues("nên")
        val CONSIDER = Cues("có nên", "nên mua", "nên chi", "nên trả", "đáng không", "có đáng", "hợp lý", "đủ không", "cao quá không", "nhiều quá không", "mắc không",
            "đắt không", "được không", "tư vấn", "gợi ý", "sao cho")
        val SHOP_PRICE = Cues("đang bán", "trên mạng", "đang giảm", "đang sale", "giảm còn", "niêm yết", "rao", "có giá", "báo giá", "shop bán", "người ta bán", "chỗ này bán", "ở đây bán")
        val INTERROGATIVE = Cues("nào", "gì", "=đâu", "ai", "sao", "=mấy")
        val INDEFINITE = Cues("gì đó", "gì đấy", "nào đó", "đâu đó", "ai đó")
        val DARE = Cues("dám", "kịp", "được", "có", "muốn", "thèm")
        /** "có 30k", "hơn 100k", "lên 12k": a price or a limit rather than what was paid. */
        val BEFORE_FIGURE = Cues("có", "hơn", "dưới", "trên", "lên", "xuống", "=chỉ", "=từ", "=đến", "=tới", "=quá", "=ngót", "còn lại", "=đủ", "=những", "cho được")
        /** With "=", a word that spells something ordinary without its marks: "mà" and "mã", "cứ" and "củ", "chờ" and "cho". */
        val COPULA = Cues("là")
        /** "khoảng", "tận": how much something is said to cost, unless it has already been paid. */
        val ESTIMATE = Cues("khoảng", "=cỡ", "=tầm", "=tận", "chừng", "=độ")
        val DEMONSTRATIVE = Cues("=này", "=đó", "=ấy", "=kia")
        val TIME_UNITS = setOf("thang", "tuan", "ngay", "hom", "bua", "ky", "nam", "dot", "quy", "sang", "trua", "chieu", "toi", "mua")
        val PRICE_TAG = Cues("giá")
        val LINKING = Cues("thì", "=mà", "nhưng", "=để", "hoặc", "hay", "nếu")
        val ONGOING = Cues("đang", "sẽ", "sắp", "=cứ", "=vẫn", "luôn luôn", "=thường")
        val UPCOMING = Cues("ngày kia", "tới lễ", "tới tết", "tới hè", "tới kỳ", "tới đợt", "tới sinh nhật", "tới tháng", "tới tuần", "đến lễ", "đến tết", "đến hè", "đến kỳ",
            "đến đợt", "khi", "hè này", "tết này", "lễ này")
        val HEARSAY = Cues("nghe nói", "nghe đồn", "thấy bảo", "thấy nói", "hình như", "nghe bảo", "người ta nói", "đọc thấy")
        val WISH = Cues("ước", "mong", "thèm", "=mê", "thích", "ham", "nhắm", "ngắm", "canh mua", "=hẹn", "=tưởng", "đợi", "=chờ", "tính tới", "=xin", "hứa")
        val MANAGE = Cues("=hủy", "xóa", "=bỏ", "=gỡ", "chỉnh", "kiểm", "nhắc", "nhờ", "soạn", "=mở", "=tìm", "=lọc")
        val OWNS = Cues("có sẵn", "đang có", "đã có", "hiện có", "mới có", "mình có", "tui có", "tôi có", "em có")
        val EXCLAIM_CLAUSE = Cues("quá", "ghê", "dã man", "kinh khủng", "khủng khiếp", "nhỉ", "thiệt", "dữ vậy", "dữ thần", "lận", "=cơ", "=á", "hen")
        val PRICY = Cues("mắc", "đắt", "rẻ", "chát", "hời", "cao", "phí")
        val EXCLAIM = Cues("quá", "ghê", "vậy", "thế", "thiệt", "thật", "nhỉ", "dữ", "lắm", "ta", "hen", "ha", "luôn")
        val SELL = Cues("=bán")
        val SALE_MONEY = Cues("tiền", "thu", "nhận", "được", "đã", "vừa", "mới")
        val PAID = Cues("mua", "trả", "đóng", "nộp", "nạp", "ăn", "uống", "chi", "tiêu", "xài", "tốn", "mất", "hết")

        val ASKS = Cues("bao nhiêu", "nhiêu", "là gì", "khoản gì", "khoản nào", "cái gì", "thế nào", "ra sao", "thì sao", "làm sao", "phải không", "đúng không", "hay không",
            "tại sao", "vì sao")
        val ENDS_ASKING = Cues("không", "chưa", "hông", "hả", "sao", "ko", "gì", "nào")
        val CHOICE = Cues("hay")
        val RECEIVE = Cues("thu")
        /** "thu tiền bán sách", "thu lương" name where the money came from, so it has been received. */
        val RECEIVED_SOURCE = Cues("bán", "được", "nhập", "lương", "thưởng", "học bổng", "dạy", "làm thêm", "về", "lãi")
    }
}

/** The reply when a sentence with an amount is not an entry. Nothing is drafted; one tap records it if that is what the user meant. */
internal object EntryGate {
    const val AS_EXPENSE = "Ghi là khoản chi"
    const val AS_INCOME = "Ghi là khoản thu"
    const val SKIP = "Không ghi"
    private const val PLANNED_TEXT = "Khoản này chưa diễn ra nên mình chưa ghi sổ."
    /** Words of spending around the price while the rest of the sentence says money came in. */
    private fun conflicting(raw: String, names: List<String>): Boolean {
        val core = com.example.student_wallet.feature.assistant.data.rules.EntryText.core(raw)
        val entry = RuleBasedIntentParser().transactionFields(raw, names) ?: return false
        val words = Words(core).items
        if (entry.type != com.example.student_wallet.core.domain.model.TransactionType.INCOME) return false
        return SPENT_IT.matches(words) || SPENT.matches(words) &&
            CategoryKeywordMatcher.match(core, names - CategoryKeywordMatcher.ALLOWANCE, com.example.student_wallet.core.domain.model.TransactionType.EXPENSE) != null
    }
    /** In the ledger already, so not the draft on screen. */
    private val SAVED_ENTRY = Cues("trong sổ", "khỏi sổ", "đã lưu", "mới lưu", "vừa lưu", "giao dịch")
    private val SPENT_IT = Cues("tiêu hết", "xài hết", "tiêu mất", "xài mất", "đã tiêu", "đã xài", "tiêu rồi", "xài rồi")
    private val SPENT = Cues("hết", "tốn", "mất", "xài", "tiêu")
    private val CORRECTS_DRAFT = Cues("mới là", "phải là", "mới đúng", "=nhầm", "sai rồi", "ghi sai")
    private val BUYING = Cues("mua", "sắm", "tậu", "đổi", "mục tiêu", "để dành")
    private val record = listOf(AS_EXPENSE, AS_INCOME, SKIP)

    fun check(raw: String, categoryNames: List<String>, context: ConversationContext, entry: AssistantIntent.AddTransaction?): Turn? {
        val lookup = "Mình chưa tìm được giao dịch theo số tiền và chưa ghi gì vào sổ. Bạn mở tab Giao dịch để tìm khoản đó nhé."
        fun ask(text: String, options: List<String> = record) =
            Turn.Question(text, context.copy(pendingEntry = entry), if (entry == null) options - record.toSet() else options)
        return when (SentencePurpose(raw, categoryNames).purpose) {
            Purpose.ENTRY, Purpose.LENT -> when {
                // "mẹ cho 50k hết rồi", "được cho 20k, uống nước mất": spent and received in one sentence.
                conflicting(raw, categoryNames) -> ask("Câu này vừa giống tiền vào vừa giống tiền ra nên mình chưa ghi. Khoản này là chi hay thu?")
                // "dòng sau phải là 20k" with a draft on screen talks about that draft, it does not add another.
                context.draftMessageId != null && CORRECTS_DRAFT.matches(Words(raw).items) -> Turn.Unclear(Hold.CHANGE)
                // "hôm chủ nhật", "thứ 3": which one is for the user to say, a model could only guess it.
                RuleBasedIntentParser().namesUnreadableDate(raw) ->
                    ask("Mình chưa đọc được ngày trong câu này nên chưa soạn khoản nào. Nếu bấm ghi, khoản sẽ để ngày hôm nay, bạn đổi ngày trên thẻ nhé.")
                MoneyDirection.of(raw, categoryNames).unclear -> ask("Mình chưa rõ tiền vào hay tiền ra nên chưa ghi sổ. Khoản này là chi hay thu?")
                // Read as a question by the parser: a total that ignores the amount would answer something else.
                RuleBasedIntentParser().parseText(raw, categoryNames).intent !is AssistantIntent.AddTransaction -> ask(lookup)
                else -> null
            }
            Purpose.PLANNED -> if (BUYING.matches(Words(raw).items)) ask("$PLANNED_TEXT Muốn tính số cần góp, thử “Muốn mua laptop 15tr trong 6 tháng, đã có 3tr”.", listOf(AS_EXPENSE, "Dự báo cuối tháng"))
                else ask("$PLANNED_TEXT Khi tiền đã trả hoặc đã nhận, bạn bấm ghi nhé.")
            Purpose.SUPPOSED -> ask("Đây là giả định nên mình chưa ghi sổ. Bạn xem dự báo để biết tháng này còn chi được bao nhiêu nhé.", listOf("Dự báo cuối tháng", AS_EXPENSE))
            Purpose.EDITING -> if (context.draftMessageId != null && !SAVED_ENTRY.matches(Words(raw).items)) Turn.Unclear(Hold.CHANGE)
                else ask("Khoản đã lưu thì mình chưa sửa hay xóa được từ khung chat. Bạn mở tab Giao dịch, chọn khoản đó để đổi nhé. Mình chưa đổi gì.", listOf("5 giao dịch gần đây"))
            Purpose.ADVICE -> ask("Mình hiểu bạn đang hỏi ý kiến nên chưa ghi sổ. Bạn xem dự báo để biết tháng này còn chi được bao nhiêu nhé.", listOf("Dự báo cuối tháng", AS_EXPENSE))
            Purpose.PRICE -> ask("Mình hiểu đây là giá đang xem nên chưa ghi sổ. Nếu đã trả tiền thì bấm ghi nhé.", listOf(AS_EXPENSE, SKIP))
            Purpose.MAYBE_RECEIVED -> ask("Bạn đã nhận số tiền này hay đây là khoản cần thu? Mình chưa ghi sổ.", listOf(AS_INCOME, SKIP))
            Purpose.LOOKUP -> ask(lookup, listOf("Giao dịch lớn nhất tháng này", "5 giao dịch gần đây"))
            Purpose.SETTING -> ask("Hạn mức đặt ở tab Ngân sách. Mình chưa chỉnh được từ khung chat và chưa ghi gì vào sổ.", emptyList())
            Purpose.UNCLEAR -> ask("Bạn muốn ghi số tiền này vào sổ hay đang hỏi việc khác? Mình chưa ghi gì.")
            // Answered by ActionRequests before the conversation starts; repeated here so that no other path drafts them.
            Purpose.CLAIMED, Purpose.COLLECTING, Purpose.BORROWED, Purpose.SPLITTING, Purpose.SHARED_BILL ->
                Turn.Question(requireNotNull(ActionRequests.answer(raw, categoryNames)), context)
        }
    }
}
