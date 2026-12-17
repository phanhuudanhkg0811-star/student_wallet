package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.*

internal data class Slice(val category: String? = null, val keyword: String? = null, val percent: Int = 0) {
    val label get() = keyword ?: category ?: "Tất cả khoản chi"
}

internal object FinanceRequests {
    private val percent = Regex("""(?<![\d.,-])(\d{1,3})\s*(?:%|phan tram)""")
    private val reduction = Regex("""\b(?:giam|bot|cat|bo|khong uong|dung mua|tiet giam)\b""")
    private val goal = Regex("""\b(?:trong|sau|con)\s+(\d{1,3})\s+thang\b""")
    private val tags = listOf("trà sữa", "grabfood", "grab", "cà phê", "buffet", "netflix", "spotify", "xăng")
    private val expenseTarget = Regex("""\b(?:tien an|an uong|di lai|an|chi tieu|tong chi|khoan chi|tat ca|toan bo|tien tro|mua sam|giai tri|hoc tap)\b""")

    fun rate(s: String): Int? {
        val match = percent.find(s)
        if (match != null) return match.groupValues[1].toInt().takeIf { it in 0..100 }
        return when {
            "mot nua" in s || "phan nua" in s || "nua tien" in s -> 50
            Regex("""\b(?:bo|dung mua|khong uong)\b""").containsMatchIn(s) -> 100
            else -> null
        }
    }

    fun slice(raw: String, names: List<String>, previous: AssistantIntent.SpendingQuery?): Slice? {
        val text = FoldedText(raw)
        val s = text.folded
        val keyword = tags.firstOrNull { text.find(it, false).isNotEmpty() }
        val category = CategoryKeywordMatcher.match(raw, names, TransactionType.EXPENSE)
        if (keyword != null) return Slice(category, keyword)
        if (category != null || expenseTarget.containsMatchIn(s)) {
            if (category == null && !Regex("""\b(?:chi tieu|tong chi|tat ca|toan bo)\b""").containsMatchIn(s)) return null
            return Slice(category)
        }
        if (previous?.type == TransactionType.EXPENSE &&
            !Regex("""\b(?:tien|cho|danh muc|khoan)\s+\p{L}+""").containsMatchIn(s)) return Slice(previous.categoryName)
        return null
    }

    fun resolve(text: FoldedText, ctx: ConversationContext, categories: List<Category>, amounts: List<AmountMatch>): Turn? {
        val raw = text.original.trim()
        val s = text.folded.trim().trimEnd('?', '!', '.', ' ')
        val names = categories.filter { it.type == TransactionType.EXPENSE }.map { it.name }
        if (s == "cach viet tien" || s == "tien long" || s.matches(Regex("""(?:1 |mot )?(?:lit|lop|xi|xich|cu|chai|canh)\s*(?:=|la|bang)?\s*(?:gi|may|bao nhieu)(?: tien)?"""))) {
            return Turn.Question("Mình hiểu 1 lít = 1 lốp = 1 xị = 1 xịch = 100.000 đ. 1 củ là 1 triệu, nửa củ là 500.000 đ. “Hết 1 chai” là 1 triệu, “hết 20 cành” là 20.000 đ. Còn “2 lít xăng” hay “2 lốp xe” là số lượng. 2tr5 là hai triệu rưỡi. Hãy kiểm tra giá trên thẻ trước khi lưu.", ctx)
        }
        if (Regex("""\b(?:chua mua|chua chi|khong mua|khong chi|khong ghi|dung ghi|dung luu|khong luu|chua tra)\b""").containsMatchIn(s)) {
            return Turn.Question("Mình chưa ghi khoản nào. Bạn có thể nhập số tiền sau khi thanh toán.")
        }
        if (ctx.goal != null && s in listOf("0", "chua co", "chua co gi", "da co 0")) return ctx.goal.copy(saved = 0)
        if (ctx.goal != null && amounts.isNotEmpty() && !goal.containsMatchIn(s)) {
            val saved = Regex("""^(?:da co|hien co|da tiet kiem|da de danh|co san)\b""")
            val income = Regex("""^(?:thu nhap|luong)\b""")
            val mandatory = Regex("""^(?:chi bat buoc|chi co dinh|chi phi co dinh)\b""")
            val first = amounts.first()
            when {
                saved.containsMatchIn(s) && amounts.size == 1 -> return ctx.goal.copy(saved = first.amount)
                income.containsMatchIn(s) && amounts.size == 1 -> return ctx.goal.copy(income = first.amount)
                mandatory.containsMatchIn(s) && amounts.size == 1 -> return ctx.goal.copy(mandatory = first.amount)
                income.containsMatchIn(s) && amounts.size == 2 && mandatory.containsMatchIn(text.folded.substring(first.endExclusive).trimStart(' ', ',', ';')) ->
                    return ctx.goal.copy(income = first.amount, mandatory = amounts.last().amount)
            }
        }
        val duration = goal.find(s)?.groupValues?.get(1)?.toInt()
        if (duration != null && Regex("""\b(?:muon mua|muc tieu|de mua|can mua|tich gop|tiet kiem)\b""").containsMatchIn(s)) {
            if (duration !in 1..120 || amounts.size !in 1..2) return Turn.Question("Ghi giá mục tiêu, thời gian 1–120 tháng và số đã có, ví dụ “Muốn mua laptop 15tr trong 6 tháng, đã có 3tr”.")
            val savedHint = Regex("""\b(?:da co|hien co|san co|da de danh|da tiet kiem|co san)\b""").find(s)
            if (amounts.size == 2 && savedHint == null) return Turn.Question("Trong hai số tiền, bạn đã có sẵn bao nhiêu? Ghi rõ “đã có” trước số đó nhé.")
            val reverse = savedHint != null && savedHint.range.first < amounts.first().start
            if (reverse && amounts.size == 1) return Turn.Question("Bạn muốn đạt số tiền mục tiêu bao nhiêu? Hãy ghi cả giá và số đã có nhé.")
            return if (reverse) Turn.Goal(amounts.last().amount, amounts.first().amount, duration)
                else Turn.Goal(amounts.first().amount, amounts.getOrNull(1)?.amount, duration)
        }
        if (amounts.isNotEmpty() && Regex("""\b(?:neu|dinh mua|se mua|du tinh mua|co nen mua|tinh mua|muon mua)\b""").containsMatchIn(s) &&
            !Regex("""\b(?:thu nhap|luong|tiet kiem|ngan sach)\b""").containsMatchIn(s)) {
            return Turn.Question("Đây là dự tính nên mình chưa ghi sổ. Muốn tính số cần góp, thử “Muốn mua laptop 15tr trong 6 tháng, đã có 3tr”.")
        }
        if (amounts.isNotEmpty()) return null

        val prior = ctx.lastQuery as? AssistantIntent.SpendingQuery
        val period = VietnameseDateParser.period(raw)
        if (Regex("""\b(?:chi dinh ky|khoan (?:chi )?lap|tra dinh ky|dinh ky hang thang|chi thuong xuyen)\b""").containsMatchIn(s)) return Turn.Recurring
        if (Regex("""\b(?:sao|vi sao|tai sao|do dau)\b.*\b(?:tang|giam|nhieu hon)\b""").containsMatchIn(s) ||
            "phan tich chi tieu cung ky" in s || "moi lan dat hon" in s) {
            val category = CategoryKeywordMatcher.match(raw, names, TransactionType.EXPENSE) ?: prior?.categoryName
            return Turn.Analysis(AnalysisKind.INSIGHTS, category = category)
        }
        val lookup = Regex("""\b(?:bao nhieu|may lan|chi gi|het may|lich su)\b""").containsMatchIn(s) &&
            tags.any { FoldedText(raw).find(it, false).isNotEmpty() }
        val cutting = reduction.containsMatchIn(s) && ("%" in s || "phan tram" in s || "neu" in s || "mot nua" in s || s.startsWith("giam "))
        if (!cutting && !lookup) return null
        if (s.contains("thang toi") || s.contains("thang sau")) return Turn.Question("Chọn kỳ đã có dữ liệu để mô phỏng, chẳng hạn “Giảm 20% chi tiêu tháng này”.")
        val compare = Regex("""\b(?:so voi|so sanh|so thang|so lai)\b""").containsMatchIn(s)
        if (compare && (s.contains("tuan") || s.contains("ngay"))) return Turn.Question("Bạn muốn so sánh hai tháng hay mô phỏng theo tuần? Hãy gửi riêng từng yêu cầu nhé.")
        if (cutting && ctx.scenario != null && Regex("""^(?:neu )?(?:giam|bot|cat) \d+ ?%(?: thi sao)?$""").matches(s)) {
            val target = ctx.scenario.slices.singleOrNull()
                ?: return Turn.Question("Bạn muốn áp dụng tỷ lệ cho khoản nào? Hãy ghi rõ tên khoản.", ctx)
            val rate = rate(s) ?: return Turn.Question("Nhập tỷ lệ từ 0 đến 100% nhé.", ctx)
            if (!ctx.comparing) return ctx.scenario.copy(slices = listOf(target.copy(percent = rate)), cutting = true)
        }
        val requested = if (compare) Period.ThisMonth else period ?: prior?.period ?: Period.ThisMonth
        val parts = if (cutting) raw.split(Regex("""\s+(?:và|va|rồi|roi|,)\s+(?=(?:giảm|giam|bỏ|bo|cắt|cat|bớt|bot)\b)""", RegexOption.IGNORE_CASE)) else listOf(raw)
        if (parts.size > 3 || (compare && parts.size > 1) || percent.findAll(s).count() > parts.size) {
            return Turn.Question("Bạn tách các phép mô phỏng và so sánh thành từng câu để mình không áp sai tỷ lệ nhé.")
        }
        val slices = parts.map { part ->
            val folded = FoldedText.fold(part)
            if (tags.count { FoldedText(part).find(it, false).isNotEmpty() } > 1) return Turn.Question("Bạn nêu tỷ lệ riêng cho từng mục, ví dụ “Nếu bỏ trà sữa và giảm Grab một nửa”.")
            val slice = slice(part, names, prior) ?: return Turn.Question("Bạn muốn tính trên khoản nào? Hãy ghi rõ danh mục hoặc toàn bộ chi tiêu.")
            if (!cutting) slice else {
                val pct = rate(folded) ?: return Turn.Question("Bạn muốn giảm bao nhiêu phần trăm? Hãy ghi tỷ lệ từ 0 đến 100%, ví dụ “Giảm 20% tiền ăn”.")
                slice.copy(percent = pct)
            }
        }
        if (cutting && period == null && ctx.comparing && slices.size == 1) {
            val scope = slices.first()
            val phrase = "Giảm ${scope.percent}% ${scope.keyword ?: scope.category ?: "tổng chi"}"
            return Turn.Question("Áp dụng tỷ lệ cho tháng nào?", ctx, listOf("$phrase tháng này", "$phrase tháng trước"))
        }
        return Turn.Scenario(slices, requested, compare, cutting)
    }
}
