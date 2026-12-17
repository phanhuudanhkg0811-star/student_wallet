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
    val fixed: Map<Long, Long> = emptyMap(),
    val scenario: Turn.Scenario? = null,
    val goal: Turn.Goal? = null,
    val comparing: Boolean = false,
    val now: Long = 0L,
    val zone: java.time.ZoneId = java.time.ZoneId.of("Asia/Ho_Chi_Minh"),
)

internal sealed interface Turn {
    data class Query(val intent: AssistantIntent) : Turn
    data class Question(val text: String, val context: ConversationContext = ConversationContext(), val options: List<String> = emptyList()) : Turn
    data class Drafts(val entries: EntryResult.Entries) : Turn
    data class Edit(val index: Int, val row: Transaction) : Turn
    data class Plan(val income: Long, val saving: Long, val fixed: Map<Long, Long> = emptyMap()) : Turn
    data class Analysis(val kind: AnalysisKind, val period: Period = Period.ThisMonth, val category: String? = null) : Turn
    data class Goal(val target: Long, val saved: Long?, val months: Int, val income: Long? = null, val mandatory: Long? = null) : Turn
    data class Scenario(val slices: List<Slice>, val period: Period, val compare: Boolean, val cutting: Boolean) : Turn
    data object Recurring : Turn
    data class Revised(val rows: List<Transaction>) : Turn
    data object Undo : Turn
}

enum class AnalysisKind { CASH_FLOW, INSIGHTS, FORECAST, UNUSUAL }

internal object ConversationResolver {
    private val plan = Regex("""\b(?:sap xep chi tieu|len ke hoach|lap ke hoach|ke hoach chi|phan bo|lap ngan sach|muon tiet kiem|muon de danh|ngan sach thang sau|ke hoach tiet kiem)\b""")
    private val edit = Regex("""\b(?:sua (?:lai|thanh|so tien|khoan|giao dich|danh muc|.+? thanh)|doi thanh|doi lai|cap nhat|chuyen sang|dieu chinh|doi .+ thanh)\b""")
    private val forecast = Regex("""\b(?:cam cu|tru duoc|den het thang|du bao|du kien|du tien|du song|den cuoi thang|toi cuoi thang|moi ngay duoc|song den|song toi)\b""")
    private val insights = Regex("""\b(?:phan tich|vi sao|tai sao|sao .*?(?:tieu|chi|ton)|sao tang|thoi quen|ton tien|chi nhieu hon binh thuong)\b""")
    private val follow = Regex("""^(?:the |vay |con |the con )?(?:hom qua|hom nay|thang (?:truoc|nay|roi)|tuan (?:truoc|nay)|\d+ ngay qua)(?: thi sao| sao| nua)?[?.!]*$""")
    private val payment = Regex("""^(?:bang |qua )?(?:momo|chuyen khoan|ck|tien mat|quet the)(?:[ ,.].*)?$""")
    private val purchase = Regex("""\b(?:mua|di an|di buffet|do xang|an buffet|dong tien|nhan luong|tra tien|thanh toan tien)\b""")

    fun resolve(raw: String, ctx: ConversationContext, categories: List<Category>, drafts: List<Transaction>): Turn? {
        val text = FoldedText(raw)
        val original = text.folded.trim().trimEnd('?', '!', '.', ' ')
        val s = original.replace(Regex("""\s+"""), " ")
        if (CloudInputGuard.isClearlyOutOfScope(raw)) return null
        if (s in listOf("huy", "thoi", "bo qua", "bat dau lai")) return Turn.Question("Đã kết thúc yêu cầu vừa rồi.")
        val names = categories.map { it.name }
        val amounts = VietnameseAmountParser.findAllAmounts(raw)
        if (s == "hoan tac sua" || s == "hoan tac") return Turn.Undo
        if (VietnameseAmountParser.hasRejectedPrice(text, amounts) ||
            Regex("""(?:^|[^\d])[-−]\s*\d|\bam\s+\d""").containsMatchIn(s)) {
            return Turn.Question("Kiểm tra lại từng số tiền. Mỗi khoản cần từ 1 đến 999.000.000 đ. Mình chưa thay đổi dòng nào.", ctx)
        }
        if (amounts.isNotEmpty() && Regex("""\b(?:tong chi|tong thu|xem chi tieu|xem bao cao|so voi thang)\b""").containsMatchIn(s)) {
            return Turn.Question("Mình chỉ tính trên sổ đã lưu. Bạn gửi riêng khoản cần ghi hoặc chọn xem sổ trước nhé.", ctx,
                listOf(if ("tong thu" in s) "Tổng thu tháng này" else "Tổng chi tháng này"))
        }
        if (amounts.isEmpty() && Regex("""\b(?:bua do|hom do|ky do)\b""").containsMatchIn(s))
            return Turn.Question("Bạn muốn xem kỳ nào? Hãy nêu rõ ngày hoặc tháng cần so sánh.", ctx)
        if (drafts.isNotEmpty()) revise(text, drafts, categories, ctx)?.let { return it }
        FinanceRequests.resolve(text, ctx, categories, amounts)?.let { return it }
        val amount = amounts.singleOrNull()
        if (amounts.isEmpty() && Regex("""\b(?:mua|an|uong|chi|tra|nhan|buffet|pho|com|xe)\b""").containsMatchIn(s) &&
            Regex("""\b\d{1,3}$""").containsMatchIn(s) && "thang" !in s) {
            val number = s.takeLastWhile { it.isDigit() }
            val stem = text.original.trim().trimEnd('?', '!', '.', ' ').dropLast(number.length)
            return Turn.Question("Bạn muốn ghi $number nghìn hay $number đồng?", options = listOf("$stem${number}k", "$stem$number đ"))
        }
        if (amounts.isEmpty() && Regex("""\b(?:thay|va|do|mua|bom|sua|thay the)\b.*\b(?:lit|lop|chai|cu)\b""").containsMatchIn(s)) {
            return Turn.Question("Bạn đã trả bao nhiêu tiền cho “$raw”?", ConversationContext(missingAmount = raw))
        }
        if (amounts.isEmpty() && Regex("""\b(?:\d+|mot|hai|ba|bon|nam|sau|bay|tam|chin)\s+(?:lit (?:nuoc|xang|dau)|lop xe|chai (?:nuoc|sua)|cu khoai)\b""").containsMatchIn(s) &&
            !Regex("""\b(?:bao nhieu|lich su|thang nay|thang truoc)\b""").containsMatchIn(s))
            return Turn.Question("Mình hiểu đây là số lượng. Bạn đã trả tổng cộng bao nhiêu?", ConversationContext(missingAmount = raw))
        val period = VietnameseDateParser.period(raw)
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
            if (detail.isEmpty() || payment.matches(FoldedText.fold(detail)) || FoldedText.fold(detail) in listOf("het", "gia", "la")) {
                val combined = "${ctx.missingAmount} $raw"
                val result = RuleBasedIntentParser().parseText(combined, names).intent
                if (result is AddTransaction) return Turn.Drafts(EntryResult.Entries(listOf(result)))
            }
        }
        if (edit.containsMatchIn(s) || drafts.isNotEmpty() && payment.matches(s) && !purchase.containsMatchIn(s)) {
            return when (val change = correction(text, drafts, categories, amounts)) {
                is Turn.Question -> change.copy(context = ctx)
                else -> change
            }
        }
        val prior = ctx.lastQuery as? SpendingQuery
        if (prior != null && amounts.isEmpty() && s.startsWith("con ") && !follow.matches(s)) {
            val name = CategoryKeywordMatcher.match(text, names, prior.type)
            if (name != null) return Turn.Query(prior.copy(categoryName = name, period = period ?: prior.period))
        }
        if (period != null && follow.matches(s)) {
            ctx.scenario?.let { return it.copy(period = period, compare = false) }
            return when (val previous = ctx.lastQuery) {
                is SpendingQuery -> Turn.Query(previous.copy(period = period))
                is TopCategories -> Turn.Query(previous.copy(period = period))
                else -> Turn.Question("Bạn muốn xem tổng chi, tổng thu hay danh mục nào cho kỳ này?")
            }
        }
        if (amounts.isEmpty()) {
            if (Regex("""\b(?:thang toi|thang sau|tuan toi|tuan sau)\b""").containsMatchIn(s) &&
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
        val clauses = split.split(s)
        if (clauses.size == 1 && edit.containsMatchIn(s) && !indexed.containsMatchIn(s) && !s.startsWith("doi ngay") && !paymentChange) return null
        val changes = mutableMapOf<Int, Transaction?>()
        fun unclear() = Turn.Question("Mình chưa đổi dòng nào. Chọn số thứ tự trên thẻ, ví dụ “Sửa khoản thứ hai thành 80k”.", ctx)
        for (clause in clauses) {
            val number = indexed.find(clause)?.groupValues?.get(1)
            val target = if (number != null) {
                val n = if (number == "nhat") 1 else SpokenMoney.count(number) ?: return unclear()
                (n - 1).takeIf { it in drafts.indices } ?: return unclear()
            } else {
                val matches = drafts.indices.filter { i ->
                    val note = FoldedText.fold(drafts[i].note)
                    note.isNotBlank() && (clause.contains(note) || note.split(" ").any { token ->
                        token.length >= 3 && token !in listOf("mua", "tien", "tra") && FoldedText(clause).find(token, false).isNotEmpty()
                    })
                }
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
        val normalizedCommand = FoldedText(s.replace("buffet", "bufet"))
        val candidates = drafts.indices.filter { index ->
            val note = FoldedText.fold(drafts[index].note).replace("buffet", "bufet")
            resolved || (drafts.size == 1 && !Regex("""\bsua (?!lai\b|thanh\b|so tien\b|danh muc\b|khoan (?:do|nay)\b).+ thanh\b""").containsMatchIn(s)) || note.split(' ').any {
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
