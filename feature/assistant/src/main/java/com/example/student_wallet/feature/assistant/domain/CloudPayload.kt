package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.Word
import com.example.student_wallet.feature.assistant.data.rules.Words

/**
 * Everything about a question that is allowed to leave the device.
 *
 * | [Kind]     | When                                             | What goes                                                   |
 * |------------|--------------------------------------------------|-------------------------------------------------------------|
 * | SAFE       | an ordinary question about spending               | the sentence                                                |
 * | MASKED     | the same with figures of the user's own           | the sentence with labels in place of the figures            |
 * | STRUCTURED | something in it is, or could be, personal          | codes for what was understood, and a few ordinary words     |
 *
 * [NaturalText] decides which one. Never sent: figures, names, notes, the user's own categories, anything from the ledger, and
 * earlier messages. A follow-up carries what the last advice was about and which kinds of advice were turned down, as codes.
 */
internal class CloudPayload private constructor(val json: String, val kind: Kind, private val values: List<String> = emptyList()) {
    enum class Kind { SAFE, MASKED, STRUCTURED }

    /** The same for the same question with the same figures in it. A one-way hash, so nothing can be read back from the cache. */
    val key: String by lazy { java.security.MessageDigest.getInstance("SHA-256").digest((json + "\u0000" + values.joinToString("\u0000")).toByteArray()).joinToString("") { "%02x".format(it) } }

    sealed interface Read {
        data class Ready(val payload: CloudPayload) : Read
        data object TooLittle : Read
        /** [part] of the sentence would be lost. It is only shown back to the user, never sent. */
        data class Unfaithful(val part: String) : Read
    }

    companion object {
        /** Enough to tell what an unusual wording is getting at, too few to retell what someone wrote; never more than half of it. */
        const val MAX_WORDS = 6
        /** A condition is one clause; longer than this it is a story. */
        const val MAX_CONDITION_WORDS = 12

        val CATEGORY_CODES = with(CategoryKeywordMatcher) {
            mapOf(FOOD to "FOOD", HOUSING to "HOUSING", TRANSPORT to "TRANSPORT", SHOPPING to "SHOPPING", ENTERTAINMENT to "ENTERTAINMENT", STUDY to "STUDY")
        }

        /** Null when what may be sent says too little, or something else than what was asked, so nothing is sent at all. */
        fun of(raw: String, context: ParseContext): CloudPayload? = (read(raw, context) as? Read.Ready)?.payload

        fun read(raw: String, context: ParseContext): Read = when (val natural = NaturalText.read(raw, context.categoryNames)) {
            // The words are the user's own, so no condition in them can get lost on the way and nothing has to be understood here.
            is NaturalText.Ready -> Read.Ready(CloudPayload(listOfNotNull(
                "\"request\":\"${natural.text.replace('"', '\'')}\"",
                "\"task\":\"ADVISE\"".takeIf { context.wantsAdvice },
                context.before?.let(::before),
                context.request?.rejected?.sorted()?.let { list("tried", it.map(Strategy::name)) },
                context.hint?.let { "\"previous_task\":\"$it\"" },
            ).joinToString(",", "{", "}"), if (natural.masked) Kind.MASKED else Kind.SAFE, natural.values))
            is NaturalText.Private -> structured(raw, context)
        }

        /** For tests: what would go if the sentence itself might not. */
        internal fun structuredJson(raw: String, context: ParseContext): String? = (structured(raw, context) as? Read.Ready)?.payload?.json

        /** What the last advice was about: the topic as Gemini read it when it did, else as the device did, and what still holds. */
        private fun before(memory: AdviceMemory): String? {
            val request = memory.request
            val about = memory.plan?.topic?.let(::listOf) ?: request.concepts.filterNot { it.keep }.sorted()
            return listOfNotNull(
                list("about", about.map { it.name }),
                list("categories", request.categories.mapNotNull(CATEGORY_CODES::get)),
                list("keep", request.concepts.filter { it.keep }.sorted().map { it.name }),
                list("protect", request.untouched.mapNotNull(CATEGORY_CODES::get)),
                list("avoid", request.avoid.sorted().map { it.name }),
            ).takeIf { it.isNotEmpty() }?.joinToString(",", "\"before\":{", "}")
        }

        private fun structured(raw: String, context: ParseContext): Read {
            val words = Words(raw)
            val items = words.items
            val frame = SemanticFrame(raw, context.categoryNames, context.nowEpochMillis.takeIf { it > 0 }, context.zoneId)
            val request = context.request ?: SemanticRequest.of(raw, frame)
            val categories = request.categories.mapNotNull(CATEGORY_CODES::get)
            val protect = request.untouched.mapNotNull(CATEGORY_CODES::get)
            val given = given(words)

            // A sentence that is mostly unknown words is not a question the labels could stand for.
            val known = items.indices.filter { at -> items[at].folded.any(Char::isDigit) || CloudVocabulary.allows(items, at) }.toSet()
            if (context.request == null && items.size - known.size > known.size) return Read.TooLittle
            val about = request.concepts.filterNot { it.keep }.sorted()
            val placed = (Ask.entries.map { it.cues } + Concept.entries.map { it.cues }).flatMap { it.hits(items) }.flatten().toSet()
            val lost = if (context.request != null) emptyList() else Fidelity.lost(raw, frame, request, given)
            // Words go along for what no code stands for: an unusual wording, or a condition that would otherwise be dropped.
            val said = when {
                lost.isNotEmpty() -> spoken(words, lost.flatten().filter { it in known }.sorted(), FILLER_BESIDE_A_CONDITION)
                about.isEmpty() && categories.isEmpty() && protect.isEmpty() && request.item == null -> unusual(words, known - placed)
                else -> emptyList()
            }
            // A sentence is never sent the way it was typed, not even a short one made of ordinary words.
            if (said.size >= items.size) return Read.TooLittle
            if (lost.isNotEmpty() && !Fidelity.restored(lost, items, said)) return Read.Unfaithful(lost.first().let { part -> words.source.substring(items[part.first()].start, items[part.last()].endExclusive) })
            if (request.asks.isEmpty() && request.concepts.isEmpty() && categories.isEmpty() && said.isEmpty()) return Read.TooLittle

            val periods = frame.periods.takeIf { request.period != null || it.size > 1 }.orEmpty().mapNotNull(::code) + if (request.nextMonth) listOf("NEXT_MONTH") else emptyList()
            val fields = listOfNotNull(
                list("ask", request.asks.sorted().take(3).map { it.name }.ifEmpty { listOf("UNCLEAR") }),
                list("about", about.map { it.name }),
                list("keep", request.concepts.filter { it.keep }.sorted().map { it.name }),
                list("protect", protect),
                list("avoid", request.avoid.sorted().map { it.name } + request.rejected.sorted().map { it.name }),
                list("given", given.map { it.name }),
                list("periods", periods.distinct()),
                list("categories", categories),
                // One of a few products named in the app, never the user's own word.
                request.item?.let { "\"item\":\"$it\"" },
                request.count?.let { if (request.parts) "\"parts\":\"${COUNT_NAMES[it - 1]}\"" else "\"count\":\"${COUNT_NAMES[it - 1]}\"" },
                list("level", request.levels.sorted().map { it.name }),
                "\"per\":\"OCCASION\"".takeIf { request.perOccasion },
                context.hint?.let { "\"previous_task\":\"$it\"" },
                said.takeIf { it.isNotEmpty() }?.let { "\"words\":\"${it.joinToString(" ")}\"" },
            )
            return Read.Ready(CloudPayload(fields.joinToString(",", "{", "}"), Kind.STRUCTURED))
        }

        private val COUNT_NAMES = listOf("ONE", "TWO", "THREE", "FOUR", "FIVE")

        private fun list(name: String, codes: List<String>) = codes.takeIf { it.isNotEmpty() }?.joinToString(",", "\"$name\":[", "]") { "\"$it\"" }

        private fun code(period: Period): String? = when (period) {
            Period.Today -> "TODAY"
            Period.Yesterday -> "YESTERDAY"
            Period.ThisWeek -> "THIS_WEEK"
            Period.LastWeek -> "LAST_WEEK"
            Period.ThisMonth -> "THIS_MONTH"
            Period.LastMonth -> "LAST_MONTH"
            else -> null
        }

        /** The kinds of figures in the sentence, each named after the closest word before it. */
        private fun given(words: Words): Set<Given> {
            val items = words.items
            fun role(before: List<Word>): Given = listOf(Given.INCOME to INCOME_CUES, Given.FIXED_COST to FIXED_CUES, Given.SAVED to SAVED_CUES, Given.TARGET_PRICE to PRICE_CUES)
                .mapNotNull { (role, cues) -> cues.hits(before).maxOfOrNull { it.last }?.let { role to it } }.maxByOrNull { it.second }?.first ?: Given.AMOUNT
            val found = VietnameseAmountParser.findAllAmounts(words.source).map { amount -> role(items.filter { it.endExclusive <= amount.start }.takeLast(5)) }.toMutableSet()
            if (PERCENTAGE.containsMatchIn(words.source)) found += Given.PERCENT
            if (items.zipWithNext().any { (number, unit) -> unit.folded == "thang" && (number.folded.all(Char::isDigit) || MONTH_COUNTS.isWord(number)) }) found += Given.MONTHS
            return Given.entries.filter { it in found }.toSet()
        }

        private fun unusual(words: Words, candidates: Set<Int>): List<String> = spoken(words, candidates.sorted(), FILLER).distinct().take(minOf(MAX_WORDS, words.items.size / 2))

        /** Ordinary words in the order they were said, without names, figures, people and feelings. */
        private fun spoken(words: Words, candidates: List<Int>, filler: Cues): List<String> {
            val items = words.items
            val capitals = items.count { it.capital } * 2 <= items.size
            val told = PRIVATE_LIFE.hits(items).flatten().toSet()
            return candidates.filter { at ->
                val name = capitals && items[at].capital && at > 0 && items[at - 1].clause == items[at].clause
                !name && at !in told && items[at].folded.none(Char::isDigit) && !filler.isWord(items[at])
            }.map { spelled(items[it], words.source) }.take(MAX_CONDITION_WORDS)
        }

        /** With marks as typed, or without them; either way a spelling of a word on the list. */
        private fun spelled(word: Word, source: String): String =
            source.substring(word.start, word.endExclusive).lowercase().takeIf { it in CloudVocabulary.spellings } ?: word.folded

        private val PERCENTAGE = Regex("""\d\s*%|phần trăm|phan tram""")
        private val MONTH_COUNTS = Cues("hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín", "mười", "vài", "mấy")
        private val INCOME_CUES = Cues("thu nhập", "lương", "trợ cấp", "học bổng", "nhận", "kiếm")
        private val FIXED_CUES = Cues("tiền trọ", "tiền nhà", "thuê", "cố định", "bắt buộc", "học phí", "tiền điện", "trọ")
        private val SAVED_CUES = Cues("có sẵn", "đã có", "đã để dành", "để dành được", "đang có")
        private val PRICE_CUES = Cues("mua", "giá", "laptop", "điện thoại", "xe", "máy")
        /** Feelings, people and circumstances: what they mean for the money is already in [Concept]. */
        private val PRIVATE_LIFE = Cues("buồn", "vui", "khổ", "nản", "lười", "stress", "yêu", "chia tay", "bệnh", "ốm", "thuốc", "đau", "mẹ", "ba mẹ", "bạn bè", "người yêu", "gia đình", "vay", "mượn", "nợ", "nghèo", "đói", "nhịn")
        private val FILLER_BESIDE_A_CONDITION = Cues("mình", "tui", "tôi", "tớ", "em", "à", "ạ", "ấy", "ơi", "nhỉ", "nhé", "nha", "hả", "vậy", "vầy", "luôn", "hoài", "giùm", "dùm")
        private val FILLER = Cues("mình", "tui", "tôi", "tớ", "em", "bạn", "ta", "người", "ai", "à", "ạ", "ấy", "ơi", "nhỉ", "nhé", "nha", "hả", "vậy", "vầy", "thế", "thì", "là", "mà", "và", "của", "cho", "với", "cứ", "cũng", "có", "không", "được", "bị",
            "này", "kia", "đó", "đây", "nó", "cái", "gì", "nào", "sao", "đâu", "rồi", "lại", "đi", "luôn", "quá", "lắm", "rất", "hơi", "hoài", "mãi", "giúp", "giùm", "dùm", "xem", "coi", "nói", "hỏi", "biết", "thấy", "nghĩ", "muốn", "cần", "nên", "đang", "đã", "sẽ",
            "vẫn", "mới", "vừa", "còn", "chỉ", "những", "các", "mọi", "mỗi", "từng", "một", "chưa", "khi", "lúc", "nếu", "vì", "do", "để", "ở", "trong", "ra", "vào", "vô", "lên", "xuống", "về", "từ", "tới", "đến", "như", "hay", "phân tích", "tiền", "tiêu", "chi", "xài", "tháng", "tuần", "ngày", "hôm", "nay", "dạo")
    }
}

/**
 * Compares what a sentence says with what was understood of it. It looks for the few things that turn a request into another
 * one when they go missing: a "không", what must stay, the period, how many, a comparison, a guess to check. It reads the
 * words again on its own, so a gap in [SemanticRequest] shows up here instead of in the reply.
 */
internal object Fidelity {
    /** The words of every condition nothing in [request] stands for. */
    fun lost(raw: String, frame: SemanticFrame, request: SemanticRequest, given: Set<Given>): List<List<Int>> {
        val items = Words(raw).items
        fun rest(hit: IntRange) = (hit.first..minOf(items.lastIndex, hit.first + 9)).takeWhile { items[it].clause == items[hit.first].clause }
        fun missing(cues: Cues, kept: Boolean) = if (kept) emptyList() else cues.hits(items).map(::rest)
        val conditions = request.avoid.isNotEmpty() || request.untouched.isNotEmpty() || request.concepts.any { it.keep || it == Concept.AVOID_BORROWING || it == Concept.IMPULSE_SPENDING || it == Concept.LESS_LEFT || it == Concept.HIDDEN_SPENDING }
        return (missing(REFUSES, conditions) + missing(KEEPS, conditions) +
            missing(COMPARES, Ask.COMPARE in request.asks || frame.periods.size > 1 || Ask.CHOOSE_FIRST in request.asks) +
            missing(CHECKS, false) + missing(SAVED, Given.SAVED in given || !frame.hasAmount) +
            missing(EACH_TIME, request.perOccasion || Concept.KEEP_FREQUENCY in request.concepts || Concept.REDUCE_SPENDING !in request.concepts))
            .distinctBy { it.first() }
    }

    /** Whether the words that carry the condition made it into [said]: the word itself and something after it. */
    fun restored(lost: List<List<Int>>, items: List<Word>, said: List<String>): Boolean = lost.all { part ->
        val sent = part.count { at -> said.any { com.example.student_wallet.feature.assistant.data.rules.FoldedText.fold(it) == items[at].folded } }
        items[part.first()].let { first -> said.any { com.example.student_wallet.feature.assistant.data.rules.FoldedText.fold(it) == first.folded } } && sent * 3 >= part.size * 2
    }

    private val REFUSES = Cues("không muốn", "không cần", "không thích", "đừng", "tránh", "không phải", "không bị")
    private val KEEPS = Cues("giữ nguyên", "vẫn muốn", "vẫn giữ", "mà vẫn", "nhưng vẫn")
    private val COMPARES = Cues("so sánh", "so với", "chênh nhau", "khác nhau")
    private val CHECKS = Cues("kiểm tra giúp", "giả thuyết", "bằng chứng", "có đúng không")
    private val SAVED = Cues("đã có", "đã để", "đã dành", "có sẵn", "tích góp")
    private val EACH_TIME = Cues("mỗi buổi", "mỗi lần", "từng buổi", "từng lần")
}
