package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher as Names
import com.example.student_wallet.feature.assistant.domain.AssistantIntent.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ConversationMemoryTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = LocalDate.of(2026, 4, 21).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
    private val categories = Names.STANDARD.mapIndexed { i, name -> Category(i + 1L, name, "", if (name == Names.ALLOWANCE) TransactionType.INCOME else TransactionType.EXPENSE, 0) }
    private fun row(note: String, amount: Long) = Transaction(amount = amount, type = TransactionType.EXPENSE, categoryId = 1, categoryName = Names.FOOD, categoryEmoji = "", note = note,
        paymentMethod = PaymentMethod.CASH, timestampEpochMillis = now)

    private val empty = ConversationContext(now = now, zone = zone)
    private val coffees = listOf(row("Cà phê", 20_000), row("Cà phê", 35_000))
    private val drafting = empty.copy(draftMessageId = "m", draftFocus = true)

    /** Plays sentences against the pure rules, the way the ViewModel does, without any drafts on screen. */
    private fun talk(vararg said: String, from: ConversationContext = empty): Pair<Turn?, ConversationContext> {
        var ctx = from
        var last: Turn? = null
        for (text in said) {
            last = ConversationResolver.resolve(text, ctx.copy(now = now, zone = zone), categories, emptyList())
            ctx = when (val turn = last) {
                null -> ctx
                is Turn.Cancel -> ctx.dropped()
                is Turn.Resume -> turn.context.after(turn.again)
                else -> ctx.after(turn)
            }
        }
        return last to ctx
    }

    @Test fun aFollowUpTakesOnlyWhatItLeavesOut() {
        val food = "Tháng này ăn uống bao nhiêu?"
        assertEquals(Turn.Query(SpendingQuery(Period.LastMonth, categoryName = Names.FOOD)), talk(food, "Tháng trước thì sao?").first)
        assertEquals(Turn.Query(SpendingQuery(Period.LastMonth, categoryName = Names.TRANSPORT)), talk(food, "Tháng trước thì sao?", "Còn di chuyển?").first)
        val cut = talk(food, "Tháng trước thì sao?", "Còn di chuyển?", "Nếu giảm nó 20%?").first as Turn.Scenario
        assertEquals(listOf(Slice(Names.TRANSPORT, percent = 20)) to Period.LastMonth, cut.slices to cut.period)
        assertEquals(Turn.Query(ComparePeriods(Period.ThisMonth, Period.LastMonth, Names.TRANSPORT)), talk(food, "Tháng trước thì sao?", "Còn di chuyển?", "Nếu giảm nó 20%?", "So với tháng này thì sao?").first)
    }

    @Test fun aCompleteQuestionIgnoresTheMemory() {
        for (before in listOf("Tháng trước ăn uống bao nhiêu", "Tôi muốn mua laptop 15 triệu", "Lập kế hoạch tháng tới"))
            assertEquals(before, Turn.Query(SpendingQuery(Period.ThisMonth)), talk(before, "tổng chi tháng này bao nhiêu").first)
    }

    @Test fun aGoalIsFilledOneAnswerAtATimeInAnyOrder() {
        val (goal, ctx) = talk("Tôi muốn mua laptop 15 triệu.", "Ba triệu.", "6 tháng.")
        assertEquals(Turn.Goal(15_000_000, 3_000_000, 6, name = "laptop"), goal)
        assertEquals(8, (talk("Nếu 8 tháng?", from = ctx).first as Turn.Goal).months)
        assertEquals(goal, talk("Tôi muốn mua laptop 15 triệu.", "6 tháng", "có 3 triệu rồi").first)
        assertEquals(4_000_000L, (talk("Tôi muốn mua laptop 15 triệu.", "Ba triệu.", "à nhầm, 4 triệu").first as Turn.Goal).saved)
        // Bought or asked in between: not an answer.
        for (text in listOf("đóng học phí 3 triệu", "cà phê 25k", "mẹ gửi 3 triệu")) assertFalse(text, talk("Tôi muốn mua laptop 15 triệu.", text).first is Turn.Goal)
    }

    @Test fun aStoppedGoalIsNotPickedUpAgain() {
        for (stop in listOf("Thôi bỏ đi.", "hủy", "thôi không mua nữa", "đổi ý rồi, không mua nữa")) {
            assertEquals(stop, Cancelled.GOAL, (talk("Tôi muốn mua laptop 15 triệu.", stop).first as Turn.Cancel).what)
            assertFalse(stop, talk("Tôi muốn mua laptop 15 triệu.", stop, "Ba triệu.").first is Turn.Goal)
        }
    }

    @Test fun leavingATopicCanBeUndoneOnRequestOnly() {
        val back = talk("Tôi muốn mua laptop 15 triệu.", "tháng này tiêu bao nhiêu", "quay lại").first as Turn.Resume
        assertEquals(15_000_000L, (back.again as Turn.Goal).target)
        assertTrue(talk("quay lại").first is Turn.Question)
        assertFalse(talk("Tôi muốn mua laptop 15 triệu.", "tháng này tiêu bao nhiêu", "Ba triệu.").first is Turn.Goal)
    }

    @Test fun whatAnAnswerNamedCanBePointedAt() {
        val top = empty.copy(lastQuery = TopCategories(Period.ThisMonth), referent = Names.FOOD)
        assertEquals(Names.FOOD, (talk("nếu giảm nhóm đó 20%", from = top).first as Turn.Scenario).slices.single().category)
        val tie = top.copy(referent = null)
        val asked = talk("nếu giảm nhóm đó 20%", from = tie)
        assertTrue(asked.first is Turn.Question)
        assertEquals(20, (talk("ăn uống", from = asked.second).first as Turn.Scenario).slices.single().percent)
    }

    private fun control(text: String, ctx: ConversationContext = drafting, rows: List<Transaction> = coffees) = DialogueControl.read(text, ctx, rows)

    @Test fun onlyAPlainStopCancelsADraft() {
        for (text in listOf("Thôi bỏ đi.", "thôi bỏ hết đi", "hủy nháp", "khỏi ghi nữa", "thoi bo het di", "tôi chỉ hỏi thôi", "ghi nhầm rồi, hủy đi", "trùng rồi, bỏ đi", "không cần lưu đâu", "thôi mình không ghi nữa đâu", "ủa thôi, chưa mua"))
            assertEquals(text, Cancelled.DRAFT, (control(text) as Turn.Cancel).what)
        // Each of these shares its words with a stop and must leave the draft alone.
        for (text in listOf("bỏ nhầm rồi", "xóa lộn rồi", "thôi ghi đi", "đừng hủy", "đừng bỏ", "khỏi hủy", "không hủy nữa", "bỏ vào sổ đi", "bỏ món cuối", "bỏ món đó", "lưu đi", "thôi được rồi", "khoan đã", "giữ nháp",
            "thôi tháng này tiêu bao nhiêu", "bỏ ống heo 20k", "muốn giữ phở, bỏ trà", "không có cà phê đâu, xóa giùm", "món đó trùng rồi, bỏ đi", "không ghi ly thứ hai", "đừng ghi món cuối"))
            assertFalse(text, control(text) is Turn.Cancel)
        assertTrue((control("Thôi") as Turn.Question).options.contains("Hủy nháp"))
    }

    @Test fun nothingPendingMeansNothingIsCancelled() {
        assertEquals(Cancelled.NOTHING, (control("thôi bỏ đi", empty, emptyList()) as Turn.Cancel).what)
        assertEquals(Cancelled.NOTHING, (control("thôi bỏ đi", empty.copy(savedIds = listOf(1)), emptyList()) as Turn.Cancel).what)
    }

    @Test fun aCancelledDraftIsOfferedNotRestored() {
        val after = empty.copy(cancelled = coffees)
        assertTrue((control("hoàn tác", after, emptyList()) as Turn.Question).options.contains(DialogueControl.REDRAFT_CHIP))
        assertEquals(Turn.Redraft, control("Soạn lại nháp", after, emptyList()))
        assertNull(control("Soạn lại nháp", empty, emptyList()))
    }

    private fun edit(text: String, ctx: ConversationContext = drafting, rows: List<Transaction> = coffees) = when (val turn = DraftCommand.finish(text, rows, categories, ctx).takeIf { ctx.awaiting != null } ?: DraftCommand.read(text, rows, categories, ctx)) {
        is Turn.Edit -> rows.toMutableList().also { it[turn.index] = turn.row }.map { it.amount }
        is Turn.Revised -> turn.rows.map { it.amount }
        else -> null
    }

    @Test fun rowsOfOneNameAreToldApartOrAskedAbout() {
        assertEquals(listOf(20_000L, 28_000L), edit("ly cà phê thứ hai là 28k"))
        assertEquals(listOf(22_000L, 35_000L), edit("sửa cà phê 20k thành 22k"))
        assertEquals(listOf(35_000L), edit("bỏ ly cà phê đầu tiên"))
        val asked = DraftCommand.read("sửa cà phê thành 28k", coffees, categories, drafting) as Turn.Question
        assertEquals(Slot.ROW, asked.context.awaiting)
        assertEquals(listOf(20_000L, 28_000L), edit("cái thứ hai", asked.context))
    }

    @Test fun aChangeOnTheWrongRowMovesToTheOther() {
        val changed = listOf(coffees[0], coffees[1].copy(amount = 28_000))
        val ctx = drafting.copy(undo = listOf(coffees), lastEdit = "sửa cà phê thành 28k", lastRow = 1)
        val moved = DraftCommand.read("không phải khoản đó, khoản thứ nhất", changed, categories, ctx) as Turn.Revised
        assertEquals(listOf(28_000L, 35_000L), moved.rows.map { it.amount })
        assertTrue(moved.replacesLast)
    }

    @Test fun aValueAloneBelongsToTheRowLastTouched() {
        val rows = listOf(row("Phở", 45_000), row("Trà", 10_000))
        assertEquals(listOf(45_000L, 12_000L), edit("à nhầm, 12k", drafting.copy(lastRow = 1), rows))
        assertEquals(listOf(50_000L), edit("à nhầm, 50k", drafting, rows.take(1)))
        assertTrue(DraftCommand.read("à nhầm, 50k", rows, categories, drafting) is Turn.Question)
        // Talking about the ledger, only a plain instruction reaches the draft.
        val ledger = empty.copy(draftMessageId = "m", lastQuery = SpendingQuery(Period.ThisMonth))
        assertNull(DraftCommand.read("không tính trà", rows, categories, ledger))
        assertEquals(listOf(45_000L), edit("bỏ trà đi", ledger, rows))
    }
}
