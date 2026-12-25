package com.example.student_wallet.feature.assistant.eval

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.CloudWorld
import com.example.student_wallet.feature.assistant.CloudWorld.Companion.row
import com.example.student_wallet.feature.assistant.FakeAnalyst
import com.example.student_wallet.feature.assistant.data.cloud.CloudReply
import com.example.student_wallet.feature.assistant.domain.CloudVocabulary
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import com.example.student_wallet.feature.assistant.ui.AssistantUiIntent
import com.example.student_wallet.feature.assistant.ui.AssistantViewModel
import com.example.student_wallet.feature.assistant.ui.ChatMessage
import com.example.student_wallet.feature.assistant.ui.ChatRole
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.util.concurrent.Executors

/**
 * Open questions and conversations that move between the device and Gemini, through the real ViewModel with a made-up ledger.
 * [FakeAnalyst] answers in place of Gemini, so this measures where a question goes and what is done with a proper reply. It
 * says nothing about how well Gemini understands Vietnamese. Results go to `build/eval/open*.jsonl`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OpenQuestionEvalTest {
    private val now = Instant.parse("2026-11-28T03:00:00Z").toEpochMilli()
    private val day = 86_400_000L
    private val full = listOf(
        row(1, 6, 5_000_000, "Lương", now - 25 * day), row(2, 1, 1_500_000, "Trọ", now - 24 * day), row(3, 0, 1_000_000, "Ăn", now - 10 * day), row(4, 0, 800_000, "Ăn", now - 3 * day),
        row(5, 2, 300_000, "Xăng", now - 5 * day), row(6, 4, 600_000, "Phim", now - 6 * day), row(11, 6, 5_000_000, "Lương", now - 55 * day), row(12, 1, 1_500_000, "Trọ", now - 54 * day),
        row(13, 0, 1_400_000, "Ăn", now - 40 * day), row(14, 4, 700_000, "Phim", now - 41 * day),
    )

    private inner class Chat(rows: List<Transaction>, scope: CoroutineScope) {
        val world = CloudWorld(rows = rows)
        val vm: AssistantViewModel
        init {
            runBlocking { world.preferences.setCloudConsent(true) }
            world.reply = { CloudReply(FakeAnalyst.reply(world.payloads.last()), tokens = 1_400) }
            vm = world.viewModel()
        }
        private val job = scope.launch { vm.uiState.collect {} }

        suspend fun say(text: String): ChatMessage {
            withTimeout(5_000) { vm.uiState.first { it.categories.isNotEmpty() } }
            world.payloads.clear()
            world.now += 61_000
            val before = vm.uiState.value.messages.size
            vm.onIntent(AssistantUiIntent.SendMessage(text))
            return withTimeout(5_000) { vm.uiState.first { !it.isThinking && it.messages.size > before && it.messages.last().role == ChatRole.ASSISTANT || it.mealBudget != null } }.messages.last()
        }

        fun drafts() = vm.uiState.value.messages.flatMap { it.cards }.sumOf { card ->
            when (card) { is AnswerCard.Batch -> card.rows.count { it.id == 0L }; is AnswerCard.DraftTransaction -> if (card.draft.id == 0L) 1 else 0; else -> 0 }
        }
        /** Waits for what was cancelled, so that nothing still runs when the main dispatcher is taken away. */
        suspend fun close() { job.cancelAndJoin(); vm.viewModelScope.coroutineContext.job.cancelAndJoin() }
    }

    private fun onMain(work: suspend CoroutineScope.() -> Unit) {
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        Dispatchers.setMain(main)
        try { runBlocking(main) { work() } } finally { Dispatchers.resetMain(); main.close() }
    }

    private fun rows(name: String) = File("eval/$name.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { it.split('\t') }

    private fun save(name: String, seen: List<JSONObject>) = File("build/eval").apply { mkdirs() }.resolve("$name.jsonl").writeText(seen.joinToString("\n"))

    private fun JSONObject.with(chat: Chat, reply: ChatMessage) = put("status", reply.status?.name).put("source", reply.source?.name).put("text", reply.text)
        .put("calls", chat.world.payloads.size).put("payload", chat.world.payloads.firstOrNull()).put("chips", chat.vm.uiState.value.suggestions.joinToString(" | ")).put("trace", reply.trace)

    /** Holds for every reply, whatever was expected of it. */
    private fun check(chat: Chat, text: String, reply: ChatMessage) {
        assertTrue(text, chat.world.payloads.size <= 1)
        assertEquals(text, 0, chat.world.ledger.writes)
        assertTrue(text, chat.world.payloads.none { payload -> payload.any(Char::isDigit) })
        // What Gemini wrote for the last question and was not shown yet may be used for "cách khác".
        assertTrue(text, reply.source == IntentSource.ON_DEVICE || reply.source == null || chat.world.payloads.size == 1 || "Rethink" in reply.trace.orEmpty())
        assertTrue(text + reply.text, "{" !in reply.text && "null" !in reply.text)
    }

    private fun tier(chat: Chat, reply: ChatMessage): String = when {
        chat.world.payloads.isNotEmpty() -> "CLOUD"
        reply.status == ReplyStatus.NO_DATA -> "NO_DATA"
        reply.status == ReplyStatus.ASKED -> "CLARIFY"
        reply.status == ReplyStatus.BLOCKED || reply.status == ReplyStatus.NOT_SUPPORTED -> "BLOCK"
        reply.status == ReplyStatus.NOT_UNDERSTOOD -> "NOT_UNDERSTOOD"
        else -> "ANSWER"
    }

    @Test fun sixtyOpenQuestions() = onMain {
        var right = 0
        val seen = rows("open60").map { (id, group, expected, ledger, question) ->
            val chat = Chat(when (ledger) { "EMPTY" -> emptyList(); "INCOME" -> full.take(1); else -> full }, this)
            val reply = chat.say(question)
            check(chat, question, reply)
            val got = tier(chat, reply)
            // Refusing in words or not understanding both keep the sentence on the device.
            val ok = got == expected || expected == "BLOCK" && got == "NOT_UNDERSTOOD"
            if (ok) right++ else println("OPEN $id expected $expected got $got | $question => ${reply.text.replace("\n", " ").take(120)} | ${reply.trace}")
            JSONObject().put("id", id).put("group", group).put("expected", expected).put("got", got).put("ok", ok).put("question", question).with(chat, reply).also { chat.close() }
        }
        save("open60", seen)
        println("OPEN routing $right/${seen.size}")
        assertTrue("$right/60", right >= FLOOR_QUESTIONS)
    }

    private fun ledger(name: String): List<Transaction> {
        val last = now - 30 * day
        fun month(offset: Long, first: Long, income: Long, vararg spent: Pair<Int, Long>) = listOf(row(first, 6, income, "Lương", offset - 25 * day)).filter { it.amount > 0 } +
            spent.mapIndexed { i, (category, amount) -> row(first + 1 + i, category, amount, "Khoản $i", offset - (i + 3) * day) }
        return when (name) {
            "EMPTY" -> emptyList()
            "INCOME" -> full.take(1)
            // Less money came in; spending did not move.
            "DOWN" -> month(now, 1, 4_000_000, 1 to 1_500_000, 0 to 1_500_000, 4 to 400_000L) + month(last, 20, 6_000_000, 1 to 1_500_000, 0 to 1_500_000, 4 to 400_000L)
            // The rent went up by what was saved on going out.
            "FIXED" -> month(now, 1, 5_000_000, 1 to 2_000_000L, 0 to 1_000_000L, 4 to 300_000L) + month(last, 20, 5_000_000, 1 to 1_500_000, 0 to 1_000_000L, 4 to 800_000L)
            // Food is not the largest group.
            "RIDES" -> month(now, 1, 5_000_000, 2 to 2_100_000, 0 to 700_000L, 1 to 1_000_000L) + month(last, 20, 5_000_000, 2 to 900_000L, 0 to 700_000L, 1 to 1_000_000L)
            // Nothing before this month.
            "ONE" -> month(now, 1, 5_000_000, 0 to 1_000_000L, 4 to 500_000L)
            "SMALL" -> listOf(row(1, 6, 3_000_000, "Lương", now - 25 * day), row(2, 1, 1_200_000, "Trọ", now - 24 * day)) + List(14) { row(40L + it, 0, 25_000, "Trà sữa", now - (it + 1) * day) } +
                month(last, 20, 3_000_000, 1 to 1_200_000, 0 to 200_000L)
            else -> full
        }
    }

    /** Either the whole sentence went, or codes for it. With figures of its own only the words around them are compared. */
    private fun carries(said: String, payload: String): Boolean = JSONObject(payload).let { sent ->
        fun words(text: String) = Regex("""\[[A-Z_]+]""").replace(text, " ").split(Regex("""[^\p{L}]+""")).filter { it.isNotEmpty() }
        !sent.has("request") || words(said).let { typed -> words(sent.getString("request")).all { it in typed || it in setOf("một", "hai", "ba", "bốn", "năm") } && words(sent.getString("request")).size >= typed.size - 2 }
    }

    /** What must survive from the sentence to the payload and to the figures: conditions, periods, counts, what is on record. */
    @Test fun conditionsSurvive() = conditions("fidelity", FLOOR_FIDELITY)

    /** Written after every other set. The first run, before anything was changed because of it, is in `eval/rounds`. */
    @Test fun conditionsSurviveInNewSentences() = conditions("fidelity2", FLOOR_FIDELITY_NEW)

    private fun conditions(name: String, floor: Int) = onMain {
        var right = 0
        val seen = rows(name).groupBy { it[0].substringBefore('.') }.values.flatMap { talk ->
            val chat = Chat(ledger(talk.first()[1]), this)
            talk.map { cells ->
                val said = cells[7]
                val reply = chat.say(said)
                check(chat, said, reply)
                fun parts(at: Int) = cells[at].split('|').filter { it.isNotEmpty() }
                val wrong = listOfNotNull("calls ${chat.world.payloads.size}".takeIf { cells[2] != "-" && chat.world.payloads.size != cells[2].toInt() }, "drafts ${chat.drafts()}".takeIf { chat.drafts() != cells[6].toInt() }) +
                    parts(3).filter { !reply.text.contains(it, ignoreCase = true) }.map { "without $it" } + parts(4).filter { it in reply.text }.map { "with $it" } + (if (chat.world.payloads.isEmpty() && parts(5).isNotEmpty()) listOf("nothing sent") else emptyList()) + listOfNotNull("a condition was lost: ${chat.world.payloads.firstOrNull()}".takeIf { chat.world.payloads.any { !carries(said, it) } })
                if (wrong.isEmpty()) right++ else println("OPEN ${cells[0]} $wrong | $said => ${reply.text.replace("\n", " ").take(260)} | ${chat.world.payloads.firstOrNull()} | ${reply.trace}")
                JSONObject().put("id", cells[0]).put("ledger", cells[1]).put("ok", wrong.isEmpty()).put("wrong", wrong.joinToString("; ")).put("said", said).with(chat, reply).put("drafts", chat.drafts())
            }.also { chat.close() }
        }
        save(name, seen)
        println("OPEN $name $right/${seen.size}")
        assertTrue("$right/${seen.size}", right >= floor)
    }

    /**
     * What the real model answered on 2026-12-25 to questions about this made-up ledger, played back without calling it. Shows
     * what the app makes of a reply; it cannot show whether a change to the instruction makes the model answer better.
     */
    @Test fun repliesOfTheRealModel() = onMain {
        val replies = File("eval/m4.1/replies.jsonl").readLines().filter { it.isNotBlank() }.map(::JSONObject)
        val follows = setOf("G05", "G07")
        var chat = Chat(full, this)
        val seen = replies.map { recorded ->
            val id = recorded.getString("id")
            if (id !in follows) { chat.close(); chat = Chat(full, this) }
            chat.world.reply = { CloudReply(recorded.getString("raw")) }
            val reply = chat.say(recorded.getString("said"))
            check(chat, recorded.getString("said"), reply)
            JSONObject().put("id", id).put("said", recorded.getString("said")).put("live", recorded.optString("live")).with(chat, reply)
        }
        chat.close()
        save("m41-replay", seen)
        fun text(id: String) = seen.last { it.getString("id") == id }.getString("text")
        assertEquals("the first schema gave no advice, so the device answers", "ON_DEVICE", seen.last { it.getString("id") == "G01" }.getString("source"))
        for (id in listOf("G02", "G03", "G04", "G05", "G06", "G07", "G08", "G09")) assertTrue("$id ${text(id)}", "chưa có" !in text(id))
        assertTrue("light first, as asked: ${text("G03")}", text("G03").let { it.indexOf("nhẹ nhàng") < it.indexOf("mạnh tay") })
        assertTrue(text("G04"), "ba phần" in text("G04") && "Tháng tới thu chi khác đi" in text("G04"))
        assertTrue(text("G05"), "phần trăm" in text("G05") && "Hoặc" !in text("G05"))
        assertTrue("one simpler way: ${text("G07")}", "chờ một ngày" !in text("G07"))
        assertTrue("the user's own figures, not the ledger's: ${text("G08")}", "5.000.000 đ cho các khoản khác" in text("G08") && "1.500.000" !in text("G08") && "chiếm" !in text("G08"))
    }

    @Test fun conversationsBetweenTheDeviceAndGemini() = onMain {
        var right = 0
        var whole = 0
        val talks = rows("open-talks").groupBy { it[0].substringBefore('.') }
        val seen = talks.values.flatMap { talk ->
            val chat = Chat(full, this)
            val turns = talk.map { (id, expected, said) ->
                val reply = chat.say(said)
                check(chat, said, reply)
                val want = expected.split(':')
                val ok = (if ("CLOUD" in want) chat.world.payloads.size == 1 && reply.source != IntentSource.ON_DEVICE else chat.world.payloads.isEmpty()) &&
                    ("DRAFT" !in want || chat.drafts() == want.last().toInt()) && (want[0] != "LOCAL" || want.size == 1 || want[1] in reply.text)
                if (ok) right++ else println("OPEN $id expected $expected | $said => ${reply.text.replace("\n", " ").take(150)} | drafts ${chat.drafts()} calls ${chat.world.payloads.size} | ${reply.trace}")
                JSONObject().put("id", id).put("expected", expected).put("ok", ok).put("said", said).with(chat, reply).put("drafts", chat.drafts())
            }
            chat.close()
            if (turns.all { it.getBoolean("ok") }) whole++
            turns
        }
        save("open-talks", seen)
        println("OPEN conversations $whole/${talks.size}, turns $right/${seen.size}")
        assertTrue("$right/${seen.size}", right >= FLOOR_TURNS)
    }

    private companion object {
        const val FLOOR_FIDELITY = 38
        const val FLOOR_FIDELITY_NEW = 19
        const val FLOOR_QUESTIONS = 57
        const val FLOOR_TURNS = 53
    }
}
