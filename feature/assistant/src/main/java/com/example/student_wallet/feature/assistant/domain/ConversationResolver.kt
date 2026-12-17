package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.data.rules.*
import com.example.student_wallet.feature.assistant.domain.AssistantIntent.*

internal data class ConversationContext(
    val lastQuery: AssistantIntent? = null,
    val draftMessageId: String? = null,
    val missingAmount: String? = null,
    val planning: Boolean = false,
    val income: Long? = null,
    val saving: Long? = null,
)

internal sealed interface Turn {
    data class Query(val intent: AssistantIntent) : Turn
    data class Question(val text: String, val context: ConversationContext = ConversationContext(), val options: List<String> = emptyList()) : Turn
    data class Drafts(val entries: EntryResult.Entries) : Turn
    data class Edit(val index: Int, val row: Transaction) : Turn
    data class Plan(val income: Long, val saving: Long) : Turn
    data class Analysis(val kind: AnalysisKind, val period: Period = Period.ThisMonth) : Turn
}

enum class AnalysisKind { CASH_FLOW, INSIGHTS, FORECAST, UNUSUAL }

internal object ConversationResolver {
    private val plan = Regex("""\b(?:lap ke hoach|ke hoach chi|phan bo|lap ngan sach|muon tiet kiem|muon de danh|ngan sach thang sau|ke hoach tiet kiem)\b""")
    private val edit = Regex("""\b(?:sua (?:lai|thanh|so tien|khoan|giao dich|danh muc|.+? thanh)|doi thanh|doi lai|cap nhat|chuyen sang|dieu chinh|doi .+ thanh)\b""")
    private val forecast = Regex("""\b(?:du bao|du kien|du tien|du song|den cuoi thang|toi cuoi thang|moi ngay duoc|song den|song toi)\b""")
    private val insights = Regex("""\b(?:phan tich|vi sao|tai sao|sao .*?(?:tieu|chi|ton)|sao tang|thoi quen|ton tien|chi nhieu hon binh thuong)\b""")
    private val follow = Regex("""^(?:the |vay |con |the con )?(?:hom qua|hom nay|thang (?:truoc|nay|roi)|tuan (?:truoc|nay)|\d+ ngay qua)(?: thi sao| sao| nua)?[?.!]*$""")
    private val payment = Regex("""^(?:bang |qua )?(?:momo|chuyen khoan|ck|tien mat|quet the)(?:[ ,.].*)?$""")
    private val purchase = Regex("""\b(?:mua|di an|di buffet|do xang|an buffet|dong tien|nhan luong|tra tien|thanh toan tien)\b""")

    fun resolve(raw: String, ctx: ConversationContext, categories: List<Category>, drafts: List<Transaction>): Turn? {
        val text = FoldedText(raw)
        val s = text.folded.trim()
        if (CloudInputGuard.isClearlyOutOfScope(raw)) return null
        if (s in listOf("huy", "thoi", "bo qua", "bat dau lai")) return Turn.Question("Đã kết thúc yêu cầu vừa rồi.")
        val names = categories.map { it.name }
        val amounts = VietnameseAmountParser.findAllAmounts(raw)
        val amount = amounts.singleOrNull()
        val period = VietnameseDateParser.period(raw)
        val planReply = ctx.planning && (s in listOf("0", "khong") ||
            amounts.isNotEmpty() && !purchase.containsMatchIn(s) &&
            (amounts.singleOrNull()?.let { text.original.removeRange(it.start, it.endExclusive).isBlank() } == true ||
                Regex("""\b(thu nhap|tiet kiem|de danh|luong)\b""").containsMatchIn(s)))
        if ((plan.containsMatchIn(s) && Regex("""\b(?:chi|tien|thu nhap|luong|ngan sach|tiet kiem|de danh|thang toi|thang sau|tai chinh)\b""").containsMatchIn(s)) || planReply) {
            return planning(s, amounts, ctx)
        }
        if (ctx.missingAmount != null && amount != null && !purchase.containsMatchIn(s) && '?' !in s) {
            val detail = text.original.removeRange(amount.start, amount.endExclusive).trim()
            if (detail.isEmpty() || payment.matches(FoldedText.fold(detail)) || FoldedText.fold(detail) in listOf("het", "gia", "la")) {
                val combined = "${ctx.missingAmount} $raw"
                val result = RuleBasedIntentParser().parseText(combined, names).intent
                if (result is AddTransaction) return Turn.Drafts(EntryResult.Entries(listOf(result)))
            }
        }
        if (edit.containsMatchIn(s) || drafts.isNotEmpty() && payment.matches(s) && !purchase.containsMatchIn(s)) {
            return correction(text, drafts, categories, amounts)
        }
        val prior = ctx.lastQuery as? SpendingQuery
        if (prior != null && amounts.isEmpty() && s.startsWith("con ") && !follow.matches(s)) {
            val name = CategoryKeywordMatcher.match(text, names, prior.type)
            if (name != null) return Turn.Query(prior.copy(categoryName = name, period = period ?: prior.period))
        }
        if (period != null && follow.matches(s)) {
            return when (val previous = ctx.lastQuery) {
                is SpendingQuery -> Turn.Query(previous.copy(period = period))
                is TopCategories -> Turn.Query(previous.copy(period = period))
                else -> Turn.Question("Bạn muốn xem tổng chi, tổng thu hay danh mục nào cho kỳ này?")
            }
        }
        if (amounts.isEmpty()) {
            if ("bat thuong" in s || "dot bien" in s) return Turn.Analysis(AnalysisKind.UNUSUAL)
            if (forecast.containsMatchIn(s) && Regex("""\b(?:cuoi thang|chi|tien|song|tieu|so du|vi|ngan sach)\b""").containsMatchIn(s)) {
                return Turn.Analysis(AnalysisKind.FORECAST)
            }
            if (insights.containsMatchIn(s) && Regex("""\b(?:chi|tieu|ton|tien|xai|tang|giam|tai chinh)\b""").containsMatchIn(s)) return Turn.Analysis(AnalysisKind.INSIGHTS)
            if ("dong tien rong" in s || "thu chi rong" in s || "bien dong rong" in s || "thu tru chi" in s || "thu chi chenh lech" in s ||
                "vi nhe di" in s && "tong chi" !in s) {
                if ("vi nhe di" in s && "rong" !in s) {
                    val label = (period ?: Period.ThisMonth).label()
                    return Turn.Question("Bạn muốn xem tổng chi hay thu trừ chi?", options = listOf("Chi tiêu $label", "Dòng tiền ròng $label"))
                }
                return Turn.Analysis(AnalysisKind.CASH_FLOW, period ?: Period.ThisMonth)
            }
            if (purchase.containsMatchIn(s) && '?' !in s && !Regex("""\b(bao nhieu|duoc khong|co nen|muon|se|dinh|thang nay|tuan nay|thang truoc|tuan truoc)\b""").containsMatchIn(s)) {
                return Turn.Question("Bạn cho mình biết số tiền của “$raw” nhé.", ConversationContext(missingAmount = raw))
            }
        }
        return when (val batch = MultiTransactionParser.parse(raw, names)) {
            is EntryResult.Ask -> Turn.Question(batch.question)
            is EntryResult.Entries -> Turn.Drafts(batch)
            null -> null
        }
    }

    private fun planning(s: String, amounts: List<AmountMatch>, ctx: ConversationContext): Turn {
        var income = ctx.income
        var saving = ctx.saving
        var end = 0
        if (ctx.planning && s in listOf("0", "khong")) saving = 0L
        for (a in amounts) {
            val hint = s.substring(end, a.start.coerceIn(end, s.length))
            end = a.endExclusive.coerceAtMost(s.length)
            when {
                "tiet kiem" in hint || "de danh" in hint -> saving = a.amount
                "thu nhap" in hint || "luong" in hint || income == null -> income = a.amount
                saving == null -> saving = a.amount
                else -> return Turn.Question("Bạn ghi rõ thu nhập và khoản muốn tiết kiệm nhé.", ctx)
            }
        }
        val next = ConversationContext(planning = true, income = income, saving = saving)
        return when {
            income == null -> Turn.Question("Thu nhập dự kiến tháng tới là bao nhiêu? Bạn có thể nhập “thu nhập 6tr, tiết kiệm 1tr”.", next)
            saving == null -> Turn.Question("Tháng tới bạn muốn để dành bao nhiêu? Nhập 0 nếu dùng toàn bộ thu nhập.", next)
            saving >= income -> Turn.Question("Khoản tiết kiệm cần nhỏ hơn thu nhập để còn tiền chi. Bạn muốn để dành bao nhiêu?", next.copy(saving = null))
            else -> Turn.Plan(income, saving)
        }
    }

    private fun correction(text: FoldedText, drafts: List<Transaction>, categories: List<Category>, amounts: List<AmountMatch>): Turn {
        val s = text.folded
        if (drafts.isEmpty()) return Turn.Question("Chọn “Mở giao dịch” ở thẻ đã lưu để sửa đúng khoản nhé.")
        val normalizedCommand = FoldedText(s.replace("buffet", "bufet"))
        val candidates = drafts.indices.filter { index ->
            val note = FoldedText.fold(drafts[index].note).replace("buffet", "bufet")
            drafts.size == 1 || note.split(' ').any {
                it.length >= 3 && it !in listOf("mua", "tra", "tien") && normalizedCommand.find(it, false).isNotEmpty()
            }
        }
        val index = candidates.singleOrNull() ?: return Turn.Question("Chạm vào đúng dòng trên thẻ hoặc gửi lại lệnh sửa kèm tên khoản nhé.")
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
