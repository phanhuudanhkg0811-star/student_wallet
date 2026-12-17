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
)

/** Contextual Vietnamese greetings and rotating friendly check-in prompts for the floating mascot. */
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
            )
        }
    }

    fun nextCheckIn(
        step: Int,
        isBudgetOpen: Boolean,
        hour: Int,
    ): MascotPrompt {
        val pool = if (isBudgetOpen) {
            budgetCheckIns
        } else if (hour in 11..13 || hour in 18..20) {
            mealTimeCheckIns
        } else {
            generalCheckIns
        }
        val safeIndex = ((step % pool.size) + pool.size) % pool.size
        val selected = pool[safeIndex]
        return selected.copy(key = "${selected.key}_$step")
    }

    private val generalCheckIns = listOf(
        MascotPrompt(
            key = "checkin_bought",
            title = "Ê, mới mua gì hông? 👀",
            actionLabel = "Kể mình ghi giúp cho",
            action = MascotPromptAction.OPEN_ASSISTANT,
        ),
        MascotPrompt(
            key = "checkin_wallet_ok",
            title = "Ví hôm nay ổn áp chứ? 💚",
            actionLabel = "Hỏi mình xem chi tiêu nè",
            action = MascotPromptAction.OPEN_ASSISTANT,
        ),
        MascotPrompt(
            key = "checkin_meal",
            title = "Bụng đói chưa nè? 🍜",
            actionLabel = "Gợi ý món vừa túi tiền",
            action = MascotPromptAction.OPEN_MEAL_SUGGESTIONS,
        ),
        MascotPrompt(
            key = "checkin_streak",
            title = "Giữ chuỗi ghi chép nha! 🔥",
            actionLabel = "Chat ghi nhanh 3 giây",
            action = MascotPromptAction.OPEN_ASSISTANT,
        ),
        MascotPrompt(
            key = "checkin_plan",
            title = "Muốn cân đối ví tháng này?",
            actionLabel = "Nhờ mình tính giúp nè ✨",
            action = MascotPromptAction.OPEN_ASSISTANT,
        ),
    )

    private val mealTimeCheckIns = listOf(
        MascotPrompt(
            key = "checkin_meal_now",
            title = "Tới giờ ăn rồi đó! 🍱",
            actionLabel = "Gợi ý món ngon tiết kiệm",
            action = MascotPromptAction.OPEN_MEAL_SUGGESTIONS,
        ),
        MascotPrompt(
            key = "checkin_bought_meal",
            title = "Ăn xong nhớ ghi lại nha! ✍️",
            actionLabel = "Nói mình nhập giúp liền",
            action = MascotPromptAction.OPEN_ASSISTANT,
        ),
        MascotPrompt(
            key = "checkin_wallet_meal",
            title = "Hôm nay chi bao nhiêu rồi?",
            actionLabel = "Hỏi mình kiểm tra ví ngay",
            action = MascotPromptAction.OPEN_ASSISTANT,
        ),
    )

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
