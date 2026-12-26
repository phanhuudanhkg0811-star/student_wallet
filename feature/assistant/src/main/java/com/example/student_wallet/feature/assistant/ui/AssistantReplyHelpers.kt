package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.ConversationContext
import com.example.student_wallet.feature.assistant.domain.DialogueControl
import com.example.student_wallet.feature.assistant.domain.Hold
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.RouteResult
import com.example.student_wallet.feature.assistant.domain.RowReference
import com.example.student_wallet.feature.assistant.domain.Slot
import com.example.student_wallet.feature.assistant.domain.Topic
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.NextSteps
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import com.example.student_wallet.feature.assistant.domain.label
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId

private val PRICE_SLANG_REGEX = Regex("""\b(?:lop|lit|xi|xich|cu|chai|canh)\b""")

/** Says that Gemini could not be reached instead of pretending the sentence itself was unclear. */
internal fun describeCloudProblem(result: RouteResult): AssistantAnswer? {
    if (result.intent !is AssistantIntent.Unknown) return null
    val text = when (result.cloudFallbackReason) {
        UnavailableReason.OFFLINE -> "Hiện chưa có kết nối mạng. Mình vẫn có thể hỗ trợ các thao tác trên máy."
        UnavailableReason.QUOTA_EXCEEDED, UnavailableReason.TOKEN_BUDGET -> "Bạn đã dùng hết lượt Gemini hôm nay. Mình vẫn có thể giúp bạn ghi chép và xem thống kê."
        UnavailableReason.DUPLICATE -> "Bạn vừa hỏi câu này. Bạn đợi một chút, hoặc đổi câu hỏi rồi gửi lại nhé."
        UnavailableReason.RATE_LIMITED -> "Mình cần nghỉ vài giây giữa các câu hỏi Gemini. Bạn đợi một chút rồi gửi lại nhé."
        UnavailableReason.INJECTION -> "Câu này có phần ra lệnh cho trợ lý nên mình không gửi cho Gemini. Bạn hỏi lại riêng phần chi tiêu nhé."
        UnavailableReason.UNFAITHFUL -> "Mình chưa chắc hiểu đúng điều kiện trong câu này nên chưa trả lời. Bạn nói rõ phần muốn giữ hoặc muốn tránh thành một câu ngắn nhé."
        UnavailableReason.NO_SAFE_PAYLOAD -> "Câu này có nhiều chi tiết riêng nên mình không gửi cho Gemini. Bạn thử hỏi chung hơn, ví dụ “Mình nên bớt nhóm chi nào trước?”."
        UnavailableReason.SERVICE_BUSY, UnavailableReason.TIMEOUT, UnavailableReason.SERVICE_DOWN, UnavailableReason.NOT_VERIFIED, UnavailableReason.NOT_CONFIGURED,
        UnavailableReason.MODEL_UNAVAILABLE, UnavailableReason.INVALID_REPLY, UnavailableReason.ERROR ->
            "Gemini đang tạm thời không khả dụng. Bạn có thể thử lại sau hoặc tiếp tục dùng trên máy."
        UnavailableReason.DISABLED, UnavailableReason.NOT_CONSENTED, UnavailableReason.SENSITIVE, UnavailableReason.INVALID_INPUT, null -> return null
    }
    return AssistantAnswer(text, status = if (result.cloudFallbackReason == UnavailableReason.UNFAITHFUL) ReplyStatus.ASKED else ReplyStatus.CLOUD_UNAVAILABLE)
}

/** Shown when the user taps the label under a reply. Says what went wrong without technical wording. */
internal fun describeRoutingDetail(result: RouteResult): String = when {
    result.source == IntentSource.CLOUD_SAVED -> "Dùng lại gợi ý Gemini đã viết trước đó, không tốn thêm lượt. Số liệu vừa được tính lại trên máy."
    result.cloudUsed && result.intent is AssistantIntent.Unknown -> "Gemini đã phản hồi nhưng dữ kiện chưa đủ để thực hiện. Hãy ghi rõ kỳ, số tiền hoặc danh mục."
    result.source == IntentSource.CLOUD_AND_LEDGER -> "Gemini chọn cách phân tích và gợi ý lời khuyên. Số liệu được tính từ dữ liệu trên thiết bị, không gửi cho Gemini."
    result.cloudUsed -> "Gemini hỗ trợ hiểu câu hỏi. Số liệu được tính từ dữ liệu trên thiết bị."
    else -> when (result.cloudFallbackReason) {
        UnavailableReason.OFFLINE -> "Máy đang ngoại tuyến. Chưa gọi Gemini."
        UnavailableReason.QUOTA_EXCEEDED -> "Đã hết lượt Gemini trong ngày. Lượt mới có lúc 0 giờ, giờ Việt Nam."
        UnavailableReason.TOKEN_BUDGET -> "Đã hết lượt Gemini trong ngày vì các câu trước khá dài. Lượt mới có lúc 0 giờ, giờ Việt Nam."
        UnavailableReason.DUPLICATE -> "Câu giống hệt vừa được gửi nên không gọi Gemini lần nữa."
        UnavailableReason.RATE_LIMITED -> "Bạn hỏi Gemini hơi nhanh. Chưa gọi Gemini cho câu này."
        UnavailableReason.SERVICE_BUSY -> "Gemini đang quá tải hoặc hết lượt chung của ứng dụng. Đây không phải lượt riêng của bạn."
        UnavailableReason.INJECTION -> "Chưa gọi Gemini và không tính lượt."
        UnavailableReason.UNFAITHFUL -> "Chưa gọi Gemini vì một điều kiện trong câu chưa chuyển được đúng nghĩa."
        UnavailableReason.NO_SAFE_PAYLOAD -> "Chưa gọi Gemini. Phần còn lại sau khi bỏ chi tiết riêng quá ít để hiểu câu hỏi."
        UnavailableReason.TIMEOUT -> "Gemini trả lời quá lâu nên mình đã dừng. Câu này vẫn được tính một lượt."
        UnavailableReason.INVALID_REPLY -> "Câu trả lời của Gemini không dùng được nên mình bỏ qua và tự xem trên máy. Câu này vẫn được tính một lượt."
        UnavailableReason.NOT_VERIFIED -> "Gemini chưa xác nhận được bản cài này của ứng dụng."
        UnavailableReason.NOT_CONFIGURED, UnavailableReason.MODEL_UNAVAILABLE -> "Bản này chưa được cài đặt đúng để dùng Gemini."
        UnavailableReason.SERVICE_DOWN, UnavailableReason.ERROR -> "Không nhận được kết quả từ Gemini. Có thể câu này đã được tính một lượt."
        UnavailableReason.NOT_CONSENTED -> "Bạn đang tắt quyền dùng Gemini."
        UnavailableReason.DISABLED -> "Bản này đang tắt kết nối Gemini."
        UnavailableReason.SENSITIVE, UnavailableReason.INVALID_INPUT, null -> "Câu hỏi này được xử lý trực tiếp trên thiết bị và không sử dụng lượt Gemini."
    }
}

internal fun formatHoldText(hold: Hold, rows: List<Transaction>, currency: CurrencyOption): String {
    val left = "Nháp đang có ${rows.size} khoản: ${RowReference.list(rows) { MoneyFormatter.format(it, currency) }}."
    return when (hold) {
        Hold.CANCEL -> "Bạn muốn hủy cả nháp hay chỉ bỏ vài món? $left Nút Lưu tạm khóa cho tới khi bạn chọn."
        Hold.REMOVE -> "Mình chưa bỏ dòng nào vì chưa rõ bạn muốn bỏ dòng nào. $left Bạn ghi số thứ tự, ví dụ “bỏ dòng 2”, hoặc chọn “${DialogueControl.KEEP_CHIP}” để lưu được."
        Hold.CHANGE -> "Mình chưa đổi dòng nào vì chưa rõ dòng cần sửa. $left Bạn ghi số thứ tự và giá mới, ví dụ “Sửa dòng 2 thành 80k”, hoặc chọn “${DialogueControl.KEEP_CHIP}” để lưu được."
    }
}

internal fun draftCardFor(rows: List<Transaction>): AnswerCard? = when (rows.size) {
    0 -> null
    1 -> AnswerCard.DraftTransaction(rows.single())
    else -> AnswerCard.Batch(rows)
}

internal fun toDraftTransaction(
    entry: AssistantIntent.AddTransaction,
    categories: List<Category>,
    now: Long,
    zoneId: ZoneId,
): Transaction {
    val category = categories.find { it.type == entry.type && it.name == entry.categoryName }
    return Transaction(
        amount = entry.amount, type = entry.type, note = entry.note,
        categoryId = category?.id ?: 0L, categoryName = category?.name.orEmpty(), categoryEmoji = category?.emoji.orEmpty(),
        paymentMethod = entry.paymentMethod,
        timestampEpochMillis = Instant.ofEpochMilli(now).atZone(zoneId).plusDays(entry.dayOffset.toLong()).toInstant().toEpochMilli(),
    )
}

internal fun extractPriceSlangHint(rawUserText: String): String {
    val input = Normalizer.normalize(rawUserText, Normalizer.Form.NFC)
    return VietnameseAmountParser.findAllAmounts(input).mapNotNull { amount ->
        val phrase = input.substring(amount.start, amount.endExclusive)
        if (PRICE_SLANG_REGEX.containsMatchIn(FoldedText.fold(phrase))) {
            "$phrase = ${MoneyFormatter.format(amount.amount)}"
        } else null
    }.distinct().take(3).joinToString(" · ")
}

internal fun computeAssistantSuggestions(
    answer: AssistantAnswer,
    draft: AnswerCard?,
    conversation: ConversationContext,
    pendingRows: List<Transaction>,
    latestCategories: List<Category>,
): List<String> = when {
    answer.next.isNotEmpty() -> answer.next
    draft is AnswerCard.Batch -> listOf("Bỏ món cuối", "Hủy nháp", "Chi tiêu tháng này")
    draft is AnswerCard.DraftTransaction -> listOf("Hủy nháp", "Chi tiêu tháng này")
    conversation.holds[conversation.draftMessageId] != null -> listOf(DialogueControl.KEEP_CHIP, "Hủy nháp") + if (conversation.awaiting == Slot.ROW) pendingRows.indices.take(4).map { "Dòng ${it + 1}" } else emptyList()
    conversation.awaiting == Slot.ROW -> pendingRows.indices.take(4).map { "Dòng ${it + 1}" } + "Hủy nháp"
    conversation.awaiting == Slot.CATEGORY -> latestCategories.filter { it.type == TransactionType.EXPENSE }.take(4).map { it.name }
    conversation.topic == Topic.DRAFT -> listOf("Hoàn tác").filter { conversation.canUndo } + listOf("Hủy nháp", "Chi tiêu tháng này")
    conversation.planning || conversation.topic == Topic.ENTRY -> listOf("Hủy")
    conversation.cancelled.isNotEmpty() && conversation.topic == Topic.NONE -> listOf(DialogueControl.REDRAFT_CHIP, "Chi tiêu tháng này")
    conversation.scenario != null -> requireNotNull(conversation.scenario).period.let { period ->
        listOfNotNull(NextSteps.neighbour(period)?.let { "Còn ${it.label()}?" }, "Chi tiêu ${period.label()}")
    }
    conversation.goal != null -> when (conversation.awaiting) {
        Slot.PRICE -> listOf("Hủy")
        Slot.SAVED -> listOf("Chưa có gì", "Dừng mục tiêu")
        Slot.MONTHS -> listOf("3 tháng", "6 tháng", "12 tháng")
        else -> listOfNotNull(conversation.goal?.months?.let { "Nếu ${it + 2} tháng?" }, "Dừng mục tiêu", "Lập kế hoạch tháng tới")
    }
    draft is AnswerCard.Plan -> listOf("Dự báo cuối tháng", "Khoản chi định kỳ")
    // A question, a refusal or an error did not answer anything, so no figure is there to follow up on.
    answer.status == ReplyStatus.ANSWERED || answer.status == ReplyStatus.NO_DATA ->
        NextSteps.after(conversation.lastQuery, answer, conversation.comparing) ?: AssistantDefaults.SUGGESTIONS
    else -> AssistantDefaults.SUGGESTIONS
}

/** The one category an answer points out, which "nhóm đó" can mean next. A tie points out none. */
internal fun extractReferentCategory(conversation: ConversationContext, answer: AssistantAnswer): String? = when (conversation.lastQuery) {
    is AssistantIntent.TopCategories, AssistantIntent.ForecastTop -> answer.cards.filterIsInstance<AnswerCard.CategoryBreakdown>().firstOrNull()?.items
        ?.takeIf { items -> items.isNotEmpty() && items.count { it.amount == items[0].amount } == 1 }?.first()?.name
    is AssistantIntent.TopTransactions -> answer.cards.filterIsInstance<AnswerCard.TransactionList>().firstOrNull()?.items?.singleOrNull()?.categoryName
    is AssistantIntent.SpendingQuery -> answer.cards.filterIsInstance<AnswerCard.Analysis>().firstOrNull()?.takeIf { conversation.comparing && conversation.category == null && answer.facts.any { it.id == "top_change" } }?.rows?.firstOrNull()?.label
    else -> null
}

internal fun resolveAssistantCategoryId(
    categories: List<Category>,
    type: TransactionType,
    preferredId: Long?,
    preferredName: String?,
): Long? {
    val ofType = categories.filter { it.type == type && it.id > 0 }
    if (preferredId != null && preferredId > 0) {
        return ofType.firstOrNull { it.id == preferredId }?.id
    }
    val name = preferredName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return ofType.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
}
