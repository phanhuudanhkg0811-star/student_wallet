package com.example.student_wallet.feature.scanner.receipt

import com.example.student_wallet.core.domain.payment.VietnameseText
import java.text.Normalizer
import java.util.Locale

/** Suggests a seeded expense category from the name printed by the merchant. */
object StoreCategoryMatcher {

    const val FOOD = "Ăn uống"
    const val BILLS = "Tiền trọ & điện nước"
    const val TRANSPORT = "Di chuyển"
    const val SHOPPING = "Đi chợ / Mua sắm"
    const val ENTERTAINMENT = "Giải trí"
    const val STUDY = "Học tập"

    private val keywords: Map<String, List<String>> = mapOf(
        SHOPPING to listOf(
            "winmart", "win mart", "vinmart", "co opmart", "coopmart", "co op mart", "coop mart",
            "co opfood", "coopfood", "co op food", "coop food", "bách hóa xanh", "bachhoaxanh",
            "circle k", "gs25", "gs 25", "7 eleven", "7eleven", "familymart", "family mart",
            "ministop", "lotte mart", "lottemart", "aeon", "big c", "emart", "mega market",
            "satrafoods", "siêu thị", "tạp hóa", "minimart", "mini mart", "guardian", "watsons",
            "shopee", "lazada", "tiki", "điện máy xanh", "thế giới di động", "uniqlo",
        ),
        FOOD to listOf(
            "highlands", "phúc long", "kfc", "lotteria", "jollibee", "mcdonald", "starbucks",
            "the coffee house", "coffee", "cafe", "café", "cà phê", "trà sữa", "gong cha",
            "gongcha", "tocotoco", "toco toco", "mixue", "pizza", "quán cơm", "cơm tấm",
            "cơm gà", "cơm niêu", "cơm văn phòng", "phở", "bún", "bánh mì", "tiệm bánh",
            "bakery", "nhà hàng", "quán ăn", "quán lẩu", "lẩu nướng", "căn tin", "canteen",
            "restaurant", "kichi kichi", "gogi", "grabfood", "grab food", "shopeefood",
            "shopee food", "befood", "be food",
        ),
        TRANSPORT to listOf(
            "grab", "grabbike", "grabcar", "gojek", "xanh sm", "be group", "bebike", "becar",
            "petrolimex", "pvoil", "pv oil", "saigon petro", "xăng dầu", "cây xăng", "mai linh",
            "vinasun", "phương trang", "futa", "xe buýt", "bãi xe", "gửi xe", "giữ xe",
            "vietjet", "vietnam airlines", "đường sắt",
        ),
        BILLS to listOf(
            "điện lực", "evn", "evnhcmc", "evnhanoi", "evnspc", "evncpc", "evnnpc", "tiền điện",
            "cấp nước", "nước sạch", "tiền nước", "sawaco", "viwaco", "tiền trọ", "tiền phòng",
            "nhà trọ", "fpt telecom",
        ),
        ENTERTAINMENT to listOf(
            "cgv", "lotte cinema", "galaxy cinema", "bhd star", "beta cinemas", "cinema",
            "cinemas", "rạp chiếu phim", "karaoke", "billiards", "bida", "netflix", "spotify",
            "timezone",
        ),
        STUDY to listOf(
            "fahasa", "nhà sách", "hiệu sách", "bookstore", "photocopy", "photo copy",
            "văn phòng phẩm", "học phí", "anh ngữ", "thư viện",
        ),
    )

    private class Keyword(val category: String, phrase: String) {
        val words = tokenize(phrase)
        val plainWords = words.map(VietnameseText::removeDiacritics)
        val weight = words.sumOf { it.length }

        /** Each word must be spelled exactly or printed entirely without accents. */
        fun occursIn(text: List<String>): Boolean =
            text.windowed(words.size).any { window ->
                window.indices.all { window[it] == words[it] || window[it] == plainWords[it] }
            }
    }

    private val separators = Regex("""[^\p{L}\p{N}]+""")

    private val index: List<Keyword> =
        keywords.flatMap { (category, phrases) -> phrases.map { Keyword(category, it) } }

    /** The category name for [text], or null when no keyword appears as whole words. */
    fun match(text: String): String? {
        val words = tokenize(text)
        val best = index.filter { it.occursIn(words) }.maxByOrNull { it.weight }
        if (best != null) return best.category
        // "Be" is too short to be trusted anywhere but in a name that is little else.
        return TRANSPORT.takeIf { words.size <= 2 && words.firstOrNull() == "be" }
    }

    /** The category of the first text that matches. */
    fun matchFirst(texts: List<String>): String? = texts.firstNotNullOfOrNull(::match)

    private fun tokenize(text: String): List<String> =
        Normalizer.normalize(text, Normalizer.Form.NFC)
            .lowercase(Locale.ROOT)
            // Both accent placements of "hóa" are in common use.
            .replace("oá", "óa")
            .split(separators)
            .filter { it.isNotEmpty() }
}
