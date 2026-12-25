package com.example.student_wallet.feature.assistant.data.rules

/**
 * What was bought or received, without the words that only ask the app to write it down. "Uống trà hết 15k, soạn nháp
 * cho tôi" is about tea; read whole, "cho tôi" would make it a gift and "soạn nháp" part of the name.
 * Nothing is reworded and no marks are added: the result is always made of pieces of what was typed.
 */
internal object EntryText {
    /** Clauses that only address the app are dropped, then the request is cut off both ends of the others. */
    fun core(raw: String): String {
        val source = Words(raw)
        val clauses = source.items.groupBy { it.clause }.values.toList()
        val amounts = VietnameseAmountParser.findAllAmounts(source.source)
        if (amounts.isEmpty()) return raw
        val kept = clauses.mapNotNull { words ->
            val priced = amounts.any { hit -> words.any { it.start in hit.start until hit.endExclusive } }
            if (!priced && covers(words, REQUEST, AROUND, OPENER)) return@mapNotNull null
            trimmed(words, priced, amounts)
        }
        if (kept.isEmpty()) return raw
        // Everything between two kept clauses stays as typed, so "bún 30k; trà 5k" keeps its separators.
        val text = StringBuilder()
        var last: IntRange? = null
        for (range in kept) {
            last?.let { text.append(source.source.substring(it.last + 1, range.first).trimWords(source.items, it.last + 1)) }
            text.append(source.source.substring(range))
            last = range
        }
        val result = text.toString().trim()
        return if (VietnameseAmountParser.findAllAmounts(result).size == amounts.size) result else raw
    }

    /** The separator between two clauses, without the words that were cut away around it. */
    private fun String.trimWords(words: List<Word>, offset: Int): String {
        val chars = toCharArray()
        for (word in words) for (i in word.start until word.endExclusive) if (i - offset in chars.indices) chars[i - offset] = ' '
        return String(chars).replace(Regex("""\s+"""), " ").ifBlank { " " }
    }

    private fun trimmed(words: List<Word>, priced: Boolean, amounts: List<AmountMatch>): IntRange? {
        var from = 0
        var to = words.lastIndex
        val requested = REQUEST.hits(words).any { hit -> words.take(hit.first).all { OPENER.isWord(it) || AROUND.isWord(it) || SELF.isWord(it) } }
        // "ghi giúp mình tô mì 30k", "vậy ghi tô mì 30k".
        val lead = covering(words, REQUEST, OPENER)
        while (from < to && (from in lead || requested && (AROUND.isWord(words[from]) || SELF.isWord(words[from])))) from++
        if (!requested && from > 0 && words.subList(0, from).any { REQUEST.isWord(it) }) from = 0
        // "32 nghìn cho tui", "18k cho mình", "12k giúp": the end addresses the app unless somebody else gives the money.
        val given = MoneyDirection.PEOPLE.hits(words).any { it.first <= from + 1 } || words.getOrNull(from)?.let(MoneyDirection::isName) == true && !requested
        val asking = covering(words, REQUEST, TAIL)
        if (priced && !given) while (to > from) {
            val word = words[to]
            val inPrice = amounts.any { word.start in it.start until it.endExclusive }
            if (inPrice) break
            val tail = to in asking || PARTICLE.isWord(word) || SELF.isWord(word) && to > from && TO_ME.isWord(words[to - 1])
            if (!tail) break
            to--
        }
        return if (from > to) null else words[from].start until words[to].endExclusive
    }

    private fun covering(words: List<Word>, vararg cues: Cues) = cues.flatMap { it.hits(words) }.flatten().toSet()
    private fun covers(words: List<Word>, vararg cues: Cues) = covering(words, *cues).size == words.size

    private val REQUEST = Cues("ghi", "ghi chi", "ghi mới", "ghi lại", "ghi sổ", "ghi vào sổ", "tạo nháp", "soạn nháp", "lập nháp", "làm nháp", "note", "nhập", "lưu", "=tạo", "=soạn", "nháp", "vào sổ")
    /** Said around a request, never part of what was bought. */
    private val AROUND = Cues("giúp", "giùm", "dùm", "hộ", "cho mình", "cho tui", "cho tôi", "cho em", "cho tớ", "với", "khoản", "khoản chi", "hai món", "ba món", "luôn", "đi", "nha", "nhé", "nè", "ạ", "á", "mình", "tui", "tôi",
        "em", "tớ", "bạn", "một", "mới", "chi", "là", "thêm", "nhanh")
    private val OPENER = Cues("vậy", "giờ", "à", "ừ", "ờ", "ủa", "ê", "ok", "rồi", "thế", "chuyện khác", "nè", "quay lại", "tiếp", "hãy", "nhờ", "thôi", "mà", "bạn ơi", "đổi đề tài")
    private val TAIL = Cues("cho mình", "cho tui", "cho tôi", "cho em", "cho tớ", "giúp mình", "giúp tui", "giúp tôi", "giùm mình", "giùm tui", "hộ mình", "hộ tui", "giúp", "giùm", "dùm", "hộ")
    private val TO_ME = Cues("cho", "giúp", "giùm", "hộ", "dùm")
    private val PARTICLE = Cues("nha", "nhé", "nè", "ạ", "á", "nghen", "nghe", "hen", "với", "đi", "luôn", "đó", "a")
    private val SELF = Cues("mình", "tui", "tôi", "em", "tớ")
}
