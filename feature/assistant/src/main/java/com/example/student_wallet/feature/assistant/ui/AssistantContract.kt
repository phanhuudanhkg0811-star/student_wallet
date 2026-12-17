package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard

enum class ChatRole {
    USER,
    ASSISTANT,
}

data class ChatMessage(
    val id: String,
    val role: ChatRole,
    val text: String,
    val cards: List<AnswerCard> = emptyList(),
    /** null for local system messages (welcome, save confirmations): no badge is shown. */
    val source: IntentSource? = null,
    val routingDetail: String? = null,
    val timestampEpochMillis: Long,
)

/** Editable copy of a [AnswerCard.DraftTransaction] shown in the confirm sheet. */
data class DraftEditorState(
    val messageId: String,
    val amountText: String,
    val type: TransactionType,
    val categoryId: Long?,
    val note: String,
    val paymentMethod: PaymentMethod,
    val timestampEpochMillis: Long,
    val error: String? = null,
    val isSaving: Boolean = false,
    val transactionId: Long? = null,
    val batchIndex: Int? = null,
    val hasUnsavedChanges: Boolean = false,
)

data class AssistantUiState(
    val messages: List<ChatMessage> = emptyList(),
    val input: String = "",
    val isUsingCloud: Boolean = false,
    val tokensToday: Long? = null,
    val cloudConsent: Boolean? = null,
    val shareTaskLabel: Boolean = false,
    val canUndo: Boolean = false,
    val busyMessage: String? = null,
    val recentMeals: List<Pair<String, Long>> = emptyList(),
    val isThinking: Boolean = false,
    val draft: DraftEditorState? = null,
    val categories: List<Category> = emptyList(),
    val currency: CurrencyOption = CurrencyOption.VND,
    val showConsentDialog: Boolean = false,
    val voiceAvailable: Boolean = false,
    val mealBudget: Long? = null,
    val suggestions: List<String> = AssistantDefaults.SUGGESTIONS,
    val cloudCallsToday: Int? = null,
    val dailyCloudLimit: Int = 20,
)

sealed interface AssistantUiIntent {
    data class SendMessage(val text: String) : AssistantUiIntent
    data class UpdateInput(val text: String) : AssistantUiIntent
    data class SuggestionClicked(val text: String) : AssistantUiIntent
    data object OpenMealSuggestions : AssistantUiIntent
    data object DismissMealSuggestions : AssistantUiIntent

    data class OpenDraft(val messageId: String, val draft: Transaction) : AssistantUiIntent
    data class StartExpense(val categoryName: String? = null, val note: String = "") : AssistantUiIntent
    data class UpdateDraftAmount(val text: String) : AssistantUiIntent
    data class UpdateDraftType(val type: TransactionType) : AssistantUiIntent
    data class UpdateDraftCategory(val categoryId: Long) : AssistantUiIntent
    data class UpdateDraftNote(val note: String) : AssistantUiIntent
    data class UpdateDraftPaymentMethod(val method: PaymentMethod) : AssistantUiIntent
    data class EditRow(val id: String, val index: Int) : AssistantUiIntent
    data class RemoveRow(val id: String, val index: Int) : AssistantUiIntent
    data class SaveBatch(val id: String) : AssistantUiIntent
    data class ApplyPlan(val id: String, val amounts: List<Long>) : AssistantUiIntent
    data class ShareTaskLabel(val allow: Boolean) : AssistantUiIntent
    data class SetConsent(val allow: Boolean) : AssistantUiIntent
    data object ConfirmDraft : AssistantUiIntent
    data object DismissDraft : AssistantUiIntent

    data class ReportMessage(val messageId: String) : AssistantUiIntent
    data class ConsentAnswered(val granted: Boolean) : AssistantUiIntent

    data class VoiceAvailabilityChanged(val available: Boolean) : AssistantUiIntent

    /** Recognized speech; null or blank when recognition was cancelled. */
    data class VoiceResult(val text: String?) : AssistantUiIntent
}

sealed interface AssistantEffect {
    data class ShowSnackbar(val message: String) : AssistantEffect
}

object AssistantDefaults {
    val SUGGESTIONS = listOf(
        "Chi tiêu tháng này",
        "So với tháng trước",
        "Ăn trưa 35k",
        "Tiêu nhiều nhất vào gì",
    )

    const val WELCOME_TEXT = "Bạn cứ nói như thường ngày. Thử “buffet 1 lốp, cà phê 25k” để ghi hai khoản cùng lúc."

    const val DEFAULT_MEAL_BUDGET = 35_000L
    const val MAX_AMOUNT = 999_000_000L
}

internal enum class QuickStatsSection(val title: String) {
    STATISTICS("Thống kê"),
    COMPARISON("So sánh"),
    HISTORY("Lịch sử"),
}

internal enum class QuickStatsShortcut(val question: String, val section: QuickStatsSection) {
    TODAY_SPENDING("Hôm nay tiêu bao nhiêu?", QuickStatsSection.STATISTICS),
    MONTHLY_INCOME("Tháng này thu được bao nhiêu?", QuickStatsSection.STATISTICS),
    MONTHLY_FOOD_SPENDING("Tháng này ăn uống hết bao nhiêu?", QuickStatsSection.STATISTICS),
    TOP_CATEGORIES("Top 3 danh mục chi tiêu tháng này", QuickStatsSection.STATISTICS),
    MONTH_COMPARISON("Tháng này so với tháng trước", QuickStatsSection.COMPARISON),
    RECENT_TRANSACTIONS("5 giao dịch gần đây", QuickStatsSection.HISTORY),
    WEEK_SPENDING("Chi tiêu 7 ngày qua", QuickStatsSection.HISTORY),
}
