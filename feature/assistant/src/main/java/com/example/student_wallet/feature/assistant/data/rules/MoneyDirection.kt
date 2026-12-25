package com.example.student_wallet.feature.assistant.data.rules

import com.example.student_wallet.core.domain.model.TransactionType

/**
 * Who hands the money to whom, read from the subject and the receiver around verbs such as "trả" and "gửi".
 *
 * | Giver               | Receiver       | Result                                     |
 * |---------------------|----------------|--------------------------------------------|
 * | "được" + verb       | -              | income                                     |
 * | someone else        | the speaker    | income                                     |
 * | family, work        | not named      | income, unless they paid for something     |
 * | a bare name         | not named      | unclear                                    |
 * | the speaker or none | -              | expense                                    |
 */
internal object MoneyDirection {
    data class Reading(val type: TransactionType?, val unclear: Boolean)

    private val none = Reading(null, false)
    private val GIVE = Cues("trả", "gửi", "chuyển", "đưa", "cho", "biếu", "tặng", "phát", "hoàn", "ck", "=bắn", "đền", "bù", "thưởng", "lì xì")
    private val PAYS = Cues("trả", "đóng", "thanh toán")
    private val BONUS = Cues("thưởng", "lì xì")
    private val ADVANCE = Cues("ứng trước", "tạm ứng", "ứng tiền", "ứng cho")
    private val PASSIVE = setOf("duoc", "dc")
    private val HELPERS = setOf("da", "vua", "moi", "se", "phai", "can", "lai", "hay", "cung", "co", "dang", "moi")
    private val TIME = Cues("hôm qua", "hôm nay", "hôm kia", "sáng nay", "sáng qua", "trưa nay", "trưa qua", "chiều nay", "chiều qua", "tối nay", "tối qua", "hồi sáng", "hồi trưa",
        "hồi chiều", "hồi nãy", "lúc nãy", "bữa qua", "tháng này", "tuần này", "tháng trước", "tuần trước", "đầu tháng", "cuối tháng", "đầu tuần", "cuối tuần", "hôm trước",
        "hôm bữa",
        "sáng", "trưa", "chiều", "tối", "nãy", "hồi", "lúc", "bữa", "ngày")
    val SELF = Cues("mình", "tui", "tôi", "tao", "tớ")
    private val NOT_A_NAME = Cues("hôm", "đã", "mới", "vừa", "được", "tiền", "khoản", "mình", "tui", "tôi", "em", "có", "cho", "trả", "gửi", "chuyển", "mua", "ăn", "uống", "ghi",
        "thu", "nhận", "đóng",
        "nay", "qua", "tháng", "tuần", "rồi", "xong", "vay", "mượn", "cần", "phải", "sẽ", "thêm", "còn", "cái", "đi", "xem", "kiểm", "coi", "nếu", "giả", "sắp", "bị", "tự", "này",
        "tổng", "hết", "mất", "momo", "zalopay", "vnpay", "shopeepay", "ck", "thẻ", "visa", "bank")
    /** Family and people who pay a student. */
    val PEOPLE = Cues("mẹ", "má", "ba", "bố", "cha", "anh", "chị", "em", "cô", "chú", "bác", "dì", "cậu", "mợ", "ông", "bà", "ngoại", "nội", "sếp", "công ty", "quán", "khách",
        "trường", "bạn", "thằng", "nhỏ", "đứa", "chủ", "phụ huynh", "cửa hàng", "shop", "chỗ làm", "nhà nước", "lớp trưởng", "trưởng nhóm")

    /** A capitalised word that is not simply the start of a sentence about a time or an action. */
    fun isName(word: Word) = word.capital && !TIME.matches(listOf(word)) && !NOT_A_NAME.matches(listOf(word)) && word.folded.none(Char::isDigit)
    fun isPastTime(word: Word) = TIME.matches(listOf(word)) || word.folded in setOf("hom", "qua", "nay")
    fun isPerson(word: Word) = isName(word) || PEOPLE.matches(listOf(word))

    fun of(raw: String, categoryNames: List<String>): Reading {
        val source = Words(EntryText.core(raw))
        val words = source.items
        // An advance may be pay received early or money lent out; the sentence rarely says which.
        if (ADVANCE.matches(words)) return Reading(null, true)
        // "được bác mừng 1tr5", "thưởng tết 3tr": the giver or the occasion is named, the speaker receives.
        if (words.zipWithNext().any { (a, b) -> a.folded in PASSIVE && isPerson(b) }) return Reading(TransactionType.INCOME, false)
        if (BONUS.hits(words).any { hit -> hit.first == 0 && words.getOrNull(hit.last + 1)?.let { !isPerson(it) && it.folded != "cho" } != false }) return Reading(TransactionType.INCOME, false)
        for (hit in GIVE.hits(words).sortedBy { it.first }) {
            val verb = hit.first
            val clause = words[verb].clause
            val start = words.indexOfFirst { it.clause == clause }
            val times = TIME.hits(words).flatMap { it }.toSet()
            val before = (start until verb).filter { words[it].folded !in HELPERS && it !in times }
            if (before.any { words[it].folded in PASSIVE } && before.none { SELF.matches(listOf(words[it])) && words.getOrNull(it + 1)?.folded !in PASSIVE }) return Reading(TransactionType.INCOME, false)
            val after = words.subList(hit.last + 1, words.size).takeWhile { it.clause == clause }.take(6)
            val toSelf = after.withIndex().any { (i, word) -> SELF.matches(listOf(word)) && after.getOrNull(i + 1)?.folded !in setOf("ban", "nguoi") }
            if (before.isEmpty() || SELF.matches(listOf(words[before.first()]))) return if (toSelf && before.isEmpty()) none else Reading(TransactionType.EXPENSE, false)
            val subject = source.source.substring(words[before.first()].start, words[before.last()].endExclusive)
            val topic = subject.any(Char::isDigit) || CategoryKeywordMatcher.match(subject, categoryNames, TransactionType.EXPENSE) != null
            // "Lan nợ 40k trả mình rồi": the amount sits between the giver and the verb.
            if (topic && toSelf && isPerson(words[before.first()]) && CategoryKeywordMatcher.match(words[before.first()].folded, categoryNames, TransactionType.EXPENSE) == null)
                return Reading(TransactionType.INCOME, false)
            if (topic) continue
            val person = PEOPLE.hits(words).any { it.first == before.first() }
            val name = before.all { isName(words[it]) }
            if (toSelf) return Reading(TransactionType.INCOME, false)
            if (!person && !name) continue
            val returned = after.firstOrNull()?.folded == "lai"
            val toOther = after.withIndex().any { (i, word) -> word.folded == "cho" && after.getOrNull(i + 1)?.folded?.none(Char::isDigit) == true }
            val paidFor = PAYS.matches(words.subList(hit.first, hit.last + 1)) && CategoryKeywordMatcher.match(raw, categoryNames - CategoryKeywordMatcher.ALLOWANCE, TransactionType.EXPENSE) != null
            return when {
                toOther -> Reading(null, true)
                returned -> Reading(TransactionType.INCOME, false)
                person && !paidFor -> Reading(TransactionType.INCOME, false)
                else -> Reading(null, true)
            }
        }
        return none
    }
}
