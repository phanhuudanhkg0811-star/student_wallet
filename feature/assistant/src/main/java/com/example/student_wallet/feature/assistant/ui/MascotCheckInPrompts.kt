package com.example.student_wallet.feature.assistant.ui

internal enum class MascotPromptAction {
    OPEN_ASSISTANT,
    OPEN_MEAL_SUGGESTIONS,
}

internal data class MascotPrompt(
    val key: String,
    val title: String,
    val actionLabel: String,
    val action: MascotPromptAction,
    /** Asked right away when the bubble is tapped, for a label that promises an answer. */
    val question: String? = null,
)

/** What the robot over the wallet says by itself: a greeting when the user comes back, and a tip on the budget screen. */
internal object MascotCheckInPrompts {

    fun greetingForHour(
        hour: Int,
        isFirstWalletVisit: Boolean,
        session: Int,
    ): MascotPrompt {
        if (isFirstWalletVisit && session <= 1) {
            return MascotPrompt(
                key = "greeting_first_visit",
                title = "Chào bạn mới! 👋",
                actionLabel = "Nhấn mình để ghi thu chi nhanh",
                action = MascotPromptAction.OPEN_ASSISTANT,
            )
        }
        return when (hour) {
            in 5..10 -> MascotPrompt(
                key = "greeting_morning",
                title = "Chào buổi sáng! ☀️",
                actionLabel = "Ghi ly cà phê sáng hông?",
                action = MascotPromptAction.OPEN_ASSISTANT,
            )
            in 11..13 -> MascotPrompt(
                key = "greeting_lunch",
                title = "Trưa rồi nè! 🍜",
                actionLabel = "Hôm nay mình ăn gì?",
                action = MascotPromptAction.OPEN_MEAL_SUGGESTIONS,
            )
            in 14..17 -> MascotPrompt(
                key = "greeting_afternoon",
                title = "Chiều vui vẻ nhé! ✨",
                actionLabel = "Cập nhật chi tiêu cùng mình",
                action = MascotPromptAction.OPEN_ASSISTANT,
            )
            in 18..21 -> MascotPrompt(
                key = "greeting_evening",
                title = "Tối nay ăn gì nè? 🍲",
                actionLabel = "Gợi ý món hợp túi tiền",
                action = MascotPromptAction.OPEN_MEAL_SUGGESTIONS,
            )
            else -> MascotPrompt(
                key = "greeting_night",
                title = "Còn thức hả bạn? 🌙",
                actionLabel = "Tổng kết ví hôm nay nhé",
                action = MascotPromptAction.OPEN_ASSISTANT,
                question = "Tổng kết ví hôm nay",
            )
        }
    }

    /** One idea when the budget is opened, a different one each time. Elsewhere the robot greets once and then keeps quiet. */
    fun budgetTip(session: Int): MascotPrompt = budgetCheckIns[Math.floorMod(session, budgetCheckIns.size)]

    private val budgetCheckIns = listOf(
        MascotPrompt(
            key = "checkin_budget_tip",
            title = "Hạn mức tháng này ổn hông?",
            actionLabel = "Hỏi mình mẹo tiết kiệm 🎯",
            action = MascotPromptAction.OPEN_ASSISTANT,
        ),
        MascotPrompt(
            key = "checkin_budget_plan",
            title = "Cần mình gợi ý chia ngân sách?",
            actionLabel = "Chat lập kế hoạch nhanh ✨",
            action = MascotPromptAction.OPEN_ASSISTANT,
        ),
    )
}
