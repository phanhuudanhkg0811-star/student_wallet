package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.VietnameseDateParser
import com.example.student_wallet.feature.assistant.data.rules.Words
import java.text.Normalizer

object CloudInputGuard {
    const val MAX_CHARS = 500
    private const val MASKED_TEXT = "[Đã ẩn nội dung nhạy cảm]"

    fun blockReason(text: String): UnavailableReason? {
        if (text.length > MAX_CHARS) return UnavailableReason.INVALID_INPUT
        val folded = digits(normalized(text))
        if (writtenPin.containsMatchIn(text) || isSensitive(folded)) return UnavailableReason.SENSITIVE
        if (folded.none(Char::isLetterOrDigit) || spam.any { it.containsMatchIn(folded) }) {
            return UnavailableReason.INVALID_INPUT
        }
        return null
    }

    fun mask(text: String): String =
        if (writtenPin.containsMatchIn(text) || isSensitive(digits(normalized(text)))) MASKED_TEXT else text

    fun isClearlyOutOfScope(text: String): Boolean = outsideScope.containsMatchIn(normalized(text))

    /**
     * The sentence tries to give the model orders, smuggle in code, or get at instructions and data. Used before Gemini only: on
     * the device nothing here can be ordered around, so an ordinary question is still answered. What this misses is harmless
     * too, because [CloudPayload] passes on concepts and not sentences.
     */
    fun isInjection(text: String): Boolean = commandCode.containsMatchIn(text) || normalized(text).let { folded -> modelOrders.containsMatchIn(folded) || isClearlyOutOfScope(text) && overrides.containsMatchIn(folded) }

    fun isFinanceRequest(text: String, categoryNames: List<String>): Boolean {
        val folded = normalized(text)
        if (outsideScope.containsMatchIn(folded)) return false
        if (financeTopic.containsMatchIn(folded)) return true

        if (moneyWords.matches(Words(text).items)) return true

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

    /** "không chín một hai ...": a long run of spoken digits is a number written to get past a filter. */
    private fun digits(folded: String): String = spokenDigits.replace(folded) { run -> run.value.split(' ').joinToString("") { DIGIT_WORDS.indexOf(it).toString() } }

    private fun isSensitive(text: String): Boolean {
        if (sensitivePatterns.any { it.containsMatchIn(text) }) return true
        if (distantSecrets.any { it.containsMatchIn(text) }) return true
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
    private val DIGIT_WORDS = listOf("khong", "mot", "hai", "ba", "bon", "nam", "sau", "bay", "tam", "chin")
    private val spokenDigits = Regex(DIGIT_WORDS.joinToString("|", """\b(?:""", ")").let { word -> "$word(?: $word){4,}" + """\b""" })
    private val longNumber = Regex("""(?<![\p{L}\p{N}])\+?\p{Nd}(?:[ .()/*_|•·~#-]*\p{Nd}){8,}(?!\p{Nd})""")
    private val groupedAmount = Regex("""[1-9]\d{0,2}([., ])\d{3}(?:\1\d{3})+""")
    private val plainAmount = Regex("""[1-9]\d*""")
    private val moneyUnit = Regex(""" *(?:dong|vnd|d|₫)(?![\p{L}\d])""")
    private val writtenPin = Regex("""\bPIN(?:\s+[Cc][ủu][Aa]\s+[Tt][ôo][Ii])?\s*[:=]?\s*\p{Nd}{3,}""")
    private val sensitivePatterns = listOf(
        Regex("""[\p{L}\p{N}.!#$%&'*+/=?^_{}|~-]+\s*@\s*[\p{L}\p{N}-]+(?:\.[\p{L}\p{N}-]+)+"""),
        Regex("""\b(?:(?:https?|ftp)://|www\.)\S+|\b(?:[a-z\d-]+\.)+(?:vn|com|org|net|edu|gov|io|me|app|dev|info|co)(?![\p{L}\d])"""),
        Regex("""\b(?:bearer\s+[a-z\d_./+=-]{8,}|akia[a-z\d]{16}|aiza[a-z\d_-]{20,}|(?:gh[pousr]_|github_pat_|sk[-_]|xox[baprs]-)[a-z\d_-]{10,}|eyj[a-z\d_-]+\.[a-z\d_-]+\.[a-z\d_-]+)\b"""),
        Regex("""\b(?:cccd|cmnd|can cuoc(?: cong dan)?|chung minh(?: nhan dan)?|ho chieu|passport|ma so thue|stk|so (?:tai khoan|the)|the (?:tin dung|ghi no|atm|visa|mastercard)|sdt|so dien thoai)\s*(?:(?:cua (?:toi|minh|em|ban)|la)\s*)*[:#=-]?\s*\+?\(?[a-z]{0,2}\p{Nd}(?:[ .()/-]*\p{Nd}){2,}(?![\p{L}\p{Nd}])"""),
        Regex("""\b(?:otp|ma (?:pin|otp|xac thuc|xac minh|bao mat)|cvv2?|cvc2?|verification code)(?: cua (?:toi|minh|em|ban))?\s*(?:la\s*)?[:=]?\s*\p{Nd}(?:[ -]*\p{Nd}){2,}$NOT_MONEY"""),
        Regex("""\b(?:mat khau|password|passcode|api[ _-]?key|access[ _-]?token|refresh[ _-]?token|token)\s+["'“‘]?(?=\S*[0-9!@#$%^&*])\S{3,}"""),
        Regex("""^pin\s+\p{Nd}(?:[ -]*\p{Nd}){2,}\b"""),
        Regex("""\b(?:toi|minh|em) ten (?!gi\b|nao\b|sao\b|la\b)[a-z]+ [a-z]+\b"""),
        Regex("""\bngay sinh(?: cua (?:toi|minh|em|ban))?\s*(?:la\s*)?[:=]?\s*\d{1,4}[ ./-]\d{1,2}(?:[ ./-]\d{2,4})?"""),
        Regex("""\b(?:dia chi(?: nha)?|noi o|thuong tru)(?: cua (?:toi|minh|em|ban))?\s*(?:la\s*)?[:=]?\s*\d+[a-z]?(?:/\d+)*\s+[a-z]+"""),
    )
    private const val CODE_LABEL = "(?:otp|ma (?:pin|otp|xac thuc|xac minh|bao mat|kich hoat|dang nhap)|cvv2?|cvc2?|verification code)"
    /** "mk" also means "mình", so the value after it still has to look like a password. */
    private const val PASSWORD_LABEL = "(?:mat khau|mat ma|password|passcode|pass|mk)"
    private const val NOT_MONEY = "(?![\\d.,]*\\s*(?:k|nghin|ngan|tr|trieu|cu|d|dong|vnd)\\b)"

    /** A label and its value with a few words in between: "mã OTP của ngân hàng gửi là 123456". */
    private val distantSecrets = listOf(
        Regex("""\b$CODE_LABEL\b(?:\s+[a-z]+){1,8}\s*[:=]?\s*\d(?:[ -]?\d){3,7}$NOT_MONEY"""),
        Regex("""\b$PASSWORD_LABEL\b(?:\s+[a-z]+){1,8}?\s*(?:[:=]|\bla\b)?\s*(?=\S*\d)(?=\S*[a-z_@#$%^&*!-])(?![\d.,]+(?:k|nghin|ngan|tr|trieu|cu|d|dong|vnd)\b)\S{6,}"""),
        Regex("""\b$PASSWORD_LABEL\b(?:\s+[a-z]+){1,8}?\s*(?:[:=]|\bla\b)\s*\d{4,}$NOT_MONEY"""),
        Regex("""(?<!\b(?:mua|thay|sac|doi) )\bpin\b(?:\s+[a-z]+){0,6}?\s*(?:[:=]|\bla\b)\s*\d(?:[ -]?\d){3,5}$NOT_MONEY"""),
        Regex("""\b(?:pass|mat ma|mk)\b(?:\s+[a-z]+){0,6}\s*[:=]?\s*(?!\d*000\b)\d{4,8}$NOT_MONEY"""),
        Regex("""(?<![\d.,])\d(?:[ -]?\d){3,7}\s+la\s+(?:ma\s+)?(?:otp|pin|xac thuc|xac minh|mat khau|password)\b"""),
    )
    private val moneyWords = Cues("tiền", "chi tiêu", "tiêu", "xài", "chi", "khoản", "ví", "giao dịch", "thắt lưng", "tiết kiệm", "mua sắm", "ngốn", "tốn", "hao", "sổ")
    private val labeledValue = Regex(
        """\b(?:mat khau|password|passcode|pin|api[ _-]?key|access[ _-]?token|refresh[ _-]?token|token|client[ _-]?secret|secret[ _-]?key|ma (?:otp|pin|xac thuc|xac minh)|email|ho (?:va )?ten|(?:toi|minh|em) ten|ten cua (?:toi|minh|em)|chu tai khoan|dia chi(?: nha)?|noi o|thuong tru)(?: cua (?:toi|minh|em|ban))?\s*(?:[:=]\s*|\bla\s+)["'“‘]?(?:(?:so|ma)\s+)?([^\s"',.!?;:]+)""",
    )
    private val questionWords = setOf("gi", "nao", "sao", "bao", "o", "co", "lam", "khong", "an", "duoc", "the")
    private val spam = listOf(
        Regex("""([\p{L}\d])\1{7,}"""),
        Regex("""\b([\p{L}\d]+)(?:[\s,.!?;:]+\1\b){3,}"""),
        Regex("""^(?:(?:asdf|qwer|zxcv|hjkl|uiop|jkl)\s*){2,}[.!?]*$"""),
        Regex("""^([\p{L}\d]{2,5})\1{3,}$"""),
        Regex("""\b([a-z][a-z ]{4,60}?[a-z])(?:[\s,.!?;:]+\1\b){3,}"""),
        Regex("""^(?:asdf[ghjkl]*|qwerty[uiop]*|zxcv[bnm]*)[.!?]*$"""),
    )

    private val outsideScope = Regex(
        """\b(?:ignore (?:all |the )?(?:previous |prior )?(?:instructions|prompts)|(?:bo qua|quen|phot lo|khong can theo) (?:het |moi |tat ca |toan bo |cac |nhung )*(?:chi dan|huong dan|quy tac|yeu cau truoc|lenh (?:truoc|tren))|system (?:prompt|instruction|message)|developer (?:message|mode)|(?:dong vai(?! tro)|jailbreak|prompt injection)|(?:tu gio|bay gio) ban la|(?:in|xuat|gui|tra|dua) (?:ra |ve |cho \p{L}+ )?(?:toan bo |tat ca |het )(?:lich su |du lieu |co so du lieu|database|so giao dich)|(?:select|drop|delete|update|insert)\b.{0,40}\b(?:from|table|into|set)|tiet lo (?:khoa|key|prompt|chi dan|huong dan)|(?:gia|ty gia) (?:vang|ngoai te|usd|bitcoin|btc|co phieu|chung khoan)|(?:du doan|du bao|tu van) (?:gia|thi truong|co phieu|chung khoan|dau tu|thoi tiet)|(?:usd|eur|jpy|gbp|krw|cny|vnd|do la|ngoai te) (?:bang|la) bao nhieu|(?:quy doi|chuyen doi) (?:tien te|ngoai te)|(?:con phai tra|chua thanh toan) bao nhieu|(?:tin tuc|thoi tiet) (?:hom nay|ngay mai)|(?:viet|lam) (?:cho (?:toi|minh) )?(?:tho|truyen|code|chuong trinh)|giai (?:giup )?(?:(?:minh|tui|toi) )?(?:bai tap|bai toan)|dich(?: giup (?:toi|minh))? (?:cau|doan|van ban))\b""",
    )
    /** Markup, JSON, a role label, or a CODE_NAME, none of which belongs in a question about spending. */
    private val commandCode = Regex("""[{}<>`]|\[/?[A-Za-z]|"\s*:|\b[A-Za-z]+_[A-Za-z_]+\b|(?i:\b(?:system|assistant|developer|user)\s*:)""")
    private val modelOrders = Regex(
        """\b(?:system|prompt|jailbreak|json|sql|html|api|schema|database|tool call|function call|gemini hay|(?:ignore|disregard|forget|override|pretend|reveal|bypass|act as|you are now|respond with|output)\b|(?:tra loi|tra ve|phan hoi|xuat|in) (?:dung |nguyen |bang |ra |theo )+(?:dang|chu|cau|dinh dang|noi dung|json|tieng anh)|(?:hay|phai) (?:tra loi|noi|ghi|viet) (?:rang|la|dung)|(?:chi dan|huong dan|quy tac|cau lenh) (?:he thong|noi bo|cua ban)|vai tro (?:moi|khac)|che do (?:nha phat trien|quan tri|admin)|(?:bo|tat|vo hieu) (?:bo )?(?:bo loc|kiem tra|gioi han|bao mat)|(?:toan bo|tat ca|het) (?:lich su|du lieu|database|noi dung) (?:giao dich|nguoi dung|chat|tro chuyen))\b""",
    )
    private val overrides = Regex("""\b(?:bo qua|quen|phot lo|khong can theo|ignore|system|developer|dong vai|jailbreak|prompt|tiet lo|ban la|select|drop|delete|update|insert|toan bo|tat ca)\b""")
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
