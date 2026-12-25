package com.example.student_wallet.feature.assistant.data.rules

/** Parse whole spoken price expressions, retaining original spans for notes and validation. */
internal object SpokenMoney {
    private val digits = listOf("khong", "mot", "hai", "ba", "bon", "nam", "sau", "bay", "tam", "chin")
    private val word = Regex("""[a-z]+|\d+""")
    /** Things sold by the litre, bottle, bulb, tyre or branch. */
    private val nouns = Cues("xăng", "dầu", "nước", "=sữa", "bia", "=rượu", "siro", "=trà", "cà phê", "nhớt", "con", "mật ong", "sơn", "xe", "oto", "ô tô", "motor", "cao su",
        "dự phòng", "khoai", "cà rốt", "=tỏi", "hành", "hoa",
        "=cây", "cua", "gà", "thuốc", "mắm", "bánh", "=trước", "=sau", "=sạc", "loa", "cải", "=gừng", "nghệ", "sen", "=sắn", "=đào", "=mai", "=hồng", "=cúc", "=lan", "tương",
        "giấm", "keo", "cồn", "gas", "ruou", "sac", "sua tuoi", "dao")
    /** What can follow a price: grammar words, time, how it was paid, or a new clause. Anything else is the thing being counted. */
    private val afterPrice = Cues("rưỡi", "tiền", "cho", "để", "rồi", "nha", "nhé", "nè", "nữa", "đó", "thôi", "luôn", "lận", "à", "ạ", "và", "với", "còn", "thêm", "bằng", "qua",
        "momo", "ck", "chuyển khoản", "thẻ", "mua", "trả",
        "ăn", "uống", "đóng", "nạp", "gửi", "đi", "=sắm", "sửa", "khám", "thuê", "đặt", "hôm", "bữa", "sáng", "trưa", "chiều", "=tối", "ngày", "tháng", "tuần", "của", "là", "thì",
        "mà", "nay", "mới", "từ", "vào", "vô", "lên", "một", "mỗi",
        "cả", "tròn", "chẵn", "gồm", "tổng", "hết", "vậy", "không", "chưa", "được", "học", "trên", "ở", "làm", "nghìn", "ngàn", "k", "có", "cọc", "vì", "do", "xong", "ghi", "tại", "lúc", "hồi")

    private fun followsPrice(after: String): Boolean {
        if (after.firstOrNull()?.isLetter() != true) return true
        return afterPrice.hits(Words(after).items).any { it.first == 0 }
    }
    /** The sentence is already talking about a price before the number. */
    private val priced = Regex("""\b(?:het|gia|mat|ton|bay|tra|chi|tieu|xai|luong|thu|nhan|thanh toan|gui|chuyen|coc|no|tien)$""")
    /** Folded units also spell other words: "lớp" is a class and "cũ" is old. */
    private val spellings = mapOf("lit" to "lít", "lop" to "lốp", "xi" to "xị", "cu" to "củ", "chai" to "chai", "canh" to "cành", "xich" to "xịch", "tram" to "trăm",
        "ngan" to "ngàn", "dong" to "đồng")
    private val compounds = Regex("""^(?:dong (?:nghiep|ho|phuc|doi|bao|hanh|tinh|y)|ngan (?:hang|sach|ha))\b""")
    private val quantityBefore = Regex("""\b(?:bom|do xang|do dau|thay|va|sua|dung tich|binh|mua lop|lop xe|xang|nhot|nuoc|sua tuoi|chai|bia|ruou|dong|rot|can|thung)\s*$""")
    private val units = mapOf(
        "trieu" to 1_000_000L, "cu" to 1_000_000L, "chai" to 1_000_000L,
        "lit" to 100_000L, "lop" to 100_000L, "xi" to 100_000L, "xich" to 100_000L,
        "nghin" to 1_000L, "ngan" to 1_000L, "k" to 1_000L, "canh" to 1_000L, "dong" to 1L,
    )
    private val counted = Regex("""\b(?:\d+|mot|hai|ba|bon|nam|sau|bay|tam|chin|muoi|vai|may) (lit|lop|xi|cu|chai|canh|xich)\b""")
    internal val plant = Regex("""\b(?:hoa|cay|tia|chat|cat canh)\b""")
    private val SLANG = setOf("lit", "lop", "xi", "cu", "chai", "canh", "xich")
    private val vocabulary = digits + listOf("tu", "lam", "le", "linh", "tram", "muoi", "chuc", "nua", "ruoi")
    private fun digit(token: String): Int? = when (token) {
        "tu" -> 4
        "lam" -> 5
        else -> digits.indexOf(token).takeIf { it >= 0 }
    }

    /** Whether what comes after a bare number lets it be a price; "5000 bước" counts steps. */
    fun canFollowPrice(after: String) = followsPrice(after) || CategoryKeywordMatcher.isPurchase(after)

    /** Whether the word typed at [start] is really this money unit, not a look-alike or part of another word. */
    fun isUnit(text: FoldedText, start: Int, end: Int, unit: String): Boolean {
        val typed = text.originalRange(start, end).let { text.original.substring(it) }
        val expected = spellings[unit]
        if (expected != null && typed.any { it.code >= 128 } && !Words(typed).items.first().says(Word(expected))) return false
        return !compounds.containsMatchIn(text.folded.drop(start))
    }

    /** "hai chai dầu gội": a slang money unit that counts things here. */
    fun countsThings(text: FoldedText): Boolean = counted.findAll(text.folded).any { hit ->
        val unit = requireNotNull(hit.groups[1])
        isUnit(text, unit.range.first, unit.range.last + 1, unit.value) && isQuantity(text, hit.range.first, hit.range.last + 1, unit.value)
    }

    /** "2 đồng hồ ...": a count followed by a word that only starts like a unit. */
    fun isCompound(folded: String) = compounds.containsMatchIn(folded.dropWhile { it.isDigit() || it in "., " })

    /**
     * "2 củ sạc", "3 lít xăng" and "1 chai nước mắm" count things; "hết 2 củ" and "áo 3 lít" are prices. A slang unit is
     * money only when what follows can follow a price, because the list of things sold this way never ends.
     */
    fun isQuantity(text: FoldedText, start: Int, end: Int, unit: String): Boolean {
        if (unit !in SLANG) return false
        val before = text.folded.take(start).trimEnd().takeLast(42)
        val after = text.folded.drop(end).trimStart()
        val following = text.original.drop(text.originalRange(start, end).last + 1).trimStart()
        if (following.firstOrNull()?.isLetter() == true && nouns.hits(Words(following).items).any { it.first == 0 }) return true
        if (unit == "cu" && after.startsWith("qua")) return true
        if (!followsPrice(following) && !(priced.containsMatchIn(before) && CategoryKeywordMatcher.isPurchase(after))) return true
        if (unit == "chai") return !priced.containsMatchIn(before)
        if (unit == "lop" && Regex("""\b(?:thay|va|lop|banh xe|mua)$""").containsMatchIn(before)) return true
        return unit in setOf("lit", "xi", "lop") && quantityBefore.containsMatchIn(before)
    }

    fun count(token: String): Int? = token.toIntOrNull() ?: if (token == "muoi") 10 else digit(token)

    private fun number(words: List<String>): Int? {
        if (words.isEmpty()) return null
        if (words.size == 1) return if (words[0] == "muoi") 10 else digits.indexOf(words[0]).takeIf { it >= 0 }
        var i = 0
        var value = 0
        if (words[1] == "tram") {
            value = (digit(words[0]) ?: return null) * 100
            i += 2
            if (i == words.size) return value
            if (words[i] == "ruoi") return (value + 50).takeIf { i + 1 == words.size }
            if (words[i] in listOf("le", "linh")) i++
        }
        if (words.getOrNull(i) == "muoi") {
            value += 10
            i++
        } else if (words.getOrNull(i + 1) == "muoi") {
            value += (digit(words[i]) ?: return null) * 10
            i += 2
        }
        if (i == words.size) return value
        if (i + 1 != words.size) return null
        return value + (digit(words[i]) ?: return null)
    }

    fun matches(text: FoldedText): List<AmountMatch> {
        val s = text.folded
        val words = word.findAll(s).toList()
        val result = mutableListOf<AmountMatch>()
        for ((i, unit) in words.withIndex()) {
            val multiplier = units[unit.value] ?: continue
            if (i == 0 || words[i - 1].value !in vocabulary) continue
            var start = i
            while (start > 0 && i - start < 6 && words[start - 1].value in vocabulary &&
                s.substring(words[start - 1].range.last + 1, words[start].range.first).isBlank()) start--
            if (start == i) continue
            var n: Int? = null
            while (start < i && n == null) {
                n = if (start == i - 1 && words[start].value == "nua") -1
                    else number(words.subList(start, i).map { if (it.value == "chuc") "muoi" else it.value })
                if (n == null) start++
            }
            if (n == null || n == 0) continue
            val from = words[start].range.first
            var end = unit.range.last + 1
            if (!isUnit(text, unit.range.first, end, unit.value) || isQuantity(text, from, end, unit.value)) continue
            if (unit.value == "canh" && (n in 1..9 || plant.containsMatchIn(s.take(from)))) continue
            var amount = if (n < 0) multiplier / 2 else n * multiplier
            val tail = words.getOrNull(i + 1)
            if (tail?.value == "ruoi" && s.substring(end, tail.range.first).isBlank() && n > 0) {
                amount += multiplier / 2
                end = tail.range.last + 1
            }
            val range = text.originalRange(from, end)
            result += AmountMatch(amount, range.first, range.last + 1)
        }
        return result
    }
}
