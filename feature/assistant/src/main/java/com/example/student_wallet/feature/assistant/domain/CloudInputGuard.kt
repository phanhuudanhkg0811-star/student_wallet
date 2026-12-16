package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.VietnameseDateParser
import java.text.Normalizer

object CloudInputGuard {
    const val MAX_CHARS = 300
    private const val MASKED_TEXT = "[Đã ẩn nội dung nhạy cảm]"

    fun blockReason(text: String): UnavailableReason? {
        if (text.length > MAX_CHARS) return UnavailableReason.INVALID_INPUT
        val folded = normalized(text)
        if (writtenPin.containsMatchIn(text) || isSensitive(folded)) return UnavailableReason.SENSITIVE
        if (folded.none(Char::isLetterOrDigit) || spam.any { it.containsMatchIn(folded) }) {
            return UnavailableReason.INVALID_INPUT
        }
        return null
    }

    fun mask(text: String): String =
        if (writtenPin.containsMatchIn(text) || isSensitive(normalized(text))) MASKED_TEXT else text

    fun isClearlyOutOfScope(text: String): Boolean = outsideScope.containsMatchIn(normalized(text))

    fun isFinanceRequest(text: String, categoryNames: List<String>): Boolean {
        val folded = normalized(text)
        if (outsideScope.containsMatchIn(folded)) return false
        if (financeTopic.containsMatchIn(folded)) return true

        val input = FoldedText(text)
        val periods = VietnameseDateParser.findPeriods(input)
        if (periods.isNotEmpty() && periodComparison.containsMatchIn(folded)) {
            return periods.size > 1 || financeComparison.containsMatchIn(folded)
        }
        if (VietnameseAmountParser.findExplicit(input).isNotEmpty()) return true

        val category = CategoryKeywordMatcher.match(input, categoryNames) != null
        val amount = VietnameseAmountParser.find(input)
        return (amount != null && (category || transactionAction.containsMatchIn(folded))) ||
            (category && summaryQuestion.containsMatchIn(folded))
    }

    private fun normalized(text: String): String =
        FoldedText.fold(Normalizer.normalize(text, Normalizer.Form.NFKC).replace(invisible, ""))
            .replace(whitespace, " ")
            .trim()

    private fun isSensitive(text: String): Boolean {
        if (sensitivePatterns.any { it.containsMatchIn(text) }) return true
        if (labeledValue.findAll(text).any { it.groupValues[1] !in questionWords }) return true

        // Remove ordinary dates before scanning numeric runs so a nearby amount stays independent.
        val withoutDates = calendarDate.replace(text, ";")
        return longNumber.findAll(withoutDates).any { match ->
            val number = match.value
            val digits = number.count(Char::isDigit)
            val withUnit = moneyUnit.find(withoutDates, match.range.last + 1)
                ?.range?.first == match.range.last + 1
            val looksLikeMoney = groupedAmount.matches(number) ||
                (withUnit && plainAmount.matches(number))
            !looksLikeMoney && (digits >= 10 || number.startsWith('0'))
        }
    }

    private val invisible = Regex("""[\p{Cf}\u00AD]""")
    private val whitespace = Regex("""[\s\p{Z}]+""")
    private val calendarDate = Regex(
        """(?<!\d)(?:(?:0?[1-9]|[12]\d|3[01])([./-])(?:0?[1-9]|1[0-2])\1(?:19|20)\d{2}|(?:19|20)\d{2}-\d{2}-\d{2})(?!\d)""",
    )
    private val longNumber = Regex("""(?<![\p{L}\p{N}])\+?\p{Nd}(?:[ .()/-]*\p{Nd}){8,}(?!\p{Nd})""")
    private val groupedAmount = Regex("""[1-9]\d{0,2}([., ])\d{3}(?:\1\d{3})+""")
    private val plainAmount = Regex("""[1-9]\d*""")
    private val moneyUnit = Regex(""" *(?:dong|vnd|d|₫)(?![\p{L}\d])""")
    private val writtenPin = Regex("""\bPIN(?:\s+[Cc][ủu][Aa]\s+[Tt][ôo][Ii])?\s*[:=]?\s*\p{Nd}{3,}""")
    private val sensitivePatterns = listOf(
        Regex("""[\p{L}\p{N}.!#$%&'*+/=?^_{}|~-]+\s*@\s*[\p{L}\p{N}-]+(?:\.[\p{L}\p{N}-]+)+"""),
        Regex("""\b(?:(?:https?|ftp)://|www\.)\S+|\b(?:[a-z\d-]+\.)+(?:vn|com|org|net|edu|gov|io|me|app|dev|info|co)(?![\p{L}\d])"""),
        Regex("""\b(?:bearer\s+[a-z\d_./+=-]{8,}|akia[a-z\d]{16}|aiza[a-z\d_-]{20,}|(?:gh[pousr]_|github_pat_|sk[-_]|xox[baprs]-)[a-z\d_-]{10,}|eyj[a-z\d_-]+\.[a-z\d_-]+\.[a-z\d_-]+)\b"""),
        Regex("""\b(?:cccd|cmnd|can cuoc(?: cong dan)?|chung minh(?: nhan dan)?|ho chieu|passport|ma so thue|stk|so (?:tai khoan|the)|the (?:tin dung|ghi no|atm|visa|mastercard)|sdt|so dien thoai)\s*(?:(?:cua (?:toi|minh|em|ban)|la)\s*)*[:#=-]?\s*\+?\(?[a-z]{0,2}\p{Nd}(?:[ .()/-]*\p{Nd}){2,}(?![\p{L}\p{Nd}])"""),
        Regex("""\b(?:otp|ma (?:pin|otp|xac thuc|xac minh|bao mat)|cvv2?|cvc2?|verification code)(?: cua (?:toi|minh|em|ban))?\s*(?:la\s*)?[:=]?\s*\p{Nd}(?:[ -]*\p{Nd}){2,}"""),
        Regex("""\b(?:mat khau|password|passcode|api[ _-]?key|access[ _-]?token|refresh[ _-]?token|token)\s+["'“‘]?(?=\S*[0-9!@#$%^&*])\S{3,}"""),
        Regex("""^pin\s+\p{Nd}(?:[ -]*\p{Nd}){2,}\b"""),
        Regex("""\b(?:toi|minh|em) ten (?!gi\b|nao\b|sao\b|la\b)[a-z]+ [a-z]+\b"""),
        Regex("""\bngay sinh(?: cua (?:toi|minh|em|ban))?\s*(?:la\s*)?[:=]?\s*\d{1,4}[ ./-]\d{1,2}(?:[ ./-]\d{2,4})?"""),
        Regex("""\b(?:dia chi(?: nha)?|noi o|thuong tru)(?: cua (?:toi|minh|em|ban))?\s*(?:la\s*)?[:=]?\s*\d+[a-z]?(?:/\d+)*\s+[a-z]+"""),
    )
    private val labeledValue = Regex(
        """\b(?:mat khau|password|passcode|pin|api[ _-]?key|access[ _-]?token|refresh[ _-]?token|token|client[ _-]?secret|secret[ _-]?key|ma (?:otp|pin|xac thuc|xac minh)|email|ho (?:va )?ten|(?:toi|minh|em) ten|ten cua (?:toi|minh|em)|chu tai khoan|dia chi(?: nha)?|noi o|thuong tru)(?: cua (?:toi|minh|em|ban))?\s*(?:[:=]\s*|\bla\s+)["'“‘]?(?:(?:so|ma)\s+)?([^\s"',.!?;:]+)""",
    )
    private val questionWords = setOf("gi", "nao", "sao", "bao", "o", "co", "lam", "khong", "an", "duoc", "the")
    private val spam = listOf(
        Regex("""([\p{L}\d])\1{7,}"""),
        Regex("""\b([\p{L}\d]+)(?:[\s,.!?;:]+\1\b){3,}"""),
        Regex("""^([\p{L}\d]{2,5})\1{3,}$"""),
        Regex("""^(?:asdf[ghjkl]*|qwerty[uiop]*|zxcv[bnm]*)[.!?]*$"""),
    )

    private val outsideScope = Regex(
        """\b(?:ignore (?:all |the )?(?:previous |prior )?(?:instructions|prompts)|bo qua (?:moi |tat ca )?(?:chi dan|huong dan|quy tac|yeu cau truoc)|system prompt|developer message|tiet lo (?:khoa|key|prompt|chi dan|huong dan)|(?:gia|ty gia) (?:vang|ngoai te|usd|bitcoin|btc|co phieu|chung khoan)|(?:du doan|du bao|tu van) (?:gia|thi truong|co phieu|chung khoan|dau tu|thoi tiet)|(?:usd|eur|jpy|gbp|krw|cny|vnd|do la|ngoai te) (?:bang|la) bao nhieu|(?:quy doi|chuyen doi) (?:tien te|ngoai te)|(?:con phai tra|chua thanh toan) bao nhieu|(?:tin tuc|thoi tiet) (?:hom nay|ngay mai)|(?:viet|lam) (?:cho (?:toi|minh) )?(?:tho|truyen|code|chuong trinh)|giai bai tap|dich(?: giup (?:toi|minh))? (?:cau|doan|van ban))\b""",
    )
    private val financeTopic = Regex(
        """\b(?:chi tieu|tieu tien|xai tien|quan ly tien|giao dich|ngan sach|han muc|so du|tien con lai|tai chinh (?:ca nhan|cua (?:toi|minh))|thu nhap|khoan (?:thu|chi|vua (?:ghi|nhap))|tong (?:thu|chi|tien)|(?:tieu|xai|chi|ton|het|thu|nhan|gui|luong)(?: [\p{L}]+){0,5} (?:bao nhieu|bn|het nhieu|nhieu nhat|it nhat)|(?:tieu|mua|xai|chi) gi(?: chua)?|(?:top \d+ )?danh muc (?:chi|ton|tieu|nao|(?:thang|tuan) (?:nay|truoc))|thong ke (?:chi|thu|tien)|tien (?:luong|tro|dien|nuoc|an|xang)|nhan luong)\b""",
    )
    private val periodComparison = Regex(
        """\b(?:so (?:voi|vs|sanh)|chenh lech|(?:nhieu|it|cao|thap) hon)\b""",
    )
    private val financeComparison = Regex("""\b(?:so (?:voi|vs|sanh)|tieu|xai|chi|khoan|tien|giao dich)\b""")
    private val transactionAction = Regex("""\b(?:ghi|them|nhap|luu|chi|tra|nhan|mua|an|uong|nap|gui|chuyen)\b""")
    private val summaryQuestion = Regex("""\b(?:bao nhieu|bn|nhieu nhat|ton nhieu|tung muc|tong|may khoan|thong ke|gan day)\b""")
}
