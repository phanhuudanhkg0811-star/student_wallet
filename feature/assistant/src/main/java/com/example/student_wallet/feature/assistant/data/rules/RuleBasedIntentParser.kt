package com.example.student_wallet.feature.assistant.data.rules

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.AiProvider
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.ProviderResult
import com.example.student_wallet.feature.assistant.domain.SemanticFrame
import com.example.student_wallet.feature.assistant.domain.SemanticFrame.Companion.ADVICE

/**
 * On-device keyword parser. Fast and offline; returns a low confidence when unsure so the router
 * can escalate to the cloud provider.
 */
class RuleBasedIntentParser : AiProvider {

    override val source: IntentSource = IntentSource.ON_DEVICE

    override suspend fun parse(text: String, context: ParseContext): ProviderResult =
        parseText(text, context.categoryNames)

    /** Synchronous core of [parse]; always succeeds. */
    fun parseText(text: String, categoryNames: List<String>): ProviderResult.Success {
        val (intent, confidence) = classify(text, categoryNames)
        return ProviderResult.Success(intent, confidence, source)
    }

    /** The transaction fields of a sentence, whatever kind of sentence the rules think it is. */
    internal fun transactionFields(raw: String, categoryNames: List<String>): AssistantIntent.AddTransaction? {
        val text = FoldedText(raw.trim())
        val amount = VietnameseAmountParser.find(text) ?: return null
        return addTransaction(text, amount, categoryNames).first as? AssistantIntent.AddTransaction
    }

    private fun classify(raw: String, categoryNames: List<String>): Pair<AssistantIntent, Float> {
        // "không hỏi dự báo, hỏi tháng này tiêu bao nhiêu": only what the user stands by is classified.
        val text = FoldedText(SemanticFrame.asserted(raw).ifBlank { raw }.trim())
        if (text.folded.isBlank()) return AssistantIntent.Unknown(raw) to 0.1f

        val amount = VietnameseAmountParser.find(text)
        val periods = VietnameseDateParser.findPeriods(text)
        val periodSpans = periods.map { it.start until it.endExclusive }

        val strongQuestion = STRONG_QUESTION.matchesOutside(text, periodSpans)
        val weakQuestion = amount == null && WEAK_QUESTION.matches(text)
        val compare = COMPARE.matches(text) || (periods.size >= 2 && COMPARE_SOFT.matches(text))
        val top = TOP.matches(text)
        val recent = RECENT.matchesOutside(text, periodSpans)
        val spendingWithPeriod = amount == null && periods.isNotEmpty() &&
            (SPEND_VERBS.matches(text) || INCOME_QUERY.matches(text))
        val isQuestion = strongQuestion || weakQuestion || compare || top ||
            (recent && amount == null) || spendingWithPeriod

        if (HELP.matches(text) && amount == null && periods.isEmpty() && !compare && !top && !recent &&
            !SPEND_VERBS.matches(text)
        ) {
            return AssistantIntent.Help to 0.95f
        }

        if (isQuestion) {
            val onlyQuestionMark = !compare && !top && !recent && !spendingWithPeriod && !weakQuestion &&
                !STRONG_QUESTION_WORDS.matchesOutside(text, periodSpans)
            val finance = periods.isNotEmpty() || FINANCE_CONTEXT.matches(text) ||
                CategoryKeywordMatcher.match(text, categoryNames) != null
            if (!(onlyQuestionMark && !finance) && !(amount != null && !compare && !top && !recent && onlyQuestionMark)) {
                return query(text, periods, compare, top, recent, categoryNames)
            }
        }

        if (amount != null) return addTransaction(text, amount, categoryNames)

        return AssistantIntent.Unknown(raw) to 0.2f
    }

    private fun query(
        text: FoldedText,
        periods: List<PeriodMatch>,
        compare: Boolean,
        top: Boolean,
        recent: Boolean,
        categoryNames: List<String>,
    ): Pair<AssistantIntent, Float> {
        val period = periods.firstOrNull()?.period
        val confidence = when {
            // Advice, or a question mark alone, is not a request for this month's total.
            ADVICE.matches(Words(text.original).items) || !top && !recent && !compare && !WEAK_QUESTION.matches(text) &&
                !STRONG_QUESTION_WORDS.matches(text) && (period == null || !SPEND_VERBS.matches(text) && !INCOME_QUERY.matches(text)) -> 0.4f
            // "bao nhiêu" says nothing about money going out rather than coming in.
            !compare && !top && !recent && !SPEND_VERBS.matches(text) && !INCOME_QUERY.matches(text) && !SPENDING_TOPIC.matches(text) &&
                CategoryKeywordMatcher.match(text, categoryNames) == null -> 0.4f
            BALANCE_QUERY.matches(text) -> 0.4f // savings / balance / net: not expressible yet
            period == null && UNSUPPORTED_PERIOD.containsMatchIn(text.folded) -> 0.45f // "tháng 10", "năm nay"
            // "thứ hai", "ngày 25": a day was named, so this month's total would answer something else.
            period == null && (VAGUE_DATE.containsMatchIn(text.folded) || SPELLED_WEEKDAY.containsMatchIn(text.lower)) -> 0.45f
            period != null -> 0.92f
            else -> 0.75f
        }
        val category = { CategoryKeywordMatcher.match(text, categoryNames, TransactionType.EXPENSE) }

        if (compare) {
            val (current, previous) = comparePair(text, periods)
            return AssistantIntent.ComparePeriods(current, previous, category()) to
                (if (periods.isNotEmpty()) 0.92f else 0.8f)
        }
        if (top) {
            val limit = TOP_LIMIT.find(text.folded)?.let { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } }
                ?.toIntOrNull()?.takeIf { it in 1..10 } ?: 3
            return AssistantIntent.TopCategories(period ?: Period.ThisMonth, limit, assumedPeriod = period == null) to confidence
        }
        if (recent && period == null) {
            val limit = RECENT_LIMIT.find(text.folded)?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { it in 1..50 } ?: 5
            return AssistantIntent.RecentTransactions(limit) to minOf(confidence, 0.9f).let { if (it == 0.75f) 0.9f else it }
        }
        val income = INCOME_QUERY.matches(text) && !SPEND_VERBS.matches(text)
        val type = if (income) TransactionType.INCOME else TransactionType.EXPENSE
        val categoryName = if (income) null else category()
        return AssistantIntent.SpendingQuery(period ?: Period.ThisMonth, type, categoryName, assumedPeriod = period == null) to confidence
    }

    private fun comparePair(text: FoldedText, periods: List<PeriodMatch>): Pair<Period, Period> {
        if (periods.size >= 2) {
            val a = periods[0].period
            val b = periods[1].period
            return if (isPrevious(a) && !isPrevious(b)) b to a else a to b
        }
        return when (periods.firstOrNull()?.period) {
            Period.ThisWeek, Period.LastWeek -> Period.ThisWeek to Period.LastWeek
            Period.Today, Period.Yesterday -> Period.Today to Period.Yesterday
            Period.ThisMonth, Period.LastMonth -> Period.ThisMonth to Period.LastMonth
            else -> if (text.find("tuan", strict = false).isNotEmpty()) {
                Period.ThisWeek to Period.LastWeek
            } else {
                Period.ThisMonth to Period.LastMonth
            }
        }
    }

    private fun isPrevious(p: Period): Boolean =
        p == Period.Yesterday || p == Period.LastWeek || p == Period.LastMonth

    private fun addTransaction(
        typed: FoldedText,
        found: AmountMatch,
        categoryNames: List<String>,
    ): Pair<AssistantIntent, Float> {
        // Only what was bought or received decides the type, the category and the note.
        val core = FoldedText(EntryText.core(typed.original))
        val same = VietnameseAmountParser.findAllAmounts(core.original).firstOrNull { it.amount == found.amount }
        val text = if (same == null) typed else core
        val amount = same ?: found
        val direction = MoneyDirection.of(text.original, categoryNames).type
        val income = direction == TransactionType.INCOME || direction == null && (PAID_TO_ME.containsMatchIn(text.folded) || (INCOME_ADD.matches(text) ||
            (CategoryKeywordMatcher.hasIncomeKeyword(text) && !RIDE_TO_WORK.containsMatchIn(text.folded))) &&
            !EXPENSE_OVERRIDE.matches(text) && !SENDS_MONEY.containsMatchIn(text.folded))
        val type = if (income) TransactionType.INCOME else TransactionType.EXPENSE

        val nonTopUp = PAY_TOPUP.findAll(text)
        val bankHits = PAY_BANK.findAll(text).filter { hit -> nonTopUp.none { it.first <= hit.last && hit.first <= it.last } }
        val momoHits = PAY_MOMO.findAll(text)
        val payment = when {
            momoHits.isNotEmpty() -> PaymentMethod.MOMO
            bankHits.isNotEmpty() -> PaymentMethod.BANK_TRANSFER
            PAY_OTHER.matches(text) -> PaymentMethod.OTHER
            else -> PaymentMethod.CASH
        }

        // "trả lại 100k mượn tuần trước": the date belongs to the loan, not to this payment.
        val dated = LOAN_DATE.find(text.folded)?.let { FoldedText(text.folded.removeRange(it.range)) }
        val dayMatch = if (dated == null) VietnameseDateParser.findDayOffset(text) else null
        val category = CategoryKeywordMatcher.match(text, categoryNames, type)

        val removed = mutableListOf(amount.start until amount.endExclusive)
        dayMatch?.let { removed += it.start until it.endExclusive }
        removed += momoHits
        removed += bankHits
        removed += PAY_OTHER.findAll(text)
        removed += PAY_CASH.findAll(text)
        val note = buildNote(text.original, removed).ifBlank { category.orEmpty() }

        val intent = AssistantIntent.AddTransaction(
            amount = amount.amount,
            type = type,
            categoryName = category,
            note = note,
            paymentMethod = payment,
            dayOffset = dayMatch?.dayOffset ?: 0,
        )
        var confidence = if (category != null) 0.92f else 0.6f
        // Several amounts ("bún 30k, trà đá 3k") or a weekday/absolute date the rules cannot place.
        if (VietnameseAmountParser.findExplicit(text).size > 1) confidence = minOf(confidence, 0.5f)
        if (dayMatch == null && VAGUE_DATE.containsMatchIn((dated ?: text).folded)) confidence = minOf(confidence, 0.5f)
        return intent to confidence
    }

    private fun buildNote(original: String, removed: List<IntRange>): String {
        val chars = original.toCharArray()
        for (r in removed) for (i in r) if (i in chars.indices) chars[i] = ' '
        var words = String(chars).replace(PAYING, " ").replace(DOUBTS, "")
            .replace(Regex("""[,;:!?()\[\]]"""), " ")
            .split(Regex("""\s+"""))
            .map { it.trim('.', '-', '+', '/') }
            .filter { it.isNotEmpty() }
        while (words.isNotEmpty() && words.last().lowercase() in EDGE_WORDS) words = words.dropLast(1)
        while (words.isNotEmpty() && words.first().lowercase() in LEADING_WORDS) words = words.drop(1)
        while (words.isNotEmpty() && words.last().lowercase() in EDGE_WORDS) words = words.dropLast(1)
        val joined = words.joinToString(" ")
        return joined.replaceFirstChar { it.uppercaseChar() }
    }

    /** A weekday or a day of the month next to an entry: a real date, but not one the rules can work out. */
    internal fun namesUnreadableDate(raw: String): Boolean {
        val text = FoldedText(raw)
        return VietnameseDateParser.findPeriods(text).isEmpty() && VietnameseDateParser.dayOffset(text.folded) == null && VAGUE_DATE.containsMatchIn(text.folded)
    }

    private companion object {
        val STRONG_QUESTION_WORDS = PhraseSet(
            "bao nhiêu", "bao nhieu", "bn", "bnhieu", "hết bao", "nhiều nhất", "so với", "so sánh",
            "gần đây", "mới nhất", "=mấy", "tốn nhất", "thế nào", "ra sao", "chưa",
        )
        val STRONG_QUESTION = PhraseSet(
            listOf(
                "bao nhiêu", "bn", "bnhieu", "hết bao", "nhiều nhất", "so với", "so sánh", "gần đây",
                "mới nhất", "=mấy", "tốn nhất", "?",
            ),
        )
        val WEAK_QUESTION = PhraseSet(
            "tổng", "tổng cộng", "thống kê", "tổng kết", "báo cáo", "liệt kê", "xem", "kiểm tra",
            "tình hình", "may giao dich", "may khoan",
        )
        val BALANCE_QUERY = PhraseSet(
            "tiết kiệm", "còn dư", "dư được", "số dư", "còn lại", "còn bao nhiêu",
        )
        val COMPARE = PhraseSet("so với", "so sánh", "so vs", "so voi")
        val COMPARE_SOFT = PhraseSet("hơn", "nhiều hơn", "ít hơn", "cái nào", "chênh")
        val TOP = PhraseSet(
            "nhiều nhất", "top", "tốn nhất", "lớn nhất", "chủ yếu", "tốn kém nhất", "tiêu nhiều vào",
            "xài nhiều vào", "nhiều tiền nhất",
        )
        val TOP_LIMIT = Regex("""\btop\s*(\d{1,2})\b|\b(\d{1,2})\s*(?:danh muc|muc|khoan|loai)\b""")
        val RECENT = PhraseSet(
            "gần đây", "mới nhất", "vừa rồi", "lịch sử", "giao dịch cuối", "cuối cùng", "vừa nhập",
            "vừa ghi", "gần nhất", "mới ghi", "mới nhập", "may giao dich", "=mấy giao dịch",
        )
        val RECENT_LIMIT = Regex("""\b(\d{1,2})\s*(?:giao dich|khoan|cai|muc|gd)\b""")
        val SPEND_VERBS = PhraseSet(
            "tiêu", "chi", "chi tiêu", "xài", "xai", "tốn", "hết", "mất", "chi phí", "trả", "mua",
        )
        val SPENDING_TOPIC = PhraseSet("chi tiêu", "tiêu pha", "tiền ra", "tổng", "thống kê", "báo cáo", "tổng kết", "ngốn", "đốt", "hao", "bay")
        val FINANCE_CONTEXT = PhraseSet(
            "tiền", "tiêu", "chi", "xài", "tốn", "thu", "nhận", "lương", "giao dịch", "khoản", "danh mục",
            "ví", "ngân sách",
        )
        val INCOME_QUERY = PhraseSet(
            "=thu", "thu nhập", "thu nhap", "thu vào", "thu được", "nhận", "nhan", "lương", "=kiếm",
            "được cho", "mẹ gửi", "ba gửi", "bố gửi", "học bổng", "trợ cấp", "tiền vào",
        )
        val INCOME_ADD = PhraseSet(
            "nhận", "nhan", "lương", "được cho", "=thu", "thu nhập", "thu được", "thu tiền", "mẹ gửi",
            "học bổng", "kiếm được", "=bán", "bán được", "tiền về", "hoàn tiền", "được tặng", "=trúng", "trung so", "trung thuong", "nhặt được", "lấy được", "lượm được", "thắng được",
            "ba chuyển", "mẹ chuyển", "bố chuyển",
        )
        val EXPENSE_OVERRIDE = PhraseSet("gửi mẹ", "gửi ba", "gửi bố", "trả lương", "chuyển cho", "trả nợ")
        /** Someone other than the speaker pays: "công ty trả lương cho mình", "An trả tui 50k". */
        val PAID_TO_ME = Regex(
            """\b(?!(?:da|vua|moi|phai|can|se|toi|tui|minh|em|tao|hom|nay|qua|roi)\b)[a-z]+ (?:(?:da|vua|moi) )?(?:tra|phat|chuyen|gui|ck|chuyen khoan)(?: lai)?(?: (?!cho\b)[^\s,.;]+){0,4}? (?:cho )?(?:minh|tui|toi)\b(?! (?:ban|nguoi|tien))|\b(?:cong ty|sep|chu quan|cho lam|quan) (?:(?:da|vua|moi) )?(?:tra|phat|chuyen|gui) luong\b""",
        )
        /** The sentence opens with the speaker sending money, whoever is named later. */
        val SENDS_MONEY = Regex("""^(?:(?:da|moi|vua|minh|tui|toi|em|hom qua|hom nay|sang nay|toi qua) )*(?:gui|bieu|nop)\b(?!.*\bcho (?:minh|tui|toi)\b)""")
        val LOAN_DATE = Regex("""\b(?:muon|vay|no) (?:hoi |luc |tu )?(?:hom|bua|tuan|thang|ngay) \w+(?: \w+)?""")
        val RIDE_TO_WORK = Regex(
            """\b(?:dat|di|bat|goi)\s+(?:xe\s+)?(?:grab(?:bike|car)?|be|taxi|gojek|xanh sm|buyt|bus|om|xe)\s+(?:di|toi|den(?:\s+cho)?)\s+lam them\b""",
        )
        val PAY_MOMO = PhraseSet("momo", "ví momo", "qua momo", "bằng momo")
        val PAY_BANK = PhraseSet(
            "ck", "chuyển khoản", "=thẻ", "quẹt thẻ", "thẻ tín dụng", "the atm", "bank", "banking",
            "internet banking", "qua ngân hàng", "visa",
        )
        val PAY_TOPUP = PhraseSet("nạp thẻ", "thẻ cào", "nap the", "the cao")
        val PAY_OTHER = PhraseSet("zalopay", "zalo pay", "shopeepay", "shopee pay", "vnpay", "viettel money")
        val PAY_CASH = PhraseSet("tiền mặt", "tien mat")
        val HELP = PhraseSet(
            "giúp", "help", "làm được gì", "lam dc gi", "hướng dẫn", "chức năng", "biết làm gì",
            "làm gì được", "cách dùng", "cách sử dụng", "hỗ trợ", "dùng sao",
        )
        /** Filler words trimmed from the ends of a note; compared lowercase with diacritics kept. */
        val EDGE_WORDS = setOf(
            "hết", "het", "mất", "tốn", "ton", "giá", "gia", "là", "la", "khoảng", "khoang", "tầm", "tam", "cỡ",
            "và", "va", "với", "voi", "bằng", "bang", "qua", "trả", "tra", "tiêu", "tieu", "xài", "xai",
            "được", "duoc", "dc", "lúc", "luc", "vào", "vao", "ở", "nhé", "nhe", "nè", "ne", "rồi", "roi",
            "ví", "nha", "nghen", "giúp", "giùm", "dùm", "hộ", "đồng", "ạ", "á", "cho", "mua", "đó", "đã", "xong", "bay", "tròn",
        )
        /** "thanh toán" at the end only says how; "môn toán" is what was bought. */
        val PAYING = Regex("""(?iu)\s+(?:(?:đã\s+)?thanh toán|(?:hết\s+)?tất cả|cả thảy|hết thảy|tổng cộng|tổng)\s*$""")
        /** "giày có đáng không" was a question first; once it is recorded only the shoes remain. */
        val DOUBTS = Regex("""(?iu)\s+(?:có\s+)?(?:nên|đáng|mắc|đắt|cao|hợp lý)(?:\s+\p{L}+){0,2}\s+(?:không|ko|hông|hong)\s*$""")
        val LEADING_WORDS = setOf(
            "mình", "minh", "tôi", "tui", "tao", "em", "vừa", "vua", "đã", "mới", "moi", "ghi", "thêm", "them", "một", "mot", "vậy", "giờ", "nay", "à",
        )

        /** Mentions the rules cannot represent precisely; they lower confidence so the cloud can take over. */
        val VAGUE_DATE = Regex("""\b(?:thu\s*[2-7]\b(?!\s*(?:trieu|tr|cu|k|nghin|ngan|tram)\b|[.,]\d)|t[2-7]|chu nhat|cn|cuoi tuan|dau tuan|tuan truoc|ngay\s*\d{1,2}|\d{1,2}\s*/\s*\d{1,2})\b""")
        val SPELLED_WEEKDAY = Regex("""(?<!\p{L})thứ (?:hai|ba|tư|năm|sáu|bảy)(?!\p{L})""")
        val UNSUPPORTED_PERIOD = Regex("""\b(?:thang\s*\d{1,2}|nam nay|nam ngoai|nam truoc|ca nam|hoc ky|ky nay|dau thang|cuoi thang|bua gio|dao nay)\b""")
    }
}
