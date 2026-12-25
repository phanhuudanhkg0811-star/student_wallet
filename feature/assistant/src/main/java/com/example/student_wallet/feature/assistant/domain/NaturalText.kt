package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.Word
import com.example.student_wallet.feature.assistant.data.rules.Words

/**
 * The user's own sentence, made fit to leave the device. Gemini understands Vietnamese better than any list of codes, so an
 * ordinary question goes as it was typed. Three things can happen to it:
 *
 * | Sentence                                                   | Result                                            |
 * |------------------------------------------------------------|---------------------------------------------------|
 * | general, nothing personal in it                            | unchanged                                         |
 * | with the user's own figures                                | every figure becomes a label such as [INCOME]     |
 * | a name, a place, health, or a word that might be one       | [Private]: only codes may go, see [CloudPayload]  |
 *
 * What cannot be told apart counts as private. The figures behind the labels never leave this object except as [Ready.values],
 * which are only used to tell two questions apart on the device.
 */
internal object NaturalText {
    sealed interface Read
    data class Ready(val text: String, val masked: Boolean, val values: List<String>) : Read
    data class Private(val why: Why) : Read

    enum class Why { NAME, PLACE, OWN_CATEGORY, PERSONAL, TOO_MANY_UNKNOWN, LEFTOVER_FIGURE, TOO_SHORT }

    fun read(raw: String, categoryNames: List<String> = emptyList()): Read {
        // Callers check this too. Whatever comes in another way must not be the exception.
        if (CloudInputGuard.blockReason(raw) != null || CloudInputGuard.isInjection(raw) || SPOKEN_DIGITS.containsMatchIn(FoldedText.fold(raw))) return Private(Why.PERSONAL)
        val source = Words(STRANGE.replace(raw, " ").replace(SPACES, " ").trim()).source
        val words = Words(source)
        val items = words.items
        if (items.size < MIN_WORDS) return Private(Why.TOO_SHORT)
        val folded = " " + items.joinToString(" ") { it.folded } + " "
        if (categoryNames.any { name -> name !in CategoryKeywordMatcher.STANDARD && Words(name).items.let { own -> own.isNotEmpty() && " " + own.joinToString(" ") { it.folded } + " " in folded } }) return Private(Why.OWN_CATEGORY)
        if (PERSONAL.matches(items)) return Private(Why.PERSONAL)

        val masks = masks(source, items)
        fun hidden(word: Word) = masks.any { word.start < it.range.last + 1 && word.endExclusive > it.range.first }
        val strange = items.indices.filter { at -> !hidden(items[at]) && !ordinary(items, at) &&
            // "chia thành 3 phần", "đổi thành 8 tháng": before a number this is not the name.
            !(INTO.isWord(items[at]) && at + 1 < items.size && hidden(items[at + 1])) }
        personOrPlace(items, strange.toSet(), source, words.loose, ::hidden)?.let { return Private(it) }
        if (strange.size > MAX_UNKNOWN || strange.size * 3 > items.size) return Private(Why.TOO_MANY_UNKNOWN)

        val text = StringBuilder()
        var at = 0
        val seen = mutableMapOf<String, Int>()
        for (mask in masks) {
            text.append(source, at, mask.range.first)
            // A second amount of the same kind must not look like the first one.
            val nth = if (mask.label.startsWith("[")) seen.merge(mask.label, 1, Int::plus) ?: 1 else 1
            text.append(if (nth == 1) mask.label else mask.label.dropLast(1) + "_" + ('A' + minOf(nth, 26) - 1) + "]")
            at = mask.range.last + 1
        }
        text.append(source, at, source.length)
        val sent = text.toString().replace(SPACES, " ")
        // Whatever the rules above did not recognise as a figure still must not go out.
        if (sent.any(Char::isDigit) || SPOKEN_MONEY.containsMatchIn(FoldedText.fold(LABEL.replace(sent, " ")))) return Private(Why.LEFTOVER_FIGURE)
        return Ready(sent, masks.any { it.label.startsWith("[") }, masks.filter { it.label.startsWith("[") }.map { source.substring(it.range) })
    }

    private class Mask(val range: IntRange, val label: String)

    private fun masks(source: String, items: List<Word>): List<Mask> {
        val folded = FoldedText(source)
        val found = mutableListOf<Mask>()
        fun add(range: IntRange, label: String) { if (found.none { it.range.first <= range.last && range.first <= it.range.last }) found += Mask(range, label) }
        fun each(pattern: Regex, label: (MatchResult) -> String?) = pattern.findAll(folded.folded).forEach { hit -> label(hit)?.let { add(folded.originalRange(hit.range.first, hit.range.last + 1), it) } }
        each(PERCENT) { "[PERCENT]" }
        each(COUNTED) { hit -> hit.groupValues[1].toIntOrNull()?.takeIf { it in 1..10 }?.let { COUNT_WORDS[it - 1] + source.substring(folded.originalRange(hit.range.first, hit.range.last + 1)).dropWhile(Char::isDigit) } }
        for (amount in VietnameseAmountParser.findAllAmounts(source)) add(amount.start until amount.endExclusive, role(items.filter { it.endExclusive <= amount.start }.takeLast(6), items.firstOrNull { it.start >= amount.endExclusive }))
        each(LENGTH) { hit -> if (hit.groupValues[2] == "nam") "[YEARS]" else "[MONTHS]" }
        each(DATE) { "[DATE]" }
        each(SMALL_NUMBER) { "[NUMBER]" }
        return found.sortedBy { it.range.first }
    }

    /** What a figure stands for, from the closest word before it. */
    private fun role(before: List<Word>, after: Word?): String {
        val near = before.lastOrNull()?.let { last -> before.filter { it.clause == last.clause } }.orEmpty()
        // "trọ hết 2 triệu" is rent; "hết" only says that it was paid.
        return ROLES.mapNotNull { (label, cues) -> cues.hits(near).maxOfOrNull { it.last }?.let { label to it } }.maxByOrNull { it.second }?.first ?: if (SPENT.matches(near)) "[SPENT]" else "[AMOUNT]"
    }

    /** For tests that look for gaps in the lists. */
    internal fun unknown(raw: String): List<String> = Words(raw).items.let { items -> items.indices.filter { !ordinary(items, it) && items[it].folded.none(Char::isDigit) }.map { at -> raw.substring(items[at].start, items[at].endExclusive) } }


    /** A capital in the middle, a given name, or an unknown word right after a title, "cho", "ở" or "công ty". */
    private fun personOrPlace(items: List<Word>, strange: Set<Int>, source: String, loose: Boolean, hidden: (Word) -> Boolean): Why? {
        // "LÀM SAO TIẾT KIỆM": capitals say nothing. "Thu An 80k qua QR" has many too, but whole words are not in capitals.
        val shouting = items.count { word -> source.substring(word.start, word.endExclusive).let { it.length > 1 && it.none(Char::isLowerCase) && it.any(Char::isLetter) } } * 2 > items.size
        for (at in items.indices) {
            val word = items[at]
            if (hidden(word)) { if (at > 0 && PLACES.isWord(items[at - 1]) && word.folded.any(Char::isDigit)) return Why.PLACE; continue }
            val opens = at == 0 || source.substring(items[at - 1].endExclusive, word.start).any { it in ".?!\n" }
            if (word.capital && !opens && !shouting && !BRANDS.isWord(word)) return Why.NAME
            // Without marks "trang" could be a name or "trắng". Where a person is expected, or no ordinary word is that common, it is a name.
            if (loose && at !in strange) {
                val title = items.getOrNull(at - 1)?.let { it.clause == word.clause && (TITLES.isWord(it) || GIVING.isWord(it)) } == true
                if (word.folded in UNMARKED_NAMES || title && word.folded in DOUBTFUL_NAMES) return Why.NAME
            }
            if (whereAPersonIs(items, at, loose)) return Why.NAME
            if (at !in strange) continue
            if (word.folded.any(Char::isDigit)) return if (at > 0 && PLACES.isWord(items[at - 1])) Why.PLACE else Why.LEFTOVER_FIGURE
            // "co tuyet" typed without marks inside a sentence that has them is still a name.
            fun Cues.says(word: Word) = isWord(word) || source.substring(word.start, word.endExclusive).all { it.code < 128 } && word.folded in folded
            if (GIVEN_NAMES.says(word)) return Why.NAME
            val before = items.getOrNull(at - 1)?.takeIf { it.clause == word.clause } ?: continue
            if (TITLES.says(before) || GIVING.says(before)) return Why.NAME
            if (PLACES.says(before) || items.getOrNull(at - 2)?.let { PLACES.matches(listOf(it, before)) } == true) return Why.PLACE
        }
        return null
    }

    /**
     * "đi chơi với thu thì tốn quá", "tuan ru di an hoai": a name that is also an ordinary word, or was typed without marks. It
     * stands where a person would, and what follows is not the rest of an expression such as "với thu nhập". Taking an ordinary
     * word for a name costs a little of the question; the other way round a name would leave the phone.
     */
    private fun whereAPersonIs(items: List<Word>, at: Int, loose: Boolean): Boolean {
        val word = items[at]
        if (!(if (loose) word.folded in FOLDED_NAMES else ANY_NAME.isWord(word))) return false
        val before = items.getOrNull(at - 1)?.takeIf { it.clause == word.clause }
        val after = items.getOrNull(at + 1)?.takeIf { it.clause == word.clause }
        if (CloudVocabulary.insideExpression(items, at) || EVERYDAY.insideExpression(items, at) || NOT_A_PERSON.insideExpression(items, at)) return false
        if (after != null && ACTS.isWord(after)) return true
        if (before == null) return false
        return TITLES.isWord(before) || GIVING.isWord(before) || MEETS.isWord(before) || BECAUSE.isWord(before) && (after == null || GOES_ON.isWord(after))
    }

    private val BECAUSE = Cues("và", "vì", "do", "tại", "nhờ", "bị")
    private val MEETS = Cues("quen", "nghe", "thăm", "yêu", "thích", "nhật", "chung", "giống", "theo", "kêu", "nhờ", "đợi", "chờ", "thương", "nói", "hỏi", "ghét", "nuôi", "đưa", "đón", "chở", "dẫn", "cưới", "chối", "hẹn", "bao")
    /** What people do. Money and months do not. */
    private val ACTS = Cues("rủ", "mượn", "nợ", "vay", "đòi", "mời", "kêu", "bắt", "xin", "khuyên", "nhờ", "bảo", "nói", "chê", "dặn", "đãi", "khao", "cứ", "bao")
    private val GOES_ON = Cues("thì", "là", "hoài", "nên", "tốn", "quá", "mà", "đi", "ở", "ăn", "suốt", "nữa", "rồi", "nhé", "nha", "vậy", "với", "cùng", "làm", "phải", "sao", "nhiều", "hết", "mua", "uống", "chơi", "tiền", "có", "được", "không", "để", "chia", "hay", "trả", "thiếu", "cả", "một", "hai")
    /** Follow "cho", "với", "từ" as often as a person does. */
    private val NOT_A_PERSON = Lexicon(listOf("cuối tuần", "cuối tháng", "cuối năm", "cuối kỳ", "trả nợ", "trả góp", "trả tiền", "cùng phòng", "cho đỡ", "đỡ đau", "đỡ tốn", "tuần sau", "tuần tới", "tuần rồi", "tuần đầu", "tuần cuối", "tuần nào", "mỗi tuần", "một tuần", "hai tuần", "từng tuần", "cả tuần", "hàng tuần", "mấy tuần", "năm sau", "năm tới", "năm học", "năm nhất", "năm hai", "cả năm",
        "ăn ngoài", "ăn vặt", "ăn sáng", "ăn trưa", "ăn tối", "ăn uống", "ăn học", "ăn chơi", "tiền ăn", "bữa ăn", "đồ ăn", "món ăn", "đi ăn", "việc ăn", "chuyện ăn", "ăn ở",
        "thu chi", "các khoản thu", "nguồn thu", "tiền thu", "công việc", "tiền công", "thi cử", "kỳ thi", "mùa thi", "ôn thi", "gia đình", "gia sư", "hoàn cảnh", "trà sữa", "ly cà phê", "ly trà", "ly nước", "một ly", "mỗi ly", "sinh con", "bao nhiêu", "bao lâu", "bao giờ", "tự do",
        "chi phí", "chi phi", "như vậy", "như thế", "như nào", "như cũ", "như trước", "như mình", "tài chính", "vật dụng", "đồ dùng", "từ đầu", "từ đó", "từ từ", "từ nay", "từ giờ", "từ tháng", "từ lúc", "từ khi", "từ hồi", "vẫn còn", "đang cần", "đang dư", "đang có", "đang thiếu"))

    private val INTO = Cues("thành", "sang", "còn")
    private const val MIN_WORDS = 3
    /** One slang word the lists do not have is harmless; a sentence full of them cannot be judged. */
    private const val MAX_UNKNOWN = 3

    /** Brackets and braces would look like labels or code, the rest carries no meaning here. */
    private val STRANGE = Regex("""[^\p{L}\p{M}\d\s.,;:!?%/()“”"'’…-]""")
    private val SPACES = Regex("""\s+""")
    private val LABEL = Regex("""\[[A-Z_]+]""")
    private val COUNT_WORDS = listOf("một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín", "mười")
    private const val DIGITS = "(?:mot|hai|ba|bon|nam|sau|bay|tam|chin|muoi)"
    private val SPOKEN_DIGITS = Regex("""\b$DIGITS(?: (?:khong|$DIGITS)){3,}\b""")
    private val PERCENT = Regex("""(?<![\d.,])\d{1,3}(?:[.,]\d+)?\s*(?:%|phan tram\b)|\b$DIGITS(?: $DIGITS){0,2} phan tram\b""")
    /** "2 cách", "3 phần": how many the user wants, which Gemini has to know. */
    private val COUNTED = Regex("""(?<![\d.,/])(\d{1,2}) ?(?:cach|phuong an|phan|viec|meo|lan|buoi|bua|mon|nhom|khoan|goi y|y|lua chon|buoc|dieu|kieu|huong|muc|tuan|ngay|gio|quan|cai|app|bua an)\b""")
    private val LENGTH = Regex("""(?<![\d.,/])(\d{1,3}|\b(?:muoi )?$DIGITS) ?(thang|nam)\b(?! (?:nay|truoc|sau|toi|roi|qua|ngoai|do|ay)\b)""")
    private val DATE = Regex("""\b(?:ngay|mung|thang|nam) \d{1,4}(?:[/-]\d{1,4}){0,2}\b|(?<!\d)\d{1,2}/\d{1,2}(?:/\d{2,4})?(?!\d)""")
    private val SMALL_NUMBER = Regex("""(?<![\p{L}\d.,/])\d{1,3}(?![\d.,/]*\d|[a-z])""")
    private val SPOKEN_MONEY = Regex("""\b(?:$DIGITS|muoi|chuc|tram|may|vai|nua) (?:tram |chuc |muoi )*(?:trieu|ty|nghin|ngan|cu|xi|k|dong)\b(?! (?:tien|ho))""")

    private val ROLES = listOf(
        "[INCOME]" to Cues("thu nhập", "lương", "trợ cấp", "học bổng", "kiếm được", "kiếm", "nhận được", "ba mẹ cho", "mẹ cho", "gia đình cho"),
        "[RENT]" to Cues("tiền trọ", "tiền nhà", "tiền phòng", "trọ", "thuê nhà", "thuê phòng"),
        "[FIXED_COST]" to Cues("cố định", "bắt buộc", "học phí", "tiền điện", "tiền nước", "tiền học"),
        "[TARGET]" to Cues("muốn mua", "định mua", "tính mua", "cần mua", "để mua", "muốn .. mua", "giá", "mục tiêu", "nhắm", "ngắm", "để dành đủ", "tiết kiệm đủ"),
        "[SAVED]" to Cues("đã có", "có sẵn", "đang có", "đã để dành", "đã để được", "để dành được", "tiết kiệm được", "tích góp được", "dành được", "hiện có"),
        "[MISSING]" to Cues("còn thiếu", "thiếu"),
        "[LEFT]" to Cues("còn lại", "còn dư", "dư", "chỉ còn", "số dư"),
        "[LIMIT]" to Cues("hạn mức", "ngân sách", "tối đa", "dưới", "không quá"),
    )

    private val SPENT = Cues("chi", "tiêu", "xài", "tốn", "hết", "mua", "ăn", "ăn uống", "tiền ăn", "đi lại", "cà phê", "đi chơi", "trả", "đóng")

    /** Never sent as a sentence, however harmless the rest of it is. */
    private val PERSONAL = Cues("bệnh", "ung thư", "khám bệnh", "khám", "mổ", "nhập viện", "bệnh viện", "phòng khám", "thuốc tây", "uống thuốc", "tiền thuốc", "mang thai", "có thai", "bầu", "phá thai", "sinh con", "hiv", "trầm cảm", "tự tử", "tự hại", "muốn chết",
        "tâm thần", "ly hôn", "ly thân", "ngoại tình", "chia tay", "người yêu cũ", "bạo lực", "bị đánh", "đồng tính", "giới tính", "tình dục", "tôn giáo", "đạo phật", "công giáo", "chính trị", "đảng viên", "biểu tình", "công an", "tiền án", "đi tù",
        "nợ xấu", "xã hội đen", "vay nặng lãi", "bị lừa", "lừa đảo", "nghiện", "ma túy", "cờ bạc", "cá độ", "quê ở", "sinh năm", "sinh ngày", "mã số", "biển số", "mã sinh viên", "mssv", "facebook của", "zalo của", "nick")
    private val TITLES = Cues("tên", "chị", "anh", "cô", "chú", "bác", "thầy", "ông", "bà", "thằng", "con", "nhỏ", "bé", "dì", "cậu", "mợ", "sếp", "bạn", "em", "đứa", "crush", "chủ")
    private val GIVING = Cues("cho", "với", "của", "gửi", "trả", "từ", "gặp", "cùng", "nợ", "mượn", "rủ", "đãi", "tặng")
    private val PLACES = Cues("công ty", "trường", "quán", "tiệm", "phường", "quận", "huyện", "xã", "tỉnh", "thành phố", "đường", "ngõ", "hẻm", "chung cư", "ktx", "ký túc", "đại học", "lớp", "khoa", "ngân hàng", "shop", "số nhà", "phòng", "ở", "tại", "gần")
    private val BRANDS = Cues("tết", "qr", "grab", "grabfood", "shopee", "shopeefood", "tiktok", "lazada", "tiki", "netflix", "spotify", "youtube", "momo", "gemini", "ai", "noel", "sale", "app", "ví", "ok", "laptop", "iphone", "ipad", "macbook", "trung", "thu", "black", "friday")
    /** Given and family names that are not also on the list of ordinary words. */
    private val NAMES = setOf("tuyết", "vinh", "quang", "huy", "hùng", "dũng", "tuấn", "phúc", "hạnh", "trang", "linh", "ngọc", "lan", "hương", "thảo", "nhung", "vy", "my", "nga", "hằng", "hà", "thủy", "thùy", "quỳnh", "trinh", "uyên", "nhi", "như", "duy", "đạt",
        "khánh", "khang", "long", "sơn", "tú", "tùng", "kiên", "cường", "thắng", "tiến", "toàn", "phong", "phương", "mai", "loan", "yến", "kim", "liên", "nguyệt", "oanh", "hiền", "dung", "đức", "hiếu", "hoàng", "nguyễn", "trần", "phạm", "huỳnh", "phan", "vũ", "võ",
        "đặng", "bùi", "đỗ", "ngô", "dương", "lê", "minh", "trâm", "trân", "vân", "thư", "diễm", "ngân", "hoa", "hồng", "cúc", "đào", "tâm", "thịnh", "lộc", "thiện", "quân", "nhân", "khôi", "phát", "tài", "bích", "châu", "diệp", "giang", "hân", "khuê", "lam",
        "mỹ", "ngà", "thanh", "thành", "tiên", "trúc", "tường", "việt", "vi", "xuân", "đoàn", "hồ", "trịnh", "đinh", "lâm", "bảo", "an", "bình", "nam", "nhật", "chiến", "nguyên", "quý", "hưng", "đăng", "khải", "vĩ", "thái", "trí", "hậu", "nghĩa", "luân", "thuận", "hòa", "hiệp", "đông", "thoa", "thơ", "hiên", "thắm", "ánh", "hải", "tín", "kiệt", "giáp", "huyền", "thúy", "hiển", "thục", "mẫn", "phước", "tấn", "tuyền", "tuệ", "vượng", "quyên", "nhã", "nghi", "ân", "thọ", "bách", "tân", "tí", "tèo", "cún", "ken", "kevin", "jenny", "alex", "john", "anna", "david", "tom", "peter")
    /** Ordinary words that are names as well. They count only where a person would be, see [whereAPersonIs]. */
    private val ALSO_NAMES = setOf("ly", "công", "thi", "thu", "gia", "khoa", "hoàn", "hào", "hoạt", "luật", "lực", "mạnh", "nghiêm", "phú", "sang", "sinh", "thông", "tính", "trọng", "văn", "thị", "hạ", "ý", "yên", "trà", "sương", "quyền", "phi", "na", "mận", "miên", "lý", "lựu", "bin", "bi", "ni", "bống", "sáng")
    private val ANY_NAME = Cues(*(NAMES + ALSO_NAMES).toTypedArray())
    /** Without marks "minh" is nearly always "mình" and "tien" is money. */
    private val FOLDED_NAMES = (NAMES + ALSO_NAMES).map(FoldedText::fold).toSet() - setOf("minh", "tien")

    /** Typed without marks, these are hardly ever an ordinary word. */
    private val UNMARKED_NAMES = setOf("trang", "tuyet", "vinh", "khanh", "khang", "trinh", "quynh", "uyen", "huong", "thuy", "ngoc", "tram", "bich", "khue", "giang", "loan", "oanh", "nguyet", "vy", "tung", "phong", "cuong", "khoi")
    /** These are ("lần", "hủy", "sơn"), so they count as names only right after a title or "cho", "với". */
    private val DOUBTFUL_NAMES = setOf("lan", "mai", "hoa", "huy", "long", "son", "duc", "nga", "hong", "hung", "kim", "nhi", "phuong", "thao", "hanh", "quang", "linh", "ngan", "yen", "lien", "chau", "thinh", "khoa", "dat", "nhung", "hien", "trung", "duong")
    private val GIVEN_NAMES = Cues(*NAMES.toTypedArray())

    /**
     * Ordinary words that [CloudVocabulary] leaves out because on their own they say too little. In a sentence they are harmless.
     * Syllables that are also in [NAMES] count only inside an expression ("linh hoạt", never "linh").
     */
    private val EVERYDAY = Lexicon("""
        một hai ba bốn năm sáu bảy tám chín mười rưỡi thứ hồi hôm nãy mùng sang sáng nè ủa á ơn rằng hoặc song cộng trọn vẹn
        săn sale mã deal đơn chốt lia lịa giỏ bấm app online shopee tiktok lazada tiki grab grabfood ship freeship voucher combo order mall livestream shop
        nháp hủy xóa dòng thẻ tạo giả hoàn tác quay tra đọc viết nhập xuất chỉnh lùi khoan lưu bảng bộ bản kê đếm quét chụp ảnh hình soạn gõ gỡ lọc nhắn tin
        đoán hứa hẹn quyết nghĩa tưởng kìm nén nhịp gốc rễ lẫn tục đảo lời sở khẳng luận chứng thuyết căn bằng suy ngẫm khuyến khích
        chung đối chiếu thống nhất đơn giản phức tạp nhàng gò bó khắt khe thoải linh hoạt khó khăn dàng tiện lợi nguyên vẹn toàn bộ
        mượn đổ uống hát nấu nướng tậu sử dụng dõi theo chép tập luyện dạy gặp bè hò tụ rủ rê yêu quý chờ đợi ngồi chạy đạp chuẩn bị gom dồn dụm cất giấu xoay trở tẩy thưởng phạt tặng lì xì
        sữa bánh bún phở mì bò gà cá heo trứng rau chè kem kẹo lẩu nước ngọt đá lạnh chanh bia rượu buffet nhậu quán cafe karaoke pizza đồ hộp xôi tô ly chai lon gói vặt
        máy giày dép áo balo tai nghe loa sạc tủ bàn ghế đèn khóa kính mắt vé taxi buýt gửi bút giấy photo gym concert nhạc internet wifi mạng đăng ký gia hạn nạp thẻ
        nhà cửa mẹ cha má ba bố chị anh cô chú gia đình đứa trọ phòng ký túc xá trường lớp học kỳ thi đi dạy kèm thời
        lẻ đậm nhạt sạch trơn veo vèo bay hụt hẫng nghèo giàu sang đói no ngon rỉ kẽ cát lưng ống khóa chặn chắn đẩy kéo ngăn
        mỏi chán ngán lo lắng áp tiếc sợ ngại thèm nghiện mê ham ngứa hứng cảm xúc tâm trạng stress buồn bã cô đơn vui vẻ ngẫu nhiên bốc đồng kiểu cách nào đó
        đợt giai đoạn hè tết lễ mùa cưới hỏi sinh nhật tiệc dịp chuyến phượt biển núi du lịch xả hơi
        ok oke uh ừ ờ dạ vâng nhen nghen hen ha hihi haha hic huhu trời chết cha má ơi thiệt thật lận cơ mà nhe vậy hở hả á nhở nhể tụi bọn
        đều đặn đủ thiếu thốn dư dả thừa thãi rủng rỉnh eo hẹp chật vật xoay sở gánh gồng cầm cự trụ sống sót qua ngày
        phương pháp chiến lược nguyên tắc quy lộ trình bước mẫu ví dụ thử nghiệm hiệu quả kết quả rủi ro lợi hại ưu nhược điểm giới hạn
        hàng tuần quý ngoái kia mốt nay mai mốt lát chốc bây ban sáng trưa chiều tối đêm khuya
        tham khảo hướng dẫn trình bày giải thích trả lời hỏi đáp chuyên sâu cụ thể ngắn chi tiết tóm tắt rành mạch dễ thương thân thiện thẳng thắn
        động lực kỷ luật kiên trì bền vững chăm chỉ lười biếng quen tay nhắc nhở kiểm tra rà soát đánh dấu ghi chú
        vay lãi nợ nần hoàn trả sòng phẳng góp chung chia đôi campuchia share bill team nhóm bạn đồng nghiệp
        xài xả vung quẹt cà tay ráng cố nỗi nổi đành phải chăng lẽ mấy gì nấy đâu đó chừng nào giùm hộ với
        bụng bao tử đầu óc mồm miệng tay chân mắt mũi thở than vãn khóc cười ngủ nghỉ dậy thức
        đắt đỏ mắc rẻ bèo hời lỗ lãi giá trị chất lượng xịn sò cùi mới cũ hư hỏng sửa chữa thay thế
        mục đích phẩm vật dụng nhu yếu thiết bị điện tử mỹ phẩm quần áo phụ kiện trang sức sách vở truyện tranh game
        việc làm thêm part time ca kíp công lương tháng thưởng freelance dự án khách
        hạng sẵn trăm vụ mảng tóc liền mưa xác bài cuốn thuộc phép đụng lạ dù nhắm ngắm gác cài trùng trễ diện đẹp soi tuổi bổ cạnh ngoại nội cục cây chiếc quyển tờ câu chừa dẹp tròn vốn lặng hề bời
        tự nhiên bỗng dưng tự dưng hễ cứ hoài miết suốt liên miên triền miên thỉnh thoảng đôi khi hiếm
        đi về lên xuống ra vào tới lui ngược xuôi vòng quanh loanh quanh
    """.trim().split(SPACES).filterNot { it in NAMES } + listOf(
        "co giãn", "co lại", "co kéo", "linh hoạt", "trang sức", "kiên trì", "thân thiện", "tâm trạng", "mỹ phẩm", "sinh nhật", "nguyên tắc", "nguyên vẹn", "giữ nguyên", "chiến lược", "hàng quý", "quý giá", "mỗi quý", "ý nghĩa", "có nghĩa", "nghĩa là", "bài thơ", "đông người", "hòa vốn", "vị trí", "giá trị", "trí nhớ", "hậu quả", "thuận tiện",
        "đăng ký", "khoa học", "mùa đông", "lộ trình", "tự nhiên", "thời hạn", "hiệp hội", "mai mốt", "nay mai", "sáng mai", "ở lại", "liên quan", "liên tục", "liệt kê", "chia thành", "trở thành", "thành phần", "thành phố", "thành công", "hoàn thành", "thành ra", "thành thói", "thành ba", "thành hai", "thành mấy", "hình thành", "thanh toán", "thanh lý", "linh động", "linh tinh", "linh hoạt",
        "sinh hoạt", "sinh viên", "sinh sống", "đầu tiên", "ưu tiên", "tiên quyết", "toàn mua", "toàn chi", "toàn là", "toàn tiêu", "an tâm", "yên tâm", "để yên", "an ủi", "tài khoản", "tài sản", "tài liệu", "tài trợ", "bảo đảm", "bảo hiểm", "đảm bảo", "bảo quản", "nói bảo",
        "bình thường", "bình ổn", "bình dân", "trang trải", "trang bị", "trang phục", "thời trang", "phương án", "phương pháp", "phương hướng", "địa phương", "quân bình", "tương đối", "tương lai", "tương tự", "đối tượng", "ấn tượng", "nhân tiện", "cá nhân", "nguyên nhân", "bản thân",
        "tiến độ", "tiến bộ", "cải tiến", "lâu dài", "dài lâu", "cao hơn", "cao quá", "cao nhất", "mạnh tay", "mạnh hơn", "một mạnh", "phát sinh", "tự phát", "phát hiện", "tâm lý", "quyết tâm", "quan tâm", "trung bình", "tập trung", "trung thu", "ngân sách", "ngân hàng", "hoa quả", "hoa hồng", "hồng trà",
        "trà đào", "thu hồi", "minh bạch", "thông minh", "chứng minh", "lộc phát", "thư giãn", "thư viện", "lạm phát", "chân thành", "tiết giảm", "sơn móng", "khoa học", "nam nữ", "việt nam", "tiếng việt", "tiếng anh", "duy trì", "tư duy", "duy nhất", "hy vọng", "ngọc ngà", "tú tài", "cường độ", "tăng cường", "kiên nhẫn", "kiên quyết",
        "quang cảnh", "hoài phí", "phí hoài", "khánh kiệt", "thảo luận", "dự thảo", "thắng thế", "chiến thắng", "mai mốt", "ngày mai", "sáng mai", "mai này", "chiều mai", "tối mai", "kim chi", "đức tính", "vi phạm", "phạm vi", "phạm luật", "hồ sơ", "đỗ xe", "bùi ngùi", "long đong", "lê thê", "lan man", "lan truyền", "nga ngố", "ví von", "ví da",
    ))

    /** For a test: names that would pass as ordinary words on their own. */
    internal fun namesThatPass(): List<String> = NAMES.filter { ordinary(Words("đã $it đấy").items, 1) }

    private fun ordinary(items: List<Word>, at: Int): Boolean = CloudVocabulary.allows(items, at) || EVERYDAY.allows(items, at)
}
