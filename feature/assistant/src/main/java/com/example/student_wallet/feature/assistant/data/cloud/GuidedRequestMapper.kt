package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.*
import com.example.student_wallet.feature.assistant.domain.*
import org.json.JSONObject

/** Only use evidence in this message. A missing or duplicated fragment invalidates the whole set. */
internal object GuidedRequestMapper {
    private val draftParser = RuleBasedIntentParser()
    private val rejectedDate = Regex("""\b(?:ngay mai|hom sau|thang \d+|nam (?:nay|truoc)|tuan toi|thang sau|thang toi|thu [2-7]|\d+/\d+)\b""")
    private val recurring = Regex("""\b(?:deu|lap|hang thang|dinh ky|thang nao cung|moi thang|nhu lich)\b""")
    private val recurringExpense = Regex("""\b(?:chi|ton|tieu|tru tien|ngon tien|tra)\b""")
    private val compares = Regex("""\b(?:so voi|so sanh|so thang|chenh|dat canh|doi chieu)\b""")
    private val reduce = Regex("""\b(?:bot|cat|giam|bo|that chat|han che|tiet giam|tiet che)\b""")
    private val gap = Regex("""(?:[,;+\s]|va\b|roi\b|them\b|voi\b|xong\b)*""")

    fun decode(obj: JSONObject, raw: String, names: List<String>): GuidedRequest? {
        if (obj.keys().asSequence().any { it !in setOf("intent","actions","items") }) return null
        val text = FoldedText(raw)
        val s = text.folded
        if (CloudInputGuard.blockReason(raw) != null || CloudInputGuard.isClearlyOutOfScope(raw) ||
            rejectedDate.containsMatchIn(s)) return null
        val amounts = VietnameseAmountParser.findAllAmounts(text.original)
        if (VietnameseAmountParser.hasRejectedPrice(text, amounts)) return null
        if (obj.has("items")) {
            if (obj.has("actions") || amounts.size !in 2..4 ||
                Regex("""\b(?:neu|chua|khong|giam|tong|thoi|moi|du kien|con lai|dinh mua)\b""").containsMatchIn(s)) return null
            val items = obj.optJSONArray("items") ?: return null
            if (items.length() != amounts.size) return null
            var cursor = 0
            val inherited = VietnameseDateParser.findDayOffset(text)?.takeIf { it.start == 0 }?.dayOffset
            val rows = (0 until items.length()).map { i ->
                val item = items.optJSONObject(i) ?: return null
                if (item.keys().asSequence().any { it !in setOf("fragment","category") }) return null
                val part = (item.opt("fragment") as? String)?.trim() ?: return null
                val start = text.original.indexOf(part, cursor)
                if (part.isBlank() || start < cursor || !gap.matches(FoldedText.fold(text.original.substring(cursor, start)))) return null
                cursor = start + part.length
                val price = VietnameseAmountParser.findAllAmounts(part).singleOrNull() ?: return null
                if (price.amount != amounts[i].amount || start + price.start != amounts[i].start ||
                    part.removeRange(price.start, price.endExclusive).none(Char::isLetter)) return null
                val parsed = draftParser.parseText(part, names)
                if (parsed.confidence < 0.6f) return null
                val draft = parsed.intent as? AssistantIntent.AddTransaction ?: return null
                if (draft.note.isBlank()) return null
                val proposed = if (item.has("category")) IntentJsonMapper.matchCategory(item.optString("category"), names) ?: return null else null
                if (proposed != null && draft.categoryName != null && proposed != draft.categoryName) return null
                if (proposed != null && (proposed == CategoryKeywordMatcher.ALLOWANCE) != (draft.type == TransactionType.INCOME)) return null
                draft.copy(categoryName = draft.categoryName ?: proposed,
                    dayOffset = VietnameseDateParser.dayOffset(part) ?: inherited ?: 0)
            }
            if (text.original.substring(cursor).trim(' ','.','!').isNotEmpty()) return null
            return GuidedRequest(Turn.Drafts(EntryResult.Entries(rows)))
        }
        if (amounts.isNotEmpty()) return null
        val actions = obj.optJSONArray("actions") ?: return null
        if (actions.length() !in 1..3) return null
        val codes = (0 until actions.length()).map { actions.optString(it) }
        if (codes.distinct().size != codes.size) return null
        val periods = VietnameseDateParser.findPeriods(text).map { it.period }.distinct()
        if (codes == listOf("RECURRING")) {
            if (periods.isNotEmpty() || !recurring.containsMatchIn(s) || !recurringExpense.containsMatchIn(s) ||
                CategoryKeywordMatcher.match(raw, names) != null) return null
            return GuidedRequest(Turn.Recurring)
        }
        if (!codes.all { it in setOf("SPENDING_QUERY","COMPARE_PERIODS","SIMULATE_REDUCTION") }) return null
        val compare = "COMPARE_PERIODS" in codes
        val cutting = "SIMULATE_REDUCTION" in codes
        if (!cutting && !compare) return null
        if (compare != compares.containsMatchIn(s) || cutting != reduce.containsMatchIn(s)) return null
        if (compare && (Period.LastMonth !in periods || periods.any { it != Period.LastMonth && it != Period.ThisMonth })) return null
        if (!compare && periods.size > 1) return null
        if (Regex("""\b(?:thu nhap|luong|thu vao|tien ve|tien vao)\b""").containsMatchIn(s)) return null
        val slice = FinanceRequests.slice(raw, names, null) ?: return null
        val rate = if (cutting) FinanceRequests.rate(s) ?: return null else 0
        if (Regex("""\d+\s*(%|phan tram)""").findAll(s).count() > 1) return null
        return GuidedRequest(Turn.Scenario(listOf(slice.copy(percent = rate)),
            if (compare) Period.ThisMonth else periods.singleOrNull() ?: Period.ThisMonth, compare, cutting))
    }
}
