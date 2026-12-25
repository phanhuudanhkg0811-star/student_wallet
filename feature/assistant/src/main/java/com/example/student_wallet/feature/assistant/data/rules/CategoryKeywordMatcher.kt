package com.example.student_wallet.feature.assistant.data.rules

import com.example.student_wallet.core.domain.model.TransactionType

/**
 * Maps everyday words ("phở", "grab", "tiền trọ") to the seeded category names, and also accepts
 * a direct mention of any category in the user's list. Only returns names present in that list.
 *
 * A keyword prefixed with "=" only matches with its diacritics, for short words whose folded form
 * collides with common words ("chợ" vs "cho", "túi" vs "tui").
 */
object CategoryKeywordMatcher {

    const val FOOD = "Ăn uống"
    const val HOUSING = "Tiền trọ & điện nước"
    const val TRANSPORT = "Di chuyển"
    const val SHOPPING = "Đi chợ / Mua sắm"
    const val ENTERTAINMENT = "Giải trí"
    const val STUDY = "Học tập"
    const val ALLOWANCE = "Trợ cấp / Lương"

    val STANDARD = listOf(FOOD, HOUSING, TRANSPORT, SHOPPING, ENTERTAINMENT, STUDY, ALLOWANCE)

    private class Rule(val category: String, val type: TransactionType, keywords: List<String>) {
        val phrases: List<Pair<String, Boolean>> =
            keywords.map { if (it.startsWith("=")) it.drop(1) to true else it to false }
    }

    private val RULES = listOf(
        Rule(
            FOOD, TransactionType.EXPENSE,
            listOf(
                "buffet", "bufet", "sushi", "tokbokki", "mì ý", "ramen", "bún", "phở", "cơm", "cơm tấm", "cafe", "café", "cà phê", "cafê", "cf", "coffee", "trà sữa",
                "bữa sáng", "bữa trưa", "bữa tối", "ăn sáng", "ăn trưa", "ăn tối", "ăn vặt", "ăn khuya", "ăn cơm", "đi ăn", "ăn uống", "tiền ăn",
                "đồ ăn", "thức ăn", "bánh mì", "bánh", "=mì", "mì tôm", "mì cay", "hủ tiếu", "hủ tíu", "bánh canh",
                "miến", "cháo", "xôi", "lẩu", "nướng", "gà rán", "kfc", "lotteria", "mcdonald", "pizza", "=trà",
                "trà đá", "trà chanh", "nước mía", "nước ép", "sinh tố", "nước ngọt", "nước suối", "chai nước",
                "mua nước", "bia", "nhậu", "grabfood", "grab food", "shopeefood", "shopee food", "baemin",
                "highland", "highlands", "phúc long", "starbucks", "kem", "snack", "bim bim", "=sữa", "sữa tươi",
                "sữa chua", "bò kho", "gỏi cuốn", "=ốc", "bánh tráng", "chè", "trái cây", "=ăn",
            ),
        ),
        Rule(
            TRANSPORT, TransactionType.EXPENSE,
            listOf(
                "thay lốp", "vá lốp", "lốp xe", "xe công nghệ", "bảo dưỡng xe", "grab", "grabbike", "grab bike", "grabcar", "=be", "xanh sm", "gojek", "taxi", "xăng", "đổ xăng",
                "xe buýt", "xe bus", "bus", "buýt", "gửi xe", "giữ xe", "vé xe", "xe ôm", "rửa xe", "sửa xe",
                "thay nhớt", "vá xe", "bơm xe", "vé tàu", "vé máy bay", "metro", "đi lại", "di chuyển", "tiền xe",
            ),
        ),
        Rule(
            HOUSING, TransactionType.EXPENSE,
            listOf(
                "tiền trọ", "=trọ", "phòng trọ", "nhà trọ", "chủ trọ", "tiền nhà", "tiền phòng", "thuê nhà",
                "thuê phòng", "điện", "tiền điện", "nước", "tiền nước", "điện nước", "wifi", "wi-fi", "internet",
                "=mạng", "tiền mạng", "cước mạng", "4g", "gói data", "tiền gas", "bình gas",
            ),
        ),
        Rule(
            SHOPPING, TransactionType.EXPENSE,
            listOf(
                "tủ lạnh", "laptop", "máy giặt", "bàn phím", "màn hình", "nồi cơm", "máy lạnh",
                "siêu thị", "đi chợ", "=chợ", "winmart", "vinmart", "bách hóa xanh", "bách hoá xanh", "bhx",
                "coopmart", "co.op", "circle k", "circlek", "gs25", "family mart", "familymart", "ministop",
                "7-eleven", "tạp hóa", "tạp hoá", "shopee", "lazada", "tiki", "tiktok shop", "quần áo", "=áo",
                "=quần", "=giày", "giày dép", "=dép", "=túi", "mỹ phẩm", "kem đánh răng", "dầu gội", "sữa tắm",
                "xà phòng", "bột giặt", "nước giặt", "giấy vệ sinh", "đồ dùng", "mua đồ dùng", "=rau", "thịt",
                "=trứng", "gạo", "hoa quả", "điện thoại", "ốp lưng", "tai nghe", "cục sạc", "dây sạc", "mua sắm",
            ),
        ),
        Rule(
            ENTERTAINMENT, TransactionType.EXPENSE,
            listOf(
                "steam", "discord nitro", "phim", "xem phim", "rạp", "cgv", "lotte cinema", "galaxy", "game", "nạp game", "karaoke", "=hát",
                "netflix", "spotify", "youtube premium", "du lịch", "đi chơi", "chơi", "bida", "bi-a", "bowling",
                "concert", "công viên", "sở thú", "giải trí",
            ),
        ),
        Rule(
            STUDY, TransactionType.EXPENSE,
            listOf(
                "sách", "mua sách", "giáo trình", "học phí", "khóa học", "khoá học", "photo", "in tài liệu",
                "tài liệu", "bút", "=vở", "=tập", "đồ dùng học tập", "lệ phí thi", "phí thi", "=thi", "ielts",
                "toeic", "học thêm", "udemy", "coursera", "=giấy", "máy tính bỏ túi", "học tập",
            ),
        ),
        Rule(
            ALLOWANCE, TransactionType.INCOME,
            listOf(
                "freelance", "lương", "tiền lương", "trợ cấp", "phụ cấp", "mẹ gửi", "ba gửi", "bố gửi", "mẹ cho", "ba cho",
                "bố cho", "mẹ chuyển", "ba chuyển", "bố chuyển", "ông bà cho", "học bổng", "thưởng", "tiền thưởng",
                "lì xì", "làm thêm", "part time", "parttime", "gia sư", "dạy kèm", "được cho", "tiền tiêu vặt",
            ),
        ),
    )

    /** Best category for [text], restricted to [categoryNames]; [type] filters keyword rules by kind. */
    fun match(text: String, categoryNames: List<String>, type: TransactionType? = null): String? =
        match(FoldedText(text), categoryNames, type)

    internal fun match(text: FoldedText, categoryNames: List<String>, type: TransactionType? = null): String? {
        val byFolded = categoryNames.associateBy { FoldedText.fold(it).trim() }

        // Direct mention of a category name (or one of its parts: "Đi chợ / Mua sắm" -> "mua sắm").
        var best: Pair<String, Int>? = null
        for (name in categoryNames) {
            val parts = (listOf(name) + name.split('&', '/', ',')).map { it.trim() }.filter { it.length >= 4 }
            for (part in parts.distinct()) {
                if (text.find(part, strict = false).isNotEmpty()) {
                    val score = 1000 + part.length
                    if (best == null || score > best.second) best = name to score
                }
            }
        }
        if (best != null) return best.first

        for (rule in RULES) {
            if (type != null && rule.type != type) continue
            val name = byFolded[FoldedText.fold(rule.category)] ?: continue
            for ((phrase, strict) in rule.phrases) {
                val hits = text.find(phrase, strict).filter { strict || (phrase !in LOOKALIKES || Words(text.original).loose || text.original.substring(it).equals(phrase, ignoreCase = true)) && sameSpelling(text.original.substring(it), phrase) }
                if (hits.isEmpty()) continue
                // "hiện tại liệu mình..." spans two clauses, not the study keyword "tài liệu".
                if (phrase == "tài liệu" && hits.all { hit ->
                        val prefix = FoldedText.fold(text.original.take(hit.first))
                        val actual = text.original.substring(hit).lowercase()
                        actual.startsWith("tại ") || Regex("""\bhien\s+$""").containsMatchIn(prefix)
                    }) continue
                // "ngân sách", "chính sách" and "danh sách" are not books.
                if (phrase == "sách" && hits.all { NOT_A_BOOK.containsMatchIn(FoldedText.fold(text.original.take(it.first))) }) continue
                // "túi tiền" and "cháy túi" are the wallet, not a bag.
                if (phrase == "túi" && hits.all { hit -> WALLET.containsMatchIn(FoldedText.fold(text.original.substring((hit.first - 5).coerceAtLeast(0), (hit.last + 6).coerceAtMost(text.original.length)))) }) continue
                // Typed without marks, "thi" is nearly always "thì": "thang truoc thi sao".
                if (phrase == "thi" && hits.all { THEN.containsMatchIn(FoldedText.fold(text.original.substring(it.last + 1))) }) continue
                if (hits.isNotEmpty()) {
                    val score = phrase.length
                    if (best == null || score > best.second) best = name to score
                }
            }
        }
        return best?.first
    }

    private val keywordWords: Set<String> by lazy { RULES.flatMap { rule -> rule.phrases.flatMap { (phrase, _) -> FoldedText.fold(phrase).split(' ') } }.toSet() }

    /** Whether [folded] occurs in any keyword of any category. */
    internal fun isKeyword(folded: String) = folded in keywordWords

    /** Whether [text] mentions something the standard expense keywords know how to buy. */
    internal fun isPurchase(text: String): Boolean =
        match(text, RULES.filter { it.type == TransactionType.EXPENSE }.map { it.category }, TransactionType.EXPENSE) != null

    /** Without marks these spell everyday words ("nhau", "che", "chao", "lau"), so they count only when typed properly or in text typed without marks. */
    private val LOOKALIKES = setOf("nhậu", "chè", "cháo", "lẩu")
    private val THEN = Regex("""^\s*(?:sao|the nao|nhu the|duoc|con|het|bao|may|nhieu|chi|tieu|ton|giam|tang|nhom|khoan|muc|tiet|du|tong|co|la|khong|minh|tui|toi|em|no|gi|phai)\b""")
    private val WALLET = Regex("""\btui tien\b|\b(?:chay|rong|vet|ve) tui\b""")
    private val NOT_A_BOOK = Regex("""\b(?:ngan|chinh|danh)\s+$""")

    /** "tốn kém" is not "kem": words typed with diacritics have to agree with the keyword. */
    private fun sameSpelling(typed: String, phrase: String): Boolean {
        val expected = Words(phrase).items
        return Words(typed).items.withIndex().all { (i, word) -> expected.getOrNull(i)?.let { word.says(it, tolerant = true) } ?: true }
    }

    /** Whether any income-only keyword ("lương", "mẹ gửi", "học bổng"...) appears in [text]. */
    internal fun hasIncomeKeyword(text: FoldedText): Boolean =
        RULES.filter { it.type == TransactionType.INCOME }
            .any { rule -> rule.phrases.any { (p, strict) -> text.find(p, strict).isNotEmpty() } }
}
