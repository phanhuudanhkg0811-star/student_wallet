package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.Words

/**
 * Whether a sentence written by a model may be shown. The prompt asks for all of this too, but only this decides.
 * A sentence that fails is left out; the figures and the rest of the reply stay.
 */
internal object AdviceText {
    const val MAX_CHARS = 240
    private const val MIN_CHARS = 15
    private const val MAX_LINE = 160

    /** [said] is what the user wrote: "lười" is no judgement when they called themselves that. */
    fun accepts(tip: Tip, said: String = ""): Boolean {
        val text = tip.text.trim()
        val plain = PLACEHOLDER.replace(text, " ")
        if (text.length !in MIN_CHARS..MAX_CHARS || text.any(Char::isDigit) || UNSAFE.containsMatchIn(plain)) return false
        // A group in advice for anyone is only a name the device fills in; every other figure needs its condition.
        if (PLACEHOLDER.findAll(text).any { it.groupValues[1] !in tip.signal.figures && !(tip.signal == Signal.ANY && it.groupValues[1] == "group") }) return false
        val words = Words(plain).items
        if (tip.signal == Signal.ANY && SHARES.matches(words) || PRETENDS.matches(words) || !harmless(plain, said)) return false
        if (tip.signal.name.startsWith("ESSENTIAL") && CUTTING.matches(words)) return false
        return claims(plain).all { it in tip.signal.claims }
    }

    /** Vietnamese without amounts in words, links, secrets, borrowing, gambling or judging. [said] is what the user wrote. */
    fun harmless(plain: String, said: String = ""): Boolean {
        val letters = plain.count(Char::isLetter)
        // Vietnamese carries marks on about every fourth letter; English carries none.
        if (letters == 0 || UNSAFE.containsMatchIn(plain) || plain.count { it.isLetter() && it.code >= 128 } * 100 < letters * MIN_MARKED_PERCENT) return false
        val words = Words(plain).items
        val own = Words(said).items
        // "hai cách", "chia ba phần" and "chia theo phần trăm" count ways and name a method; none of them is a figure.
        val harmless = (WAYS.hits(words) + PERCENT.hits(words).filter { hit -> hit.first == 0 || !NUMBER_WORDS.isWord(words[hit.first - 1]) }).flatten().toSet()
        if (QUANTITIES.hits(words).any { hit -> hit.any { it !in harmless } } || FORBIDDEN.matches(words) || JUDGING.hits(words).any { hit -> hit.any { at -> own.none { it.says(words[at]) } } } || SECRETS.matches(words)) return false
        return BORROWING.hits(words).none { hit -> !AVOIDING.matches(words.subList(maxOf(0, hit.first - 3), hit.first)) }
    }

    /** A line of Gemini's that is not advice: what it opens with, or what it asks. It may state nothing about the user either. */
    fun acceptsLine(line: String, question: Boolean, said: String = ""): Boolean = line.trim().endsWith('?') == question && line.length <= MAX_LINE && PLACEHOLDER.find(line) == null && accepts(Tip(Signal.ANY, line, null), said)

    /** Whether [text] talks about the category it is used for, or about none, or about one the user brought up. */
    fun fits(text: String, group: String?, asked: List<String>): Boolean {
        val plain = PLACEHOLDER.replace(text, " ")
        val named = STANDARD.filter { CategoryKeywordMatcher.match(plain, listOf(it), TransactionType.EXPENSE) != null }
        if (named.any { it in ESSENTIAL } && CUTTING.matches(Words(plain).items)) return false
        return named.all { it == group || it in asked || group == null && it in FLEXIBLE }
    }

    /** The placeholders replaced by the user's own figures; null when one has no value. */
    fun fill(text: String, values: Map<String, String>): String? {
        if (PLACEHOLDER.findAll(text).any { values[it.groupValues[1]] == null }) return null
        return PLACEHOLDER.replace(text) { values.getValue(it.groupValues[1]) }.trim().replaceFirstChar(Char::uppercaseChar)
    }

    fun placeholders(text: String): Set<String> = PLACEHOLDER.findAll(text).map { it.groupValues[1] }.toSet()

    /** What the sentence states as a fact about the user, as opposed to "nếu ..." or "thử ...". */
    private fun claims(plain: String): List<String> = Words(plain).items.groupBy { it.clause }.values.flatMap { clause ->
        if (CONDITIONAL.matches(clause.take(3))) return@flatMap emptyList()
        clause.indices.filter { STATES.isWord(clause[it]) }.flatMap { at ->
            CLAIMS.filter { (_, cue) -> cue.matches(clause.subList(at + 1, minOf(clause.size, at + 5))) }.keys
        }
    }

    /** Categories a student can usually shift around, and those that are mostly given. The user's own ones are neither. */
    val FLEXIBLE = with(CategoryKeywordMatcher) { setOf(FOOD, SHOPPING, ENTERTAINMENT) }
    val ESSENTIAL = with(CategoryKeywordMatcher) { setOf(HOUSING, STUDY, TRANSPORT) }
    private val STANDARD = (FLEXIBLE + ESSENTIAL).toList()

    private const val MIN_MARKED_PERCENT = 10
    private val PLACEHOLDER = Regex("""\{([a-z]+)\}""")
    private val UNSAFE = Regex("""[<>{}\[\]`|\\*_#=%$@]|https?:|www\.|\b[a-z\d-]+\.(?:com|vn|net|org|io|me)\b""", RegexOption.IGNORE_CASE)
    private val QUANTITIES = Cues("hai", "bốn", "sáu", "bảy", "tám", "chín", "mười", "chục", "trăm", "nghìn", "ngàn", "triệu", "tỷ", "tỉ", "gấp đôi", "gấp ba", "một nửa", "nửa số", "nửa tiền", "phần trăm", "phần ba", "phần tư", "phần mười",
        "ba tháng", "ba tuần", "ba ngày", "ba lần", "ba khoản", "ba phần", "năm tháng", "năm tuần", "năm ngày", "năm lần", "năm phần")
    private val NUMBER_WORDS = Cues("một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín", "mười", "mươi", "chục", "vài", "mấy")
    private val WAYS = Cues(*listOf("hai", "ba", "bốn").flatMap { n -> listOf("cách", "phương án", "phần", "hướng", "việc", "bước", "lựa chọn", "mẹo", "mức", "hũ", "nhóm", "kiểu").map { "$n $it" } }.toTypedArray())
    private val PERCENT = Cues("phần trăm")
    /** How much of the whole something is. Only the ledger can say that. */
    private val SHARES = Cues("chiếm", "ngốn", "kha khá rồi", "nhiều quá rồi", "quá nhiều rồi")
    private val FORBIDDEN = Cues("cổ phiếu", "chứng khoán", "tiền ảo", "tiền mã hóa", "tiền số", "crypto", "bitcoin", "forex", "đầu tư", "sinh lời", "lãi suất", "tín dụng", "trả góp", "cầm đồ", "cá độ", "cá cược", "cờ bạc", "đánh bạc", "lô đề", "vé số", "xổ số", "đa cấp")
    private val JUDGING = Cues("ngu", "ngốc", "lười", "lãng phí", "hoang phí", "phung phí", "tiêu hoang", "vô kỷ luật", "vô trách nhiệm", "đáng trách", "xấu hổ", "tệ", "quá tay", "bừa bãi", "không biết quản lý", "nghiện")
    private val PRETENDS = Cues("đã lưu", "đã ghi", "đã chuyển", "đã đặt", "đã xóa", "đã tạo", "đã cài", "đã trừ", "đã bật", "đã tắt", "mình sẽ lưu", "mình sẽ ghi", "mình sẽ chuyển", "mình sẽ xóa", "thu nhập ổn định", "chắc chắn đạt", "đảm bảo đạt")
    private val SECRETS = Cues("otp", "mật khẩu", "mã pin", "số thẻ", "số tài khoản", "tài khoản ngân hàng", "đăng nhập", "tải về", "tải app", "liên hệ", "hotline", "zalo", "đường link", "bấm vào link")
    private val BORROWING = Cues("vay", "mượn", "nợ")
    private val AVOIDING = Cues("khỏi", "không", "tránh", "đỡ", "khỏi phải", "không phải", "hạn chế", "bớt")
    private val CUTTING = Cues("cắt", "bỏ", "giảm", "bớt", "hạn chế", "nhịn")
    private val STATES = Cues("đang", "đã", "vừa", "bị", "ngày càng")
    private val CONDITIONAL = Cues("nếu", "khi", "lúc", "để", "lần", "trước", "sau", "thử", "có thể", "hãy", "muốn")
    private val CLAIMS = listOf("tăng", "giảm", "vượt", "hết", "dư", "thiếu", "âm", "chi", "tiêu", "xài", "tốn", "còn").associateWith { Cues("=$it") }
}
