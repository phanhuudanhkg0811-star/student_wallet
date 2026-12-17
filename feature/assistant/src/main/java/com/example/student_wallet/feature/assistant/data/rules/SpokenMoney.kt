package com.example.student_wallet.feature.assistant.data.rules

/** Parse whole spoken price expressions, retaining original spans for notes and validation. */
internal object SpokenMoney {
    private val digits = listOf("khong", "mot", "hai", "ba", "bon", "nam", "sau", "bay", "tam", "chin")
    private val word = Regex("""[a-z]+|\d+""")
    private val nouns = Regex("""^(?:xang|dau|nuoc|sua|bia|ruou|siro|tra|ca phe|nhot|con|mat ong|son|nuoc hoa|xe|oto|o to|motor|cao su|du phong|khoai|ca rot|toi|hanh|hoa|cay|cua|ga|thuoc|mam|banh)\b""")
    private val quantityBefore = Regex("""\b(?:bom|do xang|do dau|thay|va|sua|dung tich|binh|mua lop|lop xe|xang|nhot|nuoc|sua tuoi|chai|bia|ruou|dong|rot|can|thung)\s*$""")
    private val units = mapOf(
        "trieu" to 1_000_000L, "cu" to 1_000_000L, "chai" to 1_000_000L,
        "lit" to 100_000L, "lop" to 100_000L, "xi" to 100_000L, "xich" to 100_000L,
        "nghin" to 1_000L, "ngan" to 1_000L, "k" to 1_000L, "canh" to 1_000L, "dong" to 1L,
    )
    private val vocabulary = digits + listOf("tu", "lam", "le", "linh", "tram", "muoi", "nua")
    private fun digit(token: String): Int? = when (token) {
        "tu" -> 4
        "lam" -> 5
        else -> digits.indexOf(token).takeIf { it >= 0 }
    }

    fun isQuantity(text: FoldedText, start: Int, end: Int, unit: String): Boolean {
        if (unit !in setOf("lit", "lop", "xi", "cu", "chai", "canh", "xich")) return false
        val before = text.folded.take(start).trimEnd().takeLast(42)
        val after = text.folded.drop(end).trimStart()
        if (nouns.containsMatchIn(after)) return true
        if (unit == "chai") return !Regex("""\b(?:het|gia|mat|ton|bay|tra|chi|luong|thu|nhan|thanh toan)$""").containsMatchIn(before)
        if (unit == "lop" && Regex("""\b(?:thay|va|lop|banh xe|mua)$""").containsMatchIn(before)) return true
        if (unit == "cu" && after.startsWith("qua")) return true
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
                    else number(words.subList(start, i).map { it.value })
                if (n == null) start++
            }
            if (n == null || n == 0) continue
            val from = words[start].range.first
            var end = unit.range.last + 1
            if (isQuantity(text, from, end, unit.value)) continue
            if (unit.value == "canh" && !Regex("""\b(?:het|ton|tieu|xai|chi|mat|tra|bay)\s*$""").containsMatchIn(s.take(from))) continue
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
