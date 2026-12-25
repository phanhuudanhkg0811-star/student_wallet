package com.example.student_wallet.feature.assistant.data.rules

import com.example.student_wallet.feature.assistant.domain.AssistantIntent.AddTransaction
import com.example.student_wallet.feature.assistant.domain.CloudInputGuard

internal sealed interface EntryResult {
    data class Entries(val rows: List<AddTransaction>, val explanation: String? = null) : EntryResult
    data class Ask(val question: String) : EntryResult
}

internal object MultiTransactionParser {
    private val parser = RuleBasedIntentParser()
    private val split = Regex("""(?<!\d),|,(?!\d)|[;:\n+]|\s/\s|\s+(?:và|va|rồi|roi|với|thêm)\s+""", RegexOption.IGNORE_CASE)
    private val quantity = Regex("""\b(\d{1,3}|mot|hai|ba|bon|nam|sau|bay|tam|chin|muoi)\s+(ly|cai|suat|phan|to|ve|goi|hop|chai|coc|quyen|chiec)\b.*\bmoi\s+\2\b""")
    private val separate = Cues("tách", "ghi riêng", "nhập riêng", "riêng từng", "từng món", "từng khoản", "mỗi thứ một", "mỗi món một")
    private val with = Cues("với")
    private val instruction = Regex("""(?:(?:hay|ghi|nhap|luu|tach|them|note|lai|giup|gium|dum|ho|cho|minh|tui|toi|em|vao|so|\d{1,2}|mot|hai|ba|bon|nam|sau|cac|may|khoan|dong|mon|muc|nha|nhe|ne|nay|sau|day|voi|rieng|ra|thanh|hom nay|hom qua|hom kia|sang nay|trua nay|chieu nay|toi nay|toi qua)\s*)+""")
    private val each = Cues("mỗi")
    /** "làm tô phở, hết 45k": the second part only prices the first. */
    private val priceOnly = Cues("hết", "tốn", "bay", "mất", "giá", "là", "có", "đúng", "cỡ", "khoảng", "tổng", "rồi", "nha", "nhé", "đ")
    private val listed = Regex("""(?<!\d),|,(?!\d)|[;\n+]""")
    private val discount = Regex("""\b(?:giam con|gia cuoi|chot con|con lai)\b""")
    private val change = Regex("""\b(?:thoi lai|thoi tien|thoi(?= \d)|tra lai|tien thua)\b""")
    private val uncertain = EntryResult.Ask("Mình cần tách đúng số tiền. Bạn ghi rõ từng khoản, ví dụ “phở 40k, cà phê 25k” nhé.")

    /** One priced item, for callers that already know the sentence adds to a draft. */
    fun single(raw: String, categories: List<String>): EntryResult? =
        parser.transactionFields(raw, categories)?.let { EntryResult.Entries(listOf(it)) }

    fun parse(typed: String, categories: List<String>): EntryResult? {
        val raw = EntryText.core(typed)
        val text = FoldedText(raw)
        val amounts = VietnameseAmountParser.findAllAmounts(text.original)
        if (amounts.isEmpty() || CloudInputGuard.isClearlyOutOfScope(raw)) return null
        // "Ghi hai dòng nhé, 15k gửi xe và ...": the instruction in front is not an item.
        val heading = mutableListOf<String>()
        val parts = split.split(text.original).map { it.trim() }.filter { it.isNotEmpty() }.let { all ->
            all.filterNot { part -> VietnameseAmountParser.parse(part) == null && instruction.matches(FoldedText.fold(part)).also { if (it) heading += part } }.ifEmpty { all }
        }
        val day = VietnameseDateParser.findDayOffset(text)?.takeIf { hit -> hit.start == 0 || heading.any { VietnameseDateParser.findDayOffset(it) != null } }?.dayOffset
        fun entry(s: String): AddTransaction? {
            val result = parser.parseText(s, categories)
            if (result.confidence < 0.6f) return null
            val draft = result.intent as? AddTransaction ?: return null
            return if (day != null && VietnameseDateParser.findDayOffset(s) == null) draft.copy(dayOffset = day) else draft
        }
        val multiplier = quantity.find(text.folded)
        if (amounts.size > 12) return EntryResult.Ask("Mỗi lần mình nhận tối đa 12 khoản. Bạn chia thành hai tin nhé.")
        if (amounts.size == 1 && Regex("""\b(?:hai|ba|bon|nam|sau|bay|tam|chin|[2-9]|\d{2}) mon\b""").containsMatchIn(text.folded) &&
            !Regex("""\b(?:tong|het|tat ca|thanh tien)\b""").containsMatchIn(text.folded))
            return EntryResult.Ask("Bạn muốn ghi chung một khoản hay tách từng món? Ghi “tổng” trước giá hoặc nêu giá từng món nhé.")
        if (amounts.size == 1 && separate.matches(Words(typed).items)) return EntryResult.Ask("Mình mới thấy một giá. Bạn nhập số tiền từng món để mình tách khoản nhé.")
        // "bánh mì với sữa 35k" is one meal and "xem phim với bạn 180k" names a companion; only two different purchases need two prices.
        val together = parts.size == 2 && with.matches(Words(raw).items) && !listed.containsMatchIn(text.original) &&
            parts.mapNotNull { CategoryKeywordMatcher.match(it, categories) }.distinct().size == 1
        // "đi làm thêm 25k" splits at "thêm", but the priced part names nothing of its own.
        val pricedAlone = amounts.size == 1 && parts.any { part ->
            VietnameseAmountParser.find(part)?.let { hit -> Words(part.removeRange(hit.start, hit.endExclusive)).items.all(priceOnly::isWord) } == true }
        if (amounts.size == 1 && !together && !pricedAlone && parts.size > 1 && parts.any { part ->
                VietnameseAmountParser.parse(part) == null && CategoryKeywordMatcher.match(part, categories) != null
            } && !Regex("""\b(?:tong|tat ca|thanh tien)\b""").containsMatchIn(text.folded))
            return EntryResult.Ask("Mình mới thấy một giá. Bạn nhập giá từng món hoặc ghi rõ “tổng” trước giá nhé.")
        if (amounts.size == 1 && multiplier != null) {
            val count = SpokenMoney.count(multiplier.groupValues[1]) ?: return uncertain
            val price = amounts.single().amount
            val total = count * price
            if (total !in 1..VietnameseAmountParser.MAX_AMOUNT) return uncertain
            val row = entry(text.original) ?: return uncertain
            return EntryResult.Entries(listOf(row.copy(amount = total)), "$count × $price đ = $total đ")
        }
        if (amounts.size < 2) {
            val pair = Regex("""\b([2-9]|\d{2}|hai|ba|bon|nam|sau|bay|tam|chin)\s+(ly|cai|suat|phan|to|ve|goi|hop|chai|coc|quyen|chiec)\b""").find(text.folded)
            if (pair != null && !Regex("""\b(tong|het|tat ca|ca hai|thanh tien|tra)\b""").containsMatchIn(text.folded)) {
                return EntryResult.Ask("Giá cho tất cả hay từng món? Ghi thêm “tổng” hoặc “mỗi " +
                    text.original.substring(pair.groups[2]!!.range) + "” trước giá nhé.")
            }
            return null
        }
        if (change.containsMatchIn(text.folded)) {
            if (amounts.size != 3 || !Regex("""\bdua\b""").containsMatchIn(text.folded)) return uncertain
            val (paid, cost, back) = amounts
            if (paid.amount != cost.amount + back.amount) return uncertain
            val row = entry(text.original.substring(paid.endExclusive, cost.endExclusive).trim()) ?: return uncertain
            return EntryResult.Entries(listOf(row), "Đã trừ tiền thối, bạn kiểm tra số thực trả nhé.")
        }
        if (discount.containsMatchIn(text.folded)) {
            if (amounts.size != 2 || amounts[1].amount > amounts[0].amount) return uncertain
            val row = entry(text.original.take(amounts[0].endExclusive)) ?: return uncertain
            return EntryResult.Entries(listOf(row.copy(amount = amounts[1].amount)), "Đã dùng giá sau giảm.")
        }
        if (parts.size > 12) return EntryResult.Ask("Mỗi lần mình nhận tối đa 12 khoản. Bạn chia thành hai tin nhé.")
        val segments = when {
            parts.size == amounts.size -> parts
            parts.size == 1 && text.original.substring(amounts.last().endExclusive).trim(' ', '.', '!').isEmpty() ->
                amounts.mapIndexed { i, hit ->
                    val from = amounts.getOrNull(i - 1)?.endExclusive ?: 0
                    val piece = text.original.substring(from, hit.endExclusive).trim()
                    if (!piece.first().isLetter() || CategoryKeywordMatcher.match(piece, categories) == null) return uncertain
                    piece
                }
            else -> return uncertain
        }
        val rows = segments.map { part ->
            val amount = VietnameseAmountParser.findAllAmounts(part).singleOrNull() ?: return uncertain
            if (part.removeRange(amount.start, amount.endExclusive).none { it.isLetter() }) return uncertain
            if (Regex("""\b(?:giam|tong|con lai|thoi|gia goc)\b""").containsMatchIn(FoldedText.fold(part)) || each.matches(Words(part).items)) return uncertain
            val draft = entry(part) ?: return uncertain
            if (draft.note.isBlank()) return uncertain
            draft
        }
        return EntryResult.Entries(rows)
    }
}
