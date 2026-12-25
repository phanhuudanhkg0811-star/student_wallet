package com.example.student_wallet.feature.assistant.data.rules

import java.text.Normalizer

/** One word of a sentence. [clause] increases after punctuation so phrases never span two clauses. */
internal class Word(written: String, val clause: Int = 0, val start: Int = 0, private val loose: Boolean = true) {
    /** Chat short forms read as the full word. */
    private val typed = SHORT_FORMS[written.lowercase()] ?: written
    val folded = FoldedText.fold(typed)
    val endExclusive = start + written.length
    private val plain = typed.all { it.code < 128 }
    val capital = typed.first().isUpperCase()

    /** Part of a fixed expression such as "số liệu", so it no longer means what it means alone. */
    var bound = false
        internal set

    /** Sorted, so "hoá" and "hóa" are the same spelling. */
    private val marks = Normalizer.normalize(typed.lowercase(), Normalizer.Form.NFD).toList().sorted()

    fun says(expected: Word, exactly: Boolean = false, tolerant: Boolean = false) =
        folded == expected.folded && (plain && (loose || tolerant) && !exactly || marks == expected.marks)

    private companion object {
        val SHORT_FORMS = mapOf("ko" to "không", "kh" to "không", "hok" to "không", "hong" to "không", "hông" to "không", "hổng" to "không", "dc" to "được", "đc" to "được",
            "dk" to "được", "j" to "gì", "vs" to "với", "trc" to "trước")
    }
}

internal class Words(text: String) {
    val source: String = Normalizer.normalize(text, Normalizer.Form.NFC)
    val items: List<Word>

    /** Typed without marks, so words match by their plain spelling. */
    val loose: Boolean

    init {
        val tokens = TOKEN.findAll(source).toList()
        // In a sentence typed with diacritics, "bao" in "bao nhiêu" is not "bào".
        val spelled = tokens.map { it.value }.filter { token -> token.length > 1 && token.none(Char::isDigit) }
        loose = spelled.count { token -> token.any { it.code >= 128 } } * 6 <= spelled.size
        var clause = 0
        var end = 0
        items = tokens.map { token ->
            if (source.substring(end, token.range.first).any { it in ",.;:!?\n()" }) clause++
            end = token.range.last + 1
            Word(token.value, clause, token.range.first, loose)
        }
        COMPOUNDS.hits(items).forEach { hit -> hit.forEach { items[it].bound = true } }
    }

    private companion object {
        val TOKEN = Regex("""[\p{L}\p{M}\d]+""")

        /** Expressions whose words are cues on their own: "liệu" (will it), "tiêu" (spend), "trả" (pay), "nhận" (receive)... "chi tieu" is spending, never a target. */
        val COMPOUNDS = Cues(
            "số liệu", "dữ liệu", "tài liệu", "nguyên liệu", "nhiên liệu", "vật liệu", "chi tiết", "chi nhánh", "thu gọn", "thu hẹp", "thu xếp", "thu ngân",
            "mục tiêu", "=chỉ tiêu", "tiêu đề", "tiêu chí", "tiêu chuẩn", "trả lời", "nhận xét", "nhận diện", "nhận định", "xác nhận", "ghi nhận", "chấp nhận", "cảm nhận",
            "ghi chú", "ghi nhớ", "hết sức", "trước hết", "hầu hết", "mất công", "nhất định", "ổn định", "cố định", "quyết định", "sắp xếp", "thống nhất", "duy nhất",
            "cho biết", "cho hay", "cho rằng", "cho phép", "cho thấy", "cho xem", "cho coi", "cho hỏi", "tính năng", "tính cách", "máy tính",
            "thành viên", "thành phố", "hoàn thành", "trở thành", "thành công", "đồng nghiệp", "đồng hồ", "đồng phục", "đồng đội", "ngân hàng", "nợ môn",
            "báo cáo", "thông báo", "cảnh báo", "dự báo", "bảo dưỡng", "bảo hiểm", "bảo hành", "bảo vệ", "bảo trì", "nói chung", "bán thời gian", "mã giảm giá",
        )
    }
}

/**
 * Whole-word phrases written with diacritics. A word the user typed with diacritics must match exactly
 * ("đòi" is not "đổi"), in a sentence typed without them any word matches loosely ("doi"),
 * unless the phrase starts with "=". ".." allows up to three words in between.
 */
internal class Cues(vararg phrases: String) {
    private class Pattern(phrase: String) {
        val exactly = phrase.startsWith("=")
        val words = phrase.removePrefix("=").split(' ').map { if (it == "..") null else Word(it) }
    }

    private val patterns = phrases.map(::Pattern)

    /** Word index ranges of every match. */
    fun hits(words: List<Word>): List<IntRange> = patterns.flatMap { pattern ->
        words.indices.mapNotNull { start -> end(pattern, 0, words, start, words[start].clause)?.let { start until it } }
    }

    fun matches(words: List<Word>): Boolean = hits(words).isNotEmpty()

    /** Every word the phrases use, for telling known words from unknown ones. */
    val folded: Set<String> get() = patterns.flatMap { pattern -> pattern.words.mapNotNull { it?.folded } }.toSet()

    fun isWord(word: Word): Boolean = matches(listOf(word))

    private fun end(pattern: Pattern, at: Int, words: List<Word>, from: Int, clause: Int): Int? {
        if (at == pattern.words.size) return from
        val expected = pattern.words[at] ?: return (from..from + MAX_GAP).firstNotNullOfOrNull { end(pattern, at + 1, words, it, clause) }
        val word = words.getOrNull(from) ?: return null
        if (word.clause != clause || word.bound && pattern.words.size == 1 || !word.says(expected, pattern.exactly)) return null
        return end(pattern, at + 1, words, from + 1, clause)
    }

    private companion object {
        const val MAX_GAP = 3
    }
}
