package com.example.student_wallet.feature.assistant.data.rules

import java.text.Normalizer
import kotlin.math.roundToLong

/** A money amount found in a sentence. [start]/[endExclusive] index into the NFC form of the input. */
data class AmountMatch(
    val amount: Long,
    val start: Int,
    val endExclusive: Int,
)

/**
 * Finds a VND amount in casual Vietnamese text: "35k", "1tr2", "1.5 triệu", "2 triệu rưỡi",
 * "1 củ", "2 xị", "120.000đ", "120000", "50 đồng". Works with or without diacritics.
 */
object VietnameseAmountParser {

    const val MAX_AMOUNT: Long = 999_000_000L

    private val NUMBER = Regex("""\d+(?:[.,]\d+)*""")

    private enum class Strength { SLANG, PLAIN, MONEY }

    private class Unit(val word: String, val multiplier: Long, val strength: Strength, val allowsTail: Boolean)

    // Longest spelling first so "trieu" wins over "tr" and "nghin" over "ng".
    private val UNITS = listOf(
        Unit("nghin", 1_000, Strength.MONEY, false),
        Unit("ngan", 1_000, Strength.MONEY, false),
        Unit("trieu", 1_000_000, Strength.MONEY, true),
        Unit("dong", 1, Strength.MONEY, false),
        Unit("tram", 100, Strength.MONEY, false),
        Unit("canh", 1_000, Strength.SLANG, false),
        Unit("vnd", 1, Strength.MONEY, false),
        Unit("lop", 100_000, Strength.SLANG, false),
        Unit("xich", 100_000, Strength.SLANG, false),
        Unit("chai", 1_000_000, Strength.SLANG, false),
        Unit("lit", 100_000, Strength.SLANG, false),
        Unit("ng", 1_000, Strength.MONEY, false),
        Unit("tr", 1_000_000, Strength.MONEY, true),
        Unit("cu", 1_000_000, Strength.MONEY, true),
        Unit("xi", 100_000, Strength.SLANG, false),
        Unit("k", 1_000, Strength.MONEY, true),
        Unit("d", 1, Strength.MONEY, false),
    )

    /** Words that make a bare number a count or a date rather than money ("3 ngày", "2 ly", "tháng 11"). */
    private val COUNTER_WORDS = setOf(
        "ngay", "hom", "tuan", "thang", "nam", "gio", "phut", "lan", "nguoi", "cai", "ly", "coc",
        "to", "phan", "cuon", "quyen", "bat", "goi", "chai", "lon", "hop", "ve", "buoi", "suat",
        "tiet", "mon", "giao", "danh", "khoan", "muc", "trang", "ban", "dua", "con", "chiec", "doi",
        "lit", "xi", "canh", "km", "kg", "g", "tr", "trieu", "k", "nghin", "ngan", "ty",
    )
    private val CANH_MONEY_CONTEXT = Regex("""\b(?:het|ton|tieu|xai|chi|mat|tra)\s+$""")
    /** "phòng 1205", "biển số 5921", "năm 2026": a label, not an amount. */
    private val IDENTIFIER = Regex("""\b(?:phong|bien so|so nha|so xe|nam|lop|ma|tuyen|xe buyt|kenh|trang|bai|quoc lo|tang|toa|ghe|khoa|size|doi may|model)(?: so)?\s+$""")

    fun parse(text: String): Long? = find(text)?.amount

    fun find(text: String): AmountMatch? = find(FoldedText(text))

    internal fun find(text: FoldedText): AmountMatch? {
        val candidates = findCandidates(text)
        return candidates.maxWithOrNull(
            compareBy<Pair<AmountMatch, Strength>> { it.second.ordinal }.thenByDescending { it.first.start },
        )?.first
    }

    fun findAllAmounts(text: String): List<AmountMatch> =
        findCandidates(FoldedText(text)).map { it.first }

    // Never drop an invalid price while retaining the other rows of the same command.
    private val explicitPrice = Regex("""(?<![\p{L}\d])\d+(?:[.,]\d+)*\s*(?:nghin|ngan|trieu|tr|k|vnd|dong|d)(?:\d+)?\b""")
    internal fun hasRejectedPrice(text: FoldedText, matches: List<AmountMatch>): Boolean =
        explicitPrice.findAll(text.folded).filterNot { token ->
            // "ngày 17 đóng tiền trọ" pays rent on a day; it names no price of 17 đồng.
            SpokenMoney.isCompound(text.folded.substring(token.range.first)) || text.lower.substring(text.originalRange(token.range.first, token.range.last + 1)).endsWith("đóng")
        }.any { token ->
            val span = text.originalRange(token.range.first, token.range.last + 1)
            matches.none { it.start <= span.first && it.endExclusive > span.last }
        } || NUMBER.findAll(text.folded).any { number ->
            val value = parseAt(text, number)?.first
            value != null && value !in 1..MAX_AMOUNT
        }

    /** Amounts written with an explicit money unit ("30k", "3k", "1tr"); more than one hints at a multi-item entry. */
    internal fun findExplicit(text: FoldedText): List<AmountMatch> =
        findCandidates(text).filter { it.second == Strength.MONEY }.map { it.first }

    private fun findCandidates(text: FoldedText): List<Pair<AmountMatch, Strength>> {
        val s = text.folded
        val result = mutableListOf<Pair<AmountMatch, Strength>>()
        for (m in NUMBER.findAll(s)) {
            val start = m.range.first
            if (start > 0 && s[start - 1].isLetter()) continue
            val parsed = parseAt(text, m) ?: continue
            val (value, endExclusive, strength) = parsed
            if (value <= 0L || value > MAX_AMOUNT) continue
            val range = text.originalRange(start, endExclusive)
            if (range.first < (result.lastOrNull()?.first?.endExclusive ?: 0)) continue
            result += AmountMatch(value, range.first, range.last + 1) to strength
        }
        val merged = mutableListOf<Pair<AmountMatch, Strength>>()
        val candidates = (result + SpokenMoney.matches(text).map { it to Strength.MONEY }).sortedBy { it.first.start }
        for ((hit, strength) in candidates) {
            val prior = merged.lastOrNull()?.first
            if (prior != null) {
                if (hit.start < prior.endExclusive) continue
                val label = FoldedText.fold(text.original.substring(prior.start, prior.endExclusive))
                if (prior.amount % 1_000_000 == 0L && hit.amount < 1_000_000L &&
                    Regex("""(?:trieu|tr|cu)$""").containsMatchIn(label) &&
                    text.original.substring(prior.endExclusive, hit.start).isBlank() &&
                    Regex("""(?:ngan|nghin|k)$""").containsMatchIn(FoldedText.fold(text.original.substring(hit.start, hit.endExclusive)))) {
                    merged[merged.lastIndex] = prior.copy(amount = prior.amount + hit.amount, endExclusive = hit.endExclusive) to Strength.MONEY
                    continue
                }
            }
            merged += hit to strength
        }
        return merged.filter { it.first.amount in 1..MAX_AMOUNT }.map { (hit, strength) -> hit.copy(endExclusive = withCurrency(text, hit.endExclusive)) to strength }
    }

    /** "38 nghìn đồng": the currency belongs to the price, unless it starts another word ("đồng nghiệp"). */
    private fun withCurrency(text: FoldedText, end: Int): Int {
        val hit = CURRENCY.find(text.original.substring(end)) ?: return end
        val folded = FoldedText.fold(text.original.substring(0, end)).length
        val at = end + hit.range.last + 1
        return if (SpokenMoney.isUnit(text, folded + hit.value.length - hit.value.trimStart().length, folded + hit.value.length, "dong")) at else end
    }
    private val CURRENCY = Regex("""(?iu)^\s*(?:đồng|dong|vnd|vnđ)(?![\p{L}\d])""")

    private fun start(m: MatchResult) = m.range.first

    private fun parseAt(text: FoldedText, m: MatchResult): Triple<Long, Int, Strength>? {
        val s = text.folded
        var pos = m.range.last + 1
        val afterNumber = pos
        pos = skipSpaces(s, pos)
        val unit = UNITS.firstOrNull { u ->
            s.startsWith(u.word, pos) && boundaryAfter(s, pos + u.word.length, u.allowsTail)
        }
        if (unit != null && !SpokenMoney.isUnit(text, pos, pos + unit.word.length, unit.word)) return null
        if (unit == null) {
            val number = parseNumber(m.value, decimalAllowed = false) ?: return null
            if (number < 1000.0 || number != Math.floor(number)) return null
            if (startsWithWord(s, skipSpaces(s, afterNumber), COUNTER_WORDS)) return null
            // Without a unit only round prices count: "120000" but not "phòng 1205", "mã sinh viên 23127" or "5000 bước".
            if (IDENTIFIER.containsMatchIn(s.take(m.range.first)) || number % 500 != 0.0 || !SpokenMoney.canFollowPrice(text.original.drop(text.originalRange(start(m), afterNumber).last + 1).trimStart())) return null
            return Triple(number.toLong(), afterNumber, Strength.PLAIN)
        }
        if (SpokenMoney.isQuantity(text, m.range.first, pos + unit.word.length, unit.word)) return null
        if (unit.word == "canh") {
            // "20 cành" is 20.000 đ; a handful, or anything about plants, is branches.
            val before = s.substring(0, m.range.first)
            val few = (m.value.toLongOrNull() ?: 0) < 10 && !CANH_MONEY_CONTEXT.containsMatchIn(before)
            if (few || SpokenMoney.plant.containsMatchIn(before)) return null
        }
        val number = parseNumber(m.value, decimalAllowed = unit.multiplier > 1) ?: return null
        var multiplier = unit.multiplier.toDouble()
        pos += unit.word.length
        var end = pos
        var extra = 0.0

        if (unit.word == "tram") {
            // "5 trăm" = 500, "5 trăm nghìn" / "5 trăm k" = 500,000
            val p = skipSpaces(s, pos)
            val thousand = listOf("nghin", "ngan", "k").firstOrNull { s.startsWith(it, p) && boundaryAfter(s, p + it.length, false) }
            if (thousand != null) {
                multiplier = 100_000.0
                end = p + thousand.length
            }
            return Triple((number * multiplier).roundToLong(), end, unit.strength)
        }

        if (unit.allowsTail && pos < s.length && s[pos].isDigit()) {
            // "1tr2", "1tr250", "2k5"
            var q = pos
            while (q < s.length && s[q].isDigit()) q++
            val digits = s.substring(pos, q)
            if (digits.length > 3 || (q < s.length && s[q].isLetter())) return null
            extra = fraction(digits)
            end = q
        } else {
            val p = skipSpaces(s, pos)
            if (s.startsWith("ruoi", p) && boundaryAfter(s, p + 4, false)) {
                extra = 0.5
                end = p + 4
            } else if (unit.multiplier == 1_000_000L && p > pos && p < s.length && s[p].isDigit()) {
                // "1 triệu 2", "1 triệu 200k", "1 củ 2"
                var q = p
                while (q < s.length && s[q].isDigit()) q++
                val digits = s.substring(p, q)
                val r = skipSpaces(s, q)
                val thousand = listOf("nghin", "ngan", "k").firstOrNull { s.startsWith(it, r) && boundaryAfter(s, r + it.length, false) }
                val boundaryOk = q >= s.length || !(s[q].isLetterOrDigit() || s[q] == '.' || s[q] == ',')
                if (digits.length <= 3 && (boundaryOk || thousand != null)) {
                    if (thousand != null) {
                        extra = digits.toLong() * 1000.0 / multiplier
                        end = r + thousand.length
                    } else if (!startsWithWord(s, r, COUNTER_WORDS)) {
                        extra = fraction(digits)
                        end = q
                    }
                }
            }
        }
        return Triple(((number + extra) * multiplier).roundToLong(), end, unit.strength)
    }

    /** "2" -> 0.2, "25" -> 0.25, "250" -> 0.25 (the digits after "tr"/"k" are the next places). */
    private fun fraction(digits: String): Double =
        digits.toLong() / Math.pow(10.0, digits.length.toDouble())

    /**
     * "120.000" / "120,000" are digit groups; "1.5" / "1,5" are decimals (only before a multiplier).
     */
    private fun parseNumber(raw: String, decimalAllowed: Boolean): Double? {
        val groups = raw.split('.', ',')
        if (groups.size == 1) return raw.toLongOrNull()?.toDouble()
        if (groups.drop(1).all { it.length == 3 }) return groups.joinToString("").toLongOrNull()?.toDouble()
        if (decimalAllowed && groups.size == 2) return "${groups[0]}.${groups[1]}".toDoubleOrNull()
        return null
    }

    private fun skipSpaces(s: String, from: Int): Int {
        var p = from
        while (p < s.length && s[p] == ' ') p++
        return p
    }

    private fun boundaryAfter(s: String, index: Int, digitsAllowed: Boolean): Boolean {
        if (index >= s.length) return true
        val c = s[index]
        if (c.isDigit()) return digitsAllowed
        return !c.isLetter()
    }

    private fun startsWithWord(s: String, index: Int, words: Set<String>): Boolean {
        if (index >= s.length) return false
        var q = index
        while (q < s.length && s[q].isLetter()) q++
        return s.substring(index, q) in words
    }
}

/**
 * NFC form of a sentence plus a lowercase, diacritic-free copy ("Phở" -> "pho", "đ" -> "d")
 * that remembers which original character each folded character came from.
 */
internal class FoldedText(input: String) {
    val original: String = Normalizer.normalize(input, Normalizer.Form.NFC)

    /** Same length as [original]; used for matches that must keep diacritics. */
    val lower: String = String(CharArray(original.length) { original[it].lowercaseChar() })

    val folded: String
    private val toOriginal: IntArray

    init {
        val sb = StringBuilder(original.length)
        val idx = IntArray(original.length)
        var n = 0
        original.forEachIndexed { i, c ->
            val f = foldChar(c)
            if (f != null) {
                sb.append(f)
                idx[n++] = i
            }
        }
        folded = sb.toString()
        toOriginal = idx.copyOf(n)
    }

    /** Maps a folded `[start, endExclusive)` range back to an inclusive range in [original]. */
    fun originalRange(start: Int, endExclusive: Int): IntRange {
        val first = toOriginal[start]
        var last = toOriginal[endExclusive - 1]
        if (Character.isHighSurrogate(original[last]) && last + 1 < original.length && Character.isLowSurrogate(original[last + 1])) {
            last++
        }
        while (last + 1 < original.length && Character.getType(original[last + 1]) == Character.NON_SPACING_MARK.toInt()) {
            last++
        }
        return first..last
    }

    /** All occurrences of [phrase] as whole words. Strict phrases keep diacritics; others are folded. */
    fun find(phrase: String, strict: Boolean): List<IntRange> {
        val needle = if (strict) normalizeLower(phrase) else fold(phrase)
        if (needle.isEmpty()) return emptyList()
        val hay = if (strict) lower else folded
        val hits = mutableListOf<IntRange>()
        var from = 0
        while (true) {
            val i = hay.indexOf(needle, from)
            if (i < 0) break
            val end = i + needle.length
            val leftOk = !needle.first().isLetterOrDigit() || i == 0 || !hay[i - 1].isLetterOrDigit()
            val rightOk = !needle.last().isLetterOrDigit() || end >= hay.length || !hay[end].isLetterOrDigit()
            if (leftOk && rightOk) hits += if (strict) i until end else originalRange(i, end)
            from = i + 1
        }
        return hits
    }

    companion object {
        fun fold(s: String): String {
            val nfc = Normalizer.normalize(s, Normalizer.Form.NFC)
            val sb = StringBuilder(nfc.length)
            nfc.forEach { c -> foldChar(c)?.let(sb::append) }
            return sb.toString()
        }

        fun normalizeLower(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC).lowercase()

        private fun foldChar(c: Char): Char? {
            if (c == 'đ' || c == 'Đ') return 'd'
            if (c.code < 128) return c.lowercaseChar()
            val decomposed = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
            val base = decomposed.firstOrNull { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
                ?: return null
            return base.lowercaseChar()
        }
    }
}

/** A list of phrases; a leading "=" marks a phrase that only matches with its diacritics ("=chợ" vs "cho"). */
internal class PhraseSet(phrases: Collection<String>) {
    private val entries: List<Pair<String, Boolean>> =
        phrases.map { if (it.startsWith("=")) it.drop(1) to true else it to false }.distinct()

    fun findAll(text: FoldedText): List<IntRange> =
        entries.flatMap { (p, strict) -> text.find(p, strict) }

    fun matches(text: FoldedText): Boolean = entries.any { (p, strict) -> text.find(p, strict).isNotEmpty() }

    fun matchesOutside(text: FoldedText, excluded: List<IntRange>): Boolean =
        findAll(text).any { hit -> excluded.none { it.first <= hit.last && hit.first <= it.last } }

    constructor(vararg phrases: String) : this(phrases.toList())
}

internal fun String.takeSafeChars(maxChars: Int): String {
    if (maxChars <= 0) return ""
    if (length <= maxChars) return this
    val end = if (Character.isHighSurrogate(this[maxChars - 1])) maxChars - 1 else maxChars
    return substring(0, end)
}
