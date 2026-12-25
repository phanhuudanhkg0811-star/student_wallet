package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.SpokenMoney
import com.example.student_wallet.feature.assistant.data.rules.Word
import com.example.student_wallet.feature.assistant.data.rules.Words

/**
 * Which rows of the draft a sentence talks about. Changing, removing and cancelling all ask here, so "dòng giữa" or
 * "cả ba khoản" means the same everywhere.
 */
internal object RowReference {
    /**
     * "dòng 2", "khoản thứ hai", "món giữa", "khoản đứng đầu", "cái sau" of two. Read word by word with its marks:
     * "gội đầu" is not "gói đầu", "khoản thu từ" is not "khoản tư", and "cái ba lô" names no third thing.
     */
    fun place(words: List<Word>, size: Int): Int? {
        EDGES.firstNotNullOfOrNull { (cues, name) -> name.takeIf { cues.matches(words) } }?.let { return nth(it, size) }
        for (i in words.indices) {
            val plain = ROW_NOUN.isWord(words[i])
            // Counters such as "ly" and "gói" are ordinary words when typed without marks.
            if (!plain && !COUNTER.isWord(words[i])) continue
            var at = i + 1
            val ordinal = words.getOrNull(at)?.let { TH.isWord(it) } == true
            if (ordinal || words.getOrNull(at)?.folded == "o") at++
            if (words.getOrNull(at)?.let { NUMBER.isWord(it) } == true) at++
            val word = words.getOrNull(at)?.takeIf { it.clause == words[i].clause } ?: continue
            if (words.getOrNull(at + 1)?.let { UNIT.isWord(it) } == true) continue
            val digit = word.folded.toIntOrNull()?.takeIf { it in 1..99 }
            val name = PLACE_NAMES.firstOrNull { (cues, _) -> cues.isWord(word) }?.second
            val counted = COUNTING.firstOrNull { (cues, _) -> cues.isWord(word) }?.second?.takeIf { plain || ordinal }
            val found = when {
                digit != null && (plain || ordinal) -> digit.toString()
                name != null -> name
                counted != null -> counted
                else -> continue
            }
            return nth(found, size)
        }
        return null
    }

    fun nth(word: String, size: Int): Int? = when (word) {
        "cuoi" -> size - 1
        "dau", "nhat" -> 0
        // Two or four rows have no middle one.
        "giua" -> if (size % 2 == 1) size / 2 else -1
        "truoc" -> if (size == 2) 0 else -1
        "sau" -> if (size == 2) 1 else 5
        else -> (word.toIntOrNull() ?: SpokenMoney.count(word))?.minus(1) ?: -1
    }.takeIf { it in 0 until size }

    /** A place among rows of the same name: "ly cà phê thứ hai". */
    fun among(words: List<Word>, rows: List<Int>): Int? = (place(words, rows.size) ?: AMONG.find(folded(words))?.groupValues?.get(1)?.let { nth(it, rows.size) })?.let { rows[it] }

    /** Rows called by their name; a row named in full wins over one that only shares a word. */
    fun named(raw: String, drafts: List<Transaction>): List<Int> {
        val said = Words(spelling(raw)).items
        fun has(word: Word) = said.any { it.says(word) || word.says(it) }
        val notes = drafts.map { row -> Words(spelling(row.note)).items }
        fun telling(note: List<Word>) = note.filter { it.folded.length >= 2 && !COMMON.isWord(it) && it.folded.none(Char::isDigit) }
        val full = drafts.indices.filter { i -> telling(notes[i]).let { it.isNotEmpty() && it.all(::has) } }
        if (full.isNotEmpty()) {
            // "trà sữa" also contains "trà"; the longer name is the one meant.
            val longest = full.maxOf { telling(notes[it]).size }
            return full.filter { telling(notes[it]).size == longest }
        }
        return drafts.indices.filter { sharesName(said, telling(notes[it]), 3) }
    }

    /** "giữ xe" for "Gửi xe": another way to say one name. "nước ngọt" is not "nước dừa", because after the shared word it goes on to name something else. */
    fun alike(raw: String, note: String) = sharesName(Words(spelling(raw)).items, Words(spelling(note)).items.filter { !COMMON.isWord(it) }, 2)

    private fun sharesName(said: List<Word>, note: List<Word>, length: Int) = note.any { word ->
        word.folded.length >= length && said.indices.any { at ->
            (said[at].says(word) || word.says(said[at])) && said.getOrNull(at + 1).let { next ->
                next == null || next.clause != said[at].clause || next.folded.any(Char::isDigit) || AFTER_NAME.isWord(next) || note.any { it.says(next) || next.says(it) }
            }
        }
    }

    /** "cả ba khoản", "hai món": how many rows, when a number counts them instead of naming one. */
    fun count(words: List<Word>): Int? = COUNT.find(folded(words))?.let { hit -> hit.groupValues.drop(1).first { it.isNotEmpty() } }?.let { it.toIntOrNull() ?: SpokenMoney.count(it) }

    fun everything(words: List<Word>) = EVERY.matches(words)
    /** "nó" is the row; "tụi nó" are people. */
    fun pointsBack(words: List<Word>) = THAT_ROW.hits(words).any { hit -> words.getOrNull(hit.first - 1)?.let { PEOPLE_BEFORE.isWord(it) } != true }

    /** The sentence names something to buy or pay for that no row stands for, so no row is meant. */
    fun namesAnother(raw: String, drafts: List<Transaction>, names: List<String>): Boolean {
        if (MOVES_CATEGORY.matches(Words(raw).items) || drafts.any { alike(raw, it.note) }) return false
        val category = CategoryKeywordMatcher.match(raw, names) ?: return false
        return category.split('/', '&').none { part -> FoldedText(raw).find(part.trim(), false).isNotEmpty() }
    }
    fun list(rows: List<Transaction>, money: (Long) -> String) = rows.withIndex().joinToString(" · ") { (i, row) -> "${i + 1}. ${row.note.ifBlank { row.categoryName }} ${money(row.amount)}" }

    fun folded(words: List<Word>) = words.joinToString(" ") { it.folded }
    fun spelling(text: String) = text.replace(Regex("""(?iu)(?<!\p{L})(?:cafe|caphe|coffee|cf)(?!\p{L})"""), "cà phê")

    private const val NOT_PRICE = """(?! ?(?:k|nghin|ngan|tr|trieu|dong|cu|lit|xi)\b)"""
    /** Always means a row; "cái" and the counters only with "thứ" or a place such as "đầu". */
    private val ROW_NOUN = Cues("khoản", "dòng", "mục", "món", "khoản số", "dòng số")
    private val COUNTER = Cues("cái", "=ly", "=tô", "=phần", "=dĩa", "=ổ", "=gói", "=vé", "=chiếc", "=cuốn", "=cây", "=hộp", "=hàng")
    private val TH = Cues("thứ")
    private val NUMBER = Cues("số")
    private val UNIT = Cues("k", "nghìn", "ngàn", "tr", "triệu", "đồng", "củ", "lít", "xị", "trăm")
    private val EDGES = listOf(Cues("trên cùng", "đứng đầu", "đầu tiên") to "dau", Cues("dưới cùng", "sau cùng", "cuối cùng") to "cuoi", Cues("chính giữa", "ở giữa") to "giua")
    private val PLACE_NAMES = listOf(Cues("đầu", "nhất") to "dau", Cues("cuối", "chót") to "cuoi", Cues("giữa") to "giua", Cues("trước") to "truoc", Cues("=sau") to "sau")
    private val COUNTING = listOf(Cues("hai") to "2", Cues("ba") to "3", Cues("tư", "bốn") to "4", Cues("năm") to "5", Cues("=sáu") to "6", Cues("bảy") to "7", Cues("tám") to "8", Cues("chín") to "9", Cues("mười") to "10")
    private val AMONG = Regex("""\b(?:thu )?(nhat|hai|ba|tu|bon|nam|dau|cuoi|\d)\b(?= tien| cung| (?:la|moi|thanh|len|xuong|con|gia|chi|that|thuc|bang)|$)$NOT_PRICE""")
    private val COUNT = Regex("""(?<!thu )\b(hai|ba|bon|nam|sau|bay|tam|chin|\d{1,2}) (?:khoan|mon|dong|muc|cai|thu)\b|\bca (hai|ba|bon|nam|sau|bay|[2-9])\b""")
    private val EVERY = Cues("hết", "tất cả", "toàn bộ", "mấy khoản", "mấy món", "các khoản", "các món", "mọi khoản")
    private val THAT_ROW = Cues("=nó", "món đó", "khoản đó", "cái đó", "món này", "khoản này", "cái này", "dòng đó", "dòng này", "món ấy", "khoản ấy", "vừa thêm", "mới thêm", "vừa sửa", "mới sửa", "vừa rồi", "cái kia", "món kia")
    private val PEOPLE_BEFORE = Cues("tụi", "bọn", "chúng", "thằng", "con", "nhỏ", "đám")
    private val MOVES_CATEGORY = Cues("danh mục", "sang", "thuộc", "nhóm", "chứ không phải")
    /** What may follow the name of a row in an instruction about it. */
    private val AFTER_NAME = Cues("là", "thì", "mới", "cũng", "chỉ", "có", "còn", "lên", "xuống", "thành", "tăng", "giảm", "giá", "hết", "tốn", "bỏ", "xóa", "không", "khỏi", "đừng", "ra", "đi", "nha", "nhé", "nè", "ạ", "á", "cơ", "chứ",
        "thôi", "này", "đó", "kia", "ấy", "trong", "vào", "sang", "về", "qua", "của", "thực", "thật", "phải", "trả", "bằng", "momo", "chuyển", "ck", "tiền", "hôm", "bữa", "mua", "ăn", "uống", "vẫn", "tới", "bị", "sửa", "đổi",
        "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín", "mười", "thứ", "đầu", "cuối", "luôn", "lại", "nữa", "giùm", "giúp", "tính", "đổ", "lận", "mà", "và", "với", "rồi", "đâu", "thuộc", "ghi", "lưu", "lúc", "sáng",
        "trưa", "chiều", "tối", "từ", "được", "cho", "riêng", "nằm", "ở")
    /** Part of many names, so never enough to tell one row from another. "trà" is not among them, "trả" is. */
    private val COMMON = Cues("mua", "tiền", "trả", "gửi", "cho", "hàng", "món", "ăn", "uống", "một", "cái", "ly", "tô", "phần", "dĩa", "đổ", "và", "với", "của", "=ở", "khoản")
}
